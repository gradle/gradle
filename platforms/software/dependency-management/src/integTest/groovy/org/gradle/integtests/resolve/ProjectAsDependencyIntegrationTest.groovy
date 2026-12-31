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

package org.gradle.integtests.resolve

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

/**
 * Tests {@link org.gradle.api.Project#asDependency()}, which turns a {@code Project}
 * into a {@link org.gradle.api.artifacts.ProjectDependency} on that project.
 */
class ProjectAsDependencyIntegrationTest extends AbstractIntegrationSpec {

    def "asDependency() creates a dependency on the project without deprecation"() {
        given:
        settingsFile "include 'sub'"
        buildFile "sub/build.gradle", """
            plugins { id 'java-library' }
        """
        buildFile """
            plugins { id 'java-library' }
            def sub = project(':sub')
            dependencies {
                implementation sub.asDependency()
            }
        """

        expect:
        succeeds("dependencies")
    }

    def "asDependency() on the current project creates a self dependency"() {
        given:
        buildFile """
            plugins { id 'java-library' }
            dependencies {
                implementation project.asDependency()
            }
            tasks.register("printPath") {
                def path = configurations.implementation.dependencies.find { true }.path
                doLast {
                    println "dependency path: " + path
                }
            }
        """

        expect:
        succeeds("printPath")
        outputContains("dependency path: :")
    }

    def "subprojects iteration can use asDependency() to aggregate artifacts"() {
        given:
        settingsFile "include 'a', 'b'"
        ['a', 'b'].each { name ->
            buildFile "${name}/build.gradle", """
                plugins { id 'java-library' }
            """
            javaFile "${name}/src/main/java/${name}/Lib.java", """
                package ${name};
                public class Lib {}
            """
        }
        buildFile """
            plugins { id 'java-library' }

            subprojects { sub ->
                rootProject.dependencies.add("implementation", sub.asDependency())
            }

            tasks.register("resolve") {
                def files = configurations.runtimeClasspath.files
                doLast {
                    println "resolved: " + files*.name
                }
            }
        """

        expect:
        succeeds("resolve")
        outputContains("a.jar")
        outputContains("b.jar")
    }

    def "asDependency() resolves equivalently to project(path) notation"() {
        given:
        settingsFile "include 'sub'"
        buildFile "sub/build.gradle", """
            plugins { id 'java-library' }
        """
        javaFile "sub/src/main/java/sub/Lib.java", """
            package sub;
            public class Lib {}
        """
        buildFile """
            plugins { id 'java-library' }
            def sub = project(':sub')
            dependencies {
                implementation sub.asDependency()
            }
            tasks.register("resolve") {
                def files = configurations.runtimeClasspath.files
                doLast {
                    println "resolved: " + files*.name
                }
            }
        """

        expect:
        succeeds("resolve")
        outputContains("sub.jar")
    }
}
