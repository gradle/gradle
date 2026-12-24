/*
 * Copyright 2020 the original author or authors.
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

package org.gradle.integtests.resolve.catalog

import org.gradle.api.internal.DocumentationRegistry
import org.gradle.api.problems.Severity
import org.gradle.integtests.fixtures.AbstractHttpDependencyResolutionTest
import org.gradle.integtests.fixtures.BuildOperationsFixture
import org.jspecify.annotations.Nullable

abstract class AbstractVersionCatalogIntegrationTest extends AbstractHttpDependencyResolutionTest {

    final BuildOperationsFixture operations = new BuildOperationsFixture(executer, testDirectoryProvider)

    def setup() {
        settingsFile << """
            rootProject.name = 'test'
            dependencyResolutionManagement {
                repositories {
                    maven {
                        url = "${mavenHttpRepo.uri}"
                    }
                }
            }
        """
        executer.withPluginRepositoryMirrorDisabled() // otherwise the plugin portal fixture doesn't work!
    }

    protected static final List<List<String>> INJECTION_PAYLOADS = [
        ['*/ { System.out.println(\\"BUG\\"); } /*', '*/'],
        ['\\\\u002a/ { System.out.println(\\"BUG\\"); } /\\\\u002a', '\\u'],
    ]

    protected boolean injectedCodeDidNotRun() {
        !(result.output + result.error).readLines().any { it.startsWith("BUG") }
    }

    protected static String docUrlFor(String section) {
        new DocumentationRegistry().getDocumentationFor("version_catalog_problems", section)
    }

    protected void verifyUnsupportedPluginVersionProblem(String displayName, @Nullable String context, String catalogName = "libs") {
        verifyAll(receivedProblem) {
            severity == Severity.ERROR
            fqid == 'Dependencies:Declaration:Unsupported plugin version notation in version catalog'
            contextualLabel == "In version catalog $catalogName, plugin 'greeter' declares version '$displayName', but plugins only support a required version"
            details == "Plugins are resolved using only a required version, so 'prefer', 'strictly' and 'reject' constraints are not supported." +
                (context == null ? "" : " The plugin is declared in $context.")
            definition.documentationLink.url == docUrlFor('unsupported_plugin_version_notation')
            solutions == [
                'Declare the plugin version using only a required version',
                'If the plugin references a version that libraries also use, reference a separate version that has only a required version',
            ]
        }
    }
}
