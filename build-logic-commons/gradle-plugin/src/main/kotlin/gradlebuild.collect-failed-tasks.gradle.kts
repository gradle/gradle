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
import com.gradle.develocity.agent.gradle.scan.BuildScanConfiguration
import com.gradle.develocity.agent.gradle.DevelocityConfiguration
import dev.detekt.gradle.Detekt
import gradlebuild.basics.parentOrRoot
import org.gradle.api.internal.TaskInternal
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import javax.inject.Inject

/**
 * Reports failed compilation tasks and code quality tasks (Checkstyle/CodeNarc/detekt) as TeamCity build problems.
 * Each build problem links to the output of the failed task in the Build Scan.
 *
 * Every project registers a listener with its own tasks, which writes a file for each failed task.
 * The root project of the main build reads the files when the Build Scan is published.
 * The files are how the failed tasks of the build-logic build get to the main build, which publishes the Build Scan.
 *
 * TODO: Replace the files when Gradle has a way to pass data from the tasks of an included build to the build that includes it.
 */
abstract class FailedTaskCollector : TaskLifecycleListener<Task> {
    @get:Inject
    abstract val layout: ProjectLayout

    override fun afterExecution(task: Task, state: TaskState) {
        if (state.failure != null) {
            // The path of the task in the build tree, for example `:build-logic:cleanup:compileJava`
            val taskPath = (task as TaskInternal).identityPath.asString()
            val failedTasksDir = failedTasksDir(layout.settingsDirectory.parentOrRoot().asFile)
            failedTasksDir.mkdirs()
            failedTasksDir.resolve(taskPath.replace(':', '_')).writeText(taskPath)
        }
    }

    companion object {
        /**
         * A directory per TeamCity build, so that a build never reports the failed tasks of another build that used the same checkout.
         */
        fun failedTasksDir(repoRoot: File): File = repoRoot.resolve("build/failed-tasks/${System.getenv("BUILD_ID")}")
    }
}

if (System.getenv("TEAMCITY_VERSION") != null) {
    tasks.withType<AbstractCompile>().addLifecycleListener(FailedTaskCollector::class.java)
    tasks.withType<KotlinCompile>().addLifecycleListener(FailedTaskCollector::class.java)
    tasks.withType<Checkstyle>().addLifecycleListener(FailedTaskCollector::class.java)
    tasks.withType<CodeNarc>().addLifecycleListener(FailedTaskCollector::class.java)
    tasks.withType<Detekt>().addLifecycleListener(FailedTaskCollector::class.java)

    if (path == ":" && name == "gradle") {
        val repoRoot = layout.settingsDirectory.asFile
        extensions.findByType<DevelocityConfiguration>()?.buildScan?.run {
            buildScanPublished {
                val failedTasksDir = FailedTaskCollector.failedTasksDir(repoRoot)
                failedTasksDir.listFiles()?.sorted()?.forEach { failedTask ->
                    println("##teamcity[buildProblem description='${buildScanUri}/console-log?task=${failedTask.readText()}']")
                }
                failedTasksDir.deleteRecursively()
            }
        }
    }
}
