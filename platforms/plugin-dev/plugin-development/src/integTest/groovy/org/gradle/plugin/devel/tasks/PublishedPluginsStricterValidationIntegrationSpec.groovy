/*
 * Copyright 2025 the original author or authors.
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

package org.gradle.plugin.devel.tasks

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.internal.reflect.validation.ValidationMessageChecker

class PublishedPluginsStricterValidationIntegrationSpec extends AbstractIntegrationSpec implements ValidationMessageChecker, ValidatePluginsTrait {

    def "adding a publishing plugin enables stricter validation (#publishingPlugin)"() {
        given:
        buildFile """
            tasks.register("printStricterValidation") {
                def stricterValidation = tasks.validatePlugins.enableStricterValidation
                doLast {
                    println("stricter validation: " + stricterValidation.get())
                }
            }
        """

        when:
        succeeds "printStricterValidation"

        then:
        outputContains("stricter validation: false")

        when:
        buildFile.text = """
        plugins {
            $publishingPlugin
        }
        ${buildFile.text}
        """
        succeeds "printStricterValidation"

        then:
        outputContains("stricter validation: true")

        where:
        publishingPlugin                                  | _
        "id('maven-publish')"                             | _
        "id('ivy-publish')"                               | _
        "id('com.gradle.plugin-publish') version '2.0.0'" | _
    }
}
