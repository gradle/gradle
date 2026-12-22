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

import org.gradle.util.internal.VersionNumber

class DetektPluginSmokeTest extends AbstractPluginValidatingSmokeTest implements WithKotlinGradlePluginValidationProblems {
    @Override
    Map<String, Versions> getPluginsToValidate() {
        [
            'dev.detekt': TestedVersions.detekt
        ]
    }

    @Override
    Map<String, String> getExtraPluginsRequiredForValidation(String testedPluginId, String version) {
        // detekt 2.x requires the Kotlin Gradle plugin to be applied by the project under test.
        ['org.jetbrains.kotlin.jvm': KOTLIN_VERSIONS.latestStable]
    }

    @Override
    void configureValidation(String testedPluginId, String version) {
        super.configureValidation(testedPluginId, version)
        def kotlinGradlePluginWarnings = kotlinGradlePluginValidationWarnings(VersionNumber.parse(KOTLIN_VERSIONS.latestStable).baseVersion)
        [
            'org.jetbrains.kotlin.jvm',
            'org.jetbrains.kotlin.gradle.plugin.BuildMetricsPlugin_Decorated',
            'org.jetbrains.kotlin.gradle.scripting.internal.ScriptingGradleSubplugin',
            'org.jetbrains.kotlin.gradle.scripting.internal.ScriptingKotlinGradleSubplugin',
        ].each { pluginId ->
            allPlugins.onPlugin(pluginId) {
                failsWith(kotlinGradlePluginWarnings.collectEntries { [(it): 'warning'] })
            }
        }
    }
}
