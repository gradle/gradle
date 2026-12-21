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

package org.gradle.api

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

/**
 * Runs the same scripts against an extension type with eager file properties and its replaced equivalent.
 */
class ReplacedExtensionFilesIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        // Warnings are verified in ReplacedExtensionDeprecationIntegrationTest
        executer.beforeExecute { noDeprecationChecks() }
    }

    private void plugin(String version) {
        version == "concrete" ? concreteType() : replacedType()
        file("buildSrc/src/main/resources/META-INF/gradle-plugins/acme.publish.properties") << "implementation-class=acme.PublishPlugin\n"
    }

    private void concreteType() {
        javaFile "buildSrc/src/main/java/acme/PublishingExtension.java", """
            package acme;
            import java.io.File;
            import java.util.LinkedHashSet;
            import java.util.Set;
            import org.gradle.api.file.FileCollection;
            public class PublishingExtension {
                private File output;
                private File outputDir;
                private FileCollection classpath;
                private Set<File> sources = new LinkedHashSet<>();
                public File getOutput() { return output; }
                public void setOutput(File value) { output = value; }
                public File getOutputDir() { return outputDir; }
                public void setOutputDir(File value) { outputDir = value; }
                public FileCollection getClasspath() { return classpath; }
                public void setClasspath(FileCollection value) { classpath = value; }
                public Set<File> getSources() { return sources; }
                public void setSources(Set<File> value) { sources = value; }
            }
        """
        javaFile "buildSrc/src/main/java/acme/PublishPlugin.java", """
            package acme;
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            public class PublishPlugin implements Plugin<Project> {
                public void apply(Project project) {
                    PublishingExtension publishing = project.getExtensions().create("publishing", PublishingExtension.class);
                    publishing.setOutput(project.file("default.txt"));
                    publishing.setClasspath(project.files("default.jar"));
                    publishing.getSources().add(project.file("default.src"));
                }
            }
        """
    }

    private void replacedType() {
        javaFile "buildSrc/src/main/java/acme/PublicationSpec.java", """
            package acme;
            import org.gradle.api.file.ConfigurableFileCollection;
            import org.gradle.api.file.DirectoryProperty;
            import org.gradle.api.file.RegularFileProperty;
            public abstract class PublicationSpec {
                public abstract RegularFileProperty getOutput();
                public abstract DirectoryProperty getOutputDir();
                public abstract ConfigurableFileCollection getClasspath();
                public abstract ConfigurableFileCollection getSources();
            }
        """
        javaFile "buildSrc/src/main/java/acme/PublishingExtension.java", """
            package acme;
            import java.io.File;
            import java.util.Set;
            import org.gradle.api.file.FileCollection;
            import org.gradle.api.model.ReplacedByType;
            @Deprecated
            @ReplacedByType(value = PublicationSpec.class, removedIn = "3.0")
            public abstract class PublishingExtension {
                public abstract File getOutput();
                public abstract void setOutput(File value);
                public abstract File getOutputDir();
                public abstract void setOutputDir(File value);
                public abstract FileCollection getClasspath();
                public abstract void setClasspath(FileCollection value);
                public abstract Set<File> getSources();
                public abstract void setSources(Set<File> value);
            }
        """
        javaFile "buildSrc/src/main/java/acme/PublishPlugin.java", """
            package acme;
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            public class PublishPlugin implements Plugin<Project> {
                public void apply(Project project) {
                    PublicationSpec spec = project.getExtensions().create("publication", PublicationSpec.class);
                    spec.getOutput().convention(project.getLayout().getProjectDirectory().file("default.txt"));
                    spec.getClasspath().convention("default.jar");
                    spec.getSources().convention("default.src");
                    project.getExtensions().create("publishing", PublishingExtension.class, spec);
                }
            }
        """
    }

    private List<String> scriptOutput() {
        output.readLines().findAll { it.startsWith("> ") && it.contains(" => ") }
    }

    def "unchanged Groovy script behaves the same with the #version type"() {
        plugin(version)
        buildFile '''
            plugins { id("acme.publish") }

            def show = { what, value -> println("> $what => $value") }
            def showFiles = { what, files -> println("> $what => ${files.collect { it.name }}") }

            show("default file", publishing.output.name)
            show("unset dir", publishing.outputDir)
            publishing {
                output = file("out.txt")
                outputDir = file("out")
            }
            show("file", publishing.output == file("out.txt"))
            show("dir", publishing.outputDir == file("out"))
            show("child", new File(publishing.outputDir, "x").name)
            publishing.output = null
            show("null file", publishing.output)

            showFiles("default classpath", publishing.classpath)
            publishing.classpath += files("a.jar")
            publishing.classpath += files("b.jar")
            showFiles("append", publishing.classpath)
            publishing.classpath = files("first.jar") + publishing.classpath
            showFiles("prepend", publishing.classpath)
            publishing.classpath -= files("a.jar")
            showFiles("subtract", publishing.classpath)
            publishing.classpath = publishing.classpath.filter { it.name != "b.jar" }
            showFiles("filter", publishing.classpath)
            publishing.classpath = files(publishing.classpath, "c.jar")
            showFiles("wrap", publishing.classpath)
            publishing.classpath = publishing.classpath
            showFiles("self", publishing.classpath)
            publishing { classpath = files("only.jar") }
            showFiles("assign", publishing.classpath.files)

            showFiles("default set", publishing.sources)
            publishing.sources.add(file("a"))
            publishing.sources << file("b")
            showFiles("add", publishing.sources)
            publishing.sources += file("c")
            showFiles("plus assign", publishing.sources)
            publishing.sources.remove(file("a"))
            publishing.sources.removeAll { it.name == "b" }
            showFiles("remove", publishing.sources)
            publishing.sources = publishing.sources
            show("contains", publishing.sources.contains(file("c")) && publishing.sources.size() == 2)
            publishing.sources = [file("d")] as Set
            showFiles("assign set", publishing.sources)
            publishing.sources.clear()
            show("clear", publishing.sources.empty)
        '''

        when:
        succeeds("help")

        then:
        scriptOutput() == [
            "> default file => default.txt",
            "> unset dir => null",
            "> file => true",
            "> dir => true",
            "> child => x",
            "> null file => null",
            "> default classpath => [default.jar]",
            "> append => [default.jar, a.jar, b.jar]",
            "> prepend => [first.jar, default.jar, a.jar, b.jar]",
            "> subtract => [first.jar, default.jar, b.jar]",
            "> filter => [first.jar, default.jar]",
            "> wrap => [first.jar, default.jar, c.jar]",
            "> self => [first.jar, default.jar, c.jar]",
            "> assign => [only.jar]",
            "> default set => [default.src]",
            "> add => [default.src, a, b]",
            "> plus assign => [default.src, a, b, c]",
            "> remove => [default.src, c]",
            "> contains => true",
            "> assign set => [d]",
            "> clear => true",
        ]

        where:
        version << ["concrete", "replaced"]
    }

    def "unchanged Kotlin script behaves the same with the #version type"() {
        plugin(version)
        buildKotlinFile '''
            plugins { id("acme.publish") }

            fun show(what: String, value: Any?) = println("> $what => $value")
            fun showFiles(what: String, files: Iterable<File>) = println("> $what => ${files.map { it.name }}")

            show("default file", publishing.output.name)
            show("unset dir", publishing.outputDir)
            publishing {
                output = file("out.txt")
                outputDir = file("out")
            }
            show("file", publishing.output == file("out.txt"))
            show("child", publishing.outputDir.resolve("x").name)

            publishing.classpath += files("a.jar")
            showFiles("append", publishing.classpath)
            publishing.classpath = files("first.jar") + publishing.classpath
            showFiles("prepend", publishing.classpath)
            publishing.classpath -= files("a.jar")
            showFiles("subtract", publishing.classpath)

            publishing.sources.add(file("a"))
            publishing.sources.remove(file("default.src"))
            showFiles("set", publishing.sources)
            publishing.sources = setOf(file("b"))
            showFiles("assign set", publishing.sources)
        '''

        when:
        succeeds("help")

        then:
        scriptOutput() == [
            "> default file => default.txt",
            "> unset dir => null",
            "> file => true",
            "> child => x",
            "> append => [default.jar, a.jar]",
            "> prepend => [first.jar, default.jar, a.jar]",
            "> subtract => [first.jar, default.jar]",
            "> set => [a]",
            "> assign set => [b]",
        ]

        where:
        version << ["concrete", "replaced"]
    }

    def "unchanged script can use files of the #version type in tasks"() {
        plugin(version)
        buildFile """
            plugins { id("acme.publish") }

            def producer = tasks.register("producer") {
                def out = file("produced.jar")
                outputs.file(out)
                doLast { out.text = "produced" }
            }
            publishing.classpath += files(producer)
            publishing.sources.add(file("a"))
            tasks.register("show") {
                def classpath = publishing.classpath
                def sources = publishing.sources
                def output = publishing.output
                inputs.files(classpath)
                doLast {
                    println("> classpath => " + classpath.collect { it.name })
                    println("> sources => " + sources.collect { it.name })
                    println("> output => " + output.name)
                }
            }
        """
        def expected = ["> classpath => [default.jar, produced.jar]", "> sources => [default.src, a]", "> output => default.txt"]

        when:
        succeeds("show")

        then:
        result.assertTaskExecuted(":producer")
        scriptOutput() == expected

        when:
        succeeds("show")

        then:
        scriptOutput() == expected

        where:
        version << ["concrete", "replaced"]
    }

    def "relative file is #description with the #version type"() {
        plugin(version)
        buildFile """
            plugins { id("acme.publish") }
            publishing.output = new File("out.txt")
            println("> absolute => " + publishing.output.absolute)
            println("> in project => " + (publishing.output == file("out.txt")))
        """

        when:
        succeeds("help")

        then:
        scriptOutput() == ["> absolute => $resolved", "> in project => $resolved"]

        where:
        version    | resolved | description
        "concrete" | false    | "returned as is"
        "replaced" | true     | "resolved against the project directory"
    }

    def "file collections set to null are #description with the #version type"() {
        plugin(version)
        buildFile """
            plugins { id("acme.publish") }
            publishing.classpath = null
            publishing.sources = null
            println("> classpath => " + publishing.classpath?.files)
            println("> sources => " + publishing.sources)
        """

        when:
        succeeds("help")

        then:
        scriptOutput() == ["> classpath => $value", "> sources => $value"]

        where:
        version    | value  | description
        "concrete" | "null" | "null"
        "replaced" | "[]"   | "empty"
    }
}
