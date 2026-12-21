/*
 * Copyright 2015 the original author or authors.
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
package org.gradle.plugins.ide.eclipse

import org.gradle.integtests.fixtures.TestResources
import org.junit.Rule
import org.junit.Test
import org.gradle.integtests.fixtures.modes.ToBeFixedForIsolatedProjects

class EclipseDependencySubstitutionIntegrationTest extends AbstractEclipseIntegrationTest {
    @Rule
    public final TestResources testResources = new TestResources(testDirectoryProvider)

    @ToBeFixedForIsolatedProjects(because = "Eclipse plugin uses allprojects/subprojects")
    @Test
    void "external dependency substituted with project dependency"() {
        createDirs("project1", "project2")
        expectTaskDeprecations("eclipse", "eclipseClasspath", "eclipseJdt", "eclipseProject")
        runEclipseTask("include 'project1', 'project2'", """
            allprojects {
                apply plugin: "java"
                apply plugin: "eclipse"
            }

            project(":project2") {
                dependencies {
                    implementation("junit:junit:4.13.2")
                }

                configurations.all {
                    resolutionStrategy.dependencySubstitution {
                        substitute module("junit:junit:4.13.2") using project(":project1")
                    }
                }
            }
        """)

        def classpath = classpath("project2")
        assert classpath.projects.collect { it.name } == ["project1"]
        assert classpath.libs == []
    }

    @ToBeFixedForIsolatedProjects(because = "Eclipse plugin uses allprojects/subprojects")
    @Test
    void "transitive external dependency substituted with project dependency"() {
        mavenRepo.module("org.gradle", "module1").dependsOnModules("module2").publish()
        mavenRepo.module("org.gradle", "module2").publish()

        createDirs("project1", "project2")
        expectTaskDeprecations("eclipse", "eclipseClasspath", "eclipseJdt", "eclipseProject")
        runEclipseTask("include 'project1', 'project2'", """
            allprojects {
                apply plugin: "java"
                apply plugin: "eclipse"
            }

            project(":project2") {
                repositories {
                    maven { url = "${mavenRepo.uri}" }
                }

                dependencies {
                    implementation "org.gradle:module1:1.0"
                }

                configurations.all {
                    resolutionStrategy.dependencySubstitution {
                        substitute module("org.gradle:module2:1.0") using project(":project1")
                    }
                }
            }
        """)

        def classpath = classpath("project2")
        assert classpath.libs*.jarName == ["module1-1.0.jar"]
        assert classpath.projects.collect { it.name } == ["project1"]
    }


    @ToBeFixedForIsolatedProjects(because = "Eclipse plugin uses allprojects/subprojects")
    @Test
    void "project dependency substituted with external dependency"() {
        createDirs("project1", "project2")
        expectTaskDeprecations("eclipse", "eclipseClasspath", "eclipseJdt", "eclipseProject")
        runEclipseTask("include 'project1', 'project2'", """
             allprojects {
                apply plugin: "java"
                apply plugin: "eclipse"
            }

            project(":project2") {
                ${mavenCentralRepository()}

                dependencies {
                    implementation project(":project1")
                }

                configurations.all {
                    resolutionStrategy.dependencySubstitution {
                        substitute project(":project1") using module("junit:junit:4.13.2")
                    }
                }
            }
        """)

        def classpath = classpath("project2")
        assert classpath.projects == []
        assert classpath.libs*.jarName == ["junit-4.13.2.jar", "hamcrest-core-1.3.jar"]
    }
}
