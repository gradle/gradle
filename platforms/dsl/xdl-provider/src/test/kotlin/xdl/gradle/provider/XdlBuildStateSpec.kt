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

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.gradle.testfixtures.ProjectBuilder
import org.gradle.xdl.provider.XdlBuildState
import xdl.eval.QName
import xdl.gradle.AssemblyResult
import xdl.gradle.SettingsRegistryAssembler

/** The warnings of an activation that no reaction handles, by [XdlBuildState.shouldWarnUnhandled]. */
class XdlBuildStateSpec : FunSpec({

    fun state(): XdlBuildState {
        val registry = (SettingsRegistryAssembler.assemble(xdl.gradle.UniverseComposer.compose()) as AssemblyResult.Assembled).registry
        return XdlBuildState(registry, null, null)
    }

    test("an unhandled qname warns once per context kind, not per occurrence or per project") {
        val s = state()
        val qname = QName(listOf("com", "example", "Thing"))
        val settingsContext = Any()
        val projectA = ProjectBuilder.builder().build()
        val projectB = ProjectBuilder.builder().build()

        s.shouldWarnUnhandled(qname, settingsContext) shouldBe true
        s.shouldWarnUnhandled(qname, settingsContext) shouldBe false   // the same pair again
        s.shouldWarnUnhandled(qname, projectA) shouldBe true           // the other kind
        s.shouldWarnUnhandled(qname, projectB) shouldBe false          // the same kind, in another project
    }

    test("the natively-bound bootstrap settings root never warns") {
        val s = state()
        s.shouldWarnUnhandled(QName(listOf("xdl", "gradle", "bootstrap", "Settings")), Any()) shouldBe false
    }
})
