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

class TestParametersLanguagesIntegrationTest extends AbstractIntegrationSpec {

    def "the example of the spec runs in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { java }

            val forks: Provider<String> = providers.gradleProperty("forks").orElse("3")
            val extraRuntime = files("extra-runtime")

            tasks.test {
                parameters.configure {
                    useJUnitPlatform { includeTags.add("fast") }
                    failFast = true
                    maxParallelForks = forks.map { it.toInt() }
                    jvmArgs.add("-Xshare:off")
                    classpath.from(extraRuntime)
                    javaLauncher = javaToolchains.launcherFor(java.toolchain)
                    filter { includePatterns.add("*IntegTest") }
                    testLogging { showStackTraces = true }
                    reports { html.required = false }
                }
                println("framework: " + testFramework.displayName)
                println("tags: " + (options as org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions).includeTags)
                println("failFast: " + failFast)
                println("maxParallelForks: " + maxParallelForks)
                println("jvmArgs: " + jvmArgs)
                println("classpath: " + classpath.files.map { it.name }.last())
                println("launcher: " + javaLauncher.isPresent)
                println("filter: " + filter.includePatterns)
                println("showStackTraces: " + testLogging.showStackTraces)
                println("html: " + reports.html.required.get())
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("framework: JUnit Platform")
        outputContains("tags: [fast]")
        outputContains("failFast: true")
        outputContains("maxParallelForks: 3")
        outputContains("jvmArgs: [-Xshare:off]")
        outputContains("classpath: extra-runtime")
        outputContains("launcher: true")
        outputContains("filter: [*IntegTest]")
        outputContains("showStackTraces: true")
        outputContains("html: false")
    }

    def "values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            import org.gradle.api.tasks.testing.logging.TestLogEvent

            plugins { java }

            tasks.test {
                parameters.configure {
                    val narrow: TestParameters = this
                    ignoreFailures = true
                    forkEvery = 4L
                    systemProperties.put("lazy.prop", "lazy")
                    maxHeapSize = "256m"
                    filter {
                        val nested: TestFilterParameters = this
                        excludePatterns.add("*Slow*")
                    }
                    testLogging {
                        showCauses = false
                        quiet { events.add(TestLogEvent.FAILED) }
                    }
                    options {
                        junit { includeCategories.add("c1") }
                        testNG { suiteName = "lazy suite" }
                    }
                    options.junitPlatform.excludeEngines.add("e1")
                }
                println("ignoreFailures eager: " + ignoreFailures)
                println("forkEvery eager: " + forkEvery)
                println("systemProperties eager: " + systemProperties)
                println("maxHeapSize eager: " + maxHeapSize)
                println("filter eager: " + filter.excludePatterns)
                println("testLogging eager: " + testLogging.showCauses)
                println("quiet eager: " + testLogging.quiet.events)
                println("junit eager: " + (options as org.gradle.api.tasks.testing.junit.JUnitOptions).includeCategories)

                ignoreFailures = false
                setForkEvery(6)
                systemProperty("eager.prop", "eager")
                filter.excludeTestsMatching("*Other*")
                testLogging.quiet.events("skipped")
                useTestNG { suiteName = "eager suite" }
                println("ignoreFailures lazy: " + parameters.ignoreFailures.get())
                println("forkEvery lazy: " + parameters.forkEvery.get())
                println("systemProperties lazy: " + parameters.systemProperties.get())
                println("filter lazy: " + parameters.filter.excludePatterns.get())
                println("quiet lazy: " + parameters.testLogging.quiet.events.get().sorted())
                println("testNG lazy: " + parameters.options.testNG.suiteName.get())
                useJUnitPlatform()
                println("junitPlatform eager: " + (options as org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions).excludeEngines)
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("ignoreFailures eager: true")
        outputContains("forkEvery eager: 4")
        outputContains("systemProperties eager: {lazy.prop=lazy}")
        outputContains("maxHeapSize eager: 256m")
        outputContains("filter eager: [*Slow*]")
        outputContains("testLogging eager: false")
        outputContains("quiet eager: [FAILED]")
        outputContains("junit eager: [c1]")
        outputContains("ignoreFailures lazy: false")
        outputContains("forkEvery lazy: 6")
        outputContains("systemProperties lazy: {lazy.prop=lazy, eager.prop=eager}")
        outputContains("filter lazy: [*Slow*, *Other*]")
        outputContains("quiet lazy: [SKIPPED, FAILED]")
        outputContains("testNG lazy: eager suite")
        outputContains("junitPlatform eager: [e1]")
    }

    def "use block inside parameters selects and configures in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { java }

