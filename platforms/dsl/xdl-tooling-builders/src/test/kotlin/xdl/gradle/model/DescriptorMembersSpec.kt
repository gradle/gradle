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

package xdl.gradle.model

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import xdl.classpath.PluginDescriptorDoc
import xdl.lsp.manifest.MEMBER_KIND_DESCRIPTOR
import xdl.lsp.manifest.MEMBER_KIND_SCHEMA
import xdl.lsp.manifest.ROLE_LIBRARY

/**
 * The members of the plugin descriptors of external components ([descriptorMembers]), of the kind
 * [MEMBER_KIND_DESCRIPTOR] and not [MEMBER_KIND_SCHEMA].
 */
class DescriptorMembersSpec : FunSpec({

    test("a packed defaults doc becomes a read-only descriptor member carrying its plugin id") {
        val doc = PluginDescriptorDoc(
            pluginId = "vendor",
            documentName = "vendor.jar!META-INF/xdl/vendor.xdl",
            source = "plugin {\n  presets [\n    widget: types.Color { rgb \"red\" }\n  ]\n}\n",
        )

        val members = descriptorMembers(listOf(doc))

        members shouldBe listOf(
            MemberData(
                documentName = "vendor.jar!META-INF/xdl/vendor.xdl",
                role = ROLE_LIBRARY,
                readOnly = true,
                owner = null,
                sourceFile = null,
                sourceText = doc.source,
                owningBuildPath = null,
                owningProjectPath = null,
                kind = MEMBER_KIND_DESCRIPTOR,
                pluginId = "vendor",
            ),
        )
    }

    test("no docs yields no members") {
        descriptorMembers(emptyList()) shouldBe emptyList()
    }
})
