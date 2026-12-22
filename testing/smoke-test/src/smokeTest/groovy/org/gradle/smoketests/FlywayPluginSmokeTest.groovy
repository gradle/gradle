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


@Requires(JdkVersionTestPreconditions.Jdk17OrLater)
class FlywayPluginSmokeTest extends AbstractPluginValidatingSmokeTest {
    @Override
    Map<String, Versions> getPluginsToValidate() {
        [
            'org.flywaydb.flyway': TestedVersions.flyway
        ]
    }

    @Override
    void configureValidation(String testedPluginId, String version) {
        validatePlugins {
            onPlugin('org.flywaydb.flyway') {
                failsWith(
                    tasksNotCacheableWithoutReason(
                        'org.flywaydb.gradle.task.AbstractFlywayTask',
                        'org.flywaydb.gradle.task.FlywayBaselineTask',
                        'org.flywaydb.gradle.task.FlywayCleanTask',
                        'org.flywaydb.gradle.task.FlywayInfoTask',
                        'org.flywaydb.gradle.task.FlywayMigrateTask',
                        'org.flywaydb.gradle.task.FlywayRepairTask',
                        'org.flywaydb.gradle.task.FlywayUndoTask',
                        'org.flywaydb.gradle.task.FlywayValidateTask'
                    )
                )
            }
        }
    }
}
