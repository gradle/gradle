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

class KtLintPluginSmokeTest extends AbstractPluginValidatingSmokeTest {
    @Override
    Map<String, Versions> getPluginsToValidate() {
        [
            'org.jlleitschuh.gradle.ktlint': TestedVersions.ktlint,
            'org.jlleitschuh.gradle.ktlint-idea': TestedVersions.ktlintIdea,
        ]
    }

    @Override
    void configureValidation(String testedPluginId, String version) {
        validatePlugins {
            if (testedPluginId == 'org.jlleitschuh.gradle.ktlint-idea') {
                [
                    'org.jlleitschuh.gradle.ktlint-idea',
                    'org.jlleitschuh.gradle.ktlint.KtlintBasePlugin'
                ].each { pluginId ->
                    onPlugin(pluginId) {
                        failsWith(
                            tasksNotCacheableWithoutReason(
                                'org.jlleitschuh.gradle.ktlint.KtlintApplyToIdeaTask',
                                'org.jlleitschuh.gradle.ktlint.KtlintInstallGitHookTask',
                                'org.jlleitschuh.gradle.ktlint.tasks.BaseKtLintCheckTask'
                            ) +
                            missingNormalization(
                                ['org.jlleitschuh.gradle.ktlint.KtlintInstallGitHookTask', 'projectDir$ktlint_gradle', 'InputDirectory'],
                                ['org.jlleitschuh.gradle.ktlint.KtlintInstallGitHookTask', 'rootDirectory$ktlint_gradle', 'InputDirectory']
                            )
                        )
                    }
                }
            }
        }
    }
}
