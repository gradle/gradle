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

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.gradle.api.Project
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.javadoc.Javadoc
import org.gradle.plugin.devel.GradlePluginDevelopmentExtension
import org.gradle.testfixtures.ProjectBuilder
import java.io.File

/**
 * The configuration of a project by [XdlGradlePlugin], as its doc comment states it, over projects that
 * `ProjectBuilder` builds. [SchemaSharingCodegenFunctionalSpec] runs the schemas of dependency jars through a real
 * build.
 */
class XdlGradlePluginSpec : FunSpec({

    fun javaProject(vararg plugins: String): Project {
        val project = ProjectBuilder.builder().build()
        for (id in plugins) project.pluginManager.apply(id)
        return project
    }

    test("generated java/ and resources/ wire into the main source set") {
        val project = javaProject("java", "xdl-gradle-plugin")

        val main = project.extensions.getByType(SourceSetContainer::class.java).getByName("main")
        val expectedJava = project.layout.buildDirectory.dir("generated/xdl/java").get().asFile
        val expectedResources = project.layout.buildDirectory.dir("generated/xdl/resources").get().asFile

        main.java.srcDirs.contains(expectedJava) shouldBe true
        main.resources.srcDirs.contains(expectedResources) shouldBe true
    }

    context("encoding defaults") {
        // See `wireJavaProject` in `XdlGradlePlugin.kt` for the reason of the defaults.
        fun encodings(project: Project): Map<String, String?> = mapOf(
            "compileJava" to (project.tasks.getByName("compileJava") as JavaCompile).options.encoding.orNull,
            "javadoc" to (project.tasks.getByName("javadoc") as Javadoc).options.encoding.orNull,
        )

        fun setEncodings(project: Project, encoding: String) {
            project.tasks.withType(JavaCompile::class.java).configureEach { it.options.encoding.set(encoding) }
            project.tasks.withType(Javadoc::class.java).configureEach { it.options.encoding.set(encoding) }
        }

        test("compileJava and javadoc both default to UTF-8, which is what codegen writes") {
            encodings(javaProject("java", "xdl-gradle-plugin")) shouldBe
                mapOf("compileJava" to "UTF-8", "javadoc" to "UTF-8")
        }

        test("a build that sets the encodings itself keeps them, whichever side of the plugin it configures from") {
            // The build sets the encodings after it applies the plugin.
            val later = javaProject("java", "xdl-gradle-plugin")
            setEncodings(later, "ISO-8859-1")
            encodings(later) shouldBe mapOf("compileJava" to "ISO-8859-1", "javadoc" to "ISO-8859-1")

            // The build sets the encodings before it applies the plugin, whose configure actions then run after the
            // build's.
            val earlier = ProjectBuilder.builder().build()
            earlier.pluginManager.apply("java")
            setEncodings(earlier, "ISO-8859-1")
            earlier.pluginManager.apply("xdl-gradle-plugin")
            encodings(earlier) shouldBe mapOf("compileJava" to "ISO-8859-1", "javadoc" to "ISO-8859-1")
        }
    }

    test("the Gradle API is added at compileOnly scope for generated-facade compilation") {
        // TODO: Assert that the dependency added to `compileOnly` is `gradleApi()`. Today the test counts the
        // dependencies, and passes with another dependency in its place, such as `localGroovy()`.
        val without = javaProject("java")
        val with = javaProject("java", "xdl-gradle-plugin")

        without.configurations.getByName("compileOnly").dependencies.size shouldBe 0
        with.configurations.getByName("compileOnly").dependencies.size shouldBe 1
    }

    test("importedSchemaDirectories is wired and empty for a dependency-less project") {
        // TODO: Fail when `importedSchemaDirectories` is not wired to the runtime classpath. Today the test passes
        // with the wiring removed, since an unwired collection is empty too.
        val project = javaProject("java", "xdl-gradle-plugin")

        val task = project.tasks.getByName("xdlCodegen") as XdlCodegenTask
        task.importedSchemaDirectories.files.shouldBeEmpty()
    }

    test("wiring also applies when java arrives after xdl-gradle-plugin") {
        val project = ProjectBuilder.builder().build()
        project.pluginManager.apply("xdl-gradle-plugin")
        project.pluginManager.apply("java")

        val main = project.extensions.getByType(SourceSetContainer::class.java).getByName("main")
        val expectedJava = project.layout.buildDirectory.dir("generated/xdl/java").get().asFile
        main.java.srcDirs.contains(expectedJava) shouldBe true
        project.configurations.getByName("compileOnly").dependencies.size shouldBe 1
    }

    test("a non-Java project still registers the codegen task, without source-set wiring") {
        val project = ProjectBuilder.builder().build()
        project.pluginManager.apply("xdl-gradle-plugin")

        (project.tasks.getByName("xdlCodegen") is XdlCodegenTask) shouldBe true
    }

    test("a src/main/xdl/<id>.xdl feeds the gradlePlugin extension (role 1: single-source registration)") {
        val project = ProjectBuilder.builder().build()
        File(project.projectDir, "src/main/xdl").apply { mkdirs() }
            .resolve("com.example.foo.xdl").writeText(
                """
                plugin {
                  displayName "Foo"
                  defaults { fixtureProject { name "x" } }
                }
                """.trimIndent()
            )
        project.pluginManager.apply("java-gradle-plugin")
        project.pluginManager.apply("xdl-gradle-plugin")

        val gradlePlugin = project.extensions.getByType(GradlePluginDevelopmentExtension::class.java)
        val foo = gradlePlugin.plugins.getByName("com.example.foo")
        foo.id.get() shouldBe "com.example.foo"
        // The class of the carrier, named by `CarrierNaming`.
        foo.implementationClass.get() shouldBe "xdl.generated.plugins.ComExampleFooPlugin"
        foo.displayName.get() shouldBe "Foo"
    }

    test("an explicit implementationClass in the .xdl is used as the plugin's entry point") {
        val project = ProjectBuilder.builder().build()
        File(project.projectDir, "src/main/xdl").apply { mkdirs() }
            .resolve("com.example.bar.xdl").writeText(
                "plugin {\n  implementationClass :com.example.BarPlugin\n}\n"
            )
        project.pluginManager.apply("java-gradle-plugin")
        project.pluginManager.apply("xdl-gradle-plugin")

        val gradlePlugin = project.extensions.getByType(GradlePluginDevelopmentExtension::class.java)
        gradlePlugin.plugins.getByName("com.example.bar").implementationClass.get() shouldBe "com.example.BarPlugin"
    }
})
