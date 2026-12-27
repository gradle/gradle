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
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import java.io.File
import java.nio.file.Files

/**
 * The UTF-8 encoding defaults of [XdlGradlePlugin] in a real build whose default charset is US-ASCII. The build
 * compiles and documents a type whose doc comment holds an em dash and an ellipsis.
 *
 * The test sets the charset in two places, since the two tools take it from two places. The `-Dfile.encoding` of the
 * daemon sets it for javac, which runs in the daemon. The `-J-Dfile.encoding` of each `javadoc` task sets it for the
 * javadoc tool, which Gradle forks. With the first only, the javadoc tool keeps the UTF-8 of the host, and `:ok`
 * passes whatever its encoding.
 *
 * `:ok` keeps the defaults of the plugin. `:reset`, the control, sets both encodings back to null, and shows that the
 * build has the hazard that the defaults remove (see `wireJavaProject` in `XdlGradlePlugin.kt`). Without the control,
 * a daemon that is UTF-8 would pass the test with no hazard to show.
 */
class FacadeEncodingFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()

    test("generated facades with non-ASCII docs compile AND javadoc clean under a US-ASCII default charset") {
        val dir = Files.createTempDirectory("xdl-facade-encoding").toFile().also { it.deleteOnExit() }

        fun write(path: String, text: String) {
            File(dir, path).apply { parentFile.mkdirs(); writeText(text.trimIndent(), Charsets.UTF_8) }
        }

        // The charset of the javadoc tool, which Gradle forks; see the class doc.
        val javadocCharset = """tasks.named<Javadoc>("javadoc") { options.jFlags("-Dfile.encoding=US-ASCII") }"""

        write(
            "settings.gradle.kts",
            """
            rootProject.name = "encoding"
            include(":ok", ":reset")
            """,
        )
        // The charset of the daemon; see the class doc.
        write("gradle.properties", "org.gradle.jvmargs=-Dfile.encoding=US-ASCII")

        for (project in listOf("ok", "reset")) {
            write(
                "$project/src/main/xdl/app.xdls",
                """
                package my.$project.dsl

                /// A library — with an em dash and an ellipsis …
                root App {
                  app {
                    name: String
                  }
                }
                """,
            )
        }
        write(
            "ok/build.gradle.kts",
            """
            plugins { id("java-library"); id("xdl-gradle-plugin") }
            $javadocCharset
            """,
        )
        // The control, with both encodings back to the default of the platform.
        write(
            "reset/build.gradle.kts",
            """
            plugins { id("java-library"); id("xdl-gradle-plugin") }
            $javadocCharset
            tasks.named<JavaCompile>("compileJava") { options.encoding = null }
            tasks.named<Javadoc>("javadoc") { options.encoding = null }
            """,
        )

        fun runner(task: String) = distribution.runner(dir, task, "--stacktrace")

        // One invocation per project runs both tools, since `javadoc` depends on `classes`.
        val documented = runner(":ok:javadoc").build()
        documented.task(":ok:compileJava")?.outcome shouldBe TaskOutcome.SUCCESS
        documented.task(":ok:javadoc")?.outcome shouldBe TaskOutcome.SUCCESS
        documented.output shouldNotContain "unmappable character"
        File(dir, "ok/build/generated/xdl/java/my/ok/dsl/App.java").readText(Charsets.UTF_8) shouldContain
            "/// A library — with an em dash and an ellipsis …"

        val reset = runner(":reset:javadoc").buildAndFail()
        reset.task(":reset:compileJava")?.outcome shouldBe TaskOutcome.SUCCESS
        reset.task(":reset:javadoc")?.outcome shouldBe TaskOutcome.FAILED
        reset.output shouldContain "unmappable character (0xE2) for encoding US-ASCII"
    }
})
