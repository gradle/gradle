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

import org.gradle.api.internal.tasks.testing.JvmTestExecutionSpec
import org.gradle.api.internal.tasks.testing.TestExecuter
import org.gradle.api.internal.tasks.testing.TestResultProcessor
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.RepoScriptBlockUtil

/**
 * SPIKE: built-in test retry and the shadowing of the external org.gradle.test-retry plugin classes.
 */
class BuiltInTestRetryIntegrationTest extends AbstractIntegrationSpec {

    static final String TEST_RETRY_PLUGIN_VERSION = "1.6.5"
    static final String PLUGIN_DEPRECATION = "Applying the 'org.gradle.test-retry' plugin has been deprecated. " +
        "This is scheduled to be removed in Gradle 11. " +
        "Test retry is now built into Gradle. Remove the plugin and keep the 'retry { }' configuration of your Test tasks."

    def setup() {
        file("src/test/java/org/acme/AcmeTest.java") << """
            package org.acme;

            import org.junit.jupiter.api.Test;
            import org.junit.jupiter.api.Assumptions;
            import java.nio.file.*;

            class AcmeTest {
                private static void record(String name) throws Exception {
                    Files.write(Paths.get("attempts-" + name + ".txt"), "x".getBytes(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                }

                @Test
                void successful() throws Exception {
                    record("successful");
                }

                @Test
                void flaky() throws Exception {
                    record("flaky");
                    if (Files.size(Paths.get("attempts-flaky.txt")) < 2) {
                        throw new RuntimeException("fail me!");
                    }
                }

                @Test
                void failing() throws Exception {
                    record("failing");
                    if (Boolean.getBoolean("failAlways")) {
                        throw new RuntimeException("always failing");
                    }
                }

                @Test
                void skipped() throws Exception {
                    record("skipped");
                    Assumptions.assumeTrue(false);
                }
            }
        """
    }

    private String javaProject(String plugins = "") {
        """
            plugins {
                id 'java'
                $plugins
            }
            ${mavenCentralRepository()}
            testing.suites.test.useJUnitJupiter()
            tasks.test {
                def projectDir = layout.projectDirectory
                doFirst {
                    projectDir.asFile.listFiles().findAll { it.name.startsWith("attempts-") }.each { it.delete() }
                }
            }
        """
    }

    private int attempts(String name) {
        def f = file("attempts-${name}.txt")
        f.exists() ? f.text.length() : 0
    }

    def "no retries by default"() {
        buildFile << javaProject()

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("flaky") == 1
        attempts("successful") == 1
    }

    def "flaky test passes on retry and the task does not fail"() {
        buildFile << javaProject() << """
            tasks.test {
                retry {
                    maxRetries = 2
                }
            }
        """

        when:
        succeeds("test")

        then:
        outputContains("There were failing tests")
        attempts("flaky") == 2
        attempts("successful") == 1
        attempts("skipped") == 1
        attempts("failing") == 1
    }

