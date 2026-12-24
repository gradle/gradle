/*
 * Copyright 2024 the original author or authors.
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

package org.gradle.plugin.devel.tasks

import groovy.transform.SelfType
import org.gradle.api.problems.Severity
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.internal.reflect.validation.ValidationMessageChecker
import org.gradle.test.fixtures.file.TestFile

@SelfType(AbstractIntegrationSpec)
trait ValidatePluginsTrait implements CommonPluginValidationTrait, ValidationMessageChecker {

    def setup() {
        enableProblemsApiCheck()
        buildFile """
            apply plugin: "java-gradle-plugin"
        """
    }


    @Override
    String getIterableSymbol() {
        '.*'
    }

    @Override
    String getNameSymbolFor(String name) {
        ".<name>"
    }

    @Override
    String getKeySymbolFor(String name) {
        '.<key>'
    }

    @Override
    void assertValidationSucceeds() {
        succeeds "validatePlugins"
    }

    @Override
    void assertValidationFailsWith(int errorCount) {
        fails "validatePlugins"
        failure.assertHasCause("Plugin validation failed with $errorCount problem${errorCount == 1 ? '' : 's'}")
    }

    /**
     * Expects the deprecation warning for a problem that only stricter validation fails on.
     */
    void expectStricterValidationDeprecation(String problem) {
        executer.expectDocumentedDeprecationWarning("${problem}. " +
            "This behavior has been deprecated. " +
            "This will fail with an error in Gradle 10. " +
            "Consult the upgrading guide for further information: " +
            "https://docs.gradle.org/current/userguide/upgrading_version_9.html#deprecated_plugin_validation_without_stricter_checks")
    }

    void expectMissingNormalizationDeprecation(String type, String property, String annotation) {
        expectStricterValidationDeprecation("Type '$type' property '$property' is annotated with @$annotation but missing a normalization strategy. " +
            "Reason: If you don't declare the normalization, outputs can't be re-used between machines or locations on the same machine, therefore caching efficiency drops significantly")
    }

    @Override
    TestFile source(String path) {
        return file(path)
    }

    @Override
    void expectDeprecatedValidationWarning(String message, String section) {
    }

    // validatePlugins fails on warnings by default and reports them as errors
    @Override
    Severity getDeprecatedValidationWarningSeverity() {
        Severity.ERROR
    }

    @Override
    int verifyProblemsReportedOnlyAtRuntime(String failureFqid, String deprecationFqid, String deprecationLabel) {
        0
    }
}
