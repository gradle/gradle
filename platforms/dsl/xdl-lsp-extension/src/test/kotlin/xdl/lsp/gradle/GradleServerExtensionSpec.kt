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

package xdl.lsp.gradle

import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.shouldBe
import xdl.lsp.extension.ServerExtension
import xdl.lsp.planner.PlannerServerExtension
import xdl.lsp.support.ExtensionFixture

/**
 * The feature that [GradleServerExtension] announces (`docs/specs/language-server.md` §7). [ExtensionFixture] runs it
 * in the coordinator of the server, in process, beside [PlannerServerExtension], as the server of the distribution
 * carries both.
 */
class GradleServerExtensionSpec : FunSpec({

    test("the extension announces the class slots as classRef at version 1, beside the feature of the planner") {
        val schema = "root App {\n  app {\n    port: Int?\n  }\n}\n"
        val planner: ServerExtension = PlannerServerExtension()
        val (fx, _) = ExtensionFixture.withSchema(
            tempdir(), schema, listOf(GradleServerExtension(), planner), withDefaultsHost = false,
        )
        autoClose(fx)
        // The literals are the name and the version of the feature of this extension, which a client mirrors
        // (`docs/specs/language-server.md` §7). The feature of the planner is the XDL repository's, so the test reads
        // it from the planner, and a new version of it in XDL needs no change here.
        fx.features shouldBe mapOf("classRef" to 1) + planner.features
    }
})
