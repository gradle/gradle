/*
 * Copyright 2024 the original author or authors.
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

package org.gradle.internal.flow.services

import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.FileSystemOperations
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.executer.GradleContextualExecuter
import org.gradle.integtests.fixtures.modes.ToBeFixedForConfigurationCache
import org.gradle.process.ExecOperations
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions
import org.gradle.util.internal.ToBeImplemented
import spock.lang.Issue

class FlowScopeIntegrationTest extends AbstractIntegrationSpec {

    @Requires(
        value = TestExecutionPreconditions.IsConfigCached,
        reason = "Isolation provided by Configuration Cache serialization"
    )
    def 'flow actions are isolated from each other'() {
        given: 'flow actions that share a bean'
        buildFile '''
            import org.gradle.api.flow.*
            import org.gradle.api.services.*
            import java.util.concurrent.atomic.AtomicInteger

            class FlowActionPlugin implements Plugin<Project> {
                final FlowScope flowScope
                final FlowProviders flowProviders
                @Inject FlowActionPlugin(FlowScope flowScope, FlowProviders flowProviders) {
                    this.flowScope = flowScope
                    this.flowProviders = flowProviders
                }
                void apply(Project target) {
                    def sharedBean = new Bean()
                    def sharedBeanProvider = flowProviders.buildWorkResult.map { sharedBean }
                    2.times {
                        flowScope.always(IncrementAndPrint) {
                            parameters {
                                bean = sharedBeanProvider
                            }
                        }
                    }
                }
            }

            class Bean {
                AtomicInteger value = new AtomicInteger(41)
            }

            class IncrementAndPrint implements FlowAction<Parameters> {
                interface Parameters extends FlowParameters {
                    @Input Property<Bean> getBean()
                }
                void execute(Parameters parameters) {
                    parameters.with {
                        println("Bean.value = " + bean.get().value.incrementAndGet())
                    }
                }
            }

            apply type: FlowActionPlugin
        '''

        when:
        succeeds 'help'

        then: 'shared bean should have been isolated'
        output.count('Bean.value = 42') == 2
        outputDoesNotContain 'Bean.value = 43'
    }

    def 'flow actions cannot depend on tasks'() {
        given:
        buildFile '''
            import org.gradle.api.flow.*
            import org.gradle.api.services.*
            import org.gradle.api.tasks.*

            class FlowActionPlugin implements Plugin<Project> {
                final FlowScope flowScope
                final FlowProviders flowProviders
                @Inject FlowActionPlugin(FlowScope flowScope, FlowProviders flowProviders) {
                    this.flowScope = flowScope
                    this.flowProviders = flowProviders
                }
                void apply(Project target) {
                    def producer = target.tasks.register('producer', Producer) {
                        outputFile = target.layout.buildDirectory.file('out')
                    }
                    flowScope.always(PrintAction) {
                        parameters.text = producer.flatMap { it.outputFile }.map { it.asFile.text }
                    }
                }
            }

            abstract class Producer extends DefaultTask {
                @OutputFile abstract RegularFileProperty getOutputFile()
                @TaskAction def produce() {
                    outputFile.get().asFile << "42"
                }
            }

            class PrintAction implements FlowAction<Parameters> {
                interface Parameters extends FlowParameters {
                    @Input Property<String> getText()
                }
                void execute(Parameters parameters) {
                    println(parameters.text.get())
                }
            }

            apply type: FlowActionPlugin
        '''

        when:
        fails 'producer'

        then:
        failure.assertHasErrorOutput("Property 'text' cannot carry a dependency on task ':producer' as these are not yet supported.")
    }

    @ToBeImplemented()
    @Issue("https://github.com/gradle/gradle/issues/32918")
    def 'flow actions cannot depend on tasks indirectly'() {
        given:
        buildFile '''
            import org.gradle.api.flow.*
            import org.gradle.api.services.*
            import org.gradle.api.tasks.*

            abstract class FlowActionPlugin implements Plugin<Project> {
                final FlowScope flowScope
                final FlowProviders flowProviders

                @Inject FlowActionPlugin(FlowScope flowScope, FlowProviders flowProviders) {
                    this.flowScope = flowScope
                    this.flowProviders = flowProviders
                }
                void apply(Project target) {
                    def producer = target.tasks.register('producer', Producer) {
                        outputFile = target.layout.buildDirectory.file('out')
                    }

                    def lateBindProperty = target.objects.property(String)

                    flowScope.always(PrintAction) {
                        parameters.text = lateBindProperty
                    }

                    lateBindProperty.set(producer.flatMap { it.outputFile }.map { it.asFile.text })
                }
            }

            abstract class Producer extends DefaultTask {
                @OutputFile abstract RegularFileProperty getOutputFile()
                @TaskAction def produce() {
                    outputFile.get().asFile << "42"
                }
            }

            class PrintAction implements FlowAction<Parameters> {
                interface Parameters extends FlowParameters {
                    @Input Property<String> getText()
                }
                void execute(Parameters parameters) {
                    println(parameters.text.get())
                }
            }

            apply type: FlowActionPlugin
        '''

        expect:
        fails 'help'

        // TODO(mlopatkin): should have failed because of a task reference or run the producer task first
        // then:
        // failureCauseContains "Property 'text' cannot carry a dependency on task ':producer' as these are not yet supported."
    }

    def '#scriptTarget action can use injectable #simpleServiceTypeName'() {
        given:
        file(scriptTarget.fileName) << """
            import org.gradle.api.flow.*

            class FlowActionInjectionPlugin implements Plugin<$targetType> {

                final FlowScope flowScope
                final FlowProviders flowProviders

                @Inject
                FlowActionInjectionPlugin(FlowScope flowScope, FlowProviders flowProviders) {
                    this.flowScope = flowScope
                    this.flowProviders = flowProviders
                }

                void apply($targetType target) {
                    flowScope.always(FlowActionInjection) {
                    }
                }
            }

            class FlowActionInjection implements FlowAction<FlowParameters.None> {

                private final $serviceType.name service

                @Inject
                FlowActionInjection($serviceType.name service) {}

                void execute(FlowParameters.None parameters) {
                    println("(green)")
                }
            }

            apply type: FlowActionInjectionPlugin
        """

        when:
        succeeds 'help'

        then:
        outputContains '(green)'

        where:
        [scriptTarget_, serviceType_] << [
            ScriptTarget.values(),
            [ArchiveOperations, FileSystemOperations, ExecOperations]
        ].combinations()
        scriptTarget = scriptTarget_ as ScriptTarget
        serviceType = serviceType_ as Class<?>
        targetType = scriptTarget.targetType
        simpleServiceTypeName = serviceType.simpleName
    }

    @Issue("https://github.com/gradle/gradle/issues/30182")
    def 'configure parameters closure runs for flow action with None parameters'() {
        given:
        buildFile '''
            import org.gradle.api.flow.*

            class FlowActionPlugin implements Plugin<Project> {
                final FlowScope flowScope
                @Inject FlowActionPlugin(FlowScope flowScope) {
                    this.flowScope = flowScope
                }
                void apply(Project target) {
                    flowScope.always(NoneAction) { spec ->
                        println("Spec parameters: " + spec.parameters)
                        spec.parameters {
                            println("Configure closure parameters: " + it)
                        }
                    }
                }
            }

            class NoneAction implements FlowAction<FlowParameters.None> {
                void execute(FlowParameters.None parameters) {
                    println("Execute parameters: " + parameters)
                }
            }

            apply type: FlowActionPlugin
        '''

        when:
        succeeds 'help'

        then:
        outputContains 'Spec parameters: FlowParameters.None'
        outputContains 'Configure closure parameters: FlowParameters.None'
        outputContains 'Execute parameters: FlowParameters.None'
    }

    def 'FlowParameters.None cannot be extended'() {
        given:
        buildFile '''
            import org.gradle.api.flow.*

            class CustomNone extends FlowParameters.None {}
        '''

        when:
        fails 'help'

        then:
        failureCauseContains("You are not allowed to extend the final class 'org.gradle.api.flow.FlowParameters\$None'")
    }

    def "value source with build work result provider cannot be obtained at configuration time"() {
        given:
        buildFile '''
            import org.gradle.api.provider.*

            abstract class ResultSource implements ValueSource<String, Params> {
                interface Params extends ValueSourceParameters {
                    Property<BuildWorkResult> getWorkResult();
                }

                @Override String obtain() {
                    return "I'm not using my parameter"
                }
            }

            interface FlowProvidersGetter {
                @Inject FlowProviders getFlowProviders()
            }

            def flowProviders = objects.newInstance(FlowProvidersGetter).flowProviders

            providers.of(ResultSource) {
                parameters.workResult = flowProviders.buildWorkResult
            }.get()

        '''

        expect:
        fails()

        and:
        // TODO(mlopatkin) The error message can be improved.
        failureHasCause(~/Could not isolate value ResultSource(.*) of type ResultSource.Params/)
    }

    def "task cannot depend on buildWorkResult, fails with clear message and problem is reported"() {
        given:
        buildFile '''
            abstract class Fails extends DefaultTask {

                @Input abstract Property<String> getColor()

                @TaskAction void wontRun() {
                    assert false
                }
            }

            abstract class FailsPlugin implements Plugin<Project> {

                @Inject abstract FlowProviders getFlowProviders()

                void apply(Project target) {
                    target.tasks.register('fails', Fails)  {
                        color = flowProviders.buildWorkResult.map {
                            it.failure.present ? 'red' : 'green'
                        }
                    }
                }
            }

            apply type: FailsPlugin
        '''

        when:
        fails 'fails'

        then:
        failureHasCause "Failed to calculate the value of task ':fails' property 'color'."
        failureHasCause "Cannot access the value of 'BuildWorkResult' before it becomes available!"
        if (GradleContextualExecuter.configCache) {
            failureDescriptionStartsWith "Configuration cache problems found in this build"
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/33713")
    def "flow actions can consume configurations"() {
        // TODO(mlopatkin): this is a test for a regression in KMP (resolving referenced configuration without a lock).
        //  However, the way configuration is consumed doesn't make sense. FlowActions should be able to consume configurations directly.
        //  See https://github.com/gradle/gradle/issues/32913
        given:

        buildFile """
            plugins {
                id("java")
            }

            repositories {
                ${mavenCentralRepository()}
            }

            dependencies {
                implementation 'com.google.guava:guava:33.8.0-jre'
            }

            import org.gradle.api.flow.*

            class FlowActionInjection implements FlowAction<Params> {
                interface Params extends FlowParameters {
                    @Input
                    Property<String> getInputText()
                }

                @Override void execute(Params parameters) {
                    println(parameters.inputText.get())
                }
            }

            class FlowActionInjectionPlugin implements Plugin<Project> {

                final FlowScope flowScope
                final FlowProviders flowProviders

                @Inject
                FlowActionInjectionPlugin(FlowScope flowScope, FlowProviders flowProviders) {
                    this.flowScope = flowScope
                    this.flowProviders = flowProviders
                }

                void apply(Project target) {
                    def classpath = target.configurations["compileClasspath"]

                    def p = target.provider { classpath.resolve().join(", ") }

                    flowScope.always(FlowActionInjection) {
                        parameters {
                            inputText = p
                        }
                    }
                }
            }

            apply type: FlowActionInjectionPlugin

            tasks.register("run") {}
        """

        when:
        run("run")

        then:
        outputContains("guava")
    }

    def 'exception thrown from flow action fails the build'() {
        given:
        buildFile '''
            import org.gradle.api.flow.*

            class FlowActionPlugin implements Plugin<Project> {
                final FlowScope flowScope
                @Inject FlowActionPlugin(FlowScope flowScope) {
                    this.flowScope = flowScope
                }
                void apply(Project target) {
                    flowScope.always(ThrowingAction) {}
                }
            }

            class ThrowingAction implements FlowAction<FlowParameters.None> {
                void execute(FlowParameters.None parameters) {
                    throw new RuntimeException("flow action failed on purpose")
                }
            }

            apply type: FlowActionPlugin
        '''

        when:
        fails 'help'

        then:
        failure.assertHasDescription('flow action failed on purpose')
    }

    @Issue("https://github.com/gradle/gradle/issues/40207")
    @ToBeFixedForConfigurationCache(because = "flow actions of an included build without scheduled work run after its projects are discarded", issue = "https://github.com/gradle/gradle/issues/40207")
    def "flow action of an included build without scheduled work can query its project state"() {
        given:
        includedBuildWithoutScheduledWork()
        buildFile "lib/app/build.gradle", """
            import org.gradle.api.flow.*

            plugins {
                id 'java-library'
            }

            group = 'org.test'
            version = '1.0'

            class PrintAction implements FlowAction<Parameters> {
                interface Parameters extends FlowParameters {
                    @Input Property<String> getText()
                }

                void execute(Parameters parameters) {
                    println("Flow action text: " + parameters.text.get())
                }
            }

            class FlowActionPlugin implements Plugin<Project> {
                final FlowScope flowScope

                @Inject
                FlowActionPlugin(FlowScope flowScope) {
                    this.flowScope = flowScope
                }

                void apply(Project target) {
                    def classpath = target.configurations.runtimeClasspath
                    flowScope.always(PrintAction) {
                        // The configuration is only resolved when the flow action parameter is queried.
                        parameters.text = target.provider { classpath.incoming.resolutionResult.allComponents*.id.toString() }
                    }
                }
            }

            apply type: FlowActionPlugin
        """

        when:
        succeeds 'help'

        then:
        outputContains("Resolved: [root project 'root', project ':lib:app']")
        outputContains("Flow action text: [project ':lib:app']")
    }

    @Issue("https://github.com/gradle/gradle/issues/40207")
    @ToBeFixedForConfigurationCache(because = "flow actions of an included build without scheduled work are not stored in the configuration cache entry", issue = "https://github.com/gradle/gradle/issues/40207")
    def "flow action of an included build without scheduled work runs in every build"() {
        given:
        includedBuildWithoutScheduledWork()
        buildFile "lib/app/build.gradle", """
            import org.gradle.api.flow.*

            plugins {
                id 'java-library'
            }

            group = 'org.test'
            version = '1.0'

            class PrintAction implements FlowAction<FlowParameters.None> {
                void execute(FlowParameters.None parameters) {
                    println("Flow action in lib ran")
                }
            }

            class FlowActionPlugin implements Plugin<Project> {
                final FlowScope flowScope

                @Inject
                FlowActionPlugin(FlowScope flowScope) {
                    this.flowScope = flowScope
                }

                void apply(Project target) {
                    flowScope.always(PrintAction) {}
                }
            }

            apply type: FlowActionPlugin
        """

        when:
        succeeds 'help'

        then:
        outputContains("Flow action in lib ran")

        when:
        succeeds 'help'

        then:
        outputContains("Flow action in lib ran")
    }

    /**
     * Sets up an included build 'lib' that is configured by the root build, but has none of its tasks scheduled.
     * The build script of its 'lib:app' project must apply 'java-library' and declare the 'org.test:app:1.0' coordinates.
     */
    private void includedBuildWithoutScheduledWork() {
        settingsFile """
            rootProject.name = 'root'
            includeBuild 'lib'
        """
        buildFile """
            plugins {
                id 'java-library'
            }

            dependencies {
                implementation 'org.test:app:1.0'
            }

            // Resolve the graph (but not the artifacts) at configuration time to have 'lib' configured without scheduling any of its tasks.
            println("Resolved: " + configurations.compileClasspath.incoming.resolutionResult.allComponents*.id)
        """
        settingsFile "lib/settings.gradle", """
            rootProject.name = 'lib'
            include 'app'
        """
    }

    enum ScriptTarget {
        SETTINGS,
        PROJECT;

        String getFileName() {
            this == SETTINGS ? 'settings.gradle' : 'build.gradle'
        }

        String getTargetType() {
            toString().capitalize()
        }

        @Override
        String toString() {
            name().toLowerCase()
        }
    }
}