            tasks.test {
                parameters.configure {
                    useJUnitPlatform {
                        val nested: org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptionsParameters = this
                        includeTags.add("fast")
                    }
                }
                println("framework: " + testFramework.displayName)
                println("options eager: " + (options as org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions).includeTags)
                useJUnitPlatform { includeTags("eager") }
                println("options lazy: " + parameters.options.junitPlatform.includeTags.get())
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("framework: JUnit Platform")
        outputContains("options eager: [fast]")
        outputContains("options lazy: [fast, eager]")
    }

    def "use block on parameters selects and configures from a plugin written in Java"() {
        file("buildSrc/src/main/java/ParametersPlugin.java") << """
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            import org.gradle.api.tasks.testing.Test;
            import org.gradle.api.tasks.testing.TestParameters;

            public class ParametersPlugin implements Plugin<Project> {
                @Override
                public void apply(Project project) {
                    project.getTasks().withType(Test.class).configureEach(test -> {
                        TestParameters parameters = test.getParameters();
                        parameters.useJUnitPlatform(options -> options.getIncludeTags().add("fast"));
                        parameters.getMaxParallelForks().set(project.getProviders().provider(() -> 2));
                        parameters.getJvmArgs().add("-Dfrom.java=true");
                        parameters.testLogging(logging -> logging.getShowStackTraces().set(false));
                    });
                }
            }
        """
        buildFile """
            plugins { id 'java' }
            apply plugin: ParametersPlugin

            tasks.named('test', Test) {
                println("framework: " + testFramework.displayName)
                println("tags: " + options.includeTags)
                println("maxParallelForks: " + maxParallelForks)
                println("jvmArgs: " + jvmArgs)
                println("showStackTraces: " + testLogging.showStackTraces)
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("framework: JUnit Platform")
        outputContains("tags: [fast]")
        outputContains("maxParallelForks: 2")
        outputContains("jvmArgs: [-Dfrom.java=true]")
        outputContains("showStackTraces: false")
    }

    def "a third-party subclass of Test and a task that implements JavaForkOptions"() {
        file("buildSrc/src/main/java/MyTest.java") << """
            import org.gradle.api.provider.Property;
            import org.gradle.api.tasks.Input;
            import org.gradle.api.tasks.testing.Test;

            public abstract class MyTest extends Test {
                @Input
                public abstract Property<String> getFlavor();

                @Override
                public int getMaxParallelForks() {
                    return super.getMaxParallelForks() + 10;
                }
            }
        """
        file("buildSrc/src/main/groovy/MyForkTask.groovy") << """
            import org.gradle.api.DefaultTask
            import org.gradle.api.tasks.Internal
            import org.gradle.api.tasks.TaskAction
            import org.gradle.process.JavaForkOptions
            import org.gradle.process.internal.JavaForkOptionsFactory

            abstract class MyForkTask extends DefaultTask implements JavaForkOptions {
                @Delegate(interfaces = false, deprecated = true)
                @Internal
                final JavaForkOptions forkOptions = services.get(JavaForkOptionsFactory).newJavaForkOptions()

                @TaskAction
                void run() {
                    println("fork task jvmArgs: " + forkOptions.allJvmArgs.findAll { it.startsWith('-D') })
                }
            }
        """
        buildFile """
            plugins { id 'java' }

            def myTest = tasks.register('myTest', MyTest) {
                testClassesDirs = sourceSets.test.output.classesDirs
                classpath = sourceSets.test.runtimeClasspath
                flavor = 'x'
                parameters.configure {
                    maxParallelForks = 2
                    useJUnitPlatform { includeTags.add('t') }
                    systemProperties.put('from.parameters', 'yes')
                }
            }
            tasks.register('fork', MyForkTask) {
                def test = myTest.get()
                test.copyTo(it)
                println("fork task jvmArgs: " + it.allJvmArgs.findAll { it.startsWith('-D') })
                println("subclass parameters type: " + test.parameters.getClass().interfaces*.simpleName.findAll { it.endsWith('Parameters') })
                println("subclass maxParallelForks: " + test.maxParallelForks)
                println("subclass flavor input: " + test.inputs.properties.containsKey('flavor'))
                println("subclass framework: " + test.testFramework.displayName)
            }
        """

        when:
        // Groovy's @Delegate leaves the getters without annotations, so the task is not executed
        succeeds("fork", "myTest", "--dry-run")

        then:
        outputContains("subclass maxParallelForks: 12")
        outputContains("subclass flavor input: true")
        outputContains("subclass framework: JUnit Platform")
        outputContains("fork task jvmArgs: [-Dfrom.parameters=yes")
    }
}
