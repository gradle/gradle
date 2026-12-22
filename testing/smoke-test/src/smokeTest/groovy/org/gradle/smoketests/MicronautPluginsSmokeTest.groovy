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


@Requires(JdkVersionTestPreconditions.Jdk25OrLater)
class MicronautPluginsSmokeTest extends AbstractPluginValidatingSmokeTest {
    @Override
    String getBuildScriptConfigurationForValidation() {
        """
            micronaut {
                version '${TestedVersions.micronaut}'
           }

           pluginManager.withPlugin('io.micronaut.application') {

               ${mavenCentralRepository()}

               application {
                   mainClass = 'dummy'
               }
           }
        """
    }

    @Override
    Map<String, Versions> getPluginsToValidate() {
        [
            "io.micronaut.library": Versions.of(TestedVersions.micronaut),
            "io.micronaut.application": Versions.of(TestedVersions.micronaut),
        ]
    }

    @Override
    void configureValidation(String testedPluginId, String version) {
        validatePlugins {
            if (testedPluginId == 'io.micronaut.application') {
                onPlugin('com.bmuschko.gradle.docker.DockerRemoteApiPlugin') {
                    failsWith(
                        tasksNotCacheableWithoutReason(
                            'com.bmuschko.gradle.docker.tasks.AbstractDockerRemoteApiTask',
                            'com.bmuschko.gradle.docker.tasks.DockerInfo',
                            'com.bmuschko.gradle.docker.tasks.DockerOperation',
                            'com.bmuschko.gradle.docker.tasks.DockerVersion',
                            'com.bmuschko.gradle.docker.tasks.container.DockerCopyFileFromContainer',
                            'com.bmuschko.gradle.docker.tasks.container.DockerCopyFileToContainer',
                            'com.bmuschko.gradle.docker.tasks.container.DockerCreateContainer',
                            'com.bmuschko.gradle.docker.tasks.container.DockerExecContainer',
                            'com.bmuschko.gradle.docker.tasks.container.DockerExistingContainer',
                            'com.bmuschko.gradle.docker.tasks.container.DockerInspectContainer',
                            'com.bmuschko.gradle.docker.tasks.container.DockerInspectExecContainer',
                            'com.bmuschko.gradle.docker.tasks.container.DockerKillContainer',
                            'com.bmuschko.gradle.docker.tasks.container.DockerLogsContainer',
                            'com.bmuschko.gradle.docker.tasks.container.DockerRemoveContainer',
                            'com.bmuschko.gradle.docker.tasks.container.DockerRenameContainer',
                            'com.bmuschko.gradle.docker.tasks.container.DockerRestartContainer',
                            'com.bmuschko.gradle.docker.tasks.container.DockerStartContainer',
                            'com.bmuschko.gradle.docker.tasks.container.DockerStopContainer',
                            'com.bmuschko.gradle.docker.tasks.container.DockerWaitContainer',
                            'com.bmuschko.gradle.docker.tasks.image.DockerBuildImage',
                            'com.bmuschko.gradle.docker.tasks.image.DockerCommitImage',
                            'com.bmuschko.gradle.docker.tasks.image.DockerExistingImage',
                            'com.bmuschko.gradle.docker.tasks.image.DockerInspectImage',
                            'com.bmuschko.gradle.docker.tasks.image.DockerListImages',
                            'com.bmuschko.gradle.docker.tasks.image.DockerLoadImage',
                            'com.bmuschko.gradle.docker.tasks.image.DockerPullImage',
                            'com.bmuschko.gradle.docker.tasks.image.DockerPushImage',
                            'com.bmuschko.gradle.docker.tasks.image.DockerRemoveImage',
                            'com.bmuschko.gradle.docker.tasks.image.DockerSaveImage',
                            'com.bmuschko.gradle.docker.tasks.image.DockerTagImage',
                            'com.bmuschko.gradle.docker.tasks.network.DockerCreateNetwork',
                            'com.bmuschko.gradle.docker.tasks.network.DockerExistingNetwork',
                            'com.bmuschko.gradle.docker.tasks.network.DockerInspectNetwork',
                            'com.bmuschko.gradle.docker.tasks.network.DockerRemoveNetwork'
                        ) +
                        missingNormalization(
                            ['com.bmuschko.gradle.docker.tasks.container.DockerCopyFileToContainer', 'tarFile', 'InputFile'],
                            ['com.bmuschko.gradle.docker.tasks.image.DockerLoadImage', 'imageFile', 'InputFile']
                        )
                    )
                }
            }
            [
                'com.diffplug.gradle.eclipse.apt.AptEclipsePlugin',
                'com.diffplug.gradle.eclipse.apt.AptPlugin'
            ].each { pluginId ->
                onPlugin(pluginId) {
                    failsWith(
                        tasksNotCacheableWithoutReason(
                            'com.diffplug.gradle.CmdLineTask',
                            'com.diffplug.gradle.eclipse.apt.GenerateEclipseFactorypath',
                            'com.diffplug.gradle.eclipse.apt.GenerateEclipseJdtApt',
                            'com.diffplug.gradle.eclipserunner.EquinoxLaunchSetupTask',
                            'com.diffplug.gradle.eclipserunner.EquinoxLaunchTask',
                            'com.diffplug.gradle.pde.CopyJarsUsingProductFile',
                            'com.diffplug.gradle.pde.PdeAntBuildTask',
                            'com.diffplug.gradle.pde.PdeBuildTask'
                        ) +
                        missingNormalization(
                            ['com.diffplug.gradle.eclipserunner.EquinoxLaunchTask', 'installDir', 'InputDirectory']
                        )
                    )
                }
            }
            if (testedPluginId == 'io.micronaut.application') {
                onPlugin('io.micronaut.gradle.docker.MicronautDockerPlugin') {
                    failsWith(
                        tasksNotCacheableWithoutReason(
                            'io.micronaut.gradle.docker.MicronautDockerfile',
                            'io.micronaut.gradle.docker.NativeImageDockerfile',
                            'io.micronaut.gradle.docker.tasks.PrepareDockerContext'
                        ) +
                        missingNormalization(
                            ['io.micronaut.gradle.docker.NativeImageDockerfile', 'nativeImageOptions.configurationFileDirectories', 'InputFiles'],
                            ['io.micronaut.gradle.docker.tasks.PrepareDockerContext', 'inputDirectories', 'InputFiles']
                        )
                    )
                }
            }
            onPlugin('org.graalvm.buildtools.gradle.NativeImagePlugin$Inject_') {
                failsWith(
                    tasksNotCacheableWithoutReason(
                        'org.graalvm.buildtools.gradle.tasks.BuildNativeImageTask',
                        'org.graalvm.buildtools.gradle.tasks.CollectReachabilityMetadata',
                        'org.graalvm.buildtools.gradle.tasks.GenerateDynamicAccessMetadata',
                        'org.graalvm.buildtools.gradle.tasks.ListLibrariesMissingMetadata',
                        'org.graalvm.buildtools.gradle.tasks.MetadataCopyTask',
                        'org.graalvm.buildtools.gradle.tasks.NativeRunTask'
                    ) +
                    transformActionsNotCacheableWithoutReason(
                        'org.graalvm.buildtools.gradle.tasks.scanner.JarAnalyzerTransform'
                    ) +
                    missingNormalization(
                        ['org.graalvm.buildtools.gradle.tasks.BuildNativeImageTask', 'classpathJar', 'InputFile'],
                        ['org.graalvm.buildtools.gradle.tasks.BuildNativeImageTask', 'compileOptions.configurationFileDirectories', 'InputFiles'],
                        ['org.graalvm.buildtools.gradle.tasks.BuildNativeImageTask', 'testListDirectory', 'InputDirectory'],
                        ['org.graalvm.buildtools.gradle.tasks.NativeRunTask', 'image', 'InputFile'],
                        ['org.graalvm.buildtools.gradle.tasks.scanner.JarAnalyzerTransform', 'inputArtifact', 'InputArtifact']
                    )
                )
            }
        }
    }
}
