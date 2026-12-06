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

package org.gradle.integtests.composite

import spock.lang.Issue

class CompositeBuildTaskExcludeIntegrationTest extends AbstractCompositeBuildTaskExecutionIntegrationTest {

    def setup() {
        createDirs("sub", "included", "included/sub")
        settingsFile << """
            rootProject.name = 'root'
            include('sub')
            includeBuild('included')
        """
        file('included/settings.gradle') << """
            include('sub')
        """
        buildFile << """
            def test = tasks.register('test') {
                doLast {
                     println 'test executed'
                }
            }

            tasks.register('build') {
                doLast {
                     println 'build executed'
                }
                dependsOn test
                dependsOn gradle.includedBuild('included').task(':build')
            }
        """
        buildFile("sub/build.gradle", """
            def subTest = tasks.register('test') {
                doLast {
                     println 'sub test executed'
                }
            }

            tasks.register('build') {
                doLast {
                    println 'sub build executed'
                }
                dependsOn subTest
                dependsOn gradle.includedBuild('included').task(':sub:build')
            }
        """)
        file('included/build.gradle') << """
            def test = tasks.register('test') {
                doLast {
                     println 'included test executed'
                }
            }

            tasks.register('build') {
                doLast {
                     println 'included build executed'
                }
                dependsOn test
            }
        """
        buildFile("included/sub/build.gradle", """
            def subTest = tasks.register('test') {
                doLast {
                     println 'included sub test executed'
                }
            }
            tasks.register('build') {
                doLast {
                     println 'included sub build executed'
                }
                dependsOn subTest
            }
        """)
    }

    def "can exclude tasks from an included build"() {
        expect:
        2.times {
            succeeds("build", "-x", ":included:sub:test")
            result.assertTasksScheduled(":test", ":build", ":sub:test", ":sub:build", ":included:test", ":included:build", ":included:sub:build")
            result.assertTasksNotScheduled(":included:sub:test")
        }
        2.times {
            succeeds("build", "-x", "included:sub:test")
            result.assertTasksScheduled(":test", ":build", ":sub:test", ":sub:build", ":included:test", ":included:build", ":included:sub:build")
            result.assertTasksNotScheduled(":included:sub:test")
        }
    }

    def "can exclude tasks using pattern matching"() {
        expect:
        2.times {
            succeeds("build", "-x", ":included:sub:te")
            result.assertTasksScheduled(":test", ":build", ":sub:test", ":sub:build", ":included:test", ":included:build", ":included:sub:build")
            result.assertTasksNotScheduled(":included:sub:test")
        }
        2.times {
            succeeds("build", "-x", "i:s:te")
            result.assertTasksScheduled(":test", ":build", ":sub:test", ":sub:build", ":included:test", ":included:build", ":included:sub:build")
            result.assertTasksNotScheduled(":included:sub:test")
        }
    }

    def "excluding a task from a root project does not affect included task with same path"() {
        when:
        succeeds("build", "-x", ":sub:test")

        then:
        result.assertTasksScheduled(":test", ":build", ":sub:build", ":included:test", ":included:build", ":included:sub:test", ":included:sub:build")
        result.assertTasksNotScheduled(":sub:test")
    }

    def "cannot use unqualified task paths to exclude tasks from included build roots"() {
        when:
        run("build", "-x", "test")

        then:
        result.assertTasksScheduled(":build", ":sub:build", ":included:build", ":included:sub:build", ":included:test", ":included:sub:test")
        result.assertTasksNotScheduled(":test")
        result.assertTasksNotScheduled(":sub:test")
    }

    def "cannot use unqualified task paths to exclude tasks from included build subproject"() {
        when:
        run("build", "-x", "sub:test")

        then:
        result.assertTasksScheduled(":test", ":build", ":sub:build", ":included:test", ":included:build", ":included:sub:test", ":included:sub:build")
        result.assertTasksNotScheduled(":sub:test")
    }

    def "can exclude task from main build when root build uses project plugin from included build"() {
        setup:
        settingsFile << "includeBuild('build-logic')"
        def rootDir = file("build-logic")
        addPluginIncludedBuild(rootDir)
        buildFile.text = """
            plugins {
                id("test.plugin")
                id("java-library")
            }
        """

        expect:
        2.times {
            succeeds("assemble", "-x", "jar")
            result.assertTasksNotScheduled(":jar")
        }
    }

