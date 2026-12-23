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

// The daemon-side implementations of the models of a sync, which the model builders build in the daemon. The build
// action `CollectMultiverse` of `xdl-sync` reads them through proxies of their interfaces, and none of them leaves the
// daemon.
//
// Deliberate: the classes are `Serializable`. The reason is not recorded.

import xdl.lsp.manifest.MEMBER_KIND_SCHEMA
import java.io.File
import java.io.Serializable

internal data class FragmentData(
    override val universes: List<UniverseModel>,
) : MultiverseFragment, SchemaSourcesFragment, Serializable

internal data class UniverseData(
    override val kind: String,
    override val buildPath: String,
    override val buildRootDir: File,
    override val projectPath: String?,
    override val selectors: List<SelectorModel>,
    override val members: List<MemberModel>,
    override val appliedBuilds: List<AppliedBuild> = emptyList(),
    override val pluginDefaults: List<PluginDefaultModel> = emptyList(),
    override val projectDependencies: List<AppliedBuild> = emptyList(),
) : UniverseModel, Serializable

internal data class AppliedBuildData(
    override val buildPath: String,
    override val projectPath: String,
) : AppliedBuild, Serializable

internal data class PluginDefaultData(
    override val pluginId: String,
    override val defaults: String,
    override val dependsOn: List<String>,
) : PluginDefaultModel, Serializable

internal data class SelectorData(
    override val kind: String,
    override val root: File,
    override val glob: List<String>,
    override val role: String,
    override val owningBuildPath: String? = null,
    override val owningProjectPath: String? = null,
    override val layer: String? = null,
    override val paths: List<File> = emptyList(),
) : SelectorModel, Serializable

internal data class MemberData(
    override val documentName: String,
    override val role: String,
    override val readOnly: Boolean,
    override val owner: String?,
    override val sourceFile: File?,
    override val sourceText: String?,
    override val owningBuildPath: String?,
    override val owningProjectPath: String?,
    override val kind: String = MEMBER_KIND_SCHEMA,
    override val pluginId: String? = null,
) : MemberModel, Serializable
