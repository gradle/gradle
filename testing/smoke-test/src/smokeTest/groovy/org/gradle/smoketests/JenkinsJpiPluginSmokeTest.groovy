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

import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.JdkVersionTestPreconditions


@Requires(JdkVersionTestPreconditions.Jdk11OrLater)
class JenkinsJpiPluginSmokeTest extends AbstractPluginValidatingSmokeTest {

    @Override
    Map<String, Versions> getPluginsToValidate() {
        [
            'org.jenkins-ci.jpi': TestedVersions.jenkinsJpi,
        ]
    }

    @Override
    SmokeTestGradleRunner runner(String... tasks) {
        // The jpi plugin calls the deprecated Configuration.setVisible(boolean) method
        return super.runner(tasks)
            .expectDeprecationWarning(
                "The Configuration.setVisible(boolean) method has been deprecated. " +
                    "This is scheduled to be removed in Gradle 11. " +
                    "Consult the upgrading guide for further information: " +
                    "https://docs.gradle.org/current/userguide/upgrading_version_9.html#deprecate-visible-property",
                "https://github.com/jenkinsci/gradle-jpi-plugin/issues/415"
            )
    }

    @Override
    void configureValidation(String testedPluginId, String version) {
        validatePlugins {
            [
                'org.jenkins-ci.jpi',
                'org.jenkinsci.gradle.plugins.accmod.AccessModifierPlugin',
                'org.jenkinsci.gradle.plugins.jpi.internal.DependenciesPlugin',
                'org.jenkinsci.gradle.plugins.jpi.internal.Jdk17Plugin',
                'org.jenkinsci.gradle.plugins.jpi.legacy.LegacyWorkaroundsPlugin',
                'org.jenkinsci.gradle.plugins.jpi.localization.LocalizationPlugin',
                'org.jenkinsci.gradle.plugins.manifest.JenkinsManifestPlugin',
                'org.jenkinsci.gradle.plugins.testing.JpiTestingPlugin'
            ].each { pluginId ->
                onPlugin(pluginId) {
                    failsWith(
                        tasksNotCacheableWithoutReason(
                            'org.jenkinsci.gradle.plugins.accmod.CheckAccessModifierTask',
                            'org.jenkinsci.gradle.plugins.jpi.GenerateTestHpl',
                            'org.jenkinsci.gradle.plugins.jpi.LicenseTask',
                            'org.jenkinsci.gradle.plugins.jpi.LocalizerTask',
                            'org.jenkinsci.gradle.plugins.jpi.ServerTask',
                            'org.jenkinsci.gradle.plugins.jpi.TestDependenciesTask',
                            'org.jenkinsci.gradle.plugins.jpi.TestInsertionTask',
                            'org.jenkinsci.gradle.plugins.jpi.deployment.CreateVersionlessLookupTask',
                            'org.jenkinsci.gradle.plugins.jpi.localization.LocalizationTask',
                            'org.jenkinsci.gradle.plugins.jpi.server.GenerateHplTask',
                            'org.jenkinsci.gradle.plugins.jpi.server.InstallJenkinsServerPluginsTask',
                            'org.jenkinsci.gradle.plugins.jpi.server.JenkinsServerTask',
                            'org.jenkinsci.gradle.plugins.jpi.verification.CheckOverlappingSourcesTask',
                            'org.jenkinsci.gradle.plugins.jpi.version.GenerateGitVersionTask',
                            'org.jenkinsci.gradle.plugins.manifest.GenerateJenkinsManifestTask',
                            'org.jenkinsci.gradle.plugins.manifest.GeneratePluginClassManifestTask',
                            'org.jenkinsci.gradle.plugins.manifest.GeneratePluginDependenciesManifestTask',
                            'org.jenkinsci.gradle.plugins.manifest.GenerateSupportDynamicLoadingManifestTask',
                            'org.jenkinsci.gradle.plugins.testing.CopyTestPluginDependenciesTask',
                            'org.jenkinsci.gradle.plugins.testing.GenerateTestTask'
                        ) +
                        missingNormalization(
                            ['org.jenkinsci.gradle.plugins.accmod.CheckAccessModifierTask', 'compilationDirs', 'InputFiles'],
                            ['org.jenkinsci.gradle.plugins.jpi.LocalizerTask', 'sourceDirs', 'InputFiles'],
                            ['org.jenkinsci.gradle.plugins.jpi.deployment.CreateVersionlessLookupTask', 'allResolvedPlugins', 'InputFiles'],
                            ['org.jenkinsci.gradle.plugins.jpi.localization.LocalizationTask', 'localizerClasspath', 'InputFiles'],
                            ['org.jenkinsci.gradle.plugins.jpi.localization.LocalizationTask', 'sourceRoots', 'InputFiles'],
                            ['org.jenkinsci.gradle.plugins.jpi.server.GenerateHplTask', 'upstreamManifest', 'InputFiles'],
                            ['org.jenkinsci.gradle.plugins.jpi.server.InstallJenkinsServerPluginsTask', 'hpl', 'InputFile'],
                            ['org.jenkinsci.gradle.plugins.jpi.verification.CheckOverlappingSourcesTask', 'classesDirs', 'InputFiles'],
                            ['org.jenkinsci.gradle.plugins.manifest.GenerateJenkinsManifestTask', 'upstreamManifests', 'InputFiles'],
                            ['org.jenkinsci.gradle.plugins.manifest.GeneratePluginClassManifestTask', 'classesDirs', 'InputFiles'],
                            ['org.jenkinsci.gradle.plugins.manifest.GeneratePluginDependenciesManifestTask', 'pluginFiles', 'InputFiles'],
                            ['org.jenkinsci.gradle.plugins.manifest.GenerateSupportDynamicLoadingManifestTask', 'classesDirs', 'InputFiles'],
                            ['org.jenkinsci.gradle.plugins.testing.CopyTestPluginDependenciesTask', 'plugins', 'InputFiles'],
                            ['org.jenkinsci.gradle.plugins.testing.CopyTestPluginDependenciesTask', 'versionlessLookupFile', 'InputFile']
                        )
                    )
                }
            }
        }
    }
}
