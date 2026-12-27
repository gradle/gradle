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

// The models of a sync, which cross the Tooling API. A model builder of `xdl-tooling-builders` returns a fragment to the
// build action `CollectMultiverse` of `xdl-sync`, which runs in the Gradle daemon.
//
// gradle/gradle's `ProtocolToModelAdapter` gives `CollectMultiverse` a proxy of the interface of each model that a
// builder returns. The action and the builders have their classes from two classloaders of the daemon, the action's
// from the client's classpath. Each model is an interface for that reason, and its getters return only `String`,
// `Boolean`, `Int`, `File`, `List` or another model interface.

import java.io.File

/** The build-scripts universe of one build, the model of the build's root project (`MultiverseFragmentBuilder`). */
interface MultiverseFragment {
    val universes: List<UniverseModel>
}

/**
 * The plugin-sources universe of one project, when the project has one (`SchemaSourcesModelBuilder`).
 *
 * Deliberate: it is a model of each project, and not a part of [MultiverseFragment]. A builder for the whole build
 * would read every project of the build, which isolated projects do not allow.
 */
interface SchemaSourcesFragment {
    val universes: List<UniverseModel>
}

/**
 * One universe of the format (`docs/specs/multiverse-manifest.md` §4) as a builder builds it. Each of its fields but
 * [appliedBuilds] and [projectDependencies] is the field of the same name of `xdl.lsp.manifest.Universe`, which
 * `MultiverseAssembler` maps it to. The assembler also sets the [buildRootDir] of a plugin-sources universe, which
 * its builder does not read.
 */
interface UniverseModel {
    val kind: String

    val buildPath: String

    val buildRootDir: File

    val projectPath: String?

    val selectors: List<SelectorModel>

    val members: List<MemberModel>

    /**
     * On a build-scripts universe, the project components of the build's settings plugin classpath, transitively
     * (see `org.gradle.api.xdl.internal.UniverseComposition.getAppliedBuilds`). `MultiverseAssembler` folds the
     * plugin-sources universes of these projects into this one. Empty on a plugin-sources universe.
     */
    val appliedBuilds: List<AppliedBuild>

    val pluginDefaults: List<PluginDefaultModel>

    /**
     * On a plugin-sources universe, the project components of the project's `runtimeClasspath`, from its resolution
     * result. Empty on a build-scripts universe.
     *
     * Deliberate: they come from the resolution result, and not from the schema roots of the classpath
     * (`xdl.classpath.SchemaArtifacts.schemaRoots`). A project dependency that ships a `<plugin-id>.xdl` descriptor
     * and no schema has no schema root, and so no `library` selector. `MultiverseAssembler` adds the selector from
     * this list.
     */
    val projectDependencies: List<AppliedBuild>
}

/**
 * A project component, by the path of its build and its path in that build: an entry of [UniverseModel.appliedBuilds]
 * or of [UniverseModel.projectDependencies].
 */
interface AppliedBuild {
    val buildPath: String
    val projectPath: String
}

/**
 * One selector as a builder builds it. Each of its fields is the field of the same name of
 * `xdl.lsp.manifest.Selector`, which `MultiverseAssembler` maps it to.
 */
interface SelectorModel {
    val kind: String

    val root: File

    val glob: List<String>

    val role: String

    val owningBuildPath: String?

    val owningProjectPath: String?

    val layer: String?

    val paths: List<File>
}

/**
 * The defaults of one plugin that a build applies, from its composition
 * (`org.gradle.api.xdl.internal.UniverseComposition.getPluginDefaults`). `MultiverseAssembler` maps it to the
 * `xdl.lsp.manifest.PluginDefault` of the same fields.
 */
interface PluginDefaultModel {
    val pluginId: String
    val defaults: String
    val dependsOn: List<String>
}

/**
 * One member as a builder builds it: a schema, or a plugin descriptor when its [kind] is `MEMBER_KIND_DESCRIPTOR` of
 * `xdl.lsp.manifest`. `MultiverseAssembler` maps it to the `xdl.lsp.manifest.Member` of the same fields, with the path
 * of a file in place of [sourceFile] and [sourceText]. No builder sets [sourceFile], [owningBuildPath] or
 * [owningProjectPath].
 */
interface MemberModel {
    val documentName: String

    val role: String

    val readOnly: Boolean

    val owner: String?

    /** The file of the member, when [sourceText] is null. */
    val sourceFile: File?

    /**
     * The text of a text-carried member (see `xdl.lsp.manifest.Member`), which `MultiverseAssembler` writes to a
     * file. Null when [sourceFile] is set.
     */
    val sourceText: String?

    val owningBuildPath: String?

    val owningProjectPath: String?

    val kind: String

    val pluginId: String?
}
