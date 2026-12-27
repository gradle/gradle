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

package gradlebuild.xdl

import gradlebuild.basics.PublicApi
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal
class GenerateXdlCarrierManifestsTest {

    @Test
    fun `the built-in plugin-development carrier is not in a public API package`() {
        // The shipped id: its carrier lands under org.gradle but outside any PublicApi.includes prefix, so the
        // guard in GenerateXdlCarrierManifests lets it build.
        assertFalse(
            carrierPackageIsPublicApi("org.gradle.declarative-plugins"),
            "org.gradle.declarative-plugins must not derive a public-API carrier package",
        )
    }

    @Test
    fun `an id under a public API prefix derives a public API carrier package`() {
        // These would make the carrier show up in the public-API javadoc and be checked as public API; the guard
        // fails the ecosystem's build for them.
        for (pluginId in listOf("org.gradle.api.foo", "org.gradle.jvm.bar", "org.gradle.plugins.baz", "org.gradle.tooling.qux")) {
            assertTrue(
                carrierPackageIsPublicApi(pluginId),
                "$pluginId should derive a public-API carrier package",
            )
        }
    }

    private fun carrierPackageIsPublicApi(pluginId: String): Boolean =
        PublicApi.isPublicApiPackage(GenerateXdlCarrierManifests.carrierFqn(pluginId).substringBeforeLast('.'))
}
