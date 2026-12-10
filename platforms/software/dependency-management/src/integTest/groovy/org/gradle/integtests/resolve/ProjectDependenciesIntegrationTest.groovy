/*
 * Copyright 2013 the original author or authors.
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

import org.gradle.integtests.fixtures.AbstractDependencyResolutionTest
import org.gradle.integtests.fixtures.extensions.FluidDependenciesResolveTest
import spock.lang.Issue

@FluidDependenciesResolveTest
class ProjectDependenciesIntegrationTest extends AbstractDependencyResolutionTest {

    @Issue("GRADLE-2477") //this is a feature on its own but also covers one of the reported issues
    def "resolving project dependency triggers configuration of the target project"() {
        settingsFile << "include 'impl'"
        buildFile << """
            apply plugin: 'java'
            dependencies {
                implementation project(":impl")
            }
            repositories {
                //resolving project must declare the repo
                maven { url = '${mavenRepo.uri}' }
            }
            println "Resolved at configuration time: " + configurations.runtimeClasspath.files*.name
        """

        mavenRepo.module("org", "foo").publish()
        file("impl/build.gradle") << """
            apply plugin: 'java'
            dependencies {
                implementation "org:foo:1.0"
            }
        """

        when:
        succeeds()

        then:
        outputContains "Resolved at configuration time: [impl.jar, foo-1.0.jar]"
    }

    def "configuring project dependencies by map is validated for #description"() {
        given:
        settingsFile("include 'impl'")
        buildFile("""
            configurations {
                def deps = dependencyScope('deps')
                resolvable('conf') {
                    extendsFrom(deps)
                }
            }

            dependencies {
                deps($declaration)
            }
        """)
        buildFile("impl/build.gradle", """
            configurations.create('conf')
        """)

        when:
        if (expectedFailure) {
            runAndFail("dependencies")
        } else {
            succeeds("dependencies")
        }

        then:
        if (expectedFailure) {
            failureHasCause(expectedFailure)
        }

       where:
       description              || declaration                                                      || expectedFailure
       "extraKey"               || 'project(path: ":impl", configuration: ":conf", foo: "bar")'     || "Could not set unknown property 'foo' for "
       "missingConfiguration"   || 'project(path: ":impl")'                                         || null
       "missingPath"            || 'project(paths: ":impl", configuration: ":conf")'                || "Required keys [path] are missing from map"
    }

    @Issue("https://github.com/gradle/gradle/issues/34692")
    def "throws UnknownProjectException when creating project dependency from map with unknown project"() {
        buildFile("""
            configurations.dependencyScope("deps")
            dependencies {
                try {
                    deps(project(path: "unknown"))
                } catch (Exception e) {
                    assert e instanceof UnknownProjectException
                    throw e
                }
            }
        """)

        when:
        fails("help")

        then:
        failureCauseContains("Project with path ':unknown' could not be found.")
    }

    def "suggests close project paths for unknown project dependency"() {
        createDirs("sub")
        settingsFile << "include 'sub'"
        buildFile("""
            configurations.dependencyScope("deps")
            dependencies {
                deps(project(":sbu"))
            }
        """)

        when:
        fails("help")

        then:
        failureCauseContains("Project with path ':sbu' could not be found. Some candidates are: ':sub'.")
        failure.assertHasErrorOutput("Project not found")
    }

    def "does not suggest projects from other builds for unknown project dependency"() {
        createDirs("x/core")
        settingsFile << "includeBuild 'x'"
        file("x/settings.gradle") << "include 'core'"
        buildFile("""
            configurations.dependencyScope("deps")
            dependencies {
                deps(project(":core"))
            }
        """)

        when:
        fails("help")

        then:
        failureCauseContains("Project with path ':core' could not be found.")
        failure.assertNotOutput("Some candidates are")
    }

    def "suggests build-relative project paths for unknown project dependency in included build"() {
        createDirs("lib/core")
        settingsFile << "includeBuild 'lib'"
        file("lib/settings.gradle") << "include 'core'"
        file("lib/build.gradle") << """
            configurations.dependencyScope("deps")
            dependencies {
                deps(project(":cor"))
            }
        """

        when:
        fails(":lib:help")

        then:
        failureCauseContains("Project with path ':cor' could not be found in build ':lib'. Some candidates are: ':core'.")
        failure.assertHasErrorOutput("Project not found")
    }

    def "can declare project dependency using project path string"() {
        settingsFile << "include 'sub'"
        file("sub/build.gradle") << """
            apply plugin: 'java-library'
        """
        buildFile << """
            apply plugin: 'java-library'
            dependencies {
                implementation project(':sub')
            }
        """

        expect:
        succeeds 'dependencies', '--configuration', 'compileClasspath'
        outputContains "project ':sub'"
    }

    def "can declare project dependency on root project using project path string"() {
        settingsFile << """
            rootProject.name = 'root'
            include 'sub'
        """
        file("sub/build.gradle") << """
            apply plugin: 'java-library'
            dependencies {
                implementation project(':')
            }
        """
        buildFile << """
            apply plugin: 'java-library'
        """

        expect:
        succeeds 'sub:dependencies', '--configuration', 'compileClasspath'
        outputContains "root project 'root'"
    }

    def "can add constraint on root project"() {
        given:
        mavenRepo.module("org", "foo").publish()
        buildFile << """
            configurations {
                dependencyScope("deps")
                resolvable("res")  {
                    extendsFrom(deps)
                    attributes {
                        attribute(Category.CATEGORY_ATTRIBUTE, named(Category, "foo"))
                    }
                }
                consumable("cons") {
                    attributes {
                        attribute(Category.CATEGORY_ATTRIBUTE, named(Category, "foo"))
                    }
                }
            }

            ${mavenTestRepository()}

            dependencies {
                deps "org:foo:1.0"
                deps project(":")
                constraints {
                    deps project(":")
                }
            }

            task resolve {
                def files = configurations.res
                doLast {
                    println files*.name
                }
            }
        """

        expect:
        succeeds("resolve")
        outputContains("[foo-1.0.jar]")
    }
}
