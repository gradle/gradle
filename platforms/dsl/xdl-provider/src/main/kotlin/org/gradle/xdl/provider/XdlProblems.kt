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

import org.gradle.api.GradleException
import org.gradle.api.problems.Problem
import org.gradle.api.problems.ProblemId
import org.gradle.api.problems.ProblemSpec
import org.gradle.api.problems.Problems
import xdl.data.ParseResult
import xdl.eval.EvalError
import xdl.gradle.AssemblyResult
import xdl.text.SourceLocation
import xdl.text.SourceMap
import xdl.text.locationPrefix

/**
 * The reports of the failures and the warnings of the XDL scripts of a build, through Gradle's `Problems` service. For
 * a failure, it reports one problem per error, located when the error's document has a source map. It then throws one
 * [GradleException], whose message has a line for each error, `file:line:column:message` for a located one. The
 * message shows every error on the console, and the problems give each error to a tool that reads them.
 */
internal class XdlProblems(problems: Problems) {

    private val reporter = problems.reporter

    // The problems are in the predefined groups whose scopes the user manual gives ("Groups Gradle reports into" of
    // `reporting_problems.adoc`): a script that does not parse or evaluate in `Gradle > DSL Evaluation`, the schemas and
    // the plugins of the build logic in `Gradle > Build Logic`, and what the scripts configure in
    // `Gradle > Build Definition`. The fully qualified id of each, `Gradle:<group>:<name>`, and its name are stable.
    private val groups = problems.groups.gradle
    private val parseError: ProblemId = groups.dslEvaluation.problemId("XDL parse error")
    private val evaluationError: ProblemId = groups.dslEvaluation.problemId("XDL evaluation error")
    private val schemaError: ProblemId = groups.buildLogic.problemId("XDL schema registry error")
    private val projectLocalPlugins: ProblemId =
        groups.buildDefinition.problemId("Project-local plugins are not supported in XDL")
    private val declarativePluginOutsidePluginsBlock: ProblemId =
        groups.buildLogic.problemId("XDL declarative settings plugin applied outside the plugins block")
    private val conflictingDefaults: ProblemId = groups.buildDefinition.problemId("Conflicting XDL defaults")
    private val pluginCycle: ProblemId = groups.buildLogic.problemId("XDL plugin dependency cycle")

    /**
     * Reports the errors of [invalid], the parse of the document [documentName].
     *
     * @throws GradleException at every call, after the report.
     */
    fun parseFailure(documentName: String, invalid: ParseResult.Invalid): Nothing = fail(
        formatParseErrors(documentName, invalid),
        invalid.errors.map { error ->
            problem(parseError, documentName, invalid.sourceMap.resolve(error.loc), error.message)
        },
    )

    /**
     * Reports the [errors] of the document [documentName], located by [sourceMap].
     *
     * It names every error by [documentName], and not by its [EvalError.documentName], which is `"config"`
     * in an error of the evaluator.
     *
     * @throws GradleException at every call, after the report.
     */
    fun evaluationFailure(documentName: String, errors: List<EvalError>, sourceMap: SourceMap): Nothing = fail(
        formatConfigErrors(documentName, errors, sourceMap),
        errors.map { error ->
            problem(evaluationError, documentName, sourceMap.resolve(error.loc), error.message)
        },
    )

    /**
     * Reports the [errors] of the build-level defaults environment, and fails the build. Each error is located by the
     * source map of [sourceMaps] under its [EvalError.documentName], the settings file or the defaults of a plugin. An
     * error of a document with no source map is reported with no location, and its line of the message is
     * `document:message`.
     *
     * @throws GradleException at every call, after the report.
     */
    fun evaluationFailure(errors: List<EvalError>, sourceMaps: Map<String, SourceMap>): Nothing = fail(
        formatConfigErrors(errors, sourceMaps),
        errors.map { error ->
            problem(evaluationError, error.documentName, sourceMaps[error.documentName]?.resolve(error.loc), error.message)
        },
    )

    /**
     * Reports a warning of the build-level defaults environment, such as the warning of a poisoned cell, at [location]
     * in the settings file [documentName]. It does not fail the build. A poison fails each evaluation that reaches its
     * cell (`docs/specs/composable-defaults-spec.md` §2).
     *
     * TODO: Report a warning that is not a conflict under a problem id and a solution that fit it. Today this function
     * reports every warning under the id named "Conflicting XDL defaults", with the solution of a conflict. A warning
     * with no conflict, such as the interposition warning (`docs/specs/presets-spec.md` §15.3), is reported as a
     * conflict too.
     */
    fun poisonWarning(documentName: String, location: SourceLocation?, message: String) = warn(
        conflictingDefaults, documentName, location, message,
        solution = "Set the property explicitly, or have one contributing plugin depend on the other so its default wins.",
    )

