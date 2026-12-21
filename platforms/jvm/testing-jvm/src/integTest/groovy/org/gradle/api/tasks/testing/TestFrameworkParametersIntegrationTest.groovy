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

package org.gradle.api.tasks.testing

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture

class TestFrameworkParametersIntegrationTest extends AbstractIntegrationSpec {

    def "use block inside parameters selects the framework and configures its parameters object in the Groovy DSL"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('test', Test) {
                parameters.configure {
                    useJUnitPlatform {
                        includeTags.add('fast')
                    }
                }
                println("framework: " + testFramework.displayName)
                println("options eager: " + options.includeTags)
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("framework: JUnit Platform")
        outputContains("options eager: [fast]")
    }

    def "eager use block writes the parameters object of the framework"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('test', Test) {
                useJUnitPlatform {
                    includeTags('fast')
                }
                useTestNG {
                    includeGroups('g1')
                    suiteName = 'custom'
                }
                useJUnit {
                    includeCategories('c1')
                }
                println("junitPlatform lazy: " + parameters.options.junitPlatform.includeTags.get())
                println("testNG lazy: " + parameters.options.testNG.includeGroups.get() + " " + parameters.options.testNG.suiteName.get())
                println("junit lazy: " + parameters.options.junit.includeCategories.get())
                println("selected: " + testFramework.displayName)
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("junitPlatform lazy: [fast]")
        outputContains("testNG lazy: [g1] custom")
        outputContains("junit lazy: [c1]")
        outputContains("selected: JUnit")
    }

    def "the last use call decides, eager and lazy mixed"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('test', Test) {
                parameters.useTestNG()
                useJUnitPlatform()
                println("after eager JUnit Platform: " + testFramework.displayName)
                parameters.useTestNG()
                println("after lazy TestNG: " + testFramework.displayName)
                useJUnit()
                println("after eager JUnit: " + testFramework.displayName)
                parameters.configure { useJUnitPlatform() }
                println("after lazy JUnit Platform: " + testFramework.displayName)
                println("options type: " + options.getClass().simpleName)
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("after eager JUnit Platform: JUnit Platform")
        outputContains("after lazy TestNG: TestNG")
        outputContains("after eager JUnit: JUnit")
        outputContains("after lazy JUnit Platform: JUnit Platform")
        outputContains("options type: JUnitPlatformOptions_Decorated")
    }

    def "values of a framework are there again after a switch to another framework and back"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('test', Test) {
                useJUnitPlatform { includeTags('a') }
                useTestNG { includeGroups('b') }
                useJUnitPlatform()
                println("eager after switch back: " + options.includeTags)
                println("lazy after switch back: " + parameters.options.junitPlatform.includeTags.get())
                println("testNG kept: " + parameters.options.testNG.includeGroups.get())
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("eager after switch back: [a]")
        outputContains("lazy after switch back: [a]")
        outputContains("testNG kept: [b]")
    }

    def "options of a framework that is not selected configure and do not select"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('test', Test) {
                parameters.configure {
                    options.junitPlatform.includeTags.add('fast')
                    options.testNG.parallel = 'methods'
                    options {
                        junit { includeCategories.add('c1') }
                    }
                }
                println("selected: " + testFramework.displayName)
                println("junit eager: " + options.includeCategories)
                useJUnitPlatform()
                println("junitPlatform eager: " + options.includeTags)
                useTestNG()
                println("testNG eager: " + options.parallel)
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("selected: JUnit")
        outputContains("junit eager: [c1]")
        outputContains("junitPlatform eager: [fast]")
        outputContains("testNG eager: methods")
    }

