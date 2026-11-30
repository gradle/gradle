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
import io.kotest.matchers.string.shouldContain
import java.io.File

/**
 * The usage block of `platforms/dsl/xdl-sync/README.md` against `USAGE` in `Main.kt`, the program's usage text, which
 * `help` prints. The README is the command-line documentation for the program's users.
 */
class ReadmeUsageSpec : FunSpec({
    test("the README shows the usage text verbatim in a fenced block") {
        val readme = File(System.getProperty("syncReadme") ?: error("syncReadme system property not set by the build")).readText()
        val usage = StringBuilder()
        runSync(arrayOf("help"), usage, StringBuilder())
        readme shouldContain "```\n$usage```"
    }
})
