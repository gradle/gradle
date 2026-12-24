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

package org.gradle.api.file

import groovy.test.NotYetImplemented
import org.gradle.api.tasks.TasksWithInputsAndOutputs
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import spock.lang.Issue

class FileCollectionLifecycleIntegrationTest extends AbstractIntegrationSpec implements TasksWithInputsAndOutputs {
    def "UPGRADED task #annotation configurable file collection is LENIENTLY implicitly finalized when task starts execution UNTIL NEXT MAJOR"() {
        executer.requireOwnGradleUserHomeDir("temp")
        buildFile << """
            import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty

            abstract class SomeTask extends DefaultTask {
                @ReplacesEagerProperty
                ${annotation}
                abstract ConfigurableFileCollection getProp()

                @TaskAction
                void go() {
                    println "value: " + prop.files
                }
            }

            task show(type: SomeTask) {
                def layout = project.layout
                prop.setFrom([layout.projectDir.file("in.txt")])
                doFirst {
                    prop.setFrom([layout.projectDir.file("other.txt")])
                }
            }
        """

        expect:
        executer.expectDocumentedDeprecationWarning("Changing property value of task ':show' property 'prop' at execution time. This behavior has been deprecated. Starting with Gradle 11, changing property value of task ':show' property 'prop' at execution time will become an error.")
        succeeds("show")
        outputContains("value: [${file('other.txt')}]")

        where:
        annotation     | _
        "@InputFiles"  | _
        "@OutputFiles" | _
    }

    def "task #annotation configurable file collection is implicitly finalized when task starts execution"() {
        executer.requireOwnGradleUserHomeDir("temp")
        buildFile << """
            abstract class SomeTask extends DefaultTask {
                $propertyInit

                ${annotation}
                $getter

                @TaskAction
                void go() {
                    println "value: " + prop.files
                }
            }

            task show(type: SomeTask) {
                def layout = project.layout
                prop.setFrom([layout.projectDir.file("in.txt")])
                doFirst {
                    prop.setFrom([layout.projectDir.file("other.txt")])
                }
            }
        """

        when:
        fails("show")

        then:
        failure.assertHasCause("The value for task ':show' property 'prop' is final and cannot be changed any further.")

        where:
        annotation     | getter                                                      | propertyInit
        "@InputFiles"  | "abstract ConfigurableFileCollection getProp()"             | ""
        "@OutputFiles" | "abstract ConfigurableFileCollection getProp()"             | ""
        "@InputFiles"  | "ConfigurableFileCollection getProp() { return this.prop }" | "private final ConfigurableFileCollection prop = project.objects.fileCollection()"
        "@OutputFiles" | "ConfigurableFileCollection getProp() { return this.prop }" | "private final ConfigurableFileCollection prop = project.objects.fileCollection()"
    }

    def "finalized file collection resolves locations and ignores later changes to source paths"() {
        buildFile """
            def files = objects.fileCollection()
            Integer counter = 0
            files.from { "a\${++counter}" }

            def names = ['b', 'c']
            files.from(names)

            assert files.files as List == [file('a1'), file('b'), file('c')]

            files.finalizeValue()

            assert counter == 2

            assert files.files as List == [file('a2'), file('b'), file('c')]

            counter = 45
            names.clear()

            assert files.files as List == [file('a2'), file('b'), file('c')]
        """

        expect:
        succeeds()
    }

    def "finalize on read file collection resolves locations and ignores later changes to source paths"() {
        buildFile """
            def files = objects.fileCollection()
            Integer counter = 0
            files.from { "a\${++counter}" }

            def names = ['b', 'c']
            files.from(names)

            assert files.files as List == [file('a1'), file('b'), file('c')]

            files.finalizeValueOnRead()

            assert counter == 1

            assert files.files as List == [file('a2'), file('b'), file('c')]

            counter = 45
            names.clear()

            assert files.files as List == [file('a2'), file('b'), file('c')]
        """

        expect:
        succeeds()
    }

