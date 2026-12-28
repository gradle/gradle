/*
 * Copyright 2021 the original author or authors.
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

package org.gradle.smoketests

import groovy.transform.SelfType
import org.gradle.internal.reflect.validation.ValidationMessageChecker
import org.gradle.plugin.devel.tasks.TaskValidationReportFixture
import org.gradle.test.fixtures.file.TestFile
import org.gradle.testkit.runner.TaskOutcome

@SelfType(AbstractSmokeTest)
trait WithPluginValidation implements ValidationMessageChecker {
    final AllPluginsValidation allPlugins = new AllPluginsValidation(this)

    void validatePlugins(@DelegatesTo(value = AllPluginsValidation, strategy = Closure.DELEGATE_FIRST) Closure<?> spec) {
        spec.delegate = allPlugins
        spec.resolveStrategy = Closure.DELEGATE_FIRST
        spec()
    }

    /**
     * The errors for task types that have neither {@code @CacheableTask} nor {@code @DisableCachingByDefault}.
     */
    List<Tuple2<String, String>> tasksNotCacheableWithoutReason(String... typeNames) {
        typeNames.collect { String typeName ->
            Tuple2.tuple(notCacheableWithoutReason { type(typeName).includeLink() }, "error")
        }
    }

    /**
     * The errors for transform action types that have neither {@code @CacheableTransform} nor {@code @DisableCachingByDefault}.
     */
    List<Tuple2<String, String>> transformActionsNotCacheableWithoutReason(String... typeNames) {
        typeNames.collect { String typeName ->
            Tuple2.tuple(notCacheableWithoutReason { type(typeName).transformAction().includeLink() }, "error")
        }
    }

    /**
     * The errors for file properties without a normalization strategy.
     * Each entry is a list of type name, property name and the simple name of the input annotation.
     */
    List<Tuple2<String, String>> missingNormalization(List<String>... properties) {
        properties.collect { List<String> property ->
            Tuple2.tuple(missingNormalizationStrategy { type(property[0]).property(property[1]).annotatedWith(property[2]).includeLink() }, "error")
        }
    }

    static interface ProjectBuildDirLocator {
        TestFile getBuildDir(String projectPath, TestFile projectRoot)
    }

    static class AllPluginsValidation {
        final AbstractSmokeTest owner
        final List<PluginValidation> validations = []
        ProjectBuildDirLocator projectPathToBuildDir = (String projectPath, TestFile projectRoot) -> {
            projectRoot.file((projectPath.split(':').findAll { it } + 'build').join('/'))
        }

        Closure<?> otherPluginsSpec = { passes() }

        AllPluginsValidation(AbstractSmokeTest owner) {
            this.owner = owner
        }

        /**
         * Declares what to expect of every validated plugin that has no {@link #onPlugin} expectation.
         * By default, such a plugin must have a clean report.
         * The ids of these plugins are unknown before the build runs, so {@code passesWithWarnings} has no effect here.
         */
        void onOtherPlugins(@DelegatesTo(value = PluginValidation, strategy = Closure.DELEGATE_FIRST) Closure<?> spec) {
            otherPluginsSpec = spec
        }

        void onPlugin(String id, String projectPath = ":", @DelegatesTo(value = PluginValidation, strategy = Closure.DELEGATE_FIRST) Closure<?> spec) {
            TestFile projectRootFile = owner.file(".")
            def validation = new PluginValidation(id, projectPathToBuildDir.getBuildDir(projectPath, projectRootFile), owner)
            validations << validation
            spec.delegate = validation
            spec.resolveStrategy = Closure.DELEGATE_FIRST
            spec()
        }

        protected void performValidation(List<String> extraParameters = []) {
            owner.file("validate-external-gradle-plugin.gradle.kts") << getClass().getResource("validate-external-gradle-plugin.gradle.kts").text

            def otherPlugins = new PluginValidation('other', owner.file('build'), owner)
            otherPluginsSpec.delegate = otherPlugins
            otherPluginsSpec.resolveStrategy = Closure.DELEGATE_FIRST
            otherPluginsSpec()
            def failsValidation = otherPlugins.failsBuild || validations.any { it.failsBuild }
            def pluginsPassingWithWarnings = validations.findAll { !it.failsBuild && !it.messages.isEmpty() }*.reportId.unique()
            def validation = owner.runner([
                "--init-script", "validate-external-gradle-plugin.gradle.kts",
                "--stacktrace",
                "validateExternalPlugins",
                "--continue",
                "-Dorg.gradle.smoketests.plugins-passing-with-warnings=${pluginsPassingWithWarnings.join(',')}",
                *extraParameters] as String[])
            validation.ignoreStackTraces("We are only checking type validation problems here")
            validation.ignoreDeprecationWarnings("We are only checking type validation problems here")
            validation.withJdkWarningChecksDisabled()

            def result
            if (failsValidation) {
                result = validation.buildAndFail()
            } else {
                result = validation.build()
            }

            def taskPattern = ':validatePluginWithId_'
            def pluginsWithProjectPath = result.tasks
                .findAll {
                    !(it.outcome in [
                        TaskOutcome.NO_SOURCE,
                        TaskOutcome.SKIPPED
                    ]) && it.path.contains(taskPattern)
                }
                .collect {
                    def idx = it.path.indexOf(taskPattern)
                    def pluginId = it.path.substring(idx + taskPattern.length())
                    def projectPath = it.path.substring(0, it.path.lastIndexOf(':'))
                    if (projectPath == '') {
                        projectPath = ':'
                    }
                    [projectPath, pluginId]
                }
            // Every validated plugin without an expectation of its own gets the one for other plugins: by default, a clean report
            def pluginsWithExpectations = validations*.reportId as Set
            pluginsWithProjectPath.each { projectPath, id ->
                if (!(id in pluginsWithExpectations)) {
                    onPlugin(id.replace('_', '.'), projectPath, otherPluginsSpec)
                }
            }
            validations.each {
                it.verify()
                if (!it.tested) {
                    throw new IllegalStateException("Incomplete specification for plugin '$it.pluginId': you must verify that validation either fails or passes")
                }
            }
        }
    }

    static class PluginValidation {
        private final AbstractSmokeTest owner
        private final String pluginId
        private final File reportFile

        private List<Tuple2<String, String>> messages = []

        boolean failsBuild
        boolean skipped
        boolean tested

        PluginValidation(String id, TestFile buildDir, AbstractSmokeTest owner) {
            this.pluginId = id
            this.owner = owner
            this.reportFile = buildDir.file("reports/plugins/validation-report-for-${reportId}.txt")
        }

        String getReportId() {
            pluginId.replace('.', '_')
        }

        void verify() {
            tested = true
            if (skipped) {
                return
            }
            assert reportFile.exists()
            def report = new TaskValidationReportFixture(reportFile)
            report.verify(messages)
        }

        /**
         * Allows skipping validation, for example when a plugin
         * is only available for some versions of the plugin under
         * test
         */
        void skip() {
            skipped = true
        }

        void passes() {
            messages = []
            failsBuild = false
        }

        /**
         * Expects the validation to report these warnings without failing the build.
         */
        void passesWithWarnings(List<String> warnings) {
            messages = warnings.collect { Tuple2.tuple(it, 'warning') }
            failsBuild = false
        }

        void failsWith(Map<String, String> messages) {
            failsWith(messages.collect { message, severity -> Tuple2.tuple(message, severity) })
        }

        void failsWith(List<Tuple2<String, String>> messages) {
            this.messages = messages
            failsBuild = !messages.isEmpty()
        }
    }

}
