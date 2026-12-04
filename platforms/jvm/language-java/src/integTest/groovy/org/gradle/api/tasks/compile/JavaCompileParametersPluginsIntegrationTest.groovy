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

package org.gradle.api.tasks.compile

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.test.fixtures.dsl.GradleDsl

class JavaCompileParametersPluginsIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        file("src/main/java/Main.java") << "public class Main {}"
    }

    def "parameters can be configured from plugins in Kotlin, static Groovy and Java"() {
        file("buildSrc/build.gradle.kts") << """
            plugins {
                `kotlin-dsl`
                groovy
            }
            ${mavenCentralRepository(GradleDsl.KOTLIN)}
        """
        file("buildSrc/src/main/kotlin/kts-convention.gradle.kts") << """
            tasks.withType<JavaCompile>().configureEach {
                parameters.configure {
                    val narrow: JavaCompileParameters = this
                    options {
                        encoding = "UTF-8"
                    }
                }
            }
        """
        file("buildSrc/src/main/kotlin/KotlinParametersPlugin.kt") << """
            import org.gradle.api.Plugin
            import org.gradle.api.Project
            import org.gradle.api.tasks.compile.CompileOptionsParameters
            import org.gradle.api.tasks.compile.JavaCompile
            import org.gradle.api.tasks.compile.JavaCompileParameters
            import org.gradle.kotlin.dsl.assign
            import org.gradle.kotlin.dsl.configure

            class KotlinParametersPlugin : Plugin<Project> {
                override fun apply(project: Project) {
                    project.tasks.named("compileJava", JavaCompile::class.java) {
                        parameters.configure {
                            val narrow: JavaCompileParameters = this
                            options {
                                val nested: CompileOptionsParameters = this
                                forkOptions {
                                    memoryMaximumSize = "1g"
                                }
                            }
                        }
                    }
                }
            }
        """
        file("buildSrc/src/main/groovy/GroovyParametersPlugin.groovy") << """
            import groovy.transform.CompileStatic
            import org.gradle.api.Plugin
            import org.gradle.api.Project
            import org.gradle.api.tasks.compile.CompileOptionsParameters
            import org.gradle.api.tasks.compile.DebugOptionsParameters
            import org.gradle.api.tasks.compile.JavaCompile
            import org.gradle.api.tasks.compile.JavaCompileParameters

            @CompileStatic
            class GroovyParametersPlugin implements Plugin<Project> {
                void apply(Project project) {
                    project.tasks.named("compileJava", JavaCompile).configure { JavaCompile task ->
                        // The configure extension is not visible to static Groovy: the generated gradleApi() jar
                        // keeps one Groovy extension module descriptor only
                        task.parameters.with {
                            JavaCompileParameters narrow = it
                            sourceCompatibility.set('11')
                            options { CompileOptionsParameters o ->
                                o.debugOptions { DebugOptionsParameters d ->
                                    d.debugLevel.set('source')
                                }
                            }
                        }
                    }
                }
            }
        """
        file("buildSrc/src/main/java/JavaParametersPlugin.java") << """
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            import org.gradle.api.tasks.compile.JavaCompile;
            import org.gradle.api.tasks.compile.JavaCompileParameters;

            public class JavaParametersPlugin implements Plugin<Project> {
                public void apply(Project project) {
                    project.getTasks().named("compileJava", JavaCompile.class, task -> {
                        JavaCompileParameters parameters = task.getParameters();
                        parameters.getTargetCompatibility().set("17");
                        parameters.options(options -> options.getForkOptions().getJvmArgs().add("-Dfrom.java=true"));
                        parameters.getOptions().forkOptions(fork -> fork.getExecutable().set("javac"));
                        parameters.getOptions().debugOptions(debug -> debug.getDebugLevel().convention("lines"));
                    });
                }
            }
        """
        buildFile """
            plugins {
                id 'java'
                id 'kts-convention'
            }
            apply plugin: KotlinParametersPlugin
            apply plugin: GroovyParametersPlugin
            apply plugin: JavaParametersPlugin

            tasks.named('compileJava', JavaCompile) {
                println("precompiled script: " + options.encoding)
                println("kotlin class: " + options.forkOptions.memoryMaximumSize)
                println("static groovy: " + sourceCompatibility + " " + options.debugOptions.debugLevel)
                println("java: " + targetCompatibility + " " + options.forkOptions.jvmArgs + " " + options.forkOptions.executable)
            }
        """

        when:
        succeeds("compileJava", "--dry-run")

        then:
        outputContains("precompiled script: UTF-8")
        outputContains("kotlin class: 1g")
        outputContains("static groovy: 11 source")
        outputContains("java: 17 [-Dfrom.java=true] javac")
    }

    def "a third-party subclass keeps its own properties and overrides"() {
        file("buildSrc/src/main/java/MyCompile.java") << """
            import org.gradle.api.file.FileCollection;
            import org.gradle.api.provider.Property;
            import org.gradle.api.tasks.CompileClasspath;
            import org.gradle.api.tasks.Input;
            import org.gradle.api.tasks.Internal;
            import org.gradle.api.tasks.compile.JavaCompile;

            public abstract class MyCompile extends JavaCompile {
                private String ownTarget = "own";

                @Input
                public abstract Property<String> getFlavor();

                // Changes the annotation only
                @Override
                @Internal
                public String getSourceCompatibility() {
                    return super.getSourceCompatibility();
                }

                // Changes the value
                @Override
                @Input
                public String getTargetCompatibility() {
                    return "from-override";
                }

                // Own storage
                @Override
                @CompileClasspath
                public FileCollection getClasspath() {
                    return getProject().files("own.jar");
                }
            }
        """
        buildFile """
            plugins { id 'java' }

            tasks.register('myCompile', MyCompile) {
                flavor = 'vanilla'
                source = fileTree('src/main/java')
                destinationDirectory = layout.buildDirectory.dir('my-classes')
                parameters.configure {
                    sourceCompatibility = '11'
                    targetCompatibility = '11'
                    classpath.from('lazy.jar')
                }
                def names = inputs.properties.keySet().findAll { it in ['flavor', 'sourceCompatibility', 'targetCompatibility'] }.sort()
                println("inputs: " + names)
                println("targetCompatibility input: " + inputs.properties.targetCompatibility)
                println("classpath: " + classpath.files*.name + " parameters: " + parameters.classpath.files*.name)
                println("parameters type: " + (parameters instanceof JavaCompileParameters))
            }
        """

        when:
        succeeds("myCompile", "--dry-run")

        then:
        outputContains("inputs: [flavor, targetCompatibility]")
        outputContains("targetCompatibility input: from-override")
        outputContains("classpath: [own.jar] parameters: [lazy.jar]")
        outputContains("parameters type: true")
    }

    def "a subclass with its own getParameters member of another type does not compile"() {
        buildFile """
            plugins { id 'java' }

            abstract class BadCompile extends JavaCompile {
                @Internal
                String getParameters() { 'x' }
            }
            tasks.register('bad', BadCompile)
        """

        when:
        fails("bad", "--dry-run")

        then:
        failure.assertHasErrorOutput("The return type of java.lang.String getParameters() in BadCompile is incompatible with org.gradle.api.tasks.compile.JavaCompileParameters in org.gradle.api.tasks.compile.JavaCompile")
    }

    def "a subclass that narrows parameters to a third-party type: #description"() {
        buildFile """
            plugins { id 'java' }

            ${annotation}
            interface MyParameters extends JavaCompileParameters {
                Property<String> getExtra()
            }

            abstract class NarrowCompile extends JavaCompile {
                @Internal
                abstract MyParameters getParameters()
            }
            tasks.register('narrow', NarrowCompile) {
                parameters.configure {
                    extra = 'x'
                    sourceCompatibility = '11'
                }
                println("narrowed: " + parameters.extra.get() + " " + sourceCompatibility)
            }
        """

        when:
        succeeds("narrow", "--dry-run")

        then:
        outputContains("narrowed: x 11")

        where:
        description                  | annotation
        "with @ManagedType"          | "@org.gradle.api.model.ManagedType"
    }

    def "a subclass that narrows parameters to a third-party type without @ManagedType fails"() {
        buildFile """
            plugins { id 'java' }

            interface MyParameters extends JavaCompileParameters {
                Property<String> getExtra()
            }

            abstract class NarrowCompile extends JavaCompile {
                @Internal
                abstract MyParameters getParameters()
            }
            tasks.register('narrow', NarrowCompile)
        """

        when:
        fails("narrow", "--dry-run")

        then:
        failure.assertHasCause("Cannot have abstract method NarrowCompile.getParameters(): MyParameters. The parameters belong to org.gradle.api.tasks.compile.JavaCompile and cannot be narrowed by NarrowCompile: Gradle cannot create MyParameters. Declare the properties on the task itself instead.")
    }

    def "the task action uses the value of an overridden eager getter, not parameters"() {
        file("buildSrc/src/main/java/OverridingCompile.java") << """
            import org.gradle.api.tasks.Input;
            import org.gradle.api.tasks.compile.JavaCompile;

            public abstract class OverridingCompile extends JavaCompile {
                @Override
                @Input
                public String getSourceCompatibility() {
                    return "11";
                }

                @Override
                @Input
                public String getTargetCompatibility() {
                    return "11";
                }
            }
        """
        buildFile """
            plugins { id 'java' }

            tasks.register('overriding', OverridingCompile) {
                source = fileTree('src/main/java')
                classpath = files()
                destinationDirectory = layout.buildDirectory.dir('overriding')
                parameters.configure {
                    sourceCompatibility = '17'
                    targetCompatibility = '17'
                }
                println("parameters: " + parameters.targetCompatibility.get() + " input: " + inputs.properties.targetCompatibility)
            }
        """

        when:
        succeeds("overriding")

        then:
        outputContains("parameters: 17 input: 11")
        // The class file major version of Java 11
        def bytes = file("build/overriding/Main.class").bytes
        ((bytes[6] << 8) | bytes[7]) == 55
    }

    def "a getter that fails when Gradle attaches the outputs at construction fails task creation"() {
        buildFile """
            @org.gradle.api.model.ManagedType
            interface ThrowingParameters extends TaskParameters {
                RegularFileProperty getOut()
            }

            abstract class ThrowingTask extends DefaultTask {
                @Internal
                abstract ThrowingParameters getParameters()

                @OutputFile
                RegularFileProperty getOut() {
                    throw new IllegalStateException("broken getter")
                }
            }

            tasks.register('throwing', ThrowingTask)
        """

        when:
        fails("throwing")

        then:
        failure.assertHasCause("Could not create task ':throwing'.")
        failure.assertHasCause("Could not create task of type 'ThrowingTask'.")
        failure.assertHasCause("broken getter")
    }

    def "a second producer for a backing property is an error"() {
        buildFile """
            import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty

            interface Shared {
                RegularFileProperty getOut()
            }

            @org.gradle.api.model.ManagedType
            interface OwnParameters extends TaskParameters {
                Property<String> getText()
            }

            abstract class SharingTask extends DefaultTask {
                @Internal
                abstract OwnParameters getParameters()

                @Internal
                final Shared shared

                @javax.inject.Inject
                SharingTask(Shared shared) {
                    this.shared = shared
                }

                @OutputFile
                @BackedByLazyProperty("shared.out")
                File getOut() {
                    return shared.out.get().asFile
                }
            }

            def shared = objects.newInstance(Shared)
            shared.out = layout.buildDirectory.file('shared.txt')
            tasks.register('first', SharingTask, shared)
            tasks.register('second', SharingTask, shared)
            tasks.register('both') {
                dependsOn('first', 'second')
            }
            tasks.register('consumer') {
                def location = shared.out
                inputs.files(location)
                doLast { }
            }
        """

        when:
        fails("both", "consumer")

        then:
        failure.assertHasCause("Could not create task ':second'.")
        failure.assertHasCause("Property 'out' is already declared as an output property of task ':first' (type SharingTask). Cannot also declare it as an output property of task ':second' (type SharingTask).")
    }


    def "a backing path through an object that is set after construction fails task creation"() {
        buildFile """
            import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty

            interface Shared {
                RegularFileProperty getOut()
            }

            @org.gradle.api.model.ManagedType
            interface OwnParameters extends TaskParameters {
                Property<String> getText()
            }

            abstract class LateTask extends DefaultTask {
                @Internal
                abstract OwnParameters getParameters()

                @Internal
                Shared shared

                @OutputFile
                @BackedByLazyProperty("shared.out")
                File getOut() {
                    return shared.out.get().asFile
                }
            }

            def shared = objects.newInstance(Shared)
            tasks.register('late', LateTask) { it.shared = shared }
        """

        when:
        fails("late")

        then:
        failure.assertHasCause("Cannot resolve @BackedByLazyProperty(\"shared.out\") of LateTask.getOut(): segment 'shared' is null.")
    }

}
