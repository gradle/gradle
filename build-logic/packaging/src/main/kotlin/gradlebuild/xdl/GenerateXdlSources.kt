/*
 * Copyright 2026 the original author or authors.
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

package gradlebuild.xdl

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.logging.Logging
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import org.gradle.workers.WorkerExecutor
import java.io.File
import java.lang.reflect.InvocationTargetException
import javax.inject.Inject


/**
 * Runs the XDL code generator over a module's `src/main/xdl/`: the Java facades of its `.xdls`
 * schemas and the carrier of each `<plugin-id>.xdl` descriptor go to `<outputDir>/java`, and the
 * schemas and descriptors themselves are packed under `<outputDir>/resources/META-INF/xdl/`.
 *
 * The generator is the code of `xdl-gradle-plugin`, which build-logic must not depend on: the
 * plugin is a project of this build, `:xdl-plugins`, and build-logic cannot depend on a project of
 * the build it configures. So [generatorClasspath] is resolved from a configuration of the module,
 * and the generator runs in a worker with classloader isolation, called reflectively through its
 * file-based entry point `xdl.gradleplugin.CodegenFiles.generate` — the same entry point the
 * plugin's own `xdlCodegen` task calls, so a built-in ecosystem generates exactly as a user's
 * plugin project does.
 * Nothing here compiles against an XDL class.
 *
 * The schemas the module's schemas import come from the jars of [dependencyClasspath], the runtime
 * classpath, which the generator also reads for the plugin ids and packed descriptors a carrier may
 * name. The plugin extracts those schemas with an artifact transform; the entry point extracts them
 * from the jars itself, with the same extraction, so the output is the same.
 */
@CacheableTask
abstract class GenerateXdlSources : DefaultTask() {

    /** The schemas and descriptors to generate from; only the files directly in it are read. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val schemasDir: DirectoryProperty

    /**
     * The module's runtime classpath: the jars whose packed schemas resolve the imports of the
     * module's schemas, and whose plugin ids and packed descriptors a descriptor may name.
     */
    @get:Classpath
    abstract val dependencyClasspath: ConfigurableFileCollection

    /** The jars of `xdl-gradle-plugin` and of what its entry point loads, on which the worker runs the generator. */
    @get:Classpath
    abstract val generatorClasspath: ConfigurableFileCollection

    /** Receives `java/` and `resources/`; both are replaced on each run that finds something to generate. */
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val workerExecutor: WorkerExecutor

    @TaskAction
    fun generate() {
        workerExecutor.classLoaderIsolation { classpath.from(generatorClasspath) }
            .submit(GenerateXdlSourcesWorkAction::class.java) {
                schemasDir.set(this@GenerateXdlSources.schemasDir)
                dependencyClasspath.from(this@GenerateXdlSources.dependencyClasspath)
                outputDir.set(this@GenerateXdlSources.outputDir)
            }
    }
}


/**
 * Calls the generator's entry point on the worker's classloader, which holds the generator.
 *
 * The entry point's parameters, and the two getters of its result, are JDK types, so the call needs
 * no XDL class at compile time: `generate(schemasDir, importedSchemasDir, importedSchemaRoots,
 * dependencyClasspath, outputDir)` returns a result whose `getWarnings()` and `getSummary()` this
 * action logs, as the plugin's task does. The runtime classpath is passed both as the imported
 * schema roots (jars the entry point extracts) and as the dependency classpath; the modules use no
 * `importedSchemasDir`.
 */
abstract class GenerateXdlSourcesWorkAction : WorkAction<GenerateXdlSourcesWorkAction.Parameters> {

    interface Parameters : WorkParameters {
        val schemasDir: DirectoryProperty
        val dependencyClasspath: ConfigurableFileCollection
        val outputDir: DirectoryProperty
    }

    override fun execute() {
        val entryPoint = Class.forName(ENTRY_POINT_CLASS, true, javaClass.classLoader)
        val generate = entryPoint.getMethod(
            ENTRY_POINT_METHOD,
            File::class.java,
            File::class.java,
            List::class.java,
            List::class.java,
            File::class.java,
        )
        val classpath = parameters.dependencyClasspath.files.toList()
        val result = try {
            generate.invoke(
                null,
                parameters.schemasDir.get().asFile,
                null,
                classpath,
                classpath,
                parameters.outputDir.get().asFile,
            )
        } catch (e: InvocationTargetException) {
            // The generator's own failure, whose message starts with the location of the error.
            throw e.targetException
        }
        val warnings = result.javaClass.getMethod("getWarnings").invoke(result) as List<*>
        val summary = result.javaClass.getMethod("getSummary").invoke(result) as String

        val logger = Logging.getLogger(GenerateXdlSources::class.java)
        warnings.forEach { logger.warn(it.toString()) }
        logger.lifecycle(summary)
    }

    private companion object {
        const val ENTRY_POINT_CLASS = "xdl.gradleplugin.CodegenFiles"
        const val ENTRY_POINT_METHOD = "generate"
    }
}