    def "task fails when a test keeps failing on retry"() {
        buildFile << javaProject() << """
            tasks.test {
                systemProperty "failAlways", "true"
                retry {
                    maxRetries = 2
                }
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("failing") == 3
        attempts("flaky") == 2
        attempts("successful") == 1
    }

    def "task fails when flaky test passes on retry and failOnPassedAfterRetry is set"() {
        buildFile << javaProject() << """
            tasks.test {
                retry {
                    maxRetries = 2
                    failOnPassedAfterRetry = true
                }
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("flaky") == 2
    }

    def "does not retry classes excluded by the filter"() {
        buildFile << javaProject() << """
            tasks.test {
                retry {
                    maxRetries = 2
                    filter {
                        excludeClasses.add("org.acme.*")
                    }
                }
            }
        """

        when:
        fails("test")

        then:
        attempts("flaky") == 1
    }

    def "retries whole class when it matches classRetry"() {
        buildFile << javaProject() << """
            tasks.test {
                retry {
                    maxRetries = 2
                    classRetry {
                        includeClasses.add("*AcmeTest")
                    }
                }
            }
        """

        when:
        succeeds("test")

        then:
        attempts("flaky") == 2
        attempts("successful") == 2
    }

    def "can configure retry from Kotlin DSL"() {
        buildKotlinFile << """
            plugins {
                java
            }
            ${mavenCentralRepository(org.gradle.test.fixtures.dsl.GradleDsl.KOTLIN)}
            testing.suites.named<JvmTestSuite>("test") { useJUnitJupiter() }
            tasks.test {
                retry {
                    maxRetries = 2
                }
            }
        """

        when:
        succeeds("test")

        then:
        attempts("flaky") == 2
    }

    def "retry is not an extension unless the test-retry plugin is applied"() {
        buildFile << javaProject() << """
            println("retry extension: " + tasks.test.extensions.findByName("retry"))
        """

        when:
        succeeds("help")

        then:
        outputContains("retry extension: null")
    }

    def "test-retry plugin applied from the plugin portal is shadowed by the built-in class (#dsl)"() {
        if (dsl == "groovy") {
            buildFile << javaProject("id 'org.gradle.test-retry' version '$TEST_RETRY_PLUGIN_VERSION'") << """
                tasks.test {
                    retry {
                        maxRetries = 2
                    }
                }
                def pluginClass = plugins.getPlugin("org.gradle.test-retry").class
                println("plugin loaded from: " + pluginClass.protectionDomain.codeSource.location)
                println("same object: " + tasks.test.extensions.getByName("retry").is(tasks.test.retry))
                println("by type: " + tasks.test.extensions.getByType(pluginClass.classLoader.loadClass("org.gradle.testretry.TestRetryTaskExtension")).maxRetries.get())
            """
        } else {
            buildKotlinFile << """
                plugins {
                    java
                    id("org.gradle.test-retry") version "$TEST_RETRY_PLUGIN_VERSION"
                }
                ${mavenCentralRepository(org.gradle.test.fixtures.dsl.GradleDsl.KOTLIN)}
                testing.suites.named<JvmTestSuite>("test") { useJUnitJupiter() }
                tasks.test {
                    retry {
                        maxRetries = 2
                    }
                }
                val pluginClass = plugins.getPlugin("org.gradle.test-retry").javaClass
                println("plugin loaded from: " + pluginClass.protectionDomain.codeSource.location)
                println("same object: " + (tasks.test.get().extensions.getByName("retry") === tasks.test.get().retry))
                println("by type: " + tasks.test.get().the<org.gradle.testretry.TestRetryTaskExtension>().maxRetries.get())
            """
        }
        executer.expectDeprecationWarning(org.gradle.integtests.fixtures.executer.ExpectedDeprecationWarning.withMessage(PLUGIN_DEPRECATION))

        when:
        succeeds("test")

        then:
        output.find(/plugin loaded from: .*gradle-testing-jvm.*/)
        !output.contains("test-retry-gradle-plugin")
        outputContains("same object: true")
        outputContains("by type: 2")
        attempts("flaky") == 2
        attempts("successful") == 1

        where:
        dsl << ["groovy", "kotlin"]
    }

    def "convention plugin in buildSrc compiled against the test-retry plugin jar links against the built-in classes"() {
        file("buildSrc/build.gradle") << """
            plugins {
                id 'java-gradle-plugin'
            }
            repositories {
                maven { url = "${RepoScriptBlockUtil.gradlePluginRepositoryMirrorUrl()}" }
            }
            dependencies {
                implementation 'org.gradle:test-retry-gradle-plugin:$TEST_RETRY_PLUGIN_VERSION'
            }
            gradlePlugin {
                plugins {
                    conv {
                        id = 'conv'
                        implementationClass = 'conv.ConvPlugin'
                    }
                }
            }
        """
        file("buildSrc/src/main/java/conv/ConvPlugin.java") << """
            package conv;

            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            import org.gradle.api.tasks.testing.Test;
            import org.gradle.testretry.TestRetryPlugin;
            import org.gradle.testretry.TestRetryTaskExtension;

            public class ConvPlugin implements Plugin<Project> {
                @Override
                public void apply(Project project) {
                    project.getPluginManager().apply(TestRetryPlugin.class);
                    project.getTasks().withType(Test.class).configureEach(test -> {
                        TestRetryTaskExtension retry = test.getExtensions().getByType(TestRetryTaskExtension.class);
                        retry.getMaxRetries().set(2);
                        retry.getFailOnPassedAfterRetry().set(false);
                        // SPIKE finding: an explicitly typed Action<TestRetryTaskExtension.Filter> does not compile against the shadowed type
                        retry.filter(f -> f.getExcludeClasses().add("nope.*"));
                        TestRetryTaskExtension.Filter filter = retry.getFilter();
                        filter.getExcludeAnnotationClasses().empty();
                        retry.classRetry(c -> c.getIncludeClasses().add("nope.*"));
                        TestRetryTaskExtension.ClassRetryCriteria criteria = retry.getClassRetry();
                        System.out.println("extension type loaded from: " + TestRetryTaskExtension.class.getProtectionDomain().getCodeSource().getLocation());
                        System.out.println("excludes: " + filter.getExcludeClasses().get() + " " + criteria.getIncludeClasses().get());
                    });
                }
            }
        """
        buildFile << javaProject("id 'conv'") << """
            println("built-in sees: " + tasks.test.retry.maxRetries.get() + " " + tasks.test.retry.filter.excludeClasses.get())
        """
        executer.expectDeprecationWarning(org.gradle.integtests.fixtures.executer.ExpectedDeprecationWarning.withMessage(PLUGIN_DEPRECATION))

        when:
        succeeds("test")

        then:
        output.find(/extension type loaded from: .*gradle-testing-jvm.*/)
        outputContains("excludes: [nope.*] [nope.*]")
        outputContains("built-in sees: 2 [nope.*]")
        attempts("flaky") == 2
    }

    def "fails when a plugin replaced the test executer and built-in retry is configured"() {
        buildFile << javaProject() << customExecuter() << """
            tasks.test {
                retry {
                    maxRetries = 2
                }
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasCause("Test retry is configured for task ':test' using 'retry { }', but a plugin has replaced the test executer of this task with DelegatingExecuter, which does not know about the built-in test retry configuration.")
        attempts("flaky") == 0
    }

    def "plugin installed test executer is left alone when built-in retry is not configured"() {
        buildFile << javaProject() << customExecuter()

        when:
        fails("test")

        then:
        outputContains("custom executer used")
        failure.assertHasCause("There were failing tests")
        attempts("flaky") == 1
    }

    def "plugin installed test executer is left alone when retry is exposed as an extension by the test-retry plugin"() {
        buildFile << javaProject("id 'org.gradle.test-retry' version '$TEST_RETRY_PLUGIN_VERSION'") << customExecuter() << """
            tasks.test {
                retry {
                    maxRetries = 2
                }
            }
        """
        executer.expectDeprecationWarning(org.gradle.integtests.fixtures.executer.ExpectedDeprecationWarning.withMessage(PLUGIN_DEPRECATION))

        when:
        fails("test")

        then:
        outputContains("custom executer used")
        failure.assertHasCause("There were failing tests")
        attempts("flaky") == 1
    }

    private static String customExecuter() {
        """
            class DelegatingExecuter implements ${TestExecuter.name}<${JvmTestExecutionSpec.name}> {
                ${TestExecuter.name} delegate

                @Override
                void execute(${JvmTestExecutionSpec.name} spec, ${TestResultProcessor.name} resultProcessor) {
                    println("custom executer used")
                    delegate.execute(spec, resultProcessor)
                }

                @Override
                void stopNow() {
                    delegate.stopNow()
                }
            }

            tasks.test {
                doFirst {
                    setTestExecuter(new DelegatingExecuter(delegate: createTestExecuter()))
                }
                doLast {
                    assert createTestExecuter() instanceof DelegatingExecuter
                }
            }
        """
    }
}
