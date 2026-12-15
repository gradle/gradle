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

package org.gradle.api.tasks.javadoc

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.modes.ToBeFixedForConfigurationCache

class JavadocParametersPluginsIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        javaClass("p", "Main")
    }

    private void javaClass(String pkg, String name, String dir = "") {
        file("${dir}src/main/java/${pkg}/${name}.java") << """
            package ${pkg};
            /** ${name}. */
            public class ${name} {
                /** Creates it. */
                public ${name}() {}
            }
        """
    }

    def "a buildSrc plugin creates options with new and copies them into the task"() {
        file("buildSrc/src/main/java/CopyOptionsPlugin.java") << """
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            import org.gradle.api.tasks.javadoc.Javadoc;
            import org.gradle.external.javadoc.StandardJavadocDocletOptions;

            public class CopyOptionsPlugin implements Plugin<Project> {
                @Override
                public void apply(Project project) {
                    project.getTasks().withType(Javadoc.class).configureEach(task -> {
                        StandardJavadocDocletOptions template = new StandardJavadocDocletOptions();
                        template.windowTitle("From template").header("Header from template");
                        template.getJFlags().add("-Dfrom.template=true");
                        StandardJavadocDocletOptions copy = new StandardJavadocDocletOptions(template);

                        StandardJavadocDocletOptions target = (StandardJavadocDocletOptions) task.getOptions();
                        target.setWindowTitle(copy.getWindowTitle());
                        target.setHeader(copy.getHeader());
                        target.setJFlags(copy.getJFlags());
                        target.addStringOption("Xdoclint:none", "-quiet");
                    });
                }
            }
        """
        buildFile """
            plugins { id 'java' }
            apply plugin: CopyOptionsPlugin

            tasks.named('javadoc', Javadoc) {
                parameters.options.bottom = 'Bottom from parameters'
                println("lazy view: " + parameters.options.windowTitle.get() + " " + parameters.options.JFlags.get())
            }
        """

        when:
        succeeds("javadoc")

        then:
        outputContains("lazy view: From template [-Dfrom.template=true]")
        def optionsFile = file("build/tmp/javadoc/javadoc.options").text
        optionsFile.contains("-windowtitle 'From template'")
        optionsFile.contains("-header 'Header from template'")
        optionsFile.contains("-bottom 'Bottom from parameters'")
        optionsFile.contains("-Xdoclint:none '-quiet'")
    }

    def "a buildSrc subclass of Javadoc shares parameters and keeps its overrides"() {
        file("buildSrc/src/main/java/MyJavadoc.java") << """
            import org.gradle.api.tasks.Input;
            import org.gradle.api.tasks.Internal;
            import org.gradle.api.tasks.javadoc.Javadoc;

            public abstract class MyJavadoc extends Javadoc {
                private String marker = "none";

                @Input
                public String getMarker() {
                    return marker;
                }

                public void setMarker(String marker) {
                    this.marker = marker;
                }

                @Override
                @Internal
                public String getTitle() {
                    return "Overridden " + super.getTitle();
                }
            }
        """
        buildFile """
            plugins { id 'java' }

            tasks.register('myJavadoc', MyJavadoc) {
                source = sourceSets.main.allJava
                classpath = sourceSets.main.compileClasspath
                destinationDir = file('build/my-javadoc')
                marker = 'set'
                parameters.title = 'from parameters'
                parameters.options.header = 'Header from parameters'
                println("parameters type: " + (parameters instanceof JavadocParameters))
                println("title: " + title)
                println("inputs: " + inputs.properties.keySet().findAll { it in ['title', 'marker'] }.sort())
            }
        """

        when:
        succeeds("myJavadoc")

        then:
        outputContains("parameters type: true")
        outputContains("title: Overridden from parameters")
        outputContains("inputs: [marker]")
        def optionsFile = file("build/tmp/myJavadoc/javadoc.options").text
        optionsFile.contains("-windowtitle 'Overridden from parameters'")
        optionsFile.contains("-header 'Header from parameters'")
    }

    def "options are copied from one Javadoc task to another, eagerly and lazily"() {
        file("pl/package-list") << "a\n"
        buildFile """
            plugins { id 'java' }

            def javadocTask = tasks.named('javadoc', Javadoc) {
                options.windowTitle = 'Source title'
                options.JFlags = ['-Dfrom.source=true']
                parameters.options.linksOffline.add(new JavadocOfflineLink('https://example.com/a/', file('pl').absolutePath))
                parameters.options.groups.put('Group', ['p*'])
            }

            tasks.register('aggregate', Javadoc) {
                source = sourceSets.main.allJava
                classpath = sourceSets.main.compileClasspath
                destinationDir = file('build/aggregate')
                def from = javadocTask.get().options as StandardJavadocDocletOptions
                def to = options as StandardJavadocDocletOptions
                to.linksOffline = from.linksOffline
                to.JFlags = from.JFlags
                parameters.options.windowTitle = javadocTask.flatMap { it.parameters.options.windowTitle }
                parameters.options.groups = javadocTask.flatMap { it.parameters.options.groups }
            }
        """

        when:
        succeeds("aggregate")

        then:
        def optionsFile = file("build/tmp/aggregate/javadoc.options").text
        optionsFile.contains("-windowtitle 'Source title'")
        optionsFile.contains("-linkoffline 'https://example.com/a/' '${file('pl').absolutePath.replace('\\', '\\\\')}'")
        optionsFile.contains("-group \"Group\" \"p*\"")
    }

    def "a task that returns its own MinimalJavadocOptions fails as in Gradle 9.9.3"() {
        file("buildSrc/build.gradle") << """
            plugins { id 'groovy' }
            dependencies {
                implementation gradleApi()
                implementation localGroovy()
            }
        """
        file("buildSrc/src/main/groovy/DelegatingOptions.groovy") << """
            import org.gradle.external.javadoc.MinimalJavadocOptions
            import org.gradle.external.javadoc.StandardJavadocDocletOptions

            class DelegatingOptions implements MinimalJavadocOptions {
                @Delegate(interfaces = false, includeTypes = MinimalJavadocOptions)
                private final StandardJavadocDocletOptions delegate = new StandardJavadocDocletOptions()
            }
        """
        file("buildSrc/src/main/groovy/MinimalOptionsJavadoc.groovy") << """
            import org.gradle.api.tasks.Nested
            import org.gradle.api.tasks.javadoc.Javadoc
            import org.gradle.external.javadoc.MinimalJavadocOptions

            abstract class MinimalOptionsJavadoc extends Javadoc {
                private final DelegatingOptions own = new DelegatingOptions()

                @Override
                @Nested
                MinimalJavadocOptions getOptions() {
                    return own
                }
            }
        """
        buildFile """
            plugins { id 'java' }

            tasks.register('minimal', MinimalOptionsJavadoc) {
                source = sourceSets.main.allJava
                classpath = sourceSets.main.compileClasspath
                destinationDir = file('build/minimal')
                options.windowTitle = 'Own'
                parameters.options.windowTitle = 'Lazy'
                println("eager: " + options.windowTitle + ", lazy: " + parameters.options.windowTitle.get())
            }
        """

        when:
        fails("minimal")

        then:
        outputContains("eager: Own, lazy: Lazy")
        failure.assertHasCause("class DelegatingOptions cannot be cast to class org.gradle.external.javadoc.StandardJavadocDocletOptions")
    }

    // Gradle 9.9.3 reports the same problem: the plugin's collectJavadocClasspath task captures a Javadoc task
    @ToBeFixedForConfigurationCache(because = "io.freefair.aggregate-javadoc-legacy captures a task in a task action")
    def "the freefair Javadoc plugins compiled against Gradle 9 work with parameters"() {
        file("pl/package-list") << "a\n"
        javaClass("a", "A", "a/")
        javaClass("b", "B", "b/")
        settingsFile << """
            rootProject.name = 'ff'
            include 'a', 'b'
        """
        buildFile """
            plugins {
                id 'io.freefair.aggregate-javadoc-legacy' version '9.1.0'
            }
            subprojects {
                apply plugin: 'java'
                apply plugin: 'io.freefair.javadoc-utf-8'
                ${mavenCentralRepository()}
            }
            project(':a') {
                tasks.named('javadoc', Javadoc) {
                    parameters.options.linksOffline.add(new JavadocOfflineLink('https://example.com/a/', rootProject.file('pl').absolutePath))
                    parameters.options.JFlags.add('-Dfrom.a=1')
                }
            }
            project(':b') {
                tasks.named('javadoc', Javadoc) {
                    options.linksOffline('https://example.com/b/', rootProject.file('pl').absolutePath)
                    options.JFlags << '-Dfrom.b=1'
                }
            }
            tasks.named('aggregateJavadoc') {
                doFirst {
                    println("AGG offline " + options.linksOffline.collect { it.extDocUrl } + " jflags " + options.JFlags)
                }
            }
        """

        when:
        succeeds("aggregateJavadoc", ":a:javadoc")

        then:
        outputContains("AGG offline [https://example.com/a/, https://example.com/b/] jflags [-Dfrom.a=1, -Dfrom.b=1]")
        def optionsFile = file("build/tmp/aggregateJavadoc/javadoc.options").text
        optionsFile.contains("-linkoffline 'https://example.com/a/'")
        optionsFile.contains("-linkoffline 'https://example.com/b/'")
        def subprojectOptions = file("a/build/tmp/javadoc/javadoc.options").text
        subprojectOptions.contains("-encoding 'UTF-8'")
        subprojectOptions.contains("-docencoding 'UTF-8'")
        subprojectOptions.contains("-charset 'UTF-8'")
    }
}