    def "finalized file collection ignores later changes to nested file collections"() {
        buildFile """
            def nested = objects.fileCollection()
            def name = 'a'
            nested.from { name }

            def names = ['b', 'c']
            nested.from(names)

            def files = objects.fileCollection()
            files.from(nested)
            files.finalizeValue()
            name = 'ignore-me'
            names.clear()
            nested.from('ignore-me')

            assert files.files as List == [file('a'), file('b'), file('c')]
        """

        expect:
        succeeds()
    }

    def "finalized file collection still reflects changes to file system but not changes to locations"() {
        buildFile """
            def files = objects.fileCollection()
            def name = 'a'
            files.from {
                fileTree({ name }) {
                    include '**/*.txt'
                }
            }

            files.finalizeValue()
            name = 'b'

            assert files.files.empty

            file('a').mkdirs()
            def f1 = file('a/thing.txt')
            f1.text = 'thing'

            assert files.files as List == [f1]
        """

        expect:
        succeeds()
    }

    def "cannot mutate finalized file collection"() {
        buildFile """
            def files = objects.fileCollection()
            files.finalizeValue()

            task broken {
                doLast {
                    files.from('bad')
                }
            }
        """

        when:
        fails('broken')

        then:
        failure.assertHasCause("The value for this file collection is final and cannot be changed any further.")
    }

    def "can disallow changes to file collection without finalizing value"() {
        buildFile """
            def files = objects.fileCollection()
            def name = 'other'
            files.from { name }

            def names = ['b', 'c']
            files.from(names)

            files.disallowChanges()
            name = 'a'
            names.clear()

            assert files.files as List == [file('a')]

            files.from('broken')
        """

        when:
        fails('broken')

        then:
        failure.assertHasCause("The value for this file collection cannot be changed any further.")
    }

    def "can write but cannot read strict project file collection instance before project configuration completes"() {
        given:
        settingsFile << 'rootProject.name = "broken"'
        buildFile """
            interface ProjectModel {
                ConfigurableFileCollection getProp()
            }

            project.extensions.create('thing', ProjectModel.class)
            thing.prop.disallowUnsafeRead()
            thing.prop.from(layout.buildDirectory)

            try {
                thing.prop.files
            } catch(IllegalStateException e) {
                println("get files failed with: " + e.message)
            }

            def elements = thing.prop.elements
            try {
                elements.get()
            } catch(IllegalStateException e) {
                println("get elements failed with: " + e.message)
            }

            thing.prop.from = "some-file-1"

            afterEvaluate {
                thing.prop.from = ["some-file-2"]
                try {
                    thing.prop.files
                } catch(IllegalStateException e) {
                    println("get files in afterEvaluate failed with: " + e.message)
                }
                try {
                    thing.prop.elements.get()
                } catch(IllegalStateException e) {
                    println("get elements in afterEvaluate failed with: " + e.message)
                }
            }

            task show {
                def thing = project.thing
                // Task graph calculation is ok
                dependsOn {
                    println("value = " + thing.prop.files)
                    println("elements = " + thing.prop.elements.get())
                    try {
                        thing.prop.from = 'ignore me'
                    } catch(IllegalStateException e) {
                        println("set after read failed with: " + e.message)
                    }
                }
                doLast {
                    println("value = " + thing.prop.files)
                    println("elements = " + thing.prop.elements.get())
                }
            }
        """


        when:
        run("show")

        then:
        outputContains("get files failed with: Cannot query the value of extension 'thing' property 'prop' because configuration of root project 'broken' has not completed yet.")
        outputContains("get elements failed with: Cannot query the value of extension 'thing' property 'prop' because configuration of root project 'broken' has not completed yet.")
        outputContains("get files in afterEvaluate failed with: Cannot query the value of extension 'thing' property 'prop' because configuration of root project 'broken' has not completed yet.")
        outputContains("get elements in afterEvaluate failed with: Cannot query the value of extension 'thing' property 'prop' because configuration of root project 'broken' has not completed yet.")
        outputContains("set after read failed with: The value for extension 'thing' property 'prop' is final and cannot be changed any further.")
        output.count("value = [${file('some-file-2')}]") == 2
        output.count("elements = [${file('some-file-2')}]") == 2
    }

