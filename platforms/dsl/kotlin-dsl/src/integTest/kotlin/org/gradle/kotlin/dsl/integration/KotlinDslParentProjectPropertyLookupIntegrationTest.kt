/*
 * Copyright 2026 the original author or authors.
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

package org.gradle.kotlin.dsl.integration

import org.gradle.kotlin.dsl.fixtures.AbstractKotlinIntegrationTest
import org.gradle.util.GradleVersion
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test


/**
 * Verifies that a `val ... by project` delegated property in a child project
 * resolves from the child project only.
 *
 * @see org.gradle.kotlin.dsl.PropertyDelegate
 */
class KotlinDslParentProjectPropertyLookupIntegrationTest : AbstractKotlinIntegrationTest() {

    @BeforeEach
    fun setUpProjects() {
        withSettings(
            """
            rootProject.name = "root"
            include("a")
            """
        )
        withBuildScript(
            """
            extra["foo"] = "from-root"
            """
        )
    }

    @Test
    fun `nullable val by project yields null for a property declared only in the parent`() {
        withFile(
            "a/build.gradle.kts",
            """
            @file:Suppress("DEPRECATION")

            val foo: String? by project

            println("foo=" + foo)
            """
        )
        expectDelegateSyntaxDeprecation("Type? by project", "project.findProperty(name)")

        val result = build("help")

        assertThat(result.output, containsString("foo=null"))
    }

    @Test
    fun `non-null val by project fails for a property declared only in the parent`() {
        withFile(
            "a/build.gradle.kts",
            """
            @file:Suppress("DEPRECATION")

            val foo: String by project

            println("foo=" + foo)
            """
        )
        expectDelegateSyntaxDeprecation("Type by project", "project.property(name)")

        val failure = buildAndFail("help")

        failure.assertHasErrorOutput("Cannot get non-null property 'foo' on project ':a' as it does not exist")
    }

    private
    fun expectDelegateSyntaxDeprecation(syntax: String, replacement: String) {
        executer.expectDocumentedDeprecationWarning(
            "The 'val name: $syntax' property delegate syntax has been deprecated. " +
                "This is scheduled to be removed in Gradle 10. " +
                "Use 'val property = $replacement' instead. " +
                "Consult the upgrading guide for further information: " +
                "https://docs.gradle.org/${GradleVersion.current().version}/userguide/upgrading_version_9.html#kotlin_dsl_delegated_properties"
        )
    }
}
