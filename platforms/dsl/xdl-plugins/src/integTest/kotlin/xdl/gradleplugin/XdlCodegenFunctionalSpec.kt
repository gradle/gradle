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
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.shouldBe

class XdlCodegenFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()

    test("xdlCodegen skips a missing or empty source directory") {
        val dir = tempdir()
        dir.resolve("settings.gradle.kts").createNewFile()
        dir.resolve("build.gradle.kts").writeText("""plugins { id("xdl-gradle-plugin") }""")

        fun codegen() = distribution.runner(dir, ":xdlCodegen").build().task(":xdlCodegen")

        codegen()?.outcome shouldBe TaskOutcome.NO_SOURCE

        dir.resolve("src/main/xdl").mkdirs() shouldBe true
        codegen()?.outcome shouldBe TaskOutcome.NO_SOURCE
    }

    test("removing the only plugin descriptor cleans the generated files in a Java project") {
        val dir = tempdir()
        dir.resolve("settings.gradle.kts").createNewFile()
        dir.resolve("build.gradle.kts").writeText("""plugins { id("java"); id("xdl-gradle-plugin") }""")
        val descriptor = dir.resolve("src/main/xdl/com.example.app.xdl")
        descriptor.parentFile.mkdirs()
        descriptor.writeText("plugin {}")
        val carrier = dir.resolve("build/generated/xdl/java/com/example/app/xdl/AppPlugin.java")
        val packed = dir.resolve("build/generated/xdl/resources/META-INF/xdl/com.example.app.xdl")

        distribution.runner(dir, ":xdlCodegen").build()
        carrier.isFile shouldBe true
        packed.readText() shouldBe descriptor.readText()

        descriptor.delete() shouldBe true
        distribution.runner(dir, ":xdlCodegen").build()
        carrier.exists() shouldBe false
        packed.exists() shouldBe false
    }
})