    def "only the selected framework is an input"() {
        file("src/test/java/SomeTest.java") << """
            public class SomeTest {
                @org.junit.Test
                public void ok() {}
            }
        """
        file("src/test/java/Unused.java") << "public interface Unused {}"
        file("src/test/java/Other.java") << "public interface Other {}"
        buildFile """
            plugins { id 'java' }
            ${mavenCentralRepository()}
            dependencies { testImplementation 'junit:junit:4.13.2' }

            tasks.named('test', Test) {
                parameters.configure {
                    useJUnit()
                    options.junitPlatform.includeTags.add(providers.gradleProperty('tag').orElse('Unused'))
                    options.junit.excludeCategories.add(providers.gradleProperty('category').orElse('Unused'))
                }
            }
        """

        when:
        succeeds("test")

        then:
        executedAndNotSkipped(":test")

        when:
        succeeds("test", "-Ptag=other")

        then:
        skipped(":test")

        when:
        succeeds("test", "-Pcategory=Other")

        then:
        executedAndNotSkipped(":test")
    }

    def "test suites select the framework into parameters and keep values set before"() {
        buildFile """
            plugins { id 'java' }
            ${mavenCentralRepository()}

            tasks.named('test', Test) {
                parameters.options.junitPlatform.includeTags.add('early')
                parameters.options.testNG.includeGroups.add('early-group')
            }

            testing {
                suites {
                    test {
                        useJUnitJupiter()
                    }
                    integTest(JvmTestSuite) {
                        useTestNG()
                    }
                }
            }

            tasks.named('integTest', Test) {
                parameters.options.testNG.includeGroups.add('early-group')
            }

            tasks.register('show') {
                def test = tasks.named('test', Test).get()
                def integTest = tasks.named('integTest', Test).get()
                doLast {
                    println("test selected: " + test.parameters.testFrameworkProperty.get().displayName)
                    println("test options: " + test.options.includeTags)
                    println("integTest selected: " + integTest.parameters.testFrameworkProperty.get().displayName)
                    println("integTest options: " + integTest.options.includeGroups)
                }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("show")

        then:
        outputContains("test selected: JUnit Platform")
        outputContains("test options: [early]")
        outputContains("integTest selected: TestNG")
        outputContains("integTest options: [early-group]")
    }

    def "parameters use method on a task of a test suite"() {
        buildFile """
            plugins { id 'java' }
            ${mavenCentralRepository()}

            testing {
                suites {
                    test {
                        useTestNG()
                    }
                }
            }

            tasks.named('test', Test) {
                parameters.useJUnitPlatform { includeTags.add('lazy') }
                println("selected: " + testFramework.displayName)
                println("options: " + options.includeTags)
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("selected: JUnit Platform")
        outputContains("options: [lazy]")
    }

    def "framework selection through parameters is stored in the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        file("src/test/java/SomeTest.java") << """
            public class SomeTest {
                @org.junit.jupiter.api.Test
                @org.junit.jupiter.api.Tag("fast")
                public void fast() { System.out.println("ran fast"); }

                @org.junit.jupiter.api.Test
                @org.junit.jupiter.api.Tag("slow")
                public void slow() { System.out.println("ran slow"); }
            }
        """
        buildFile """
            plugins { id 'java' }
            ${mavenCentralRepository()}
            dependencies {
                testImplementation 'org.junit.jupiter:junit-jupiter:5.11.4'
                testRuntimeOnly 'org.junit.platform:junit-platform-launcher'
            }

            tasks.named('test', Test) {
                parameters.configure {
                    useJUnitPlatform { includeTags.add('fast') }
                    systemProperties.put('some.prop', 'value')
                    maxParallelForks = 2
                    testLogging { events.add(org.gradle.api.tasks.testing.logging.TestLogEvent.STANDARD_OUT) }
                }
            }
        """

        when:
        executer.withArgument("--configuration-cache")
        succeeds("test")

        then:
        configurationCache.assertStateStored()
        outputContains("ran fast")
        outputDoesNotContain("ran slow")

        when:
        executer.withArgument("--configuration-cache")
        succeeds("test", "--rerun-tasks")

        then:
        configurationCache.assertStateLoaded()
        outputContains("ran fast")
        outputDoesNotContain("ran slow")
    }
}