    /**
     * Reports a dependency cycle among the applied plugins ([GradleLayers.pluginCycle]), at [location] in the settings
     * file [documentName], without failing the build.
     */
    fun pluginCycleWarning(documentName: String, location: SourceLocation?, message: String) = warn(
        pluginCycle, documentName, location, message,
        solution = "Break the cycle — apply only one of the cyclically-dependent plugins, or set the affected property explicitly.",
    )

    /**
     * Reports the errors of [failed], the assembly of the registry, and fails the build with their text. Each error is
     * located in its schema, such as a schema of a plugin's jar, by the source map of that schema.
     *
     * @throws GradleException at every call, after the report.
     */
    fun registryFailure(failed: AssemblyResult.Failed): Nothing = fail(
        failed.diagnostics,
        failed.errors.map { error ->
            problem(schemaError, error.documentName, failed.schemaSourceMaps[error.documentName]?.resolve(error.loc), error.message)
        },
    )

    /**
     * Reports the top-level `plugins` body of a project script at [location]. A project script declares no plugin
     * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §7).
     *
     * @throws GradleException at every call, after the report.
     */
    fun projectLocalPluginsFailure(documentName: String, location: SourceLocation, message: String): Nothing = failAt(
        projectLocalPlugins, documentName, location, message,
        solution = "Declare plugins in settings.plugins; project scripts cannot mutate the build classpath.",
    )

    /**
     * Reports a declarative settings plugin ([DeclarativePlugins]) applied after the `plugins` block, at [location],
     * and fails the build.
     *
     * @throws GradleException at every call, after the report.
     */
    fun declarativePluginAppliedOutsidePluginsBlock(documentName: String, location: SourceLocation, message: String): Nothing = failAt(
        declarativePluginOutsidePluginsBlock, documentName, location, message,
        solution = "Declare the plugin in settings.plugins instead of applying it imperatively.",
    )

    private fun warn(id: ProblemId, path: String, location: SourceLocation?, message: String, solution: String) {
        reporter.report(id) { spec -> spec.describe(path, location, message, solution) }
    }

    private fun failAt(
        id: ProblemId,
        path: String,
        location: SourceLocation,
        message: String,
        solution: String,
    ): Nothing =
        fail("${locationPrefix(path, location)}:$message", listOf(problem(id, path, location, message, solution)))

    private fun problem(
        id: ProblemId,
        path: String,
        location: SourceLocation?,
        message: String,
        solution: String? = null,
    ): Problem = reporter.create(id) { spec -> spec.describe(path, location, message, solution) }

    private fun fail(message: String, problems: List<Problem>): Nothing {
        throw reporter.throwing(GradleException(message), problems)
    }

    private fun ProblemSpec.describe(path: String, location: SourceLocation?, message: String, solution: String?) {
        contextualLabel(message)
        if (location != null) {
            lineInFileLocation(path, location.line, location.column)
        }
        if (solution != null) {
            this.solution(solution)
        }
    }
}

// region Message formatting
private fun formatParseErrors(documentName: String, invalid: ParseResult.Invalid): String =
    invalid.errors.joinToString("\n") {
        "${locationPrefix(documentName, invalid.sourceMap.resolve(it.loc))}:${it.message}"
    }

/**
 * The text of [errors], each named by [documentName] (see [XdlProblems.evaluationFailure]), sorted as
 * [xdl.eval.EvalErrorFormatter] sorts.
 */
private fun formatConfigErrors(documentName: String, errors: List<EvalError>, sourceMap: SourceMap): String =
    errors
        .map { sourceMap.resolve(it.loc) to it.message }
        .sortedWith(compareBy({ it.first.line }, { it.first.column }, { it.second }))
        .joinToString("\n") { (pos, message) -> "${locationPrefix(documentName, pos)}:$message" }

private fun formatConfigErrors(errors: List<EvalError>, sourceMaps: Map<String, SourceMap>): String =
    errors
        .map { e -> Triple(e.documentName, sourceMaps[e.documentName]?.resolve(e.loc), e.message) }
        .sortedWith(compareBy({ it.second?.line ?: 0 }, { it.second?.column ?: 0 }, { it.third }))
        .joinToString("\n") { (doc, pos, message) ->
            if (pos != null) "${locationPrefix(doc, pos)}:$message" else "$doc:$message"
        }
// endregion