    def "can change value of strict file collection after project configuration completes and before the value has been read"() {
        given:
        settingsFile << 'rootProject.name = "broken"'
        buildFile """
            interface ProjectModel {
                ConfigurableFileCollection getProp()
            }

            project.extensions.create('thing', ProjectModel.class)
            thing.prop.disallowUnsafeRead()

            task show {
                def thing = project.thing
                dependsOn {
                    thing.prop.from("some-file")
                    println("value = " + thing.prop.files)
                    try {
                        thing.prop.from("ignore me")
                    } catch(IllegalStateException e) {
                        println("set failed with: " + e.message)
                    }
                }
                doLast {
                    println("value = " + thing.prop.files)
                }
            }
        """

        when:
        run("show")

        then:
        outputContains("set failed with: The value for extension 'thing' property 'prop' is final and cannot be changed any further.")
        output.count("value = [${file('some-file')}]") == 2
    }

    def "cannot finalize a strict file collection before project configuration completes"() {
        given:
        settingsFile << 'rootProject.name = "broken"'
        buildFile """
            interface ProjectModel {
                ConfigurableFileCollection getProp()
            }

            project.extensions.create('thing', ProjectModel.class)
            thing.prop.disallowUnsafeRead()

            try {
                thing.prop.finalizeValue()
            } catch(IllegalStateException e) {
                println("finalize failed with: " + e.message)
            }

            thing.prop.from("some-file")

            task show {
                def thing = project.thing
                dependsOn {
                    thing.prop.finalizeValue()
                    println("value = " + thing.prop.files)
                }
                doLast {
                    println("value = " + thing.prop.files)
                }
            }
        """

        when:
        run("show")

        then:
        outputContains("finalize failed with: Cannot finalize the value of extension 'thing' property 'prop' because configuration of root project 'broken' has not completed yet.")
        output.count("value = [${file('some-file')}]") == 2
    }

    private static final Map<String, String> CHANGE_UPSTREAM = [
        files: "thing.files.from('b')",
        dir: "thing.dir = layout.projectDirectory.dir('b')",
        zip: "thing.zip = layout.projectDirectory.file('b.zip')",
        tar: "thing.tar = layout.projectDirectory.file('b.tar')"
    ]

    private static final Map<String, String> READ_STRICT = [
        "property": "thing.strictProperty.get()",
        "file collection": "thing.strictFiles.files"
    ]

    @Issue("https://github.com/gradle/gradle/issues/12798")
    def "finalizes '#upstream' when strict #strict derived from #derived is read"() {
        given:
        file("content/a.txt").createFile()
        file("content").zipTo(file("a.zip"))
        file("content").tarTo(file("a.tar"))
        buildFile """
            interface ProjectModel {
                ConfigurableFileCollection getFiles()
                DirectoryProperty getDir()
                RegularFileProperty getZip()
                RegularFileProperty getTar()

                ListProperty<String> getStrictProperty()
                ConfigurableFileCollection getStrictFiles()
            }

            project.extensions.create('thing', ProjectModel.class)
            thing.files.from("a")
            thing.dir = layout.projectDirectory.dir("a")
            thing.zip = layout.projectDirectory.file("a.zip")
            thing.tar = layout.projectDirectory.file("a.tar")

            thing.strictProperty.disallowUnsafeRead()
            thing.strictProperty = (${derived}).elements.map { elements -> elements.collect { it.asFile.name } }
            thing.strictFiles.disallowUnsafeRead()
            thing.strictFiles.from(${derived})

            gradle.taskGraph.whenReady {
                ${READ_STRICT[strict]}
                ${CHANGE_UPSTREAM[upstream]}
            }

            task show
        """

        when:
        fails("show")

        then:
        failure.assertHasDescription("The value for extension 'thing' property '${upstream}' is final and cannot be changed any further.")

        where:
        derived                                                                                                   | upstream
        "thing.files"                                                                                             | "files"
        "thing.files + files('c')"                                                                                | "files"
        "files('c') + thing.files"                                                                                | "files"
        "thing.files.filter { true }"                                                                             | "files"
        "thing.files.minus(files('c'))"                                                                           | "files"
        "files('c').minus(thing.files)"                                                                           | "files"
        "thing.files.asFileTree"                                                                                  | "files"
        "thing.files.asFileTree.matching { include '**' }"                                                        | "files"
        "files(thing.dir)"                                                                                        | "dir"
        "fileTree(thing.dir)"                                                                                     | "dir"
        "fileTree(thing.dir).matching { include '**' }"                                                           | "dir"
        "thing.dir.asFileTree"                                                                                    | "dir"
        "thing.dir.files('x')"                                                                                    | "dir"
        "objects.sourceDirectorySet('s', 's').srcDir(thing.dir)"                                                  | "dir"
        "objects.sourceDirectorySet('s', 's').srcDir(thing.dir).sourceDirectories"                                | "dir"
        "objects.sourceDirectorySet('all', 'all').source(objects.sourceDirectorySet('s', 's').srcDir(thing.dir))" | "dir"
        "zipTree(thing.zip)"                                                                                      | "zip"
        "zipTree(thing.zip).matching { include '**' }"                                                            | "zip"
        "tarTree(thing.tar)"                                                                                      | "tar"

        combined:
        strict << ["property", "file collection"]
    }

