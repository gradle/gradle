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

import org.gradle.internal.reflect.validation.ValidationMessageChecker

class NodePluginsSmokeTest extends AbstractPluginValidatingSmokeTest implements ValidationMessageChecker {
    @Override
    Map<String, Versions> getPluginsToValidate() {
        [
            // Grunt and Gulp plugins are not properly published on the plugin portal
            //'com.moowork.grunt': TestedVersions.node,
            //'com.moowork.gulp': TestedVersions.node,
            'com.moowork.node': TestedVersions.node,
            'com.github.node-gradle.node': TestedVersions.newNode
        ]
    }

    @Override
    void configureValidation(String testedPluginId, String version) {
        validatePlugins {
            if (testedPluginId == 'com.moowork.node') {
                onPlugin('com.moowork.node') {
                    failsWith(
                        tasksNotCacheableWithoutReason(
                            'com.moowork.gradle.grunt.GruntInstallTask',
                            'com.moowork.gradle.grunt.GruntTask',
                            'com.moowork.gradle.gulp.GulpInstallTask',
                            'com.moowork.gradle.gulp.GulpTask',
                            'com.moowork.gradle.node.npm.NpmInstallTask',
                            'com.moowork.gradle.node.npm.NpmSetupTask',
                            'com.moowork.gradle.node.npm.NpmTask',
                            'com.moowork.gradle.node.task.NodeTask',
                            'com.moowork.gradle.node.task.SetupTask',
                            'com.moowork.gradle.node.yarn.YarnInstallTask',
                            'com.moowork.gradle.node.yarn.YarnSetupTask',
                            'com.moowork.gradle.node.yarn.YarnTask'
                        ) + [
                            Tuple2.tuple(missingAnnotationMessage { type('com.moowork.gradle.node.npm.NpmSetupTask').property('args').missingInputOrOutput().includeLink() }, "error"),
                            Tuple2.tuple(methodShouldNotBeAnnotatedMessage {type('com.moowork.gradle.node.npm.NpmSetupTask').kind('setter').method('setArgs').annotation('Internal').includeLink()}, "error"),
                            Tuple2.tuple(missingAnnotationMessage { type('com.moowork.gradle.node.yarn.YarnSetupTask').property('args').missingInputOrOutput().includeLink() }, "error")
                        ]
                    )
                }
            } else {
                onPlugin('com.github.node-gradle.node') {
                    failsWith(
                        tasksNotCacheableWithoutReason(
                            'com.github.gradle.node.npm.task.NpmInstallTask',
                            'com.github.gradle.node.npm.task.NpmSetupTask',
                            'com.github.gradle.node.npm.task.NpmTask',
                            'com.github.gradle.node.npm.task.NpxTask',
                            'com.github.gradle.node.pnpm.task.PnpmInstallTask',
                            'com.github.gradle.node.pnpm.task.PnpmSetupTask',
                            'com.github.gradle.node.pnpm.task.PnpmTask',
                            'com.github.gradle.node.task.BaseTask',
                            'com.github.gradle.node.task.NodeSetupTask',
                            'com.github.gradle.node.task.NodeTask',
                            'com.github.gradle.node.yarn.task.YarnInstallTask',
                            'com.github.gradle.node.yarn.task.YarnSetupTask',
                            'com.github.gradle.node.yarn.task.YarnTask'
                        ) +
                        missingNormalization(
                            ['com.github.gradle.node.task.NodeSetupTask', 'nodeArchiveFile', 'InputFile']
                        )
                    )
                }
            }
        }
    }
}
