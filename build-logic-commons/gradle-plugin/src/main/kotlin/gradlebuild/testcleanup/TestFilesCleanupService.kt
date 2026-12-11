/*
 * Copyright 2022 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package gradlebuild.testcleanup

import org.gradle.api.GradleException
import org.gradle.api.Task
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResultStore
import org.gradle.api.provider.Provider
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.tasks.TaskState
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.TestResult
import org.gradle.internal.exceptions.DefaultMultiCauseException
import org.gradle.tooling.events.FinishEvent
import org.gradle.tooling.events.OperationCompletionListener
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.stream.Collectors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject


typealias LeftoverFiles = Map<File, List<String>>

class TestFilesCleanupProjectState(
    val projectPath: String,
    val projectBuildDir: Provider<File>,
    val reportOnly: Provider<Boolean>
)

private class ConcurrentMultiMap<K, V> {
    private val map = ConcurrentHashMap<K, MutableSet<V>>()

    fun add(key: K, value: V) =
        map.computeIfAbsent(key, { _ -> ConcurrentHashMap.newKeySet() }).add(value)

    fun getOrEmpty(key: K): Set<V> = map[key] ?: emptySet()
}

abstract class TestFilesCleanupService @Inject constructor(
    private val fileSystemOperations: FileSystemOperations,
) : BuildService<TestFilesCleanupService.Params>, AutoCloseable, OperationCompletionListener {

    interface Params : BuildServiceParameters {
        val rootBuildDir: DirectoryProperty
    }

    private val projectStates: ConcurrentHashMap<String, TestFilesCleanupProjectState> = ConcurrentHashMap()

    /**
     * Key is the path of a finished task, value is the possible report dirs it generates.
     */
    private val taskPathToReports: ConcurrentHashMap<String, List<File>> = ConcurrentHashMap()

    private val testTaskPaths: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val projectPathToExecutedTaskPaths: ConcurrentMultiMap<String, String> = ConcurrentMultiMap()
    private val projectPathToFailedTaskPaths: ConcurrentMultiMap<String, String> = ConcurrentMultiMap()

    fun addProjectState(projectPath: String, projectBuildDir: Provider<File>, reportOnly: Provider<Boolean>) {
        require(projectPath !in projectStates.keys) { "Project state already added for $projectPath" }
        projectStates[projectPath] = TestFilesCleanupProjectState(projectPath, projectBuildDir, reportOnly)
    }

    /**
     * Called by a [TaskReportsCollector] after the task has finished.
     * Several listeners can add reports of the same task.
     */
    fun addReportsOfFinishedTask(task: Task, state: TaskState, reports: Collection<File>) {
        val taskPath = task.path
        val isFirstCallForTask = !taskPathToReports.containsKey(taskPath)
        taskPathToReports.merge(taskPath, reports.toList(), { prev, next -> prev + next })
        if (!isFirstCallForTask) {
            return
        }
        if (task is Test) {
            testTaskPaths.add(taskPath)
        }
        when {
            state.failure != null -> {
                addExecutedTaskPath(taskPath)
                addFailedTaskPath(taskPath)
            }

            // A task that is up-to-date or loaded from the build cache also counts as skipped, but it has reports
            state.skipped && !state.upToDate -> {
            }

            else -> {
                val testResults = if (task is Test) readTestResults(task) else null
                // A task that isn't a test task has no result store to inspect, so archive its reports as before.
                if (testResults == null || testResults.ranAnyTest) {
                    addExecutedTaskPath(taskPath)
                    if (testResults?.containsFailedTest == true) {
                        addFailedTaskPath(taskPath)
                    }
                }
            }
        }
    }

    private val rootBuildDir: File get() = parameters.rootBuildDir.get().asFile

    /**
     * The service is registered as a build event listener only so that Gradle keeps this instance until the end of the build.
     * The projects add their state to the instance that exists when they are configured.
     * Gradle discards any other build service after storing the configuration cache entry,
     * and the tasks would then add their reports to a new instance.
     */
    override fun onFinish(event: FinishEvent) = Unit

    private
    class TestTaskResults(val ranAnyTest: Boolean, val containsFailedTest: Boolean)

    /**
     * Reads what a test task recorded.
     *
     * A test task can finish successfully without running a single test, because a filter excluded
     * every test it would have run. `-PflakyTests=ONLY` does that to almost every task of the flaky
     * test quarantine build for AllVersionsCrossVersion: it has one task per tested Gradle version
     * per subproject, over a thousand of them, and only the handful in subprojects that actually
     * have flaky cross-version tests select anything. The reports of the rest are empty, and
     * archiving them used to blow past TeamCity's limit on the number of artifacts a build may
     * publish.
     *
     * Note that an empty run is not the same as an empty result store: the store always holds the
     * root result of a task whose test JVM started, so [SerializableTestResultStore.hasResults] is
     * true even when nothing ran. The root is the only result written without a parent, and it is
     * written last, so a result with a parent is an actual test class or test case.
     */
    private
    fun readTestResults(task: Test): TestTaskResults {
        val store = openResultStore(task.binaryResultsDirectory.get().asFile.toPath())
        if (!store.hasResults()) {
            return TestTaskResults(ranAnyTest = false, containsFailedTest = false)
        }
        var ranAnyTest = false
        var containsFailedTest = false
        store.forEachResult(SerializableTestResultStore.ResultProcessor { _, parentId, result, _ ->
            if (parentId != null) {
                ranAnyTest = true
            }
            // A task with a flaky result counts as failed, same as one with a plain failure
            if (result.resultType == TestResult.ResultType.FAILURE) {
                containsFailedTest = true
            }
        })
        return TestTaskResults(ranAnyTest, containsFailedTest)
    }

    // The store's constructor differs between the wrapper Gradle and the Gradle built from this tree (Gradleception,
    // smoke tests), so it is chosen at runtime.
    // TODO: Call the constructor that takes a codec directly once the wrapper is updated to a Gradle that has it.
    private
    fun openResultStore(resultsDir: Path): SerializableTestResultStore {
        val storeClass = SerializableTestResultStore::class.java
        val codecClass = try {
            Class.forName("${storeClass.packageName}.SerializableTestResult\$Codec", true, storeClass.classLoader)
        } catch (e: ClassNotFoundException) {
            return storeClass.getConstructor(Path::class.java).newInstance(resultsDir)
        }
        val codec = codecClass.getConstructor(Path::class.java).newInstance(resultsDir)
        return storeClass.getConstructor(Path::class.java, codecClass).newInstance(resultsDir, codec)
    }

    private
    fun addExecutedTaskPath(taskPath: String) {
        projectPathToExecutedTaskPaths.add(taskPathToProjectPath(taskPath), taskPath)
    }

    private
    fun addFailedTaskPath(taskPath: String) {
        projectPathToFailedTaskPaths.add(taskPathToProjectPath(taskPath), taskPath)
    }

    private
    fun getFailedTaskPaths(projectPath: String) = projectPathToFailedTaskPaths.getOrEmpty(projectPath)

    private
    fun getExecutedTaskPaths(projectPath: String) = projectPathToExecutedTaskPaths.getOrEmpty(projectPath)

    override fun close() {
        val projectPathToLeftoverFiles = mutableMapOf<String, LeftoverFiles>()
        // First run: delete any temporary directories used to extract resources from jars
        projectStates.values.forEach { projectState ->
            cleanUp(projectState.tmpExtractedResourcesDirs())
        }

        // Second run: collect and archive leftover files
        projectStates.forEach { (projectPath: String, projectState: TestFilesCleanupProjectState) ->
            val tmpTestFiles = projectState.tmpTestFiles()

            projectState.prepareReportsForCiPublishing(
                getExecutedTaskPaths(projectPath),
                tmpTestFiles.keys
            )
            cleanUp(tmpTestFiles.keys)
            projectPathToLeftoverFiles[projectPath] = tmpTestFiles
        }

        // Third run: verify and throw exceptions
        val exceptions = mutableListOf<Exception>()
        projectStates
            .filter { projectPathToLeftoverFiles.containsKey(it.key) }
            .forEach { (projectPath: String, projectState: TestFilesCleanupProjectState) ->
                try {
                    projectState.verifyTestFilesCleanup(projectPath, projectPathToLeftoverFiles.getValue(projectPath))
                } catch (e: Exception) {
                    exceptions.add(e)
                }
            }

        when {
            exceptions.size == 1 -> throw exceptions.first()
            exceptions.isNotEmpty() -> throw DefaultMultiCauseException("Test files cleanup verification failed", exceptions)
            else -> {
            }
        }
    }

    private
    fun isPathForTestTask(taskPath: String) = taskPath in testTaskPaths

    private
    fun isAnyTestTaskFailed(projectPath: String) = getFailedTaskPaths(projectPath).any { isPathForTestTask(it) }

    private
    fun TestFilesCleanupProjectState.verifyTestFilesCleanup(projectPath: String, tmpTestFiles: Map<File, List<String>>) {
        if (isAnyTestTaskFailed(projectPath)) {
            println("Leftover files: $tmpTestFiles")
            return
        }

        if (tmpTestFiles.isNotEmpty()) {
            val nonEmptyDirs = tmpTestFiles.entries.joinToString("\n") { (dir, relativePaths) ->
                "${dir.absolutePath}:\n ${relativePaths.joinToString("\n ")}"
            }
            val errorMessage = "Found non-empty test files dir:\n$nonEmptyDirs"
            if (reportOnly.get()) {
                println(errorMessage)
            } else {
                throw GradleException(errorMessage)
            }
        }
    }

    /**
     * Returns non-empty directories: the mapping of directory to at most 4 leftover files' relative path in the directory.
     */
    private
    fun TestFilesCleanupProjectState.tmpTestFiles(): LeftoverFiles = projectBuildDir.get().resolve("tmp/teŝt files")
        .listFiles()
        ?.associateWith { dir ->
            val dirPath = dir.toPath()
            Files.walk(dirPath).use { paths ->
                paths.filter { !it.toFile().isDirectory }
                    .limit(4)
                    .map { dirPath.relativize(it).toString() }
                    .collect(Collectors.toList())
            }
        }?.filter {
            it.value.isNotEmpty()
        } ?: emptyMap()

    /**
     * Returns any temporary directories used to extract resources from jars.
     *
     * These directories will be created as siblings of the randomly assigned test root directories, with the fixed name {@code tmp-extracted-resources}.
     */
    private
    fun TestFilesCleanupProjectState.tmpExtractedResourcesDirs() = projectBuildDir.get().resolve("tmp/teŝt files")
        .listFiles()
        ?.filter { it.isDirectory }
        ?.map { it.resolve("tmp-extracted-resources") }
        ?.filter { it.exists() }
        .orEmpty()

    private
    fun TestFilesCleanupProjectState.prepareReportsForCiPublishing(executedTaskPaths: Set<String>, tmpTestFiles: Collection<File>) {
        val reports: List<File> = executedTaskPaths.asSequence()
            .flatMap { taskPathToReports.getOrDefault(it, emptyList()) }
            .toList()
        if (isAnyTestTaskFailed(projectPath) || tmpTestFiles.isNotEmpty()) {
            prepareReportForCiPublishing(tmpTestFiles + reports)
        } else {
            prepareReportForCiPublishing(reports)
        }
    }

    /**
     * After archiving the test files, do a cleanup to get rid of TeamCity "XX published a lot of small artifacts" warning.
     */
    private
    fun cleanUp(filesToCleanUp: Collection<File>) {
        try {
            fileSystemOperations.delete {
                delete(*filesToCleanUp.toTypedArray())
            }
        } catch (e: Exception) {
            // https://github.com/gradle/gradle-private/issues/2983#issuecomment-596083202
            e.printStackTrace()
        }
    }

    private
    fun TestFilesCleanupProjectState.prepareReportForCiPublishing(reports: List<File>) {
        val projectPathName = projectPath.replace(':', '-')
        val projectBuildDirPath = projectBuildDir.get().toPath()

        reports.filter { it.isDirectory }.forEach {
            val destFile = rootBuildDir.resolve("report$projectPathName-${it.name}.zip")
            zip(destFile, it)
        }

        // Zip all files in project build directory into a single zip file to avoid publishing too many tiny files
        reports.filter { it.isFile && it.toPath().startsWith(projectBuildDirPath) }
            .map { projectBuildDirPath.relativize(it.toPath()).toString() to it }
            .apply { zip(rootBuildDir.resolve("report$projectPathName.zip"), this) }

        reports.filter { it.isFile && !it.toPath().startsWith(projectBuildDirPath) }
            .forEach { report ->
                fileSystemOperations.copy {
                    from(report)
                    into(rootBuildDir)
                    rename { "report$projectPathName-${report.parentFile.name}-${report.name}" }
                }
            }
    }

    /**
     * Zip a list of files with same root directory to a zip file.
     *
     * @param destZip the target zip file
     * @param srcFiles the mapping of relative path to the file
     */
    private
    fun zip(destZip: File, srcFiles: List<Pair<String, File>>) {
        if (srcFiles.isEmpty()) {
            return
        }
        destZip.parentFile.mkdirs()
        ZipOutputStream(FileOutputStream(destZip), StandardCharsets.UTF_8).use { zipOutput ->
            srcFiles.forEach { (relativePath: String, file: File) ->
                val zipEntry = ZipEntry(relativePath)
                try {
                    zipOutput.putNextEntry(zipEntry)
                    Files.copy(file.toPath(), zipOutput)
                    zipOutput.closeEntry()
                } catch (e: IOException) {
                    throw GradleException("Error copying file contents to zip. File: " + file.toPath(), e)
                }
            }
        }
    }

    private
    fun zip(destZip: File, srcDir: File) {
        val srcPath = srcDir.toPath()
        Files.walk(srcPath).use { paths ->
            zip(
                destZip,
                paths.filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }
                    .map { srcPath.relativize(it).toString() to it.toFile() }
                    .toList()
            )
        }
    }

    private
    fun taskPathToProjectPath(taskPath: String): String {
        return taskPath.substringBeforeLast(":").ifEmpty { ":" }
    }
}
