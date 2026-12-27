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

package xdl.gradle.sync

import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import java.io.File

/**
 * The Gradle installation with which `sync` runs a build when the command line names none: the installation that holds
 * the program in its `tools/lib/` ([installationHolding]). Outside an installation, the command line has to name one.
 */
class InstallationSpec : FunSpec({

    fun file(path: File): File = path.apply { parentFile.mkdirs(); writeText("") }

    test("the jar of the program in the tools/lib of a Gradle installation names the installation") {
        val home = tempdir()
        File(home, "lib/plugins").mkdirs()
        val jar = file(File(home, "tools/lib/gradle-xdl-sync-9.10.0.jar"))

        installationHolding(jar) shouldBe home
    }

    test("a tools/lib in a directory with no lib/plugins names no installation") {
        val home = tempdir()
        File(home, "lib").mkdirs()
        val jar = file(File(home, "tools/lib/gradle-xdl-sync-9.10.0.jar"))

        installationHolding(jar) shouldBe null
    }

    test("the jar of the program in the lib of an install image names no installation") {
        val image = tempdir()
        File(image, "lib/plugins").mkdirs()
        val jar = file(File(image, "lib/xdl-sync.jar"))

        installationHolding(jar) shouldBe null
    }

    test("a classes directory names no installation") {
        val classes = File(tempdir(), "classes/kotlin/main").apply { mkdirs() }

        installationHolding(classes) shouldBe null
    }

    test("sync outside a Gradle installation, with no --gradle-installation, is a usage error") {
        // The test runs the program from the classes directory of the project, which no installation holds.
        val out = StringBuilder()
        val err = StringBuilder()

        val code = runSync(arrayOf("sync", File(tempdir(), "build").path), out, err)

        code shouldBe 2
        err.toString() shouldStartWith "xdl-gradle-sync: sync requires --gradle-installation when the program runs outside a Gradle installation\n"
        err.toString() shouldContain "Usage: xdl-gradle-sync"
        out.toString() shouldBe ""
    }

    test("--gradle-installation names the installation outside a Gradle installation") {
        val out = StringBuilder()
        val err = StringBuilder()

        val code = runSync(arrayOf("sync", File(tempdir(), "build").path, "--gradle-installation", tempdir().path), out, err)

        code shouldBe 1
        err.toString() shouldContain "build directory does not exist"
    }
})
