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

package xdl.gradleplugin

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.nio.charset.Charset

/** The subdirectory of [XdlCodegenTask.outputDir] that holds the generated Java sources. */
internal const val GENERATED_JAVA_DIR = "java"

/** The subdirectory of [XdlCodegenTask.outputDir] that holds the packed schemas and plugin descriptors. */
internal const val GENERATED_RESOURCES_DIR = "resources"

/** The charset of every file [CodegenFiles.generate] writes. */
internal val GENERATED_CHARSET: Charset = Charsets.UTF_8

/**
 * The task that generates Java from the schemas and the plugin descriptors of a project, which [XdlGradlePlugin]
 * registers as `xdlCodegen`. A schema generates a Java file for each type it declares, a transparent alias excepted.
 * A plugin descriptor, `<plugin-id>.xdl`, generates the carrier class of its plugin, a `Plugin<Settings>` with the
 * defaults and the presets of the descriptor in its `@PluginDefaults`. [run] states what a run reads, checks and
 * writes.
 *
 * The task is cacheable, and compatible with the configuration cache. Its output depends only on its inputs, except
 * after a run that finds no schema and no plugin descriptor ([run]).
 */
@CacheableTask
abstract class XdlCodegenTask : DefaultTask() {

    // TODO: Read a missing directory as one with nothing to generate, as the registration of the plugin descriptors
    // does.
    /**
     * The directory of the schemas, the `.xdls` files, and of the plugin descriptors, the `<plugin-id>.xdl` files, that
     * the task generates from. The task reads only the files directly under it. [XdlGradlePlugin] sets it to
     * `src/main/xdl` by convention.
     *
     * The directory must exist. A project without it fails at this task, a Java project with no schema included.
     * Gradle checks that an input directory exists before the task runs.
     */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val schemasDir: DirectoryProperty

    /**
     * The directory that the task writes, which [XdlGradlePlugin] sets to `build/generated/xdl` by convention. The
     * task writes two subdirectories:
     *
     * - `java`, the generated Java, with the carrier class of each plugin descriptor;
     * - `resources`, the schemas and the plugin descriptors of [schemasDir], packed under `META-INF/xdl/`.
     *
     * [XdlGradlePlugin] adds both to the `main` source set of a Java project. A build whose settings classpath holds
     * the jar reads its packed schemas. The `xdlCodegen` of a project that depends on the jar reads its packed schemas
     * and descriptors. [run] states when the task replaces the two subdirectories.
     */
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    /**
     * An optional directory of library schemas, which resolve the references of the schemas of [schemasDir] and
     * generate nothing. With it, projects share a trait or a record and declare it once. The project must put the
     * compiled types of those schemas on its compile classpath, with an ordinary dependency. The task reads only the
     * `.xdls` files directly under it.
     */
    @get:Optional
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val importedSchemasDir: DirectoryProperty

    /**
     * The schemas of the dependency jars, which resolve references as those of [importedSchemasDir] do. They generate
     * nothing, since each jar holds the compiled types of its schemas. [XdlGradlePlugin] sets it from the runtime
     * classpath. Each element is the directory into which an artifact transform of this plugin extracts a jar. The
     * schemas are under `META-INF/xdl/` there, at their entry paths, nested ones included. A diagnostic names such a
     * schema `<jar>!<entry>`.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val importedSchemaDirectories: ConfigurableFileCollection

    /**
     * The dependency jars, unextracted, against which the task checks the `plugins` and the preset references of each
     * plugin descriptor. [XdlGradlePlugin] sets it from the runtime classpath.
     *
     * One of these must declare each plugin id that the `plugins` of a descriptor names:
     *
     * - a packed `META-INF/xdl/<plugin-id>.xdl` of a jar;
     * - a Gradle plugin descriptor of a jar, `META-INF/gradle-plugins/<plugin-id>.properties`, which a plugin with no
     *   `<plugin-id>.xdl` has too;
     * - another descriptor of [schemasDir].
     *
     * A preset reference of the descriptor may name a preset of a plugin that its `plugins` names. The `dependsOn` of
     * the carrier lists only the plugins that the descriptor's `plugins` names.
     */
    @get:Classpath
    abstract val dependencyClasspath: ConfigurableFileCollection

    // See the `TODO` at `CodegenFiles.generate` for the output that a run with nothing to generate keeps.
    /**
     * Generates the Java of the schemas and of the plugin descriptors of [schemasDir], and packs them, into
     * [outputDir].
     *
     * The schemas resolve against those of [importedSchemasDir] and of [importedSchemaDirectories], and against the
     * bootstrap schema of the Gradle integration, which generate nothing. A schema can then import
     * `xdl.gradle.bootstrap` and extend its `Settings` root, as it can in the registry of a build at settings time.
     *
     * The task checks the schemas, and each plugin descriptor against them and against [dependencyClasspath], before
     * it writes into [outputDir]. A malformed descriptor then fails the build of the plugin, and not a build that
     * applies the plugin. The task also generates and packs a descriptor when the project has no schema, as when its
     * schema types all come from a dependency.
     *
     * A run deletes the `java` and the `resources` subdirectories of [outputDir], then writes them. A run that finds
     * no schema and no descriptor logs that it has nothing to generate, and keeps the previous output. In a Java
     * project, that output then still compiles into the jar and ships in it.
     *
     * The task logs each warning of the generation at WARN, and a warning never fails it. One warning is about a doc
     * reference that resolves to nothing or to several declarations, which stays text in the doc comment. Another is
     * about a root of [schemasDir] whose block name another root shares. A build cache hit logs no warning.
     *
     * @throws RuntimeException when a schema or a plugin descriptor has an error.
     * @throws IllegalStateException when two plugin descriptors of [schemasDir] have ids that map to one carrier class.
     * @throws java.io.IOException when a file that the task reads or writes cannot be read or written, such as a file
     *   of [dependencyClasspath] that is not a readable jar.
     */
    @TaskAction
    fun run() {
        val result = CodegenFiles.generate(
            schemasDir = schemasDir.get().asFile,
            importedSchemasDir = importedSchemasDir.orNull?.asFile,
            importedSchemaRoots = importedSchemaDirectories.files.filter { it.isDirectory },
            dependencyClasspath = dependencyClasspath.files.toList(),
            outputDir = outputDir.get().asFile,
        )
        for (warning in result.warnings) logger.warn(warning)
        logger.lifecycle(result.summary)
    }
}
