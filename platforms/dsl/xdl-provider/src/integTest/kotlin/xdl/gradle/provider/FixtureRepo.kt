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

package xdl.gradle.provider

import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import javax.tools.ToolProvider
import xdl.classpath.PACKED_ROOT

/**
 * The functions that the plugin fixtures share to build a plugin repository, with its jars and their carriers
 * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.3c). The scenario of a fixture, its plugin ids, schemas
 * and sources, stays in the fixture.
 */
object FixtureRepo {

    /** The version of every artifact, which a plugin request of a consuming build names. */
    const val VERSION = "1.0"

    /**
     * [classesDir], into which javac compiles [sources], each a path under [srcDir] and its text. The classpath of the
     * compilation is the test JVM's classpath and [extraClasspath]. Writes the sources under [srcDir].
     *
     * @throws IllegalStateException when javac does not compile [sources].
     */
    fun compile(
        srcDir: File,
        classesDir: File,
        sources: Map<String, String>,
        extraClasspath: List<File> = emptyList(),
    ): File {
        srcDir.mkdirs()
        classesDir.mkdirs()
        val files = sources.map { (path, text) ->
            File(srcDir, path).apply { parentFile.mkdirs(); writeText(text) }
        }
        val classpath = (extraClasspath.map { it.absolutePath } + System.getProperty("java.class.path"))
            .joinToString(File.pathSeparator)
        val result = ToolProvider.getSystemJavaCompiler().run(
            null, null, null,
            "-d", classesDir.absolutePath,
            "-cp", classpath,
            *files.map { it.absolutePath }.toTypedArray(),
        )
        check(result == 0) { "fixture compilation failed" }
        return classesDir
    }

    /**
     * Writes [jar] with every file under [classesDir], at its path there, and each of [schemas], a name and its text,
     * under [PACKED_ROOT]. The jar also holds the Gradle plugin descriptor of [gradlePluginDescriptor], a plugin id and
     * its implementation class, when there is one.
     */
    fun writeJar(
        jar: File,
        classesDir: File,
        schemas: Map<String, String> = emptyMap(),
        gradlePluginDescriptor: Pair<String, String>? = null,
    ) {
        JarOutputStream(jar.outputStream()).use { out ->
            classesDir.walkTopDown().filter { it.isFile }.forEach { file ->
                out.putNextEntry(JarEntry(file.relativeTo(classesDir).invariantSeparatorsPath))
                out.write(file.readBytes())
                out.closeEntry()
            }
            if (gradlePluginDescriptor != null) {
                val (pluginId, implementationClass) = gradlePluginDescriptor
                out.putNextEntry(JarEntry("META-INF/gradle-plugins/$pluginId.properties"))
                out.write("implementation-class=$implementationClass\n".toByteArray())
                out.closeEntry()
            }
            for ((name, text) in schemas) {
                out.putNextEntry(JarEntry("$PACKED_ROOT/$name"))
                out.write(text.toByteArray())
                out.closeEntry()
            }
        }
    }

    /**
     * The POM of [artifact] of [group] at [VERSION]. Its only dependency, when there is one, is [dependency], a group
     * and an artifact, at [VERSION] too.
     */
    fun pom(group: String, artifact: String, packaging: String, dependency: Pair<String, String>?): String =
        """
        <project xmlns="http://maven.apache.org/POM/4.0.0">
          <modelVersion>4.0.0</modelVersion>
          <groupId>$group</groupId>
          <artifactId>$artifact</artifactId>
          <version>$VERSION</version>
          <packaging>$packaging</packaging>
          ${dependency?.let { (g, a) ->
            "<dependencies><dependency><groupId>$g</groupId><artifactId>$a</artifactId><version>$VERSION</version></dependency></dependencies>"
        } ?: ""}
        </project>
        """.trimIndent()

    /**
     * The file of [artifact] of [group] at [VERSION] with [extension], at its path in the Maven repository [repo].
     * Creates its directory.
     */
    fun artifactFile(repo: File, group: String, artifact: String, extension: String): File {
        val versionDir = File(repo, "${group.replace('.', '/')}/$artifact/$VERSION").apply { mkdirs() }
        return File(versionDir, "$artifact-$VERSION.$extension")
    }

