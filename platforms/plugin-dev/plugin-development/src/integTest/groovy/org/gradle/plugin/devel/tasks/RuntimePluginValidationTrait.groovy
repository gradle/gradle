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

import org.gradle.api.problems.Severity
import org.gradle.test.fixtures.file.TestFile

trait RuntimePluginValidationTrait implements CommonPluginValidationTrait {
    @Override
    def setup() {
        enableProblemsApiCheck()
        expectReindentedValidationMessage()
        buildFile << """
            tasks.register("run", MyTask)
        """
    }

    String iterableSymbol = '.$0'

    @Override
    String getNameSymbolFor(String name) {
        ".$name\$0"
    }

    @Override
    String getKeySymbolFor(String name) {
        ".$name"
    }

    @Override
    void assertValidationSucceeds() {
        succeeds "run"
        result.assertTaskExecuted(":run")
    }

    void assertValidationFailsWith(int errorCount) {
        fails "run"
        if (errorCount == 1) {
            failure.assertHasDescription("A problem was found with the configuration of task ':run' (type 'MyTask').")
        } else {
            failure.assertHasDescription("Some problems were found with the configuration of task ':run' (type 'MyTask').")
        }
    }

    @Override
    TestFile source(String path) {
        return file("buildSrc/$path")
    }

    @Override
    void expectDeprecatedValidationWarning(String message, String section) {
        expectThatExecutionOptimizationDisabledWarningIsDisplayed(executer, message, "validation_problems", section)
    }

    @Override
    Severity getDeprecatedValidationWarningSeverity() {
        Severity.WARNING
    }

    @Override
    int verifyProblemsReportedOnlyAtRuntime(String failureFqid, String deprecationFqid, String deprecationLabel) {
        def taskFailure = receivedProblem(0)
        assert taskFailure.severity == Severity.ERROR
        assert taskFailure.fqid == failureFqid
        assert taskFailure.contextualLabel.startsWith("Type 'MyTask' property 'prop' ")
        def deprecation = receivedProblem(1)
        assert deprecation.severity == Severity.WARNING
        assert deprecation.fqid == deprecationFqid
        assert deprecation.contextualLabel == deprecationLabel
        2
    }
}
