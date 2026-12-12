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

package xdl.gradle.defaults

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.gradle.api.xdl.PluginDefaults

@PluginDefaults(
    pluginId = "com.example.conv",
    defaults = "defaults {\n  fixtureProject { name \"from-conv\" }\n}",
    dependsOn = ["com.example.a", "com.example.b"],
)
private class CarrierWithDefaults

@PluginDefaults(pluginId = "com.example.leaf")
private class CarrierWithNoDefaults

private class PlainCarrier

/** The reading of the [PluginDefaults] of carriers by [PluginContributions.extract]. */
class PluginContributionsSpec : FunSpec({

    test("extracts a carrier's plugin id, normalized defaults, and self-declared authority") {
        val contributions = PluginContributions.extract(listOf(CarrierWithDefaults::class.java))

        contributions shouldBe listOf(
            PluginContribution(
                pluginId = "com.example.conv",
                defaults = "defaults {\n  fixtureProject { name \"from-conv\" }\n}",
                dependsOn = listOf("com.example.a", "com.example.b"),
            )
        )
    }

    test("a carrier that ships no defaults still contributes its id + (empty) authority") {
        PluginContributions.extract(listOf(CarrierWithNoDefaults::class.java)) shouldBe listOf(
            PluginContribution("com.example.leaf", defaults = "", dependsOn = emptyList())
        )
    }

    test("a non-generated (un-annotated) carrier is skipped") {
        PluginContributions.extract(listOf(PlainCarrier::class.java)) shouldBe emptyList()
    }
})
