/*
 * Copyright 2023 the original author or authors.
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

import org.gradle.integtests.fixtures.executer.GradleContextualExecuter
import org.gradle.integtests.fixtures.versions.KotlinGradlePluginVersions
import org.gradle.util.GradleVersion
import org.gradle.util.internal.VersionNumber

/**
 * Base class for smoke tests for Kotlin and Kotlin Multiplatform plugins.
 */
abstract class AbstractKotlinPluginSmokeTest extends AbstractPluginValidatingSmokeTest implements WithKotlinGradlePluginValidationProblems, RunnerFactory {
    @Override
    void configureValidation(String testedPluginId, String version) {
        validatePlugins {
            if (isAndroidKotlinPlugin(testedPluginId)) {
                buildFile << """
                    android {
                        namespace = "org.gradle.smoke.test"
                        compileSdk = 24
                        buildToolsVersion = '${AGP_VERSIONS.getBuildToolsVersionFor(AGP_VERSIONS.latestStable)}'
                    }
                """
            }
            if (testedPluginId == 'org.jetbrains.kotlin.js') {
                buildFile << """
                    kotlin { js(IR) { browser() } }
                """
            }
            if (testedPluginId == 'org.jetbrains.kotlin.multiplatform') {
                buildFile << """
                    kotlin {
                        jvm()
                        js(IR) { browser() }
                    }
                """
            }

            alwaysPasses()
            def kotlinGradlePluginWarnings = kotlinGradlePluginValidationWarnings(VersionNumber.parse(version).baseVersion)
            if (kotlinGradlePluginWarnings) {
                // Every plugin registered by the Kotlin Gradle plugin reports the problems of its whole jar, so checking one is enough
                def validatedPluginId = [
                    'org.jetbrains.kotlin.multiplatform'   : 'kotlin-multiplatform',
                    'org.jetbrains.kotlin.native.cocoapods': 'org.jetbrains.kotlin.native.cocoapods',
                ].getOrDefault(testedPluginId, 'org.jetbrains.kotlin.jvm')
                onPlugin(validatedPluginId) {
                    failsWith(kotlinGradlePluginWarnings.collectEntries { [(it): 'warning'] })
                }
            }

            settingsFile << """
                pluginManagement {
                    repositories {
                        ${gradlePluginRepositoryDefinition()}
                        ${googleRepositoryDefinition()}
                    }
                }
            """
        }
    }

    protected static String setupTaskDestinationDeprecation(String taskType, VersionNumber kotlinVersion) {
        // Starting with KGP 2.4, the setup tasks are attributed to the plugin that registers them, unless loaded from the configuration cache
        def owner = GradleContextualExecuter.notConfigCache && kotlinVersion.baseVersion >= KotlinGradlePluginVersions.KOTLIN_2_4_0
            ? "In plugin 'org.jetbrains.kotlin.gradle.plugin.BuildMetricsPlugin_Decorated' type '$taskType'"
            : "Type '$taskType'"
        "$owner property 'destinationProvider' has @OutputDirectory annotation used on property of type 'RegularFileProperty'. " +
            "Reason: A property of type 'RegularFileProperty' represents a regular file, but @OutputDirectory expects a directory. " +
            "This behavior has been deprecated. " +
            "This will fail with an error in Gradle 10. " +
            "Execution optimizations are disabled to ensure correctness. " +
            "For more information, please refer to https://docs.gradle.org/${GradleVersion.current().version}/userguide/validation_problems.html#incorrect_use_of_file_annotation in the Gradle documentation."
    }

    protected boolean isAndroidKotlinPlugin(String pluginId) {
        return pluginId.contains('android')
    }

    protected static class KotlinDeprecations extends BaseDeprecations implements WithKotlinDeprecations {
        KotlinDeprecations(SmokeTestGradleRunner runner) {
            super(runner)
        }
    }
}
