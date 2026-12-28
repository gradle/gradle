/*
 * Copyright 2016 the original author or authors.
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


import org.gradle.integtests.fixtures.modes.UnsupportedWithConfigurationCache
import org.gradle.util.internal.VersionNumber

import static org.gradle.api.internal.DocumentationRegistry.BASE_URL

class AsciidoctorPluginSmokeTest extends AbstractPluginValidatingSmokeTest {
    // CC will be supported in plugin 5.x+
    @UnsupportedWithConfigurationCache(because = "https://github.com/asciidoctor/asciidoctor-gradle-plugin/issues/564")
    def 'asciidoctor plugin #version'() {
        given:
        buildFile << """
            plugins {
                id 'org.asciidoctor.jvm.convert' version '${version}'
            }

            ${mavenCentralRepository()}
        """

        file('src/docs/asciidoc/test.adoc') << """
            = Line Break Doc Title
            :hardbreaks:

            Rubies are red,
            Topazes are blue.
            """.stripIndent()

        when:
        runner('asciidoc').deprecations(AsciidocDeprecations) {
            expectAsciiDocDeprecationWarnings(version)
        }.build()

        then:
        file('build/docs/asciidoc').isDirectory()

        where:
        version << [TestedVersions.asciidoctor]
    }

    @Override
    Map<String, Versions> getPluginsToValidate() {
        def versions = Versions.of(TestedVersions.asciidoctor)
        [
            "org.asciidoctor.editorconfig": versions,
            "org.asciidoctor.js.convert": versions,
            "org.asciidoctor.jvm.convert": versions,
            "org.asciidoctor.jvm.epub": versions,
            // Plugin broken after JCenter dependency disappeared
            // "org.asciidoctor.jvm.gems" : versions, // Plugin broken after JCenter dependency disappeared
            "org.asciidoctor.jvm.pdf": versions,
        ]
    }

    @Override
    void configureValidation(String pluginId, String version) {
        validatePlugins {
            if (pluginId == 'org.asciidoctor.editorconfig') {
                onPlugin('org.asciidoctor.editorconfig') {
                    failsWith(
                        tasksNotCacheableWithoutReason(
                            'org.asciidoctor.gradle.editorconfig.AsciidoctorEditorConfigGenerator'
                        )
                    )
                }
            }
            if (pluginId in ['org.asciidoctor.js.convert', 'org.asciidoctor.jvm.convert', 'org.asciidoctor.jvm.epub', 'org.asciidoctor.jvm.pdf']) {
                onPlugin('org.asciidoctor.gradle.base.AsciidoctorBasePlugin') {
                    failsWith(
                        tasksNotCacheableWithoutReason(
                            'org.asciidoctor.gradle.base.AbstractAsciidoctorBaseTask'
                        )
                    )
                }
            }
            if (pluginId == 'org.asciidoctor.js.convert') {
                [
                    'org.asciidoctor.gradle.js.nodejs.core.AsciidoctorNodeJSBasePlugin',
                    'org.asciidoctor.js.convert'
                ].each { validatedPluginId ->
                    onPlugin(validatedPluginId) {
                        failsWith(
                            tasksNotCacheableWithoutReason(
                                'org.asciidoctor.gradle.js.base.AbstractAsciidoctorTask',
                                'org.asciidoctor.gradle.js.nodejs.AbstractAsciidoctorNodeJSTask'
                            )
                        )
                    }
                }
            }
            if (pluginId in ['org.asciidoctor.jvm.convert', 'org.asciidoctor.jvm.epub', 'org.asciidoctor.jvm.pdf']) {
                onPlugin('org.asciidoctor.gradle.jvm.AsciidoctorJBasePlugin') {
                    failsWith(
                        tasksNotCacheableWithoutReason(
                            'org.asciidoctor.gradle.jvm.AbstractAsciidoctorTask'
                        )
                    )
                }
            }
            if (pluginId == 'org.asciidoctor.jvm.convert') {
                onPlugin('org.asciidoctor.jvm.convert') {
                    failsWith(
                        tasksNotCacheableWithoutReason(
                            'org.asciidoctor.gradle.jvm.AbstractAsciidoctorTask'
                        )
                    )
                }
            }
        }
    }

    static class AsciidocDeprecations extends BaseDeprecations {
        AsciidocDeprecations(SmokeTestGradleRunner runner) {
            super(runner)
        }

        void expectAsciiDocDeprecationWarnings(String asciidoctorVersion) {
            def versionNumber = VersionNumber.parse(asciidoctorVersion)
            runner.expectDeprecationWarningIf(
                // Once the plugin is fixed, we should include the fixed version in the smoke-tested set and flip the condition to be less-than (<)
                versionNumber.major >= 4,
                "The StartParameter.isConfigurationCacheRequested property has been deprecated. " +
                    "This is scheduled to be removed in Gradle 10. " +
                    "Please use 'configurationCache.requested' property on 'BuildFeatures' service instead. " +
                    "Consult the upgrading guide for further information: ${BASE_URL}/userguide/upgrading_version_8.html#deprecated_startparameter_is_configuration_cache_requested",
                "https://github.com/asciidoctor/asciidoctor-gradle-plugin/issues/751"
            )
            // Asciidoc plugin currently triggers an --enable-native-access warning on Java 24+
            runner.withJdkWarningChecksDisabled()
        }
    }
}