    @Issue("https://github.com/gradle/gradle/issues/12798")
    def "finalizes '#upstream' when strict file collection is read using #method"() {
        given:
        buildFile """
            interface ProjectModel {
                ConfigurableFileCollection getStrict()
                ConfigurableFileCollection getFiles()
                DirectoryProperty getDir()
            }

            project.extensions.create('thing', ProjectModel.class)
            thing.strict.disallowUnsafeRead()
            thing.strict.from(thing.files)
            thing.files.from(thing.dir)
            thing.dir = layout.projectDirectory.dir("a")

            gradle.taskGraph.whenReady {
                thing.strict.${method}
                ${CHANGE_UPSTREAM[upstream]}
            }

            task show
        """

        when:
        fails("show")

        then:
        failure.assertHasDescription("The value for extension 'thing' property '${upstream}' is final and cannot be changed any further.")

        where:
        method << ["getFiles()", "getElements().get()", "finalizeValue()"]

        combined:
        upstream << ["files", "dir"]
    }

    @Issue("https://github.com/gradle/gradle/issues/12798")
    def "strict file collection reports upstream property with no value"() {
        given:
        buildFile """
            interface ProjectModel {
                ConfigurableFileCollection getStrict()
                RegularFileProperty getFile()
            }

            project.extensions.create('thing', ProjectModel.class)
            thing.strict.disallowUnsafeRead()
            thing.strict.from(thing.file)

            gradle.taskGraph.whenReady {
                thing.strict.files
            }

            task show
        """

        when:
        fails("show")

        then:
        failure.assertHasDescription("Cannot query the value of extension 'thing' property 'file' because it has no value available.")
    }

    @NotYetImplemented
    def "finalizing value on read with a ConfigurableFileCollection does not lose dependency information"() {
        buildFile """
            abstract class Generate extends DefaultTask {
                @OutputDirectory
                abstract DirectoryProperty getOutputDirectory()

                @TaskAction
                void generate() {
                    def outputFile = outputDirectory.get().file("generated.txt").asFile
                    outputFile.text = "generated file"
                }
            }

            def generateFile = tasks.register('generate', Generate) {
                outputDirectory.convention(layout.buildDirectory)
            }

            interface ProjectModel {
                ConfigurableFileCollection getGeneratedFiles()
            }

            def thing = project.extensions.create("thing", ProjectModel)
            thing.generatedFiles.from(generateFile)
            thing.generatedFiles.finalizeValueOnRead()

            task show {
                dependsOn thing.generatedFiles
            }
        """
        when:
        run("show")
        then:
        result.assertTasksScheduled(":generate", ":show")
    }
}
