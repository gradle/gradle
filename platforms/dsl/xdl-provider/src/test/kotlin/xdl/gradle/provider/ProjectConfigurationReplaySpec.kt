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

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.problems.Problems
import org.gradle.testfixtures.ProjectBuilder
import org.gradle.xdl.provider.XdlApply
import org.gradle.xdl.provider.XdlBuildState
import org.gradle.xdl.provider.XdlProblems
import org.gradle.xdl.provider.XdlProjectConfiguration
import org.gradle.xdl.provider.XdlProjectOutcome
import xdl.gradle.AssemblyResult
import xdl.gradle.SettingsRegistryAssembler

/**
 * The replay of a captured crash ([XdlProjectOutcome.Failed]) by [XdlApply.applyProject], which takes a capture as
 * final ([XdlProjectConfiguration]).
 */
class ProjectConfigurationReplaySpec : FunSpec({

    test("a captured evaluation crash replays at configuration — rethrown, never re-evaluated") {
        val project = ProjectBuilder.builder().build()
        val registry = (SettingsRegistryAssembler.assemble(xdl.gradle.UniverseComposer.compose()) as AssemblyResult.Assembled).registry
        val apply = XdlApply(XdlProblems((project as ProjectInternal).services.get(Problems::class.java)))
        val boom = IllegalStateException("evaluator crashed during pre-eval")
        val capture = XdlProjectConfiguration("build.gradle.xdl", XdlProjectOutcome.Failed(boom))

        // The live source stands for a script that fails in another way, at an unknown root with a
        // `GradleException`. A replay that evaluates it, or checks the capture against it, then fails this test.
        val thrown = shouldThrow<IllegalStateException> {
            apply.applyProject(
                project, XdlBuildState(registry, null, null), capture, "build.gradle.xdl", source = "nope {\n}\n",
            )
        }
        thrown shouldBeSameInstanceAs boom
    }
})
