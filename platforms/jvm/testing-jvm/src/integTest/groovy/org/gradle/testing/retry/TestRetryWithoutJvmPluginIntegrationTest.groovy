/*
 * Copyright 2010 the original author or authors.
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

package org.gradle.testing.retry

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

class TestRetryWithoutJvmPluginIntegrationTest extends AbstractIntegrationSpec {

    def "test task runs in a project that does not apply the test suite plugin"() {
        given:
        buildFile << """
            plugins {
                id("java-base")
            }

            ${mavenCentralRepository()}

            sourceSets {
                custom
            }

            dependencies {
                customImplementation("junit:junit:4.13.2")
            }

            tasks.register("customTest", Test) {
                testClassesDirs = sourceSets.custom.output.classesDirs
                classpath = sourceSets.custom.runtimeClasspath
            }
        """
        file("src/custom/java/acme/SomeTest.java") << """
            package acme;

            public class SomeTest {
                @org.junit.Test
                public void passes() {
                }
            }
        """

        expect:
        succeeds("customTest")
    }
}