    def "can exclude task from main build when root build uses settings plugin from included build"() {
        setup:
        def rootDir = file("build-logic")
        addSettingsPluginIncludedBuild(rootDir)
        settingsFile.text = """
            pluginManagement {
                includeBuild("build-logic")
            }
            plugins {
                id("test.plugin")
            }
        """
        buildFile.text = """
            plugins {
                id("java-library")
            }
        """

        expect:
        2.times {
            succeeds("assemble", "-x", "jar")
            result.assertTasksNotScheduled(":jar")
        }
    }

    def "can exclude task from included build that produces a project plugin used from root build"() {
        setup:
        settingsFile << "includeBuild('build-logic')"
        def rootDir = file("build-logic")
        addPluginIncludedBuild(rootDir)
        buildFile.text = """
            plugins {
                id("test.plugin")
                id("java-library")
            }
        """

        expect:
        succeeds("greeting", ":build-logic:classes")
        2.times {
            succeeds("greeting", "-x", ":build-logic:classes")
            result.assertTasksNotScheduled(":build-logic:classes")
        }
    }

    def "can exclude task from included build that is a dependency of the root build and also produces a project plugin used from root build"() {
        setup:
        settingsFile << "includeBuild('build-logic')"
        def rootDir = file("build-logic")
        addPluginIncludedBuild(rootDir)
        buildFile.text = """
            plugins {
                id("test.plugin")
                id("java-library")
            }
            dependencies {
                implementation("lib:lib:1.0")
            }
        """

        expect:
        succeeds("greeting", ":build-logic:classes")
        2.times {
            succeeds("greeting", "-x", ":build-logic:jar")
            result.assertTasksNotScheduled(":build-logic:jar")
            result.assertTasksNotScheduled(":build-logic:compileJava")
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/40149")
    def "excluding a task of an included build does not skip requested root build tasks"() {
        given: "a composite build where the root project depends on a substituted included build project"
        createDirs("app", "lib-build")
        settingsFile << """
            includeBuild('lib-build')
            include 'app'
        """
        buildFile("app/build.gradle", """
            plugins {
                id 'java'
            }

            dependencies {
                implementation 'demo:lib:1.0'
            }
        """)
        file("app/src/main/java/demo/App.java") << """
            package demo;

            public class App {
                public static void main(String[] args) {
                    System.out.println(Lib.NAME);
                }
            }
        """
        file("lib-build/settings.gradle") << """
            include 'lib'
        """
        file("lib-build/lib/build.gradle") << """
            plugins {
                id 'java-library'
            }

            group = 'demo'
            version = '1.0'
        """
        file("lib-build/lib/src/main/java/demo/Lib.java") << """
            package demo;

            public class Lib {
                public static final String NAME = "lib";
            }
        """

        when: "the build runs once so the included build outputs exist"
        succeeds(":app:jar")

        then:
        file("app/build/libs/app.jar").assertExists()

        when: "the app output is removed and the included build task is excluded"
        file("app/build").deleteDir()
        succeeds(":app:jar", "-x", ":lib-build:lib:compileJava")

        then: "the requested root tasks run and only the excluded task is skipped"
        result.assertTasksScheduled(":app:compileJava", ":app:processResources", ":app:classes", ":app:jar")
        result.assertTasksNotScheduled(":lib-build:lib:compileJava")
        file("app/build/libs/app.jar").assertExists()
    }

    @Issue("https://github.com/gradle/gradle/issues/21708")
    def "can exclude task from included build that requires a project plugin from another build"() {
        setup:
        settingsFile << """
            includeBuild('build-logic')
            includeBuild('app')
        """
        def rootDir = file("build-logic")
        addPluginIncludedBuild(rootDir)
        file("app/build.gradle") << """
            plugins {
                id("test.plugin")
                id("java-library")
            }
        """

        expect:
        2.times {
            succeeds(":app:assemble", "-x", ":app:processResources")
            result.assertTasksNotScheduled(":app:processResources")
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/24341")
    def "can exclude task with included build that in turn includes a build for convention plugins"() {
        setup:
        file('included/settings.gradle').text = """
            pluginManagement {
                includeBuild('../conventions')
            }
            plugins {
                id 'script-plugin'
            }
            include('sub')
        """
        file('conventions/settings.gradle') << """
        """
        file('conventions/build.gradle') << """
            plugins {
                id 'groovy-gradle-plugin'
            }
        """
        file('conventions/src/main/groovy/script-plugin.settings.gradle') << """
        """

        expect:
        2.times {
            succeeds("build", "-x", "test")
            result.assertTasksNotScheduled(":test")
            result.assertTasksNotScheduled(":sub:test")
        }
    }
}
