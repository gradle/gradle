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

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPlugin
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.javadoc.Javadoc
import org.gradle.plugin.devel.GradlePluginDevelopmentExtension
import xdl.classpath.SchemaArtifacts
import xdl.gradleplugin.internal.PluginRegistrationsSource

// TODO: Read the registrations from the `schemasDir` that a build script sets. The carriers follow that directory,
// while the registrations come from the `schemasDir` of the task when this plugin and `java-gradle-plugin` are both
// applied.
/**
 * The `xdl-gradle-plugin` plugin, which registers the `xdlCodegen` task, an [XdlCodegenTask], on a project. The task
 * generates Java from the schemas and the plugin descriptors (`<plugin-id>.xdl`) under `src/main/xdl/` into
 * `build/generated/xdl/`, the conventions of its `schemasDir` and its `outputDir`.
 *
 * When the project applies the `java` plugin, this plugin also:
 *
 * - adds the `java` and the `resources` subdirectories of the task's `outputDir` to the `main` source set, as a
 *   source directory and a resource directory. The generated Java then compiles into the jar, and the packed schemas
 *   and plugin descriptors ship in it. Gradle runs `xdlCodegen` before a task that reads the source set, such as
 *   `compileJava`;
 * - sets the task's `importedSchemaDirectories` to the schemas that the jars of the runtime classpath pack, and its
 *   `dependencyClasspath` to those jars. A schema can then import a package that a dependency declares, such as a
 *   project that applies this plugin. A plugin descriptor can name a plugin of a dependency in its `plugins`;
 * - adds `gradleApi()` to `compileOnly`, since the generated Java references `org.gradle.api.provider.Provider` and
 *   the types of `org.gradle.api.xdl`. A library of schemas then applies `java-library` and this plugin, with no
 *   `java-gradle-plugin`;
 * - sets the `options.encoding` of the `compileJava` and the `javadoc` tasks to UTF-8, the charset of the generated
 *   files, when the build sets none. A doc comment that holds a character outside ASCII, such as `—`, then compiles
 *   and documents in any locale.
 *
 * The runtime classpath holds the schemas that the schemas of a dependency import, from its `implementation`
 * dependencies too, as the settings classpath does. javac compiles the generated Java against the compile classpath,
 * which must hold each type that the Java references, a supertype included.
 *
 * When the project applies the `java-gradle-plugin` plugin, each `<plugin-id>.xdl` directly under the task's
 * `schemasDir` registers a plugin of that id in the `gradlePlugin` extension. This plugin reads the registrations when
 * it and `java-gradle-plugin` are both applied. A `schemasDir` that the build sets after that applies to the task, and
 * not to the registrations. The registration takes the `displayName`, the `description` and the `tags` of the
 * descriptor. A plugin author then declares each plugin once, in its descriptor. With the configuration cache on,
 * Gradle configures the build again after a change to the descriptors that changes a registration. The
 * registrations, and not the descriptor files, are an input of the cache.
 *
 * The `implementationClass` of a plugin is the descriptor's, else the carrier class that `xdlCodegen` generates for
 * the descriptor, such as `xdl.generated.plugins.ComExampleFooPlugin` for `com.example.foo`. A class that the
 * descriptor names must apply that carrier, since a build reads the reactions, the defaults and the presets of a plugin
 * from its applied carrier. A descriptor that does not parse registers nothing, and `xdlCodegen` reports its error.
 */
class XdlGradlePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        val codegen = target.tasks.register("xdlCodegen", XdlCodegenTask::class.java) { task ->
            task.description = "Generates Java facade interfaces from xdl schemas"
            task.group = "build"
            task.schemasDir.convention(target.layout.projectDirectory.dir("src/main/xdl"))
            task.outputDir.convention(target.layout.buildDirectory.dir("generated/xdl"))
        }
        target.plugins.withId("java") { wireJavaProject(target, codegen) }
        target.plugins.withId("java-gradle-plugin") { registerPluginsFromDescriptors(target, codegen) }
    }

    private fun wireJavaProject(target: Project, codegen: TaskProvider<XdlCodegenTask>) {
        SchemaArtifacts.registerTransform(target.dependencies)
        // Deliberate: the runtime classpath, and not the compile classpath, since the registry parses each schema of a
        // dependency again. It then requires the schemas that those import (see the doc comment of `XdlGradlePlugin`).
        val runtimeClasspath = target.configurations.getByName("runtimeClasspath")
        codegen.configure {
            it.importedSchemaDirectories.from(SchemaArtifacts.schemaDirectories(runtimeClasspath))
            it.dependencyClasspath.from(runtimeClasspath)
        }

        target.dependencies.add("compileOnly", target.dependencies.gradleApi())

        val sourceSets = target.extensions.getByType(SourceSetContainer::class.java)
        sourceSets.named("main") { main ->
            main.java.srcDir(codegen.flatMap { it.outputDir.dir(GENERATED_JAVA_DIR) })
            main.resources.srcDir(codegen.flatMap { it.outputDir.dir(GENERATED_RESOURCES_DIR) })
            // An unset encoding is the platform's, US-ASCII on a JDK 17 toolchain in a POSIX locale. javac then reports
            // each `—` or `…` of a doc comment as an unmappable character.
            //
            // This default and that of `javadoc` apply only when the build has set no encoding by then. A build that
            // sets one later replaces them.
            target.tasks.named(main.compileJavaTaskName, JavaCompile::class.java) { compile ->
                if (!compile.options.encoding.isPresent) compile.options.encoding.set(GENERATED_CHARSET.name())
            }
        }
        // `javadoc` reads the generated Java with the rest of `main`. Gradle's compile task reports an unmappable
        // character and succeeds, but the javadoc tool exits, and `failOnError` fails the build.
        target.tasks.named(JavaPlugin.JAVADOC_TASK_NAME, Javadoc::class.java) { javadoc ->
            if (!javadoc.options.encoding.isPresent) javadoc.options.encoding.set(GENERATED_CHARSET.name())
        }
    }

    private fun registerPluginsFromDescriptors(target: Project, codegen: TaskProvider<XdlCodegenTask>) {
        val registrations = target.providers.of(PluginRegistrationsSource::class.java) {
            // The `schemasDir` of the task, as it is when `get` below reads the registrations (see the doc comment of
            // `XdlGradlePlugin`).
            it.parameters.schemasDir.set(codegen.flatMap { task -> task.schemasDir })
        }
        val gradlePlugin = target.extensions.getByType(GradlePluginDevelopmentExtension::class.java)
        for (registration in registrations.get()) {
            gradlePlugin.plugins.register(registration.pluginId) { declaration ->
                declaration.id.set(registration.pluginId)
                declaration.implementationClass.set(registration.implementationClass)
                registration.displayName?.let { declaration.displayName.set(it) }
                registration.description?.let { declaration.description.set(it) }
                if (registration.tags.isNotEmpty()) declaration.tags.set(registration.tags)
            }
        }
    }
}
