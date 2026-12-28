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

class JibPluginSmokeTest extends AbstractPluginValidatingSmokeTest {
    @Override
    Map<String, Versions> getPluginsToValidate() {
        [
            'com.google.cloud.tools.jib': TestedVersions.jib
        ]
    }

    @Override
    Map<String, String> getExtraPluginsRequiredForValidation() {
        ['java': '']
    }

    @Override
    void configureValidation(String testedPluginId, String version) {
        validatePlugins {
            onPlugin('com.google.cloud.tools.jib') {
                failsWith(
                    tasksNotCacheableWithoutReason(
                        'com.google.cloud.tools.jib.gradle.BuildDockerTask',
                        'com.google.cloud.tools.jib.gradle.BuildImageTask',
                        'com.google.cloud.tools.jib.gradle.BuildTarTask',
                        'com.google.cloud.tools.jib.gradle.skaffold.CheckJibVersionTask',
                        'com.google.cloud.tools.jib.gradle.skaffold.FilesTaskV2',
                        'com.google.cloud.tools.jib.gradle.skaffold.InitTask',
                        'com.google.cloud.tools.jib.gradle.skaffold.SyncMapTask'
                    ) +
                    missingNormalization(
                        ['com.google.cloud.tools.jib.gradle.BuildTarTask', 'inputFiles', 'InputFiles']
                    )
                )
            }
        }
    }
}
