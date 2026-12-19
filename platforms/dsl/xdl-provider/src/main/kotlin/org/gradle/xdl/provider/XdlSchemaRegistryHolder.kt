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

package org.gradle.xdl.provider

import org.gradle.internal.service.scopes.Scope
import org.gradle.internal.service.scopes.ServiceScope
import xdl.data.ParseResult
import xdl.defaults.AuthorityOrder
import xdl.defaults.Contribution
import xdl.eval.DefaultsEnvironment
import xdl.eval.EffectiveDefinition
import xdl.eval.EvalError
import xdl.eval.NoPresets
import xdl.eval.PresetResolver
import xdl.eval.QName
import xdl.eval.SchemaRegistry
import xdl.gradle.BootstrapSchemas
import xdl.gradle.reaction.ReactionRegistry
import xdl.text.SourceLocation
import xdl.text.SourceMap

/**
 * The hand-off of the [XdlBuildState] of a build from the settings apply to the apply of each project script, a
 * service that [XdlServices] registers. The settings apply freezes the state before Gradle configures any project, and
 * the apply of a project script only reads it.
 */
@ServiceScope(Scope.Build::class) // The build scope spans the settings apply and the apply of every project script.
interface XdlSchemaRegistryHolder {

    /**
     * Freezes [state], the state of this build.
     *
     * @throws IllegalStateException when the state of this build is frozen already.
     */
    fun freeze(state: XdlBuildState)

    /** The frozen state of this build, or null when no settings apply has frozen one. */
    fun frozen(): XdlBuildState?
}

/**
 * The state of a build that the settings apply builds and hands to the apply of each project script
 * ([XdlApply.SettingsHost.storeState]). The properties of its constructor are immutable. Two parts change after the
 * hand-off: the project configurations that [storeProjectConfigurations] sets once ([FrozenOnce]), and the activations
 * that [shouldWarnUnhandled] has warned of.
 */
class XdlBuildState(
    val registry: SchemaRegistry,
    /** The reactions of the applied settings plugins, or null when no plugin binds a reaction. */
    val reactions: ReactionRegistry?,
    /** The classloader in which [reactions] resolve their facades, or null when [reactions] is. */
    val reactionLoader: ClassLoader?,
    /**
     * The defaults environment of the build, the fold of [buildContributions]. [XdlApply] evaluates a project script
     * with no `defaults` or `presets` of its own under it, with no new fold. It is [DefaultsEnvironment.EMPTY] when the
     * build has no contribution.
     */
    val defaults: DefaultsEnvironment = DefaultsEnvironment.EMPTY,
    /**
     * The contributions of the settings and plugin layers. [XdlApply] evaluates a project script with `defaults` or
     * `presets` of its own under the fold of these and of its contributions, under [authority].
     */
    val buildContributions: List<Contribution> = emptyList(),
    /** The authority order of the applied plugins ([GradleLayers.pluginAuthority]). */
    val authority: AuthorityOrder = AuthorityOrder.NONE,
    /**
     * The [PresetResolver] of the build's resolution, for the [GradleLayers.PROJECT] layer, the layer of a project
     * script that invokes a preset (`docs/specs/presets-spec.md` §6.3). [XdlApply] evaluates with it a project script
     * with no `defaults` or `presets` of its own. [XdlApply] evaluates a script with them with the resolver of the
     * script's fold. It is [NoPresets] when the build declares no preset.
     */
    val presetResolver: PresetResolver = NoPresets,
) {
    private val warnedUnhandled = java.util.Collections.synchronizedSet(HashSet<String>())

    private val projectConfigurations = FrozenOnce<Map<String, XdlProjectConfiguration>>(
        "the xdl project configurations were already stored for this build",
    )

    /**
     * Stores the [XdlProjectConfiguration] of each project, by project path, that [XdlApply.applySettings] evaluates at
     * `projectsLoaded`. The apply of a project script replays the configuration of its project
     * ([XdlApply.applyProject]), and evaluates the script when none is stored.
     *
     * @throws IllegalStateException when the configurations of this build are stored already.
     */
    fun storeProjectConfigurations(configurations: Map<String, XdlProjectConfiguration>) {
        projectConfigurations.freeze(configurations)
    }

    fun projectConfiguration(projectPath: String): XdlProjectConfiguration? =
        projectConfigurations.value?.get(projectPath)

    /**
     * Whether to warn that no reaction handles an activation of [qname] in [context], a settings or a project. Records
     * the qname with the kind of [context]. It is true only at the first call for the two in a build
     * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.5). It is false for the bootstrap root
     * `xdl.gradle.bootstrap.Settings`, which [XdlApply] binds with no reaction.
     */
    fun shouldWarnUnhandled(qname: QName, context: Any): Boolean {
        if (qname.parts == BOOTSTRAP_SETTINGS_PARTS) {
            return false
        }
        val kind = if (context is org.gradle.api.Project) "project" else "settings"
        return warnedUnhandled.add("$qname|$kind")
    }

    private companion object {
        private val BOOTSTRAP_SETTINGS_PARTS = BootstrapSchemas.PACKAGE.split('.') + "Settings"
    }
}

/**
 * The [XdlSchemaRegistryHolder] of a build, which [XdlServices] registers. For what a read of the state gives, see
 * [FrozenOnce].
 */
internal class DefaultXdlSchemaRegistryHolder : XdlSchemaRegistryHolder {
    private val state = FrozenOnce<XdlBuildState>("the xdl schema registry was already frozen for this build")

    override fun freeze(state: XdlBuildState) {
        this.state.freeze(state)
    }

    override fun frozen(): XdlBuildState? = state.value
}

/**
 * The evaluation of a project script that [XdlApply] makes with no report and no throw: its [outcome], and the
 * document name of its diagnostics. It is final for its project. [XdlApply.applyProject] replays it, with no comparison
 * with the script and no new evaluation; see there for why. [documentName] is the path of the script, so that the
 * diagnostics of a build with several projects name the script that failed.
 */
class XdlProjectConfiguration(val documentName: String, val outcome: XdlProjectOutcome)

/**
 * The outcome of the evaluation of a project script (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §7), with
 * what its replay reports or dispatches. The evaluation stops at its first failure, as an evaluation that reports
 * through [XdlProblems] stops at its first throw.
 */
sealed interface XdlProjectOutcome {

    class ParseFailed(val invalid: ParseResult.Invalid) : XdlProjectOutcome

    /**
     * A top-level `plugins` body, which a project script may not declare
     * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §7).
     */
    class ProjectLocalPlugins(val location: SourceLocation, val message: String) : XdlProjectOutcome

    /** The errors of the project's defaults fold, or of its evaluation. */
    class EvaluationFailed(val sourceMap: SourceMap, val errors: List<EvalError>) : XdlProjectOutcome

    /**
     * An exception that the evaluation threw, such as a defect of the evaluator, and not a located error. The replay
     * throws it at the project's configuration, and does not evaluate the script again.
     */
    class Failed(val failure: Throwable) : XdlProjectOutcome

    /**
     * An evaluation with no error. The replay dispatches its [definition], which is null when the evaluation found no
     * root ([xdl.eval.EvaluationResult.definition]).
     */
    class Evaluated(val definition: EffectiveDefinition?) : XdlProjectOutcome
}
