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
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.io.File

/**
 * The renderings of the `show` command ([Show]) over [MultiverseFixture.standard], and its failure when the build has
 * no manifest.
 */
class ShowSpec : FunSpec({

    test("show renders the multiverse as a text tree, R3 folds called out") {
        val dir = MultiverseFixture.standard()
        val out = StringBuilder()
        val err = StringBuilder()

        val code = runSync(arrayOf("show", dir.absolutePath), out, err)

        code shouldBe 0
        out.toString() shouldBe """
            multiverse  2 universes · 2 builds  (multiverse-v1.manifest)

            ● build-scripts  build=:  (root)
              ├─ selector config-scripts  **/*.gradle.xdl
              ├─ selector config-scripts  settings.gradle.xdl
              ├─ R3← :build-logic schemas (library)
              └─ member settings-bootstrap.xdls  [ro] gradle-bootstrap
            ● plugin-sources  build=:build-logic  proj=:
              ├─ selector plugin-sources  src/main/xdl/*.xdls,*.xdl
              └─ member settings-bootstrap.xdls  [ro] gradle-bootstrap

        """.trimIndent()
    }

    test("show --format html emits a self-contained Mermaid graph with the R3 edge") {
        val dir = MultiverseFixture.standard()
        val out = StringBuilder()
        val err = StringBuilder()

        val code = runSync(arrayOf("show", dir.absolutePath, "--format", "html"), out, err)

        code shouldBe 0
        val html = out.toString()
        html shouldContain "<!DOCTYPE html>"
        html shouldContain "cdn.jsdelivr.net/npm/mermaid"
        html shouldContain "<pre class=\"mermaid\">"
        html shouldContain "flowchart LR"
        html shouldContain "subgraph b0[\": (root)\"]"
        html shouldContain "subgraph b1[\":build-logic\"]"
        // `U0` is the universe of the root build, and `U1` the universe of `build-logic`, which `U0` folds in.
        html shouldContain "U1 -.R3 library.-> U0"
        html shouldContain "<h2>build-scripts  build=:  (root)</h2>"
        html shouldContain "<details><summary>diagram source</summary>"
    }

    test("show --format html -o writes the file and reports the path") {
        val dir = MultiverseFixture.standard()
        val target = File(dir, "mv.html")
        val out = StringBuilder()

        val code = runSync(arrayOf("show", dir.absolutePath, "--format", "html", "-o", target.absolutePath), out, StringBuilder())

        code shouldBe 0
        out.toString() shouldBe "wrote ${target.path}\n"
        target.readText() shouldContain "flowchart LR"
    }

    test("show without a manifest fails with a hint to run sync") {
        val dir = createTempBuildDir()
        val out = StringBuilder()
        val err = StringBuilder()

        val code = runSync(arrayOf("show", dir.absolutePath), out, err)

        code shouldBe 1
        err.toString() shouldContain "no multiverse manifest"
        err.toString() shouldContain "sync"
    }
})
