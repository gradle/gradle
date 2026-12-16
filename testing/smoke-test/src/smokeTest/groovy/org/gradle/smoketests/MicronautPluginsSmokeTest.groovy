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
import spock.lang.IgnoreIf

import java.time.LocalDate

@Requires(JdkVersionTestPreconditions.Jdk25OrLater)
@IgnoreIf(
    reason = "Fails until a Micronaut plugin release includes https://github.com/micronaut-projects/micronaut-gradle-plugin/pull/1264",
    value = { LocalDate.now().isBefore(LocalDate.of(2027, 3, 1)) }
)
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
    String getSubprojectExtensionAccess(String testedPluginId, String version) {
        "micronaut {}"
    }

    @Override
    List<String> getSubprojectExtensionDeprecations(String testedPluginId, String version) {
        [
            parentMethodInvocationDeprecation('micronaut'),
            "Using a Project object as a dependency notation has been deprecated. This will fail with an error in Gradle 10. Please use the project(String) method on DependencyHandler or the createProjectDependency(String) method on DependencyFactory instead. Consult the upgrading guide for further information: ${DOCS.getDocumentationFor("upgrading_version_9", "dependency_project_notation")}".toString(),
            "Using types related to file generation tasks of IDE plugins (org.gradle.plugins.ide.api.PropertiesFileContentMerger.withProperties). This behavior has been deprecated. This is scheduled to be removed in Gradle 10. Consult the upgrading guide for further information: ${DOCS.getDocumentationFor("upgrading_version_9", "ide_task_deprecation")}".toString()
        ]
    }
}
