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

// The models that the tests of the client give `MultiverseAssembler`, with the shapes of the classes that the model
// builders of `xdl-tooling-builders` build in the daemon.
//
// Deliberate: the tests declare their own classes, and do not take those of the builders. The build action reads a
// model through a proxy of its interface, and never through the class of the builder, so the client depends on the
// interfaces only.

import xdl.lsp.manifest.MEMBER_KIND_SCHEMA
import java.io.File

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
) : UniverseModel

internal data class AppliedBuildData(
    override val buildPath: String,
    override val projectPath: String,
) : AppliedBuild

internal data class PluginDefaultData(
    override val pluginId: String,
    override val defaults: String,
    override val dependsOn: List<String>,
) : PluginDefaultModel

internal data class SelectorData(
    override val kind: String,
    override val root: File,
    override val glob: List<String>,
    override val role: String,
    override val owningBuildPath: String? = null,
    override val owningProjectPath: String? = null,
    override val layer: String? = null,
    override val paths: List<File> = emptyList(),
) : SelectorModel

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
) : MemberModel
