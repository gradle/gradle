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

package gradlebuild.packaging

import org.gradle.api.NamedDomainObjectProvider
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.ConfigurationContainer
import org.gradle.api.artifacts.DependencyScopeConfiguration
import org.gradle.api.attributes.Bundling
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.LibraryElements
import org.gradle.api.attributes.Usage
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.ProjectLayout
import org.gradle.api.model.ObjectFactory
import org.gradle.api.tasks.TaskContainer
import org.gradle.jvm.application.tasks.CreateStartScripts
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register
import javax.inject.Inject


/**
 * The programs of the `tools/` directory of a distribution, which editors and agents run outside Gradle and find with
 * `gradle --print-tools-path`.
 *
 * `tools/` is a sibling of `lib/` and of `repo/`, for the same reason as `repo/`: the distribution integrity tests pin
 * the content of `lib/`, and the module registry reads its subdirectories. No Gradle class loader reads `tools/`.
 *
 * Each program has two start scripts in `tools/bin`, for Unix and for Windows, which list its classpath. The classpaths
 * of all programs share `tools/lib`, where each jar is once: [toolsRuntimeClasspath], their union, resolves every
 * module at one version, and the classpath of each program resolves consistently with it. A program's classpath holds
 * its own copy of a library that `lib/` holds too.
 *
 * A distribution that registers no program has no `tools/` directory.
 */
abstract class DistributionToolsExtension @Inject constructor(
    private val toolsRuntimeOnly: Configuration,
    private val toolsRuntimeClasspath: Configuration,
    private val configurations: ConfigurationContainer,
    private val tasks: TaskContainer,
    private val layout: ProjectLayout,
    private val objects: ObjectFactory,
) {

    /**
     * The start scripts of the programs, which the distribution puts into `tools/bin`.
     */
    abstract val startScripts: ConfigurableFileCollection

    /**
     * Registers the program [name], whose start scripts run [mainClass].
     *
     * The scripts are named after [name], and pass the environment variable `<NAME>_OPTS` to the JVM besides `JAVA_OPTS`,
     * as those of the `application` plugin do.
     *
     * @return the dependency scope of the program's classpath
     */
    fun register(name: String, mainClass: String): NamedDomainObjectProvider<DependencyScopeConfiguration> {
        val baseName = name.split('-').mapIndexed { index, part ->
            if (index == 0) part else part.replaceFirstChar(Char::uppercaseChar)
        }.joinToString("")
        val classpathDependencies = configurations.dependencyScope("${baseName}Tool") {
            description = "To define the classpath of the '$name' program of the distribution's tools directory (tools/)"
        }
        toolsRuntimeClasspath.extendsFrom(classpathDependencies.get())
        val classpath = configurations.resolvable("${baseName}ToolClasspath") {
            description = "Resolves the classpath of the '$name' program of tools/, which its start scripts list"
            extendsFrom(toolsRuntimeOnly, classpathDependencies.get())
            configureAsDistributionToolClasspath(objects)
            shouldResolveConsistentlyWith(toolsRuntimeClasspath)
        }
        val scripts = tasks.register<CreateStartScripts>("${baseName}StartScripts") {
            description = "Generates the start scripts of the '$name' program of tools/"
            applicationName = name
            this.mainClass.set(mainClass)
            this.classpath = classpath.get()
            outputDirectory.set(layout.buildDirectory.dir("tools-start-scripts/$name"))
        }
        startScripts.from(scripts)
        return classpathDependencies
    }
}


/**
 * Requests the jars of the classpath of a program of `tools/`, as the distribution resolves those of `lib/`.
 *
 * A program runs outside Gradle, as any client of the Tooling API does, so it takes the Tooling API as the shaded jar
 * that Gradle publishes, and not as the project's jar with its project dependencies.
 */
internal
fun Configuration.configureAsDistributionToolClasspath(objects: ObjectFactory) {
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
    }
    resolutionStrategy.dependencySubstitution {
        substitute(project(":tooling-api")).using(variant(project(":tooling-api")) {
            attributes {
                attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.SHADOWED))
            }
        })
    }
}