    /** Writes into [repo] the plugin marker of [pluginId], a POM whose dependency is [implArtifact] of [implGroup]. */
    fun installPluginMarker(repo: File, pluginId: String, implGroup: String, implArtifact: String) {
        val markerArtifact = "$pluginId.gradle.plugin"
        artifactFile(repo, pluginId, markerArtifact, "pom").writeText(
            pom(pluginId, markerArtifact, "pom", dependency = implGroup to implArtifact)
        )
    }

    /**
     * Installs the plugin [pluginId] into [repo]: the jar of [artifact] of [group], its POM and its plugin marker. The
     * jar holds [classes], the Gradle plugin descriptor that names [implClass], and [schema] when there is one.
     * [dependency], a group and an artifact, is a dependency of the POM. With it, a consuming build that requests only
     * [pluginId] has that artifact on its classpath too.
     */
    fun install(
        repo: File,
        group: String,
        artifact: String,
        pluginId: String,
        implClass: String,
        classes: File,
        schema: String?,
        dependency: Pair<String, String>? = null,
    ) {
        writeJar(
            artifactFile(repo, group, artifact, "jar"), classes,
            schemas = if (schema != null) mapOf("$artifact.xdls" to schema) else emptyMap(),
            gradlePluginDescriptor = pluginId to implClass,
        )
        artifactFile(repo, group, artifact, "pom").writeText(pom(group, artifact, "jar", dependency = dependency))
        installPluginMarker(repo, pluginId, group, artifact)
    }

    /**
     * The `dependsOn` argument of a `@PluginDefaults` annotation that lists [dependsOn]. It is public for a fixture
     * that writes a carrier itself, with more than the empty `apply()` of [installCarrier].
     */
    fun dependsOnClause(dependsOn: List<String>): String =
        if (dependsOn.isEmpty()) "" else ",\n    dependsOn = {" + dependsOn.joinToString(", ") { "\"$it\"" } + "}"

    private fun escapeJavaString(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")

    /**
     * Installs into [repo], with [install], the plugin [pluginId] of [group], whose class is a carrier that this
     * function writes. The carrier is a `Plugin<Settings>` with an empty `apply()`, as a generated carrier is
     * ([xdl.gradleplugin.internal.CarrierGenerator]). Its `@PluginDefaults` holds [pluginId], [defaults], [presets] and
     * [dependsOn], and leaves out an empty one. The jar holds [schema] when there is one.
     *
     * [defaults] and [presets] are text of the configuration language, which this function escapes into Java strings.
     * The package, the class and the artifact derive their names from the last segment of [pluginId]. Compiles the
     * carrier under [workDir].
     */
    fun installCarrier(
        workDir: File,
        repo: File,
        group: String,
        pluginId: String,
        defaults: String = "",
        presets: String = "",
        dependsOn: List<String> = emptyList(),
        schema: String? = null,
    ) {
        val pkg = "$group." + pluginId.substringAfterLast('.')
        val className = pluginId.substringAfterLast('.').replaceFirstChar { it.uppercase() } + "Plugin"
        val artifact = pluginId.substringAfterLast('.')

        val annotationArgs = buildString {
            append("pluginId = \"$pluginId\"")
            if (defaults.isNotEmpty()) append(",\n    defaults = \"${escapeJavaString(defaults)}\"")
            if (presets.isNotEmpty()) append(",\n    presets = \"${escapeJavaString(presets)}\"")
            append(dependsOnClause(dependsOn))
        }
        val source = """
            package $pkg;

            @org.gradle.api.xdl.PluginDefaults(
                $annotationArgs
            )
            public class $className implements org.gradle.api.Plugin<org.gradle.api.initialization.Settings> {
                @Override
                public void apply(org.gradle.api.initialization.Settings settings) {}
            }
        """.trimIndent()

        val classes = compile(
            File(workDir, "$artifact-src"), File(workDir, "$artifact-classes"),
            mapOf("${pkg.replace('.', '/')}/$className.java" to source),
        )
        install(repo, group, artifact, pluginId, "$pkg.$className", classes, schema)
    }
}
