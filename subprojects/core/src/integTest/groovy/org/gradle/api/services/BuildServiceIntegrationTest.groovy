/*
 * Copyright 2019 the original author or authors.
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

package org.gradle.api.services

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.transform.TransformAction
import org.gradle.api.artifacts.transform.TransformOutputs
import org.gradle.api.artifacts.transform.TransformParameters
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.ProjectLayout
import org.gradle.api.internal.AbstractTask
import org.gradle.api.model.ObjectFactory
import org.gradle.api.problems.Severity
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.ProviderFactory
import org.gradle.api.services.internal.BuildServiceProvider
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.LocalState
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectories
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.build.event.BuildEventsListenerRegistry
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.executer.GradleContextualExecuter
import org.gradle.integtests.fixtures.modes.ToBeFixedForConfigurationCache
import org.gradle.internal.reflect.Instantiator
import org.gradle.process.ExecOperations
import org.gradle.test.fixtures.dsl.GradleDsl
import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions
import org.gradle.tooling.events.FinishEvent
import org.gradle.tooling.events.OperationCompletionListener
import org.gradle.util.internal.ToBeImplemented
import spock.lang.Issue

import javax.inject.Inject

class BuildServiceIntegrationTest extends AbstractIntegrationSpec {

    def "does not nag when service is used by task without a corresponding usesService call and feature preview is NOT enabled"() {
        given:
        serviceImplementation()
        adhocTaskUsingUndeclaredService(1)

        when:
        succeeds 'broken'

        then:
        outputDoesNotContain "'Task#usesService'"
    }

    def "does not nag when an unconstrained service is used by task without a corresponding usesService call and feature preview is enabled"() {
        given:
        serviceImplementation()
        adhocTaskUsingUndeclaredService(null)

        when:
        succeeds 'broken'

        then:
        outputDoesNotContain "'Task#usesService'"
    }

    def "does nag when service is used by task without a corresponding usesService call and feature preview is enabled"() {
        given:
        serviceImplementation()
        adhocTaskUsingUndeclaredService(1)
        enableServiceUsageDeclaration()
        executer.expectDocumentedDeprecationWarning(
            "Build service 'counter' is being used by task ':broken' without the corresponding declaration via 'Task#usesService'. " +
                "This behavior has been deprecated. " +
                "This will fail with an error in Gradle 10. " +
                "Declare the association between the task by declaring the consuming property as a '@ServiceReference'. " +
                "Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_7.html#undeclared_build_service_usage"
        )

        expect:
        succeeds 'broken'
    }

    @Issue("https://github.com/gradle/configuration-cache/issues/97")
    @ToBeFixedForConfigurationCache(issue = "https://github.com/gradle/gradle/issues/31128")
    def "does nag when service is used indirectly via another service even if task declares service reference and feature preview is enabled"() {
        given:
        serviceImplementation()
        buildFile """
            abstract class WrapperService implements ${BuildService.name}<${BuildServiceParameters.None.name}> {
                @${ServiceReference.name}('counter')
                abstract Property<CountingService> getCounter()

                public void incrementIndirectly() {
                    counter.get().increment()
                }
            }
            abstract class Consumer extends DefaultTask {
                @${ServiceReference.name}('wrapper')
                abstract Property<WrapperService> getWrapper()
                @TaskAction
                def go() {
                    wrapper.get().incrementIndirectly()
                }
            }

            gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
                maxParallelUsages = 1
            }

            gradle.sharedServices.registerIfAbsent("wrapper", WrapperService) {
                maxParallelUsages = 1
            }

            task broken(type: Consumer) {
                // reference will be set by name
            }
        """
        enableServiceUsageDeclaration()
        executer.expectDocumentedDeprecationWarning(
            "Build service 'counter' is being used by task ':broken' without the corresponding declaration via 'Task#usesService'. " +
                "This behavior has been deprecated. " +
                "This will fail with an error in Gradle 10. " +
                "Declare the association between the task by declaring the consuming property as a '@ServiceReference'. " +
                "Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_7.html#undeclared_build_service_usage"
        )

        expect:
        succeeds 'broken'
    }

    @Issue("https://github.com/gradle/configuration-cache/issues/156")
    @ToBeFixedForConfigurationCache(issue = "https://github.com/gradle/gradle/issues/31128")
    def "does nag when service is used by artifact transform parameters and feature preview is enabled"() {
        given:
        serviceImplementation()
        buildFile """
            plugins {
                id('java-library')
            }
            abstract class CounterTransform implements $TransformAction.name<Parameters> {
                interface Parameters extends $TransformParameters.name {
                    @$ServiceReference.name("counter")
                    abstract Property<CountingService> getCounter()
                }

                @Override
                void transform($TransformOutputs.name outputs) {
                    println "Transforming ${UUID.randomUUID()}"
                    parameters.counter.get().increment()
                }
            }

            gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
                maxParallelUsages = 1
            }

            def artifactType = Attribute.of('artifactType', String)
            def counted = Attribute.of('counted', Boolean)

            ${mavenCentralRepository()}

            configurations.all {
                afterEvaluate {
                    attributes.attribute(counted, true)
                }
            }

            dependencies {
                attributesSchema {
                    attribute(artifactType)
                }

                artifactTypes.getByName("jar") {
                    attributes.attribute(counted, false)
                }
            }

            dependencies {
                registerTransform(CounterTransform) {
                    from.attribute(counted, false).attribute(artifactType, "jar")
                    to.attribute(counted, true).attribute(artifactType, "jar")
                }
            }

            dependencies {
                implementation 'org.apache.commons:commons-lang3:3.10'
            }
        """
        file("src/main/java").createDir()
        file("src/main/java/Foo.java").createFile().text = """class Foo {}"""
        enableServiceUsageDeclaration()
        // should not be expected
        executer.expectDocumentedDeprecationWarning(
            "Build service 'counter' is being used by task ':compileJava' without the corresponding declaration via 'Task#usesService'. " +
                "This behavior has been deprecated. " +
                "This will fail with an error in Gradle 10. " +
                "Declare the association between the task by declaring the consuming property as a '@ServiceReference'. " +
                "Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_7.html#undeclared_build_service_usage"
        )

        when:
        succeeds 'build'

        then:
        outputContains "Transforming"
        outputContains """
service: created with value = 10
service: value is 11
        """
        outputContains """
service: closed with value 11
        """
    }

    def "does not nag when service is used by task with an explicit usesService call and feature preview is enabled"() {
        given:
        serviceImplementation()
        customTaskUsingServiceViaProperty()
        buildFile """
            def serviceProvider = gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 42
            }

            tasks.register("explicit") {
                it.usesService(serviceProvider)
                doFirst {
                    serviceProvider.get().increment()
                }
            }
        """
        enableServiceUsageDeclaration()

        when:
        succeeds 'explicit'

        then:
        outputDoesNotContain "'Task#usesService'"
    }

    def "can inject shared build service by name into nested bean property when reference is annotated with @ServiceReference('...')"() {
        given:
        serviceImplementation()
        buildFile """
            abstract class NestedBean {
                @${ServiceReference.name}('counter')
                abstract Property<CountingService> getCounter()
            }
            abstract class Consumer extends DefaultTask {
                @${Nested.name}
                final Property<NestedBean> nestedCounter = project.objects.property(NestedBean)

                @TaskAction
                def go() {
                    assert nestedCounter.present
                    nestedCounter.get().counter.get().increment()
                }
            }

            gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
                maxParallelUsages = 1
            }

            task named(type: Consumer) {
                // reference will be set by name
                nestedCounter.convention(providers.provider { objects.newInstance(NestedBean) } )
                doLast {
                    assert requiredServices.elements.any { service ->
                        service instanceof ${BuildServiceProvider.name}
                    }
                }
            }
        """
        enableServiceUsageDeclaration()

        when:
        succeeds 'named'

        then:
        outputDoesNotContain "'Task#usesService'"
        outputContains """
service: created with value = 10
service: value is 11
service: closed with value 11
        """
    }

    def "can inject shared build service by name when reference is annotated with @ServiceReference('#name') and service type is #registeredServiceType"() {
        given:
        serviceImplementation()
        customTaskUsingServiceViaProperty("@${ServiceReference.name}('$name')")
        buildFile """

            abstract class SubCountingService extends CountingService {}

            gradle.sharedServices.registerIfAbsent("counter", $registeredServiceType) {
                parameters.initial = 10
                maxParallelUsages = 1
            }

            task named(type: Consumer) {
                // reference will be set by name
                doLast {
                    assert requiredServices.elements.collect { it.type }.any { registeredServiceType ->
                        registeredServiceType.isAssignableFrom(${registeredServiceType})
                    }
                }
            }
        """
        enableServiceUsageDeclaration()

        when:
        succeeds 'named'

        then:
        outputDoesNotContain "'Task#usesService'"
        outputContains """
service: created with value = 10
service: value is 11
service: closed with value 11
        """

        where:
        name      | registeredServiceType
        "counter" | "CountingService"
        ""        | "CountingService"
        "counter" | "SubCountingService"
        ""        | "SubCountingService"
    }

    @ToBeFixedForConfigurationCache(because = "CC doesn't restore service reference properly")
    def "cannot inject shared build service without a name when multiple services exist"() {
        given:
        serviceImplementation()
        // unnamed service implies type-based lookup
        customTaskUsingServiceViaProperty("@${ServiceReference.name}")
        buildFile """
            gradle.sharedServices.registerIfAbsent("counter1", CountingService) {
                parameters.initial = 10
                maxParallelUsages = 1
            }
            gradle.sharedServices.registerIfAbsent("counter2", CountingService) {
                parameters.initial = 10
                maxParallelUsages = 1
            }

            task ambiguous(type: Consumer) {
                // reference cannot be resolved by type as multiple services with the given type exist
                doLast {
                    counter.get()
                }
            }
        """
        enableServiceUsageDeclaration()

        when:
        fails 'ambiguous'

        then:
        errorOutput.contains("Cannot resolve service by type for type 'CountingService' when there are two or more instances. Please also provide a service name. Instances found: counter1: CountingService, counter2: CountingService.")
    }

    def "can declare a service reference without a name when multiple services exist if a value is explicitly assigned"() {
        given:
        serviceImplementation()
        // unnamed service implies type-based lookup
        customTaskUsingServiceViaProperty("@${ServiceReference.name}")
        buildFile """
            def service1 = gradle.sharedServices.registerIfAbsent("counter1", CountingService) {
                parameters.initial = 1
                maxParallelUsages = 1
            }
            def service2 = gradle.sharedServices.registerIfAbsent("counter2", CountingService) {
                parameters.initial = 10
                maxParallelUsages = 1
            }
            def service3 = gradle.sharedServices.registerIfAbsent("counter3", CountingService) {
                parameters.initial = 100
                maxParallelUsages = 1
            }

            task unambiguous(type: Consumer) {
                // explicit assignment avoids ambiguity
                counter.convention(service2)
                // explicit usage declaration required to avoid warning
                usesService(service2)
                doLast {
                    counter.get()
                }
            }
        """
        enableServiceUsageDeclaration()

        when:
        succeeds 'unambiguous'

        then:
        outputDoesNotContain "'Task#usesService'"
        outputContains """
service: created with value = 10
service: value is 11
service: closed with value 11
        """
    }

    def "injection by name can be overridden by explicit convention"() {
        given:
        serviceImplementation()
        customTaskUsingServiceViaProperty("@${ServiceReference.name}('counter')")
        buildFile """
            gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
                maxParallelUsages = 1
            }
            def counterProvider2 = gradle.sharedServices.registerIfAbsent("counter2", CountingService) {
                parameters.initial = 10000
                maxParallelUsages = 1
            }

            task named(type: Consumer) {
                // override service with an explicit assignment
                counter.set(counterProvider2)
                usesService(counterProvider2)
            }
        """
        enableServiceUsageDeclaration()

        when:
        succeeds 'named'

        then:
        outputDoesNotContain "'Task#usesService'"
        outputContains """
service: created with value = 10000
service: value is 10001
service: closed with value 10001
        """
    }

    def "injection by name works at configuration time"() {
        given:
        serviceImplementation()
        customTaskUsingServiceViaProperty("@${ServiceReference.name}('counter')")
        buildFile """
            gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
                maxParallelUsages = 1
            }

            task named(type: Consumer) {
                counter.get().increment()
            }
        """
        enableServiceUsageDeclaration()

        when:
        succeeds 'named'

        then:
        outputDoesNotContain "'Task#usesService'"
        if (GradleContextualExecuter.configCache) {
            // Service lifecycle is different with CC
            outputContains """
                > Configure project :
                service: created with value = 10
                service: value is 11
                service: closed with value 11

                > Task :named
                service: created with value = 10
                service: value is 11
                service: closed with value 11
            """.stripIndent(true)
        } else {
            outputContains """
                > Configure project :
                service: created with value = 10
                service: value is 11

                > Task :named
                service: value is 12
                service: closed with value 12
            """.stripIndent(true)
        }
    }

    def "injection by name fails validation if required service is not found, even if not used"() {
        given:
        serviceImplementation()
        buildFile """
            abstract class Consumer extends DefaultTask {
                @${ServiceReference.name}('counter')
                abstract Property<CountingService> getCounter()

                @TaskAction
                def go() {
                    println("Service is not used")
                }
            }
            task missingRequiredService(type: Consumer) {}
        """
        enableServiceUsageDeclaration()
        enableProblemsApiCheck()

        when:
        fails 'missingRequiredService'

        then:
        failureDescriptionContains("A problem was found with the configuration of task ':missingRequiredService' (type 'Consumer').")
        verifyAll(receivedProblem) {
            severity == Severity.ERROR
            fqid == 'Gradle:Build Definition:Value not set'
            definition.id.displayName == 'Value not set'
            details == "This property isn't marked as optional and no value has been configured"
            definition.documentationLink.url == "https://docs.gradle.org/${distribution.version.version}/userguide/validation_problems.html#value_not_set"
            additionalData.asMap == [
                'typeName': 'Consumer',
                'propertyName': 'counter',
            ]
        }
    }

    def "injection by name does not fail validation if service is not found but property marked as @Optional"() {
        given:
        serviceImplementation()
        buildFile """
            abstract class Consumer extends DefaultTask {
                @${Optional.name}
                @${ServiceReference.name}('counter')
                abstract Property<CountingService> getCounter()

                @TaskAction
                def go() {
                    if (counter.getOrNull() == null) {
                        println("Skipping counting as service not available")
                    }
                }
            }
            task missingOptionalService(type: Consumer) {}
        """
        enableServiceUsageDeclaration()

        when:
        succeeds 'missingOptionalService'

        then:
        outputContains("Skipping counting as service not available")
    }

    def "injection by name fails if optional service is not found but used"() {
        given:
        serviceImplementation()
        customTaskUsingServiceViaProperty("""
            @${Optional.name}
            @${ServiceReference.name}('oneCounter')
        """)
        buildFile """
            gradle.sharedServices.registerIfAbsent("anotherCounter", CountingService) {
                parameters.initial = 10
                maxParallelUsages = 1
            }

            task missingService(type: Consumer) {
                // expect service to be injected by name (it won't though)
            }
        """
        enableServiceUsageDeclaration()

        when:
        fails 'missingService'

        then:
        failure.assertHasDescription("Execution failed for task ':missingService' (registered in build file 'build.gradle').")
        failure.assertHasCause("Cannot query the value of task ':missingService' property 'counter' because it has no value available.")
    }

    def "@ServiceReference property must implement BuildService"() {
        given:
        buildFile """
            abstract class CountingService {}
            abstract class Consumer extends DefaultTask {
                @ServiceReference
                abstract Property<CountingService> getCounter()
                @TaskAction
                def go() {
                    //
                }
            }
            task invalidServiceType(type: Consumer) {}
        """
        enableServiceUsageDeclaration()
        enableProblemsApiCheck()

        when:
        fails 'invalidServiceType'

        then:
        verifyAll(receivedProblem) {
            severity == Severity.ERROR
            fqid == 'Gradle:Plugin Validation:@ServiceReference property is not a build service'
            definition.id.displayName == '@ServiceReference property is not a build service'
            definition.documentationLink.url == "https://docs.gradle.org/${distribution.version.version}/userguide/validation_problems.html#service_reference_must_be_a_build_service"
        }
    }

    def "service is created once per build on first use and stopped at the end of the build"() {
        serviceImplementation()
        customTaskUsingServiceViaProperty()
        buildFile """
            def provider = gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
            }

            task first(type: Consumer) {
                counter = provider
            }

            task second(type: Consumer) {
                counter = provider
            }
        """

        when:
        run("first", "second")

        then:
        output.count("service:") == 4
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("service: value is 12")
        outputContains("service: closed with value 12")

        when:
        run("first", "second")

        then:
        output.count("service:") == 4
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("service: value is 12")
        outputContains("service: closed with value 12")

        when:
        run("help")

        then:
        result.assertNotOutput("service:")

        when:
        run("help")

        then:
        result.assertNotOutput("service:")
    }

    def "service is not instantiated if not used"() {
        serviceImplementation()
        customTaskUsingServiceViaProperty("@${ServiceReference.name}")
        buildFile """
            gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
            }

            task unused(type: Consumer) {
                shouldCount.set(false)
                doLast {
                    println("Service not used")
                }
            }
        """

        when:
        run("unused")

        then:
        output.count("service:") == 0
        output.count("Service not used") == 1
    }

    def "can use service from task doFirst() or doLast() action"() {
        serviceImplementation()
        buildFile << """
            def provider = gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
            }

            task first {
                doFirst {
                    provider.get().increment()
                }
            }

            task second {
                doLast {
                    provider.get().increment()
                }
            }
        """

        when:
        run("first", "second")

        then:
        output.count("service:") == 4
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("service: value is 12")
        outputContains("service: closed with value 12")

        when:
        run("first", "second")

        then:
        output.count("service:") == 4
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("service: value is 12")
        outputContains("service: closed with value 12")
    }

    def "tasks can use mapped value of service"() {
        serviceImplementation()
        buildFile << """
            def provider = gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
            }

            def count = provider.map { it.increment() + 10 }

            task first {
                doFirst {
                    println("got value = " + count.get())
                }
            }

            task second {
                doFirst {
                    println("got value = " + count.get())
                }
            }
        """

        when:
        run("first", "second")

        then:
        output.count("service:") == 4
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("got value = 21")
        outputContains("service: value is 12")
        outputContains("got value = 22")
        outputContains("service: closed with value 12")

        when:
        run("first", "second")

        then:
        output.count("service:") == 4
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("got value = 21")
        outputContains("service: value is 12")
        outputContains("got value = 22")
        outputContains("service: closed with value 12")
    }

    @Requires(TestExecutionPreconditions.NotConfigCached)
    def "service can be used at configuration and execution time"() {
        serviceImplementation()
        buildFile << """
            def provider = gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
            }

            task count {
                doFirst {
                    provider.get().increment()
                }
            }

            provider.get().increment()
        """

        when:
        run("count")

        then:
        output.count("service:") == 4
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("service: value is 12")
        outputContains("service: closed with value 12")

        when:
        run("count")

        then:
        output.count("service:") == 4
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("service: value is 12")
        outputContains("service: closed with value 12")

        when:
        run("help")

        then:
        output.count("service:") == 3
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("service: closed with value 11")
    }

    @Requires(value = TestExecutionPreconditions.NotConfigCached, reason = "already covers CC behavior")
    def "service used at configuration is discarded before execution time when used with configuration cache"() {
        serviceImplementation()
        buildFile << """
            def provider = gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
            }

            task count {
                doFirst {
                    provider.get().increment()
                }
            }

            provider.get().increment()
        """
        executer.beforeExecute {
            withArgument("--configuration-cache")
        }

        when:
        run("count")

        then:
        output.count("service:") == 6
        output.count("service: created with value = 10") == 2
        output.count("service: value is 11") == 2
        output.count("service: closed with value 11")

        when:
        run("count")

        then:
        output.count("service:") == 3
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("service: closed with value 11")

        when:
        run("help")

        then:
        output.count("service:") == 3
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("service: closed with value 11")

        when:
        run("help")

        then:
        result.assertNotOutput("service:")
    }

    @ToBeImplemented
    @Issue("https://github.com/gradle/gradle/issues/17559")
    // Test assumes sequential configuration :subproject1 :subproject2
    @Requires(TestExecutionPreconditions.NotIsolatedProjects)
    def "service provided by a plugin cannot be shared by subprojects with different classloaders"() {
        createDirs("plugin1", "plugin2", "subproject1", "subproject2")
        settingsFile """
        pluginManagement {
            includeBuild 'plugin1'
            includeBuild 'plugin2'
        }
        include 'subproject1'
        include 'subproject2'
        """
        // plugin 1 declares a service
        buildFile(file("plugin1/build.gradle"), "plugins { id 'groovy-gradle-plugin' }")
        buildFile(file("plugin1/src/main/groovy/my.plugin1.gradle"), """
            import org.gradle.api.services.BuildService
            import org.gradle.api.services.BuildServiceParameters
            abstract class MyService implements BuildService<BuildServiceParameters.None> {
                String hello(String message) {
                    "Hello, \$message"
                }
            }

            def myService = gradle.sharedServices.registerIfAbsent("test", MyService) {}

            project.task('hello') {
                def projectName = project.name
                doLast {
                    assert MyService == myService.type
                    println(myService.get().hello(projectName))
                }
            }
        """)
        // plugin 2
        buildFile(file("plugin2/build.gradle"), "plugins { id 'groovy-gradle-plugin' }")
        buildFile(file("plugin2/src/main/groovy/my.plugin2.gradle"), "/* no code needed */")
        // subproject1 and subproject2 apply different sets of plugins, so get different classloaders
        buildFile(file("subproject1/build.gradle"), """
        plugins {
            id 'my.plugin1'
            id 'my.plugin2'
        }
        """)
        buildFile(file("subproject2/build.gradle"), """
        plugins {
            // must include the plugin contributing the build service,
            // and must be a different ordered set than the other project
            // or else both subprojects are built with the same classloader
            id 'my.plugin2'
            id 'my.plugin1'
        }
        """)

        when:
        fails("hello")

        then:
        outputContains """
> Task :subproject1:hello
Hello, subproject1
"""
        outputContains """
> Task :subproject2:hello FAILED
"""
        failureDescriptionContains("Execution failed for task ':subproject2:hello' (registered by plugin 'my.plugin1').")
        failureCauseContains("assert MyService == myService.type")
    }

    def "service provided by a plugin can be shared by subprojects with different classloaders when using by-type service references"() {
        createDirs("plugin1", "plugin2", "subproject1", "subproject2")
        settingsFile """
        pluginManagement {
            includeBuild 'plugin1'
            includeBuild 'plugin2'
        }
        include 'subproject1'
        include 'subproject2'
        """
        // plugin 1 declares a service
        buildFile(file("plugin1/build.gradle"), "plugins { id 'groovy-gradle-plugin' }")
        buildFile(file("plugin1/src/main/groovy/my.plugin1.gradle"), """
            import org.gradle.api.services.BuildService
            import org.gradle.api.services.BuildServiceParameters
            abstract class MyService implements BuildService<BuildServiceParameters.None> {
                String hello(String message) {
                    "Hello, \$message"
                }
            }

            gradle.sharedServices.registerIfAbsent("test-" + ${UUID.name}.randomUUID(), MyService) {}

            abstract class HelloTask extends DefaultTask {
                @$ServiceReference.name
                abstract Property<MyService> getMyServiceReference()

                @$Internal.name
                abstract Property<String> getProjectName()

                @TaskAction
                def go() {
                    println(myServiceReference.get().hello(projectName.get()))
                }
            }

            project.tasks.register('hello', HelloTask) {
                projectName = project.name
                doLast {
                    assert MyService == myServiceReference.type
                }
            }
        """)

        // plugin 2
        buildFile(file("plugin2/build.gradle"), "plugins { id 'groovy-gradle-plugin' }")
        buildFile(file("plugin2/src/main/groovy/my.plugin2.gradle"), "/* no code needed */")
        // subproject1 and subproject2 apply different sets of plugins, so get different classloaders
        buildFile(file("subproject1/build.gradle"), """
        plugins {
            id 'my.plugin1'
            id 'my.plugin2'
        }
        """)
        buildFile(file("subproject2/build.gradle"), """
        plugins {
            // must include the plugin contributing the build service,
            // and must be a different ordered set than the other project
            // or else both subprojects are built with the same classloader
            id 'my.plugin2'
            id 'my.plugin1'
        }
        """)

        when:
        succeeds(":subproject1:hello")

        then:
        outputContains("Hello, subproject1")

        when:
        succeeds(":subproject2:hello")

        then:
        outputContains("Hello, subproject2")
    }

    def "service provided by a plugin shared by subprojects with different classloaders by name should give actionable error message"() {
        createDirs("plugin1", "plugin2", "subproject1", "subproject2")
        settingsFile """
        pluginManagement {
            includeBuild 'plugin1'
            includeBuild 'plugin2'
        }
        include 'subproject1'
        include 'subproject2'
        """
        // plugin 1 declares a service
        buildFile(file("plugin1/build.gradle"), "plugins { id 'groovy-gradle-plugin' }")
        buildFile(file("plugin1/src/main/groovy/my.plugin1.gradle"), """
            import org.gradle.api.services.BuildService
            import org.gradle.api.services.BuildServiceParameters
            abstract class MyService implements BuildService<BuildServiceParameters.None> {
                String hello(String message) {
                    "Hello, \$message"
                }
            }

            def service = gradle.sharedServices.registerIfAbsent("myService", MyService) {}

            abstract class HelloTask extends DefaultTask {
                @$Internal.name
                abstract Property<MyService> getMyServiceReference()

                @$Internal.name
                abstract Property<String> getProjectName()

                @TaskAction
                def go() {
                    println(myServiceReference.get().hello(projectName.get()))
                }
            }

            project.tasks.register('hello', HelloTask) {
                projectName = project.name
                myServiceReference = service
                doLast {
                    assert MyService == myServiceReference.type
                }
            }
        """)

        // plugin 2
        buildFile(file("plugin2/build.gradle"), "plugins { id 'groovy-gradle-plugin' }")
        buildFile(file("plugin2/src/main/groovy/my.plugin2.gradle"), "/* no code needed */")
        // subproject1 and subproject2 apply different sets of plugins, so get different classloaders
        buildFile(file("subproject1/build.gradle"), """
        plugins {
            id 'my.plugin1'
            id 'my.plugin2'
        }
        """)
        buildFile(file("subproject2/build.gradle"), """
        plugins {
            // must include the plugin contributing the build service,
            // and must be a different ordered set than the other project
            // or else both subprojects are built with the same classloader
            id 'my.plugin2'
            id 'my.plugin1'
        }
        """)

        when:
        fails(":subproject1:hello", ":subproject2:hello", "-s")

        then:
        failureHasCause(~/.*Cannot set the value of task ':subproject[12]:hello' property 'myServiceReference' of type MyService loaded with .* using a provider of type MyService loaded with .*\nThis can be caused by a plugin being applied to two sibling projects and then using a shared build service. To fix this, use `@ServiceReference` or add the problematic plugin with `apply false` to the root build script./)
    }

    def "plugin applied to multiple projects can register a shared service"() {
        createDirs("a", "b", "c")
        // The plugin is declared in the settings script, so that each project applies the same plugin class
        settingsFile """
            include 'a', 'b', 'c'

            ${countingServiceClasses()}

            class CounterPlugin implements Plugin<Project> {
                void apply(Project project) {
                    def provider = project.gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                        parameters.initial = 10
                    }
                    project.tasks.register("count") {
                        doFirst {
                            provider.get().increment()
                        }
                    }
                }
            }

            gradle.lifecycle.beforeProject { project ->
                if (project.path != ":") {
                    project.pluginManager.apply(CounterPlugin)
                }
            }
        """

        when:
        run("count")

        then:
        output.count("service:") == 5
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("service: value is 12")
        outputContains("service: value is 13")
        outputContains("service: closed with value 13")

        when:
        run("count")

        then:
        output.count("service:") == 5
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("service: value is 12")
        outputContains("service: value is 13")
        outputContains("service: closed with value 13")
    }

    @Requires(value = TestExecutionPreconditions.NotIsolatedProjects, reason = "Project access to gradle.sharedServices.registrations is unsupported with IP")
    def "plugin can apply conventions to shared services of a given type"() {
        serviceImplementation()
        buildFile << """
            class CounterConventionPlugin implements Plugin<Project> {
                void apply(Project project) {
                    project.gradle.sharedServices.registrations.configureEach {
                        if (parameters instanceof CountingParams) {
                            parameters.initial = parameters.initial.get() + 5
                        }
                    }
                }
            }
            apply plugin: CounterConventionPlugin

            def counter1 = project.gradle.sharedServices.registerIfAbsent("counter1", CountingService) {
                parameters.initial = 0
            }
            def counter2 = project.gradle.sharedServices.registerIfAbsent("counter2", CountingService) {
                parameters.initial = 10
            }
            task count {
                doLast {
                    counter1.get().increment()
                    counter2.get().increment()
                }
            }
        """

        when:
        run("count")

        then:
        output.count("service:") == 6
        outputContains("service: created with value = 5")
        outputContains("service: created with value = 15")
        outputContains("service: value is 6")
        outputContains("service: value is 16")
        outputContains("service: closed with value 6")
        outputContains("service: closed with value 16")

        when:
        run("count")

        then:
        output.count("service:") == 6
        outputContains("service: created with value = 5")
        outputContains("service: created with value = 15")
        outputContains("service: value is 6")
        outputContains("service: value is 16")
        outputContains("service: closed with value 6")
        outputContains("service: closed with value 16")
    }

    def "service parameters are isolated when the service is instantiated"() {
        serviceImplementation()
        buildFile << """
            def params

            def provider = gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                params = parameters
                parameters.initial = 10
            }

            assert params.initial.get() == 10
            params.initial = 12

            task first {
                doFirst {
                    params.initial = 15 // should have an effect
                    provider.get().reset()
                    params.initial = 1234 // should be ignored. Ideally should fail too
                }
            }

            task second {
                dependsOn first
                doFirst {
                    provider.get().increment()
                    params.initial = 456 // should be ignored
                }
            }
        """

        when:
        run("first", "second")

        then:
        output.count("service:") == 4
        outputContains("service: created with value = 15")
        outputContains("service: value is 15")
        outputContains("service: value is 16")
        outputContains("service: closed with value 16")

        when:
        run("first", "second")

        then:
        output.count("service:") == 4
        outputContains("service: created with value = 15")
        outputContains("service: value is 15")
        outputContains("service: value is 16")
        outputContains("service: closed with value 16")
    }

    def "service can take no parameters"() {
        noParametersServiceImplementation()
        buildFile << """
            def provider = gradle.sharedServices.registerIfAbsent("counter", CountingService) {}

            task first {
                doFirst {
                    provider.get().increment()
                }
            }

            task second {
                doFirst {
                    provider.get().increment()
                }
            }
        """

        when:
        run("first", "second")

        then:
        output.count("service:") == 3
        outputContains("service: created with value = 0")
        outputContains("service: value is 1")
        outputContains("service: value is 2")

        when:
        run("first", "second")

        then:
        output.count("service:") == 3
        outputContains("service: created with value = 0")
        outputContains("service: value is 1")
        outputContains("service: value is 2")
    }

    @Issue("https://github.com/gradle/gradle/issues/30182")
    def "service with no parameters can access None parameters"() {
        buildFile << """
            abstract class CountingService implements BuildService<${BuildServiceParameters.name}.None> {
                CountingService() {
                    println("service: parameters = " + getParameters())
                }
            }

            def provider = gradle.sharedServices.registerIfAbsent("counter", CountingService) { spec ->
                println("Spec parameters: " + spec.parameters)
                spec.parameters {
                    println("Configure closure parameters: " + it)
                }
            }

            task check {
                doFirst {
                    provider.get()
                }
            }
        """

        when:
        run("check")

        then:
        outputContains("Spec parameters: BuildServiceParameters.None")
        outputContains("Configure closure parameters: BuildServiceParameters.None")
        outputContains("service: parameters = BuildServiceParameters.None")
    }

    def "service can be registered without action"() {
        noParametersServiceImplementation()
        buildFile << """
            def provider = gradle.sharedServices.registerIfAbsent("counter", CountingService)

            task first {
                doFirst {
                    provider.get().increment()
                }
            }

            task second {
                doFirst {
                    provider.get().increment()
                }
            }
        """

        when:
        run("first", "second")

        then:
        output.count("service:") == 3
        outputContains("service: created with value = 0")
        outputContains("service: value is 1")
        outputContains("service: value is 2")

        when:
        run("first", "second")

        then:
        output.count("service:") == 3
        outputContains("service: created with value = 0")
        outputContains("service: value is 1")
        outputContains("service: value is 2")
    }

    def "service can take another service as a parameter"() {
        serviceImplementation()
        buildFile << """
            interface ForwardingParams extends BuildServiceParameters {
                Property<CountingService> getService()
            }

            abstract class ForwardingService implements BuildService<ForwardingParams> {
                void increment() {
                    println("delegating to counting service")
                    parameters.service.get().increment()
                }
            }

            def countingService = gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
            }
            def service = gradle.sharedServices.registerIfAbsent("service", ForwardingService) {
                parameters.service = countingService
            }

            task first {
                doFirst {
                    service.get().increment()
                }
            }

            task second {
                dependsOn first
                doFirst {
                    service.get().increment()
                }
            }
        """

        when:
        run("first", "second")

        then:
        output.count("delegating to counting service") == 2
        output.count("service:") == 4
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("service: value is 12")
        outputContains("service: closed with value 12")

        when:
        run("first", "second")

        then:
        output.count("delegating to counting service") == 2
        output.count("service:") == 4
        outputContains("service: created with value = 10")
        outputContains("service: value is 11")
        outputContains("service: value is 12")
        outputContains("service: closed with value 12")
    }

    def "can inject Gradle provided service #serviceType into build service"() {
        serviceWithInjectedService(serviceType)
        buildFile << """
            def provider = gradle.sharedServices.registerIfAbsent("counter", CountingService) {
            }

            task check {
                doFirst {
                    provider.get().increment()
                }
            }
        """

        expect:
        run("check")
        run("check")

        where:
        serviceType << [
            ExecOperations,
            FileSystemOperations,
            ObjectFactory,
            ProviderFactory,
        ].collect { it.name }
    }

    def "cannot inject Gradle provided service #serviceType into build service"() {
        serviceWithInjectedService(serviceType.name)
        buildFile << """
            def provider = gradle.sharedServices.registerIfAbsent("counter", CountingService) {
            }

            task check {
                doFirst {
                    provider.get().increment()
                }
            }
        """

        when:
        fails("check")

        then:
        failure.assertHasDescription("Execution failed for task ':check' (registered in build file 'build.gradle').")
        failure.assertHasCause("Services of type ${serviceType.simpleName} are not available for injection into instances of type BuildService.")

        where:
        serviceType << [
            ProjectLayout, // not isolated
            Instantiator, // internal
        ]
    }

    def "injected FileSystemOperations resolves paths relative to build root directory"() {
        serviceCopiesFiles()
        buildFile << """
            def provider = gradle.sharedServices.registerIfAbsent("copier", CopyingService) {
            }

            task copy {
                doFirst {
                    provider.get().copy("a", "b")
                }
            }
        """

        file("a").createFile()
        def dest = file("b/a")
        assert !dest.file

        when:
        run("copy")

        then:
        dest.file
    }

    def "task cannot use build service for #annotationType property"() {
        serviceImplementation()
        customTaskUsingServiceViaProperty(annotationType)
        buildFile << """
            def provider = gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
            }

            task broken(type: Consumer) {
                counter = provider
                outputFile = layout.buildDirectory.file("out.txt")
            }
        """

        expect:
        fails("broken")

        // The failure is currently very specific to the annotation type
        // TODO  - fail earlier and add some expectations here

        fails("broken")

        where:
        annotationType << [
            Input,
            InputFile,
            InputDirectory,
            InputFiles,
            OutputDirectory,
            OutputDirectories,
            OutputFile,
            LocalState].collect { it.simpleName }
    }

    def "service is stopped even if build fails"() {
        serviceImplementation()
        buildFile << """
            def counter1 = project.gradle.sharedServices.registerIfAbsent("counter1", CountingService) {
                parameters.initial = 0
            }
            def counter2 = project.gradle.sharedServices.registerIfAbsent("counter2", CountingService) {
                parameters.initial = 10
            }
            task count {
                doLast {
                    counter1.get().increment()
                    throw new RuntimeException("broken")
                }
            }
        """

        when:
        fails("count")

        then:
        output.count("service:") == 3
        outputContains("service: created with value = 0")
        outputContains("service: value is 1")
        outputContains("service: closed with value 1")

        when:
        fails("count")

        then:
        output.count("service:") == 3
        outputContains("service: created with value = 0")
        outputContains("service: value is 1")
        outputContains("service: closed with value 1")
    }

    def "reports failure to create the service instance"() {
        brokenServiceImplementation()
        buildFile << """
            def provider1 = gradle.sharedServices.registerIfAbsent("counter1", CountingService) {
                parameters.initial = 10
            }
            def provider2 = gradle.sharedServices.registerIfAbsent("counter2", CountingService) {
                parameters.initial = 10
            }

            task first {
                doFirst {
                    provider1.get().increment()
                }
            }

            task second {
                doFirst {
                    provider2.get().increment()
                }
            }
        """

        when:
        fails("first", "second", "--continue")

        then:
        failure.assertHasFailures(2)
        failure.assertHasDescription("Execution failed for task ':first' (registered in build file 'build.gradle').")
        failure.assertHasCause("Failed to create service 'counter1'.")
        failure.assertHasCause("Could not create an instance of type CountingService.")
        failure.assertHasCause("broken")
        failure.assertHasDescription("Execution failed for task ':second' (registered in build file 'build.gradle').")
        failure.assertHasCause("Failed to create service 'counter2'.")
        failure.assertHasCause("Could not create an instance of type CountingService.")
        failure.assertHasCause("broken")

        when:
        fails("first", "second", "--continue")

        then:
        failure.assertHasFailures(2)
        failure.assertHasDescription("Execution failed for task ':first' (registered in build file 'build.gradle').")
        failure.assertHasCause("Failed to create service 'counter1'.")
        failure.assertHasCause("Could not create an instance of type CountingService.")
        failure.assertHasCause("broken")
        failure.assertHasDescription("Execution failed for task ':second' (registered in build file 'build.gradle').")
        failure.assertHasCause("Failed to create service 'counter2'.")
        failure.assertHasCause("Could not create an instance of type CountingService.")
        failure.assertHasCause("broken")
    }

    def "reports failure to stop the service instance"() {
        brokenStopServiceImplementation()
        buildFile << """
            def provider1 = gradle.sharedServices.registerIfAbsent("counter1", CountingService) {
                parameters.initial = 10
            }
            def provider2 = gradle.sharedServices.registerIfAbsent("counter2", CountingService) {
                parameters.initial = 10
            }

            task first {
                doFirst {
                    provider1.get().increment()
                }
            }

            task second {
                doFirst {
                    provider2.get().increment()
                }
            }
        """

        when:
        fails("first", "second")

        then:
        failure.assertHasFailure("Failed to stop service 'counter1'.") {
            it.assertHasCause("broken")
        }
        failure.assertHasFailure("Failed to stop service 'counter2'.") {
            it.assertHasCause("broken")
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/34667")
    def "can use Property with #valueType value as service parameter"() {
        buildFile """
            abstract class PrintService implements BuildService<PrintService.Params> {
                interface Params extends BuildServiceParameters {
                    Property<Object> getValue()
                }

                void printValue() {
                    println(parameters.value.get())
                }
            }

            tasks.register("print") {
                def serviceProvider = gradle.sharedServices.registerIfAbsent("printService", PrintService) {
                    parameters.value = $value
                }
                usesService(serviceProvider)

                doLast {
                    serviceProvider.get().printValue()
                }
            }
        """

        when:
        succeeds("print")

        then:
        outputContains(expectedOutput)

        where:
        valueType     | value                                 | expectedOutput
        "String"      | "'some string'"                       | "some string"
        "List"        | "['a'] as List<String>"               | "[a]"
        "Set"         | "['a'] as Set<String>"                | "[a]"
        "Map"         | "[a: 'b'] as Map<String, String>"     | "[a:b]"
        "Directory"   | "layout.projectDirectory.dir('foo')"  | File.separator + "foo"
        "RegularFile" | "layout.projectDirectory.file('foo')" | File.separator + "foo"
    }

    @Issue("https://github.com/gradle/gradle/issues/34667")
    def "can use file system location Property with #valueType value as service parameter"() {
        buildFile """
            abstract class PrintService implements BuildService<PrintService.Params> {
                interface Params extends BuildServiceParameters {
                    Property<FileSystemLocation> getLocation()
                }

                void printValue() {
                    println("location = " + parameters.location.get().asFile)
                }
            }

            tasks.register("print") {
                def serviceProvider = gradle.sharedServices.registerIfAbsent("printService", PrintService) {
                    parameters.location = $value
                }
                usesService(serviceProvider)

                doLast {
                    serviceProvider.get().printValue()
                }
            }
        """

        when:
        succeeds("print")

        then:
        outputContains(File.separator + "foo")

        where:
        valueType     | value
        "Directory"   | "layout.projectDirectory.dir('foo')"
        "RegularFile" | "layout.projectDirectory.file('foo')"
    }

    @Issue("https://github.com/gradle/gradle/issues/33966")
    def "can pass collection properties of service parameters to a value source"() {
        buildFile """
            interface Spec {
                Property<String> getContent()
                ListProperty<String> getContentList()
                SetProperty<String> getContentSet()
                MapProperty<String, String> getContentMap()
            }

            abstract class SpecValueSource implements ValueSource<String, SpecValueSource.Params> {
                interface Params extends ValueSourceParameters, Spec {
                }

                String obtain() {
                    return "\${parameters.content.get()} \${parameters.contentList.get()} \${parameters.contentSet.get()} \${parameters.contentMap.get()}"
                }
            }

            abstract class SpecService implements BuildService<SpecService.Params> {
                interface Params extends BuildServiceParameters {
                    Property<Spec> getSpec()
                }

                @Inject
                abstract ProviderFactory getProviders()

                Provider<String> getDescription() {
                    return parameters.spec.flatMap { spec ->
                        providers.of(SpecValueSource) { valueSourceSpec ->
                            valueSourceSpec.parameters.content.set(spec.content)
                            valueSourceSpec.parameters.contentList.set(spec.contentList)
                            valueSourceSpec.parameters.contentSet.set(spec.contentSet)
                            valueSourceSpec.parameters.contentMap.set(spec.contentMap)
                        }
                    }
                }
            }

            def spec = objects.newInstance(Spec)
            spec.content = "c"
            spec.contentList.addAll("a", "b")
            spec.contentSet.add("x")
            spec.contentMap.put("k", "v")

            def serviceProvider = gradle.sharedServices.registerIfAbsent("specService", SpecService) {
                parameters.spec = spec
            }

            tasks.register("print") {
                usesService(serviceProvider)
                def description = serviceProvider.flatMap { it.description }
                doLast {
                    println("description = " + description.get())
                }
            }
        """

        when:
        succeeds("print")

        then:
        outputContains("description = c [a, b] [x] [k:v]")
    }

    @Issue("https://github.com/gradle/gradle/issues/34667")
    def "can use Property with #valueType value in a managed object as service parameter"() {
        buildFile """
            interface MyManagedObject {
                Property<Object> getValue()
            }

            abstract class PrintService implements BuildService<PrintService.Params> {
                interface Params extends BuildServiceParameters {
                    Property<MyManagedObject> getManagedObject()
                }

                void printValue() {
                    println(parameters.managedObject.get().value.get())
                }
            }

            tasks.register("print") {
                def serviceProvider = gradle.sharedServices.registerIfAbsent("printService", PrintService) {
                    parameters.managedObject = objects.newInstance(MyManagedObject).tap { value = $value }
                }
                usesService(serviceProvider)

                doLast {
                    serviceProvider.get().printValue()
                }
            }
        """

        when:
        succeeds("print")

        then:
        outputContains(expectedOutput)

        where:
        valueType     | value                                 | expectedOutput
        "String"      | "'some string'"                       | "some string"
        "List"        | "['a'] as List<String>"               | "[a]"
        "Set"         | "['a'] as Set<String>"                | "[a]"
        "Map"         | "[a: 'b'] as Map<String, String>"     | "[a:b]"
        "Directory"   | "layout.projectDirectory.dir('foo')"  | File.separator + "foo"
        "RegularFile" | "layout.projectDirectory.file('foo')" | File.separator + "foo"
    }

    def "should not resolve providers when computing shared resources"() {
        serviceImplementation()
        buildFile """
            import ${Inject.name}

            def serviceProvider = gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
            }

            abstract class NestedBean {
                @Input
                String getProperty() {
                    "some-property";
                }
            }

            abstract class Greeter extends DefaultTask {
                @Inject
                abstract ObjectFactory getObjects()

                @Nested
                final Property<NestedBean> unrelated = objects.property(NestedBean).convention(project.providers.provider {
                    println("Resolving provider")
                    def trace = new Throwable().getStackTrace()
                    def getSharedResources = ${AbstractTask.name}.methods.find { it.name == "getSharedResources" }
                    assert getSharedResources != null
                    assert !trace.any {
                        it.className == "${AbstractTask.name}" && it.methodName == getSharedResources.name
                    }
                    objects.newInstance(NestedBean)
                })
                @Internal
                final Property<String> subject = project.objects.property(String).value("World")
            }

            tasks.register('hello', Greeter) {
                it.usesService(serviceProvider)
                doLast {
                    println("Hello, \${subject.get()}")
                }
            }
        """
        expect:
        succeeds("hello")
        outputContains("Hello, World")
        outputContains("Resolving provider")
    }

    @Issue("https://github.com/gradle/gradle/issues/27099")
    def "can apply service plugin in precompiled script plugins"() {
        given:
        createDir("plugins") {
            file("settings.gradle.kts") << """
                include("service-plugin")
                include("convention-kotlin-plugin")
                include("convention-groovy-plugin")
            """
            file("service-plugin/build.gradle.kts") << """
                plugins {
                    id("java-gradle-plugin")
                }
                gradlePlugin {
                    plugins {
                        create("servicePlugin") {
                            id = "com.example.servicePlugin"
                            implementationClass = "com.example.ServicePlugin"
                        }
                    }
                }
            """

            file("service-plugin/src/main/java/com/example/ServicePlugin.java") << """
                package com.example;

                import ${BuildEventsListenerRegistry.name};
                import ${BuildService.name};
                import ${BuildServiceParameters.name};
                import ${BuildServiceRegistry.name};
                import ${FinishEvent.name};
                import ${Inject.name};
                import ${OperationCompletionListener.name};
                import ${Plugin.name};
                import ${Project.name};
                import ${Property.name};
                import ${Provider.name};

                public abstract class ServicePlugin implements Plugin<Project> {
                    interface Params extends BuildServiceParameters {
                        Property<Integer> getIntValue();
                    }

                    public abstract static class MyService implements BuildService<Params>, OperationCompletionListener {
                        @Override public void onFinish(FinishEvent event) {}
                    }

                    @Inject protected abstract BuildEventsListenerRegistry getListenerRegistry();

                    @Inject protected abstract BuildServiceRegistry getSharedServices();

                    @Override
                    public void apply(Project project) {
                        Provider<MyService> sp = getSharedServices().registerIfAbsent("myService", MyService.class);

                        getListenerRegistry().onTaskCompletion(sp);
                    }
                }
            """

            file("convention-kotlin-plugin/build.gradle.kts") << """
                plugins {
                    `kotlin-dsl`
                }

                repositories {
                    ${mavenCentralRepository(GradleDsl.KOTLIN)}
                }

                dependencies {
                    implementation(project(":service-plugin"))
                }
            """


            file("convention-kotlin-plugin/src/main/kotlin/convention-kotlin-plugin.gradle.kts") << """
                plugins {
                    id("com.example.servicePlugin")
                }
            """

            file("convention-groovy-plugin/build.gradle") << """
                plugins {
                    id("groovy-gradle-plugin")
                }

                repositories {
                    ${mavenCentralRepository(GradleDsl.KOTLIN)}
                }

                dependencies {
                    implementation(project(":service-plugin"))
                }
            """


            file("convention-groovy-plugin/src/main/groovy/convention-groovy-plugin.gradle") << """
                plugins {
                    id("com.example.servicePlugin")
                }
            """
        }

        settingsFile """
            includeBuild("plugins")
        """

        buildFile """
            plugins {
                id("convention-groovy-plugin")
                id("convention-kotlin-plugin")
            }

            tasks.register("hello") {
                doLast {
                    println("Hello!")
                }
            }
        """

        expect:
        succeeds("hello")
    }

    def "can call registrations.findByName"() {
        serviceImplementation()
        buildFile("""
            gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 10
                maxParallelUsages = 1
            }
            assert gradle.sharedServices.registrations.findByName('counter') != null
            assert gradle.sharedServices.registrations.findByName('foo') == null
        """)

        expect:
        succeeds("help")
    }

    private void enableServiceUsageDeclaration() {
        settingsFile '''
            enableFeaturePreview "${org.gradle.api.internal.FeaturePreviews.Feature.INTERNAL_BUILD_SERVICE_USAGE}"
        '''
    }

    private void adhocTaskUsingUndeclaredService(Integer maxParallelUsages) {
        buildFile """
            def serviceProvider = gradle.sharedServices.registerIfAbsent("counter", CountingService) {
                parameters.initial = 42
                maxParallelUsages = $maxParallelUsages
            }

            tasks.register("broken") {
                doFirst {
                    serviceProvider.get().increment()
                }
            }
        """
    }

    private void customTaskUsingServiceViaProperty(String annotationSnippet = "@Internal", TestFile targetBuildFile = buildFile) {
        targetBuildFile << """
            abstract class Consumer extends DefaultTask {
                ${annotationSnippet}
                abstract Property<CountingService> getCounter()
                @$Internal.name
                final Property<Boolean> shouldCount = project.objects.property(Boolean).convention(true)

                @TaskAction
                def go() {
                    if (shouldCount.get()) {
                        counter.get().increment()
                    }
                }
            }
        """
    }

    def serviceImplementation() {
        buildFile countingServiceClasses()
    }

    static String countingServiceClasses() {
        """
            interface CountingParams extends BuildServiceParameters {
                Property<Integer> getInitial()
            }

            abstract class CountingService implements BuildService<CountingParams>, AutoCloseable {
                int value

                CountingService() {
                    value = parameters.initial.get()
                    println("service: created with value = \${value}")
                }

                synchronized int getInitialValue() { return parameters.initial.get() }

                // Service must be thread-safe
                synchronized void reset() {
                    value = parameters.initial.get()
                    println("service: value is \${value}")
                }

                // Service must be thread-safe
                synchronized int increment() {
                    value++
                    println("service: value is \${value}")
                    return value
                }

                void close() {
                    println("service: closed with value \${value}")
                }
            }
        """
    }

    def noParametersServiceImplementation() {
        buildFile << """
            abstract class CountingService implements BuildService<${BuildServiceParameters.name}.None> {
                int value

                CountingService() {
                    value = 0
                    println("service: created with value = \${value}")
                }

                // Service must be thread-safe
                synchronized int increment() {
                    value++
                    println("service: value is \${value}")
                    return value
                }
            }
        """
    }

    def serviceWithInjectedService(String serviceType) {
        buildFile << """
            import ${Inject.name}

            abstract class CountingService implements BuildService<${BuildServiceParameters.name}.None> {
                int value

                CountingService() {
                    value = 0
                    println("service: created with value = \${value}")
                }

                @Inject
                abstract ${serviceType} getInjectedService()

                // Service must be thread-safe
                synchronized int increment() {
                    assert injectedService != null
                    value++
                    return value
                }
            }
        """
    }

    def serviceCopiesFiles() {
        buildFile << """
            import ${Inject.name}

            abstract class CopyingService implements BuildService<${BuildServiceParameters.name}.None> {
                @Inject
                abstract FileSystemOperations getFiles()

                void copy(String source, String dest) {
                    files.copy {
                        it.from(source)
                        it.into(dest)
                    }
                }
            }
        """
    }

    def brokenServiceImplementation() {
        buildFile << """
            interface Params extends BuildServiceParameters {
                Property<Integer> getInitial()
            }

            abstract class CountingService implements BuildService<Params> {
                CountingService() {
                    throw new IOException("broken") // use a checked exception
                }

                void increment() {
                    throw new IOException("broken") // use a checked exception
                }
            }
        """
    }

    def brokenStopServiceImplementation() {
        buildFile << """
            interface Params extends BuildServiceParameters {
                Property<Integer> getInitial()
            }

            abstract class CountingService implements BuildService<Params>, AutoCloseable {
                CountingService() {
                }

                void increment() {
                }

                void close() {
                    throw new IOException("broken") // use a checked exception
                }
            }
        """
    }

    @Issue("https://github.com/gradle/gradle/issues/38607")
    @Requires(
        value = TestExecutionPreconditions.NotEmbeddedExecutor,
        reason = "The build JVM must be forked so a -javaagent can be attached to it"
    )
    def "shared build service survives to execution time when a third-party agent is attached to the build JVM"() {
        given: "a stub Java agent, built as a separate artifact"
        def agentJar = buildStubAgentJar()

        and: "an included build providing a plugin that registers a shared service and a task consuming it"
        settingsFile("build-logic/settings.gradle", """
            rootProject.name = 'build-logic'
        """)
        buildFile("build-logic/build.gradle", """
            plugins {
                id 'java-gradle-plugin'
            }
            gradlePlugin {
                plugins {
                    myPlugin {
                        id = 'my.plugin'
                        implementationClass = 'com.example.MyPlugin'
                    }
                }
            }
        """)
        javaFile("build-logic/src/main/java/com/example/CountingService.java", """
            package com.example;

            import org.gradle.api.services.BuildService;
            import org.gradle.api.services.BuildServiceParameters;
            import org.gradle.tooling.events.FinishEvent;
            import org.gradle.tooling.events.OperationCompletionListener;

            public abstract class CountingService
                    implements BuildService<BuildServiceParameters.None>, OperationCompletionListener {
                public String greet() {
                    return "hello from service";
                }

                @Override
                public void onFinish(FinishEvent event) {
                }
            }
        """)
        javaFile("build-logic/src/main/java/com/example/MyTask.java", """
            package com.example;

            import org.gradle.api.DefaultTask;
            import org.gradle.api.provider.Property;
            import org.gradle.api.tasks.Internal;
            import org.gradle.api.tasks.TaskAction;

            public abstract class MyTask extends DefaultTask {
                @Internal
                public abstract Property<CountingService> getService();

                @TaskAction
                public void run() {
                    System.out.println("task says: " + getService().get().greet());
                }
            }
        """)
        javaFile("build-logic/src/main/java/com/example/MyPlugin.java", """
            package com.example;

            import javax.inject.Inject;
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            import org.gradle.api.provider.Provider;
            import org.gradle.build.event.BuildEventsListenerRegistry;

            public abstract class MyPlugin implements Plugin<Project> {
                @Inject
                public abstract BuildEventsListenerRegistry getEventsListenerRegistry();

                @Override
                public void apply(Project project) {
                    Provider<CountingService> service = project.getGradle().getSharedServices()
                        .registerIfAbsent("counting", CountingService.class, spec -> {});
                    // Registering the service as a build listener keeps its instance alive across the
                    // configuration cache store/reload, so it is observable alongside the reloaded task.
                    getEventsListenerRegistry().onTaskCompletion(service);
                    project.getTasks().register("myTask", MyTask.class, task -> task.getService().set(service));
                }
            }
        """)

        and: "a root project that just applies the plugin"
        settingsFile """
            includeBuild 'build-logic'
        """
        buildFile """
            plugins { id 'my.plugin' }
        """

        and: "the agent attached to the build JVM"
        executer.requireIsolatedDaemons()
        executer.withBuildJvmOpts("-javaagent:${agentJar.absolutePath}")

        expect:
        succeeds("myTask")
        outputContains("task says: hello from service")
    }

    private TestFile buildStubAgentJar() {
        def builder = artifactBuilder()
        builder.sourceFile("TestAgent.java") << """
            public class TestAgent {
                public static void premain(String args, java.lang.instrument.Instrumentation instrumentation) {
                }
            }
        """
        builder.manifestAttributes("Premain-Class": "TestAgent")
        def agentJar = file("agent.jar")
        builder.buildJar(agentJar)
        agentJar
    }

}
