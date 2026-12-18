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

package org.gradle.internal.cc.impl.isolated

import org.gradle.initialization.StartParameterBuildOptions
import org.gradle.integtests.fixtures.daemon.DaemonLogsAnalyzer
import org.gradle.integtests.fixtures.daemon.DaemonsFixture
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions

import static org.hamcrest.CoreMatchers.containsString

class IsolatedProjectsIncrementalConfigurationIntegrationTest extends AbstractIsolatedProjectsIntegrationTest {

    static final String INCREMENTAL = "-Dorg.gradle.internal.isolated-projects.incremental-configuration=true"
    static final String RECREATE = "-D${StartParameterBuildOptions.ConfigurationCacheRecreateOption.PROPERTY_NAME}=true"
    static final String MAX_INVALID_SHARE = "org.gradle.internal.isolated-projects.incremental-configuration.max-invalid-share"
    static final String FAIL_BEFORE_COMMIT = "org.gradle.internal.isolated-projects.incremental-configuration.fail-before-commit"
    static final List<String> COMPARED_GRAPH_PARTS = ["tasks", "edges", "entries", "entryOrdinals", "finalizers", "ordinalNodes", "order"]
    static final String CHECK_RELINK = "-Dorg.gradle.internal.isolated-projects.incremental-configuration.check-relink=true"
    static final String SEQUENTIAL = "-Dorg.gradle.internal.isolated-projects.parallel=false"
    static final String ALL_PROJECT_SCOPED = "-Dorg.gradle.internal.isolated-projects.incremental-configuration.project-scoped-services=all"

    def setup() {
        // The tests use small builds, where most changes make more than half of the projects invalid
        executer.beforeExecute { withArgument("-D$MAX_INVALID_SHARE=1.0") }
        settingsFile """
            rootProject.name = 'root'
            include("a", "b", "c")
        """
        buildFile """
            println("configuring :")
        """
        ["a", "b", "c"].each { file(it).mkdirs() }
    }

    def "configures only the project with a private edit in a java-library build"() {
        javaLibraries()
        buildFile "a/build.gradle", """
            def hello = tasks.register('hello') {
                def out = layout.buildDirectory.file('hello.txt')
                outputs.file(out)
                doLast { out.get().asFile.text = 'hello 1' }
            }
            tasks.named('assemble') { dependsOn(hello) }
        """

        when:
        runIncremental("assemble")

        then:
        configured(":", ":a", ":b", ":c")
        def tasks = executedTasks()
        tasks.contains(":a:hello")
        file("a/build/hello.txt").text == "hello 1"

        when: "a comment changes"
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental("assemble")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        executedTasks() == tasks
        isNormalCacheHitAndSameAsRecreated(tasks, "assemble")

        when: "a task action changes"
        file("a/build.gradle").text = file("a/build.gradle").text.replace("hello 1", "hello 2")
        runIncremental("assemble")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        file("a/build/hello.txt").text == "hello 2"
        result.assertTaskExecuted(":a:hello")
        executedTasks() == tasks
        isNormalCacheHitAndSameAsRecreated(tasks, "assemble")

        when: "a new task is wired into the requested lifecycle task"
        buildFile "a/build.gradle", """
            def extra = tasks.register('extra') {
                def out = layout.buildDirectory.file('extra.txt')
                outputs.file(out)
                doLast { out.get().asFile.text = 'extra' }
            }
            tasks.named('assemble') { dependsOn(extra) }
        """
        runIncremental("assemble")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        file("a/build/extra.txt").text == "extra"
        executedTasks() == (tasks + ":a:extra").sort()
        isNormalCacheHitAndSameAsRecreated((tasks + ":a:extra").sort(), "assemble")

        when: "a private task is removed"
        file("a/build.gradle").text = file("a/build.gradle").text.replace("tasks.named('assemble') { dependsOn(hello) }", "")
        runIncremental("assemble")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        executedTasks() == (tasks - ":a:hello" + ":a:extra").sort()
        isNormalCacheHitAndSameAsRecreated((tasks - ":a:hello" + ":a:extra").sort(), "assemble")
    }

    def "tasks of the edited project run before the tasks of consumers"() {
        javaLibraries()
        file("a/src/main/java/a/A.java").text = """
            package a;
            public class A { public static String message() { return "one"; } }
        """

        when:
        runIncremental(":c:compileJava")

        then:
        configured(":", ":a", ":b", ":c")

        when: "a source and a private build logic edit"
        file("a/src/main/java/a/A.java").text = file("a/src/main/java/a/A.java").text.replace('"one"', '"two"')
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental(":c:compileJava")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        result.assertTaskOrder(":a:compileJava", ":b:compileJava", ":c:compileJava")
        file("a/build/classes/java/main/a/A.class").exists()
        assertSameTasksAsRecreated(":c:compileJava")
    }

    def "can update different projects and the same project several times"() {
        producers()

        when:
        runIncremental("consume")

        then:
        configured(":", ":a", ":b", ":c")
        def tasks = executedTasks()

        when:
        file("a/build.gradle") << "\n// one\n"
        runIncremental("consume")

        then:
        partiallyUpdated(":a")
        executedTasks() == tasks
        file("c/build/consumed.txt").text == "a1,b1"

        when:
        file("b/build.gradle").text = file("b/build.gradle").text.replace("'b1'", "'b2'")
        runIncremental("consume")

        then:
        partiallyUpdated(":b")
        configured(":", ":b")
        executedTasks() == tasks
        file("c/build/consumed.txt").text == "a1,b2"
        assertSameTasksAsRecreated("consume")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'a1'", "'a2'")
        runIncremental("consume")

        then:
        partiallyUpdated(":a")
        file("c/build/consumed.txt").text == "a2,b2"

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'a2'", "'a3'")
        runIncremental("consume")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        executedTasks() == tasks
        file("c/build/consumed.txt").text == "a3,b2"
        isNormalCacheHitAndSameAsRecreated(tasks, "consume")
    }

    def "updates a consumer with the stored metadata of its producers"() {
        producers()

        when:
        runIncremental("consume")

        then:
        configured(":", ":a", ":b", ":c")
        def tasks = executedTasks()

        when: "a comment changes"
        file("c/build.gradle") << "\n// a comment\n"
        runIncremental("consume")

        then:
        partiallyUpdated(":c")
        configured(":", ":c")
        outputContains("restored the metadata of 2 projects, 2 placeholders")
        executedTasks() == tasks
        isNormalCacheHitAndSameAsRecreated(tasks, "consume")

        when: "the task action changes"
        file("c/build.gradle").text = file("c/build.gradle").text.replace(".join(',')", ".join(';')")
        runIncremental("consume")

        then:
        partiallyUpdated(":c")
        configured(":", ":c")
        result.assertTaskOrder(":a:make", ":c:consume")
        result.assertTaskOrder(":b:make", ":c:consume")
        file("c/build/consumed.txt").text == "a1;b1"
        isNormalCacheHitAndSameAsRecreated(tasks, "consume")
    }

    def "updates a consumer that starts to use a producer whose task is scheduled"() {
        producers()
        settingsFile << "include('d')"
        withConsumerOf("d", ":b")
        file("c/build.gradle").text = file("c/build.gradle").text.replace("texts(project(':b'))", "")

        when:
        runIncremental("consume")

        then:
        configured(":", ":a", ":b", ":c", ":d")
        file("c/build/consumed.txt").text == "a1"

        when:
        file("c/build.gradle").text = file("c/build.gradle").text.replace("texts(project(':a'))", "texts(project(':a')); texts(project(':b'))")
        runIncremental("consume")

        then:
        partiallyUpdated(":c")
        configured(":", ":c")
        file("c/build/consumed.txt").text == "a1,b1"
        result.assertTaskOrder(":b:make", ":c:consume")
        assertSameTasksAsRecreated("consume")
    }

    def "falls back when a consumer starts to use a producer whose task is not scheduled"() {
        producers()
        settingsFile << "include('d')"
        withConsumerOf("d", ":b", "resolvesOnlyTheGraph")
        file("c/build.gradle").text = file("c/build.gradle").text.replace("texts(project(':b'))", "")

        when:
        runIncremental("consume")

        then:
        configured(":", ":a", ":b", ":c", ":d")
        !executedTasks().contains(":b:make")

        when:
        file("c/build.gradle").text = file("c/build.gradle").text.replace("texts(project(':a'))", "texts(project(':a')); texts(project(':b'))")
        runIncremental("consume")

        then:
        notPossible("task ':b:make' of a reused project would be scheduled, but it is not in the stored work graph")
        configured(":", ":a", ":b", ":c", ":d")
        file("c/build/consumed.txt").text == "a1,b1"
    }

    def "falls back when a consumer starts to use a project that nobody observed"() {
        producers()
        file("c/build.gradle").text = file("c/build.gradle").text.replace("texts(project(':b'))", "")

        when:
        runIncremental("consume")

        then:
        configured(":", ":a", ":b", ":c")

        when:
        file("c/build.gradle").text = file("c/build.gradle").text.replace("texts(project(':a'))", "texts(project(':a')); texts(project(':b'))")
        runIncremental("consume")

        then:
        notPossible("project ':b' was configured because its metadata cannot be restored: it has no stored metadata")
        file("c/build/consumed.txt").text == "a1,b1"
    }

    def "updates a consumer that stops using a producer and drops the work only it needed"() {
        producers()

        when:
        runIncremental("consume")

        then:
        configured(":", ":a", ":b", ":c")
        def tasks = executedTasks()

        when:
        file("c/build.gradle").text = file("c/build.gradle").text.replace("texts(project(':b'))", "")
        runIncremental("consume")

        then:
        partiallyUpdated(":c")
        configured(":", ":c")
        executedTasks() == tasks - ":b:make"
        file("c/build/consumed.txt").text == "a1"
        isNormalCacheHitAndSameAsRecreated(tasks - ":b:make", "consume")
    }

    def "keeps the metadata current across alternating consumer and producer edits"() {
        producers()

        when:
        runIncremental("consume")

        then:
        configured(":", ":a", ":b", ":c")
        def tasks = executedTasks()

        when: "the consumer changes"
        file("c/build.gradle").text = file("c/build.gradle").text.replace(".join(',')", ".join(';')")
        runIncremental("consume")

        then:
        partiallyUpdated(":c")
        file("c/build/consumed.txt").text == "a1;b1"

        when: "the producer changes without changing what it publishes"
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'a1'", "'a2'")
        runIncremental("consume")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        file("c/build/consumed.txt").text == "a2;b1"

        when: "the consumer changes again"
        file("c/build.gradle").text = file("c/build.gradle").text.replace(".join(';')", ".join('+')")
        runIncremental("consume")

        then:
        partiallyUpdated(":c")
        configured(":", ":c")
        executedTasks() == tasks
        file("c/build/consumed.txt").text == "a2+b1"
        isNormalCacheHitAndSameAsRecreated(tasks, "consume")
    }

    def "updates a consumer after a producer edit that changed what it publishes"() {
        producers()

        when:
        runIncremental("consume")

        then:
        configured(":", ":a", ":b", ":c")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("outgoing.artifact(make)", "outgoing.artifact(make); outgoing.artifact(makeOther)")
        runIncremental("consume")

        then:
        spread(1)
        partiallyUpdated(":a", ":c")
        configured(":", ":a", ":c")
        def tasks = executedTasks()
        def consumed = file("c/build/consumed.txt").text
        consumed == "a1,other,b1"

        when:
        file("c/build.gradle").text = file("c/build.gradle").text.replace(".join(',')", ".join(';')")
        runIncremental("consume")

        then:
        partiallyUpdated(":c")
        configured(":", ":c")
        executedTasks() == tasks
        file("c/build/consumed.txt").text == "a1;other;b1"
        isNormalCacheHitAndSameAsRecreated(tasks, "consume")
    }

    def "updates several edited projects at once"() {
        producers()

        when:
        runIncremental("consume")

        then:
        configured(":", ":a", ":b", ":c")
        def tasks = executedTasks()

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'a1'", "'a2'")
        file("c/build.gradle").text = file("c/build.gradle").text.replace(".join(',')", ".join(';')")
        runIncremental("consume")

        then:
        partiallyUpdated(":a", ":c")
        configured(":", ":a", ":c")
        outputContains("restored the metadata of 1 projects, 1 placeholders")
        result.assertTaskOrder(":a:make", ":c:consume")
        file("c/build/consumed.txt").text == "a2;b1"
        isNormalCacheHitAndSameAsRecreated(tasks, "consume")
    }

    def "updates a consumer that transforms the artifacts of its producers"() {
        producers()
        buildFile "c/build.gradle", """
            abstract class Upper implements TransformAction<org.gradle.api.artifacts.transform.TransformParameters.None> {
                @InputArtifact
                abstract Provider<FileSystemLocation> getInputArtifact()

                void transform(TransformOutputs outputs) {
                    def input = inputArtifact.get().asFile
                    outputs.file(input.name + '.upper').text = input.text.toUpperCase()
                }
            }
            dependencies {
                registerTransform(Upper) {
                    from.attribute(Attribute.of('kind', String), 'text')
                    to.attribute(Attribute.of('kind', String), 'upper')
                }
            }
            tasks.register('consumeUpper') {
                def files = resolvableTexts.get().incoming.artifactView {
                    attributes.attribute(Attribute.of('kind', String), 'upper')
                }.files
                inputs.files(files)
                def out = layout.buildDirectory.file('upper.txt')
                outputs.file(out)
                doLast { out.get().asFile.text = files.files.collect { it.text }.join(',') }
            }
        """

        when:
        runIncremental("consumeUpper")

        then:
        configured(":", ":a", ":b", ":c")
        file("c/build/upper.txt").text == "A1,B1"
        def tasks = executedTasks()

        when:
        file("c/build.gradle") << "\n// a comment\n"
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'a1'", "'a2'")
        runIncremental("consumeUpper")

        then:
        partiallyUpdated(":a", ":c")
        file("c/build/upper.txt").text == "A2,B1"

        when:
        file("c/build.gradle") << "\n// another comment\n"
        runIncremental("consumeUpper")

        then:
        partiallyUpdated(":c")
        configured(":", ":c")
        executedTasks() == tasks
        isNormalCacheHitAndSameAsRecreated(tasks, "consumeUpper")
    }

    def "updates a project whose tasks depend on and run after tasks of projects that are not configured"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('x') {
                def out = layout.buildDirectory.file('x.txt')
                outputs.file(out)
                doLast { out.get().asFile.text = 'x' }
            }
            tasks.register('t') {
                doLast { println('running :a:t') }
            }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            tasks.register('t') {
                dependsOn(':a:x')
                mustRunAfter(':a:t')
                doLast { println('running :b:t 1') }
            }
        """
        buildFile "c/build.gradle", """
            println("configuring :c")
            tasks.register('t') {
                shouldRunAfter(':b:t', ':a:x')
                doLast { println('running :c:t 1') }
            }
        """

        when:
        runIncremental("t")

        then:
        configured(":", ":a", ":b", ":c")
        def tasks = executedTasks()

        when:
        file("b/build.gradle").text = file("b/build.gradle").text.replace(":b:t 1", ":b:t 2")
        runIncremental("t")

        then:
        partiallyUpdated(":b")
        configured(":", ":b")
        outputContains("running :b:t 2")
        result.assertTaskOrder(":a:x", ":b:t")
        result.assertTaskOrder(":a:t", ":b:t")
        assertSameTasksAsRecreated("t")

        when:
        file("c/build.gradle").text = file("c/build.gradle").text.replace(":c:t 1", ":c:t 2")
        runIncremental("t")

        then:
        partiallyUpdated(":c")
        configured(":", ":c")
        outputContains("running :c:t 2")
        executedTasks() == tasks
        isNormalCacheHitAndSameAsRecreated(tasks, "t")
    }

    def "fails with a cycle that an edit closes between two projects and runs a full configuration next time"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('x') {
                dependsOn(':b:y')
                doLast { println('running :a:x') }
            }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            tasks.register('y') {
                doLast { println('running :b:y') }
            }
            tasks.register('t') {
                dependsOn(':a:x')
                doLast { println('running :b:t') }
            }
        """

        when:
        runIncremental(":b:t")

        then:
        result.assertTaskOrder(":b:y", ":a:x", ":b:t")

        when:
        file("b/build.gradle").text = file("b/build.gradle").text.replace("tasks.register('y') {", "tasks.register('y') { dependsOn(':a:x');")
        failsIncremental(":b:t")

        then:
        configured(":", ":b")
        failure.assertThatDescription(containsString("Circular dependency between the following tasks: "))

        when:
        failsIncremental(":b:t")

        then:
        outputDoesNotContain("Incremental configuration: reused")
        configured(":", ":a", ":b")
        failure.assertThatDescription(containsString("Circular dependency between the following tasks"))
    }

    def "restores the attribute compatibility rules of a producer"() {
        groovyFile "buildSrc/src/main/groovy/KindRule.groovy", """
            import org.gradle.api.attributes.AttributeCompatibilityRule
            import org.gradle.api.attributes.CompatibilityCheckDetails

            final class KindRule implements AttributeCompatibilityRule<String> {
                void execute(CompatibilityCheckDetails<String> details) {
                    if (details.consumerValue == 'any-text' && details.producerValue == 'text') {
                        details.compatible()
                    }
                }
            }
        """
        producers()
        file("a/build.gradle") << """
            dependencies.attributesSchema.attribute(Attribute.of('kind', String)) { compatibilityRules.add(KindRule) }
        """
        file("c/build.gradle").text = file("c/build.gradle").text
            .replace("texts(project(':b'))", "")
            .replace("attributes.attribute(Attribute.of('kind', String), 'text')", "attributes.attribute(Attribute.of('kind', String), 'any-text')")

        when:
        runIncremental("consume")

        then:
        configured(":", ":a", ":b", ":c")
        file("c/build/consumed.txt").text == "a1"

        when:
        file("c/build.gradle").text = file("c/build.gradle").text.replace(".join(',')", ".join(';')")
        runIncremental("consume")

        then:
        partiallyUpdated(":c")
        configured(":", ":c")
        file("c/build/consumed.txt").text == "a1"
        assertSameTasksAsRecreated("consume")
    }

    def "notices an input read while the work of a producer that a consumer configures is stored"() {
        buildFile "a/build.gradle", """
            plugins { id 'java-library'; id 'maven-publish' }
            println("configuring :a")
            group = 'org'; version = '1'
            publishing { publications { maven(MavenPublication) { from components.java } } }
            def tree = fileTree(projectDir) { include '*.txt' }
            tasks.register('t') {
                def count = provider { tree.files.size() }
                inputs.property('count', count)
                doLast { println 'OUT a count ' + count.get() }
            }
        """
        buildFile "b/build.gradle", """
            plugins { id 'java-library'; id 'maven-publish' }
            println("configuring :b")
            group = 'org'; version = '1'
            dependencies { api project(':a') }
            publishing { publications { maven(MavenPublication) { from components.java } } }
            tasks.register('t') { dependsOn('generatePomFileForMavenPublication') }
        """

        when:
        runIncremental("t")

        then:
        outputContains("OUT a count 0")

        when:
        file("b/build.gradle") << "\n// a comment\n"
        runIncremental("t")

        then:
        outputContains("OUT a count 0")

        when:
        file("a/one.txt").text = "one"
        runIncremental("t")

        then:
        outputContains("OUT a count 1")
    }

    def "drops the finalizer of work that only the old nodes needed"() {
        producers()
        buildFile "b/build.gradle", """
            def prepareCleanup = tasks.register('prepareCleanup') { doLast { } }
            def cleanup = tasks.register('cleanup') { dependsOn(prepareCleanup); doLast { } }
            tasks.named('make') { finalizedBy(cleanup) }
        """

        when:
        runIncremental("consume")

        then:
        executedTasks().contains(":b:cleanup")

        when:
        file("c/build.gradle").text = file("c/build.gradle").text.replace("texts(project(':b'))", "")
        runIncremental("consume")

        then:
        partiallyUpdated(":c")
        !executedTasks().contains(":b:cleanup")
        assertSameTasksAsRecreated("consume")
    }

    def "drops a task of the edited project that only dropped work needed"() {
        producers()
        buildFile "b/build.gradle", "tasks.named('make') { dependsOn(':c:prepare') }"
        buildFile "c/build.gradle", "tasks.register('prepare') { doLast { } }"

        when:
        runIncremental("consume")

        then:
        executedTasks().contains(":c:prepare")

        when:
        file("c/build.gradle").text = file("c/build.gradle").text.replace("texts(project(':b'))", "")
        runIncremental("consume")

        then:
        partiallyUpdated(":c")
        !executedTasks().contains(":c:prepare")
        assertSameTasksAsRecreated("consume")
    }

    def "configures a producer whose stored metadata cannot be read, which leads to a full run"() {
        producers()

        when:
        runIncremental("consume")
        file(".gradle/configuration-cache").eachFileRecurse(groovy.io.FileType.FILES) {
            if (it.name.startsWith("_@metadata")) {
                it.bytes = new byte[0]
            }
        }
        file("c/build.gradle") << "\n// a comment\n"
        runIncremental("consume")

        then:
        outputContains("because its metadata cannot be restored: reading the stored metadata failed")
        configured(":", ":a", ":b", ":c")
        file("c/build/consumed.txt").text == "a1,b1"

        when:
        runIncremental("consume")

        then:
        configured()
    }

    def "value sources do not pile up in the fingerprint over partial updates"() {
        groovyFile "buildSrc/src/main/groovy/Probe.groovy", """
            import org.gradle.api.provider.*

            abstract class Probe implements ValueSource<String, ValueSourceParameters.None> {
                String obtain() { println('OBTAINED none'); 'x' }
            }

            abstract class NamedProbe implements ValueSource<String, NamedProbe.Params> {
                interface Params extends ValueSourceParameters {
                    Property<String> getName()
                }
                String obtain() { println('OBTAINED ' + parameters.name.get()); parameters.name.get() }
            }
        """
        ["a", "b"].each {
            buildFile "$it/build.gradle", """
                println("configuring :$it " + providers.of(Probe) {}.get() + providers.of(NamedProbe) { parameters.name = 'shared' }.get())
                tasks.register('t') { doLast { } }
            """
        }

        when:
        runIncremental("t")
        runIncremental("t")
        def obtainedOnHit = result.output.count("OBTAINED")
        def counts = (1..10).collect {
            file("a/build.gradle") << "\n// comment $it\n"
            run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, "--info", "t")
            partiallyUpdated(":a")
            (result.output =~ /wrote \d+ build-scoped inputs .*/)[0]
        }
        runIncremental("t")

        then:
        configured()
        result.output.count("OBTAINED") == obtainedOnHit
        counts.toSet().size() == 1
    }

    def "the fingerprint does not grow over partial updates of the same project"() {
        includedLogicBuild()
        groovyFile "logic/src/main/groovy/org/test/Probe.groovy", """
            package org.test
            import org.gradle.api.provider.*

            abstract class Probe implements ValueSource<String, ValueSourceParameters.None> {
                String obtain() { println('OBTAINED probe'); 'x' }
            }
        """
        buildFile.text = """
            plugins { id 'logic.plugin' }
            println("root probe " + providers.of(org.test.Probe) {}.get())
        """
        buildFile "a/build.gradle", """
            plugins { id 'logic.plugin'; id 'java-library' }
        """
        buildFile "b/build.gradle", """
            plugins { id 'java-library' }
        """

        when:
        runIncremental("compileJava", "--dry-run")
        def counts = (1..4).collect {
            file("a/build.gradle") << "\n// comment $it\n"
            run(ENABLE_CLI, INCREMENTAL, dumpFingerprint(), "compileJava", "--dry-run")
            partiallyUpdated(":a")
            fingerprintEntriesByKind()
        }
        runIncremental("compileJava", "--dry-run")

        then:
        outputContains("Reusing configuration cache.")
        result.output.count("OBTAINED probe") == 1
        counts.toSet().size() == 1
        // :, :a, :b, :c and the root project of the included build, each once
        counts[0]["project ProjectSpecificFingerprint\$ProjectIdentity"] == 5
    }

    def "checks two filtered file trees with the same files separately (#edits edits of another project first)"() {
        file("a/data/x.a").text = "x"
        buildFile "a/build.gradle", """
            def narrow = fileTree('data').matching { include { it.name.endsWith('.a') } }
            def wide = fileTree('data').matching { include { it.name.endsWith('.a') || it.name.endsWith('.b') } }
            println("narrow=" + narrow.files*.name.sort() + " wide=" + wide.files*.name.sort())
            tasks.register('show') { doLast { println 'a' } }
        """
        buildFile "b/build.gradle", "tasks.register('show') { doLast { println 'b' } }"

        when:
        runIncremental("show")

        then:
        outputContains("narrow=[x.a] wide=[x.a]")

        when:
        edits.times {
            file("b/build.gradle") << "\n// a comment\n"
            runIncremental("show")
            partiallyUpdated(":b")
        }
        file("a/data/y.b").text = "y"
        runIncremental("show")

        then:
        outputContains("narrow=[x.a] wide=[x.a, y.b]")

        where:
        edits << [0, 2]
    }

    def "notices a changed value source after partial updates that deduplicated it"() {
        groovyFile "buildSrc/src/main/groovy/SharedFile.groovy", """
            import org.gradle.api.file.RegularFileProperty
            import org.gradle.api.provider.*

            abstract class SharedFile implements ValueSource<String, SharedFile.Params> {
                interface Params extends ValueSourceParameters {
                    RegularFileProperty getFile()
                }
                String obtain() { parameters.file.get().asFile.text }
            }
        """
        file("shared.txt").text = "one"
        ["a", "b"].each {
            buildFile "$it/build.gradle", """
                def value = providers.of(SharedFile) { parameters.file = layout.projectDirectory.file('../shared.txt') }.get()
                println("configuring :$it " + value)
                tasks.register('t') { doLast { } }
            """
        }

        when:
        runIncremental("t")
        3.times {
            file("a/build.gradle") << "\n// comment $it\n"
            runIncremental("t")
            partiallyUpdated(":a")
        }
        file("shared.txt").text = "two"
        runIncremental("t")

        then:
        outputContains("configuring :a two")
        outputContains("configuring :b two")
    }

    def "falls back when more than the allowed share of the projects with work must be configured"() {
        javaLibraries()

        when:
        runIncremental("-D$MAX_INVALID_SHARE=0.5", "assemble")
        buildFile "a/build.gradle", "dependencies { api files('lib.jar') }"
        runIncremental("-D$MAX_INVALID_SHARE=0.5", "assemble")

        then:
        // Spreading adds :b and :c in the same round
        notPossible("3 of 3 projects with work must be configured")
        assertSameTasksAsRecreated("assemble")

        when:
        ["a", "b"].each { file("$it/build.gradle") << "\n// a comment\n" }
        runIncremental("-D$MAX_INVALID_SHARE=0.5", "assemble")

        then:
        notPossible("2 of 3 projects with work must be configured")
        outputDoesNotContain("Incremental configuration: spreading")
    }

    def "spreads changed published facts to the consumers: #change"() {
        javaLibraries()

        when:
        runIncremental("assemble")

        then:
        configured(":", ":a", ":b", ":c")

        when:
        buildFile "a/build.gradle", edit
        runIncremental("assemble")

        then:
        spread(2)
        partiallyUpdated(":a", ":b", ":c")
        configured(":", ":a", ":b", ":c")
        assertSameTasksAsRecreated("assemble")

        where:
        change           | edit
        "new api dep"    | "dependencies { api files('lib.jar') }"
        "renamed jar"    | "tasks.named('jar') { archiveBaseName = 'renamed' }"
        "new capability" | "configurations.apiElements.outgoing.capability('org:other:1.0')"
    }

    def "spreads a changed producing task to the consumer"() {
        producers()

        when:
        runIncremental("consume")

        then:
        configured(":", ":a", ":b", ":c")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("outgoing.artifact(make)", "outgoing.artifact(makeOther)")
        runIncremental("consume")

        then:
        spread(1)
        partiallyUpdated(":a", ":c")
        configured(":", ":a", ":c")
        file("c/build/consumed.txt").text == "other,b1"
        assertSameTasksAsRecreated("consume")
    }

    def "a fallback configures the same projects as a full run"() {
        producers()

        when:
        runIncremental(":c:consume")

        then:
        configured(":", ":a", ":b", ":c")

        when: "the edit changes the build directory, which spreads to the consumer and then falls back"
        file("a/build.gradle") << "\nlayout.buildDirectory = file('out')\n"
        runIncremental(":c:consume")

        then:
        spread(1)
        notPossible("the build directory or input normalization of project ':a' has changed")
        configured(":", ":a", ":b", ":c")
        file("c/build/consumed.txt").text == "a1,b1"
        file("a/out/made.txt").exists()
        assertSameTasksAsRecreated(":c:consume")
    }

    def "updates a project with custom input normalization and falls back when the normalization changes"() {
        producers()
        file("a/build.gradle") << """
            normalization { runtimeClasspath { ignore('build-receipt.properties'); properties { ignoreProperty('time'); ignoreProperty('zone') } } }
        """

        when:
        runIncremental(":c:consume")
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental(":c:consume")

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated(":c:consume")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("ignoreProperty('time'); ignoreProperty('zone')", "ignoreProperty('time, zone')")
        runIncremental(":c:consume")

        then:
        notPossible("the build directory or input normalization of project ':a' has changed")
        assertSameTasksAsRecreated(":c:consume")
    }

    def "updates a project that uses a library of an included build which also builds its plugin"() {
        includedLogicBuild()
        buildFile "a/build.gradle", """
            plugins { id 'logic.plugin'; id 'java-library' }
            dependencies { implementation 'org.test:logic' }
            $useLibTask
        """

        when:
        runIncremental(":a:useLib")
        file("a/build.gradle") << "\n// a comment\n"
        file("a/build").deleteDir()
        runIncremental(":a:useLib")

        then:
        partiallyUpdated(":a")
        !file("index-dump.tsv").text.contains(":logic:")
        def updatedTasks = taskOutcomes()
        def updatedGraph = lastWrittenGraph()

        when:
        runIncremental(":a:useLib")

        then:
        outputContains("Reusing configuration cache.")

        when:
        file("a/build").deleteDir()
        run(ENABLE_CLI, INCREMENTAL, dumpIndex(), RECREATE, ":a:useLib")

        then:
        taskOutcomes() == updatedTasks
        COMPARED_GRAPH_PARTS.each {
            assert lastWrittenGraph()[it] == updatedGraph[it]
        }
    }

    def "falls back when an edited project compiles against the classes of an included build which also builds its plugin"() {
        includedLogicBuild()
        buildFile "a/build.gradle", """
            plugins { id 'logic.plugin'; id 'java-library' }
            dependencies { implementation 'org.test:logic' }
        """
        javaFile "a/src/main/java/A.java", "class A { org.test.Lib lib; }"

        when:
        runIncremental(":a:compileJava")
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental(":a:compileJava")

        then:
        notPossible("the work 'resolve main (project ':logic')' of project ':logic' would be scheduled")
        assertSameTasksAsRecreated(":a:compileJava")
    }

    def "falls back when an edited project uses a library of an included build that did not run at configuration time"() {
        settingsFile "includeBuild('lib')"
        settingsFile "lib/settings.gradle", "rootProject.name = 'lib'"
        buildFile "lib/build.gradle", """
            plugins { id 'java-library' }
            group = 'org.test'
        """
        javaFile "lib/src/main/java/org/test/Lib.java", "package org.test; public class Lib {}"
        buildFile "a/build.gradle", """
            plugins { id 'java-library' }
        """
        javaFile "a/src/main/java/A.java", "class A {}"

        when:
        runIncremental(":a:compileJava")
        file("a/build.gradle") << "\ndependencies { implementation 'org.test:lib' }\n"
        ["a/build", "lib/build"].each { file(it).deleteDir() }
        runIncremental(":a:compileJava")

        then:
        // The walk order inside the included build is not fixed
        result.output =~ /Incremental configuration: not possible because task ':lib:\w+' of build ':lib' would be scheduled/
        def incrementalTasks = taskOutcomes()

        when:
        ["a/build", "lib/build"].each { file(it).deleteDir() }
        run(ENABLE_CLI, RECREATE, ":a:compileJava")

        then:
        taskOutcomes() == incrementalTasks
    }

    def "updates a project that adds and removes a dependency on a library of an included build which also builds its plugin"() {
        includedLogicBuild()
        buildFile "a/build.gradle", """
            plugins { id 'logic.plugin'; id 'java-library' }
            $useLibTask
        """

        when:
        runIncremental(":a:useLib", "--dry-run")
        file("a/build.gradle") << "\ndependencies { implementation 'org.test:logic' }\n"
        runIncremental(":a:useLib", "--dry-run")

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated(":a:useLib", "--dry-run")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("dependencies { implementation 'org.test:logic' }", "")
        runIncremental(":a:useLib", "--dry-run")

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated(":a:useLib", "--dry-run")
    }

    /**
     * Uses the jar of a library, which is resolved already when the library also builds a plugin, unlike its classes directory.
     */
    private static String getUseLibTask() {
        """
            tasks.register('useLib') {
                def classpath = configurations.runtimeClasspath
                def output = layout.buildDirectory.file('useLib.txt')
                inputs.files(classpath)
                outputs.file(output)
                doLast { output.get().asFile.text = classpath.files*.name.sort().join(',') }
            }
        """
    }

    private void includedLogicBuild() {
        settingsFile.text = "pluginManagement { includeBuild('logic') }\n" + settingsFile.text + "\nincludeBuild('logic')\n"
        settingsFile "logic/settings.gradle", "rootProject.name = 'logic'"
        buildFile "logic/build.gradle", """
            plugins { id 'groovy-gradle-plugin' }
            group = 'org.test'
        """
        groovyFile "logic/src/main/groovy/logic.plugin.gradle", "println('applying logic')"
        groovyFile "logic/src/main/groovy/org/test/Lib.groovy", "package org.test; class Lib {}"
    }

    def "updates a consumer of an artifact of the root project"() {
        producers()
        textProducer("build.gradle", "root1")
        buildFile "c/build.gradle", "dependencies { texts(project(':')) }"

        when:
        runIncremental("consume")
        file("c/build.gradle") << "\n// a comment\n"
        runIncremental("consume")

        then:
        partiallyUpdated(":c")
        file("c/build/consumed.txt").text == "a1,b1,root1"
        assertSameTasksAsRecreated("consume")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("outgoing.artifact(make)", "outgoing.artifact(makeOther)")
        runIncremental("consume")

        then:
        partiallyUpdated(":a", ":c")
        file("c/build/consumed.txt").text == "other,b1,root1"
        assertSameTasksAsRecreated("consume")
    }

    def "a project dependency gives the group and version of a reused project"() {
        settingsFile "include('a', 'c')"
        buildFile "a/build.gradle", """
            group = 'org.test'
            version = '1.0'
            def make = tasks.register('make') {
                def out = layout.buildDirectory.file('made.txt')
                outputs.file(out)
                doLast { out.get().asFile.text = 'extra' }
            }
            configurations.consumable('extraText') {
                attributes.attribute(Attribute.of('kind', String), 'text')
                outgoing.capability('org.test:a-extra:1.0')
                outgoing.artifact(make)
            }
        """
        buildFile "c/build.gradle", """
            def textDeps = configurations.dependencyScope('texts')
            def resolvableTexts = configurations.resolvable('resolvableTexts') {
                extendsFrom(textDeps.get())
                attributes.attribute(Attribute.of('kind', String), 'text')
            }
            dependencies {
                texts(provider {
                    def dep = dependencies.create(project(':a'))
                    println("a is \${dep.group}:\${dep.version}")
                    dep.capabilities { requireCapability("\${dep.group}:a-extra") }
                    dep
                })
            }
            tasks.register('consume') {
                def files = resolvableTexts.get().incoming.files
                inputs.files(files)
                def out = layout.buildDirectory.file('consumed.txt')
                outputs.file(out)
                doLast { out.get().asFile.text = files.files.collect { it.text }.join(',') }
            }
        """

        when:
        runIncremental(":c:consume")
        file("c/build.gradle") << "\n// a comment\n"
        runIncremental(":c:consume")

        then:
        partiallyUpdated(":c")
        outputContains("a is org.test:1.0")
        file("c/build/consumed.txt").text == "extra"
        assertSameTasksAsRecreated(":c:consume")
    }

    def "notices a changed group that another project read from a project dependency without resolving it"() {
        buildFile "a/build.gradle", """
            group = 'org.one'
            tasks.register('show') { doLast { println 'a' } }
        """
        buildFile "b/build.gradle", """
            def dep = dependencies.project(path: ':a')
            tasks.register('show') {
                def id = provider { dep.group + ':' + dep.version }
                doLast { println("a is " + id.get()) }
            }
        """

        when:
        runIncremental("show")

        then:
        outputContains("a is org.one:unspecified")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("org.one", "org.two")
        runIncremental("show")

        then:
        notPossible("the publications of project ':a' have changed")
        outputContains("a is org.two:unspecified")

        when:
        file("b/build.gradle") << "\n// a comment\n"
        runIncremental("show")

        then:
        partiallyUpdated(":b")
        outputContains("a is org.two:unspecified")
    }

    def "falls back when an edited project adds a dependency on a task of the root project that was not scheduled"() {
        buildFile """
            tasks.register('other') { doLast { println 'root other ran' } }
        """
        buildFile "a/build.gradle", """
            tasks.register('t') { doLast { println 'a t ran' } }
        """

        when:
        runIncremental(":a:t")
        file("a/build.gradle").text = """
            tasks.register('t') { dependsOn(':other'); doLast { println 'a t ran' } }
        """
        runIncremental(":a:t")

        then:
        notPossible("task ':other' of a reused project would be scheduled, but it is not in the stored work graph")
        outputContains("root other ran")
        assertSameTasksAsRecreated(":a:t")
    }

    def "updates a project whose task depends on a task of the root project by path"() {
        textProducer("build.gradle", "root1")
        buildFile "a/build.gradle", """
            tasks.register('afterRoot') { dependsOn(':makeText') }
        """

        when:
        runIncremental(":a:afterRoot")
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental(":a:afterRoot")

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated(":a:afterRoot")
    }

    def "updates a consumer of an artifact of its parent project"() {
        settingsFile "include('p', 'p:q')"
        textProducer("p/build.gradle", "p1")
        buildFile "p/q/build.gradle", """
            def textDeps = configurations.dependencyScope('texts')
            def resolvableTexts = configurations.resolvable('resolvableTexts') {
                extendsFrom(textDeps.get())
                attributes.attribute(Attribute.of('kind', String), 'text')
            }
            dependencies { texts(project(':p')) }
            tasks.register('consume') {
                def files = resolvableTexts.get().incoming.files
                inputs.files(files)
                def out = layout.buildDirectory.file('consumed.txt')
                outputs.file(out)
                doLast { out.get().asFile.text = files.files.collect { it.text }.join(',') }
            }
        """

        when:
        runIncremental(":p:q:consume")
        file("p/q/build.gradle") << "\n// a comment\n"
        runIncremental(":p:q:consume")

        then:
        partiallyUpdated(":p:q")
        file("p/q/build/consumed.txt").text == "p1"
        assertSameTasksAsRecreated(":p:q:consume")
    }

    def "updates the root project while a child consumes its artifact"() {
        producers()
        textProducer("build.gradle", "root1")
        buildFile "c/build.gradle", "dependencies { texts(project(':')) }"

        when:
        runIncremental("consume")
        buildFile << "\n// a comment\n"
        runIncremental("consume")

        then:
        partiallyUpdated(":")
        file("c/build/consumed.txt").text == "a1,b1,root1"
        assertSameTasksAsRecreated("consume")
    }

    private void textProducer(String buildFilePath, String text) {
        buildFile buildFilePath, """
            def makeRootText = tasks.register('makeText') {
                def out = layout.buildDirectory.file('text.txt')
                outputs.file(out)
                doLast { out.get().asFile.text = '$text' }
            }
            configurations.consumable('text') {
                attributes.attribute(Attribute.of('kind', String), 'text')
                outgoing.artifact(makeRootText)
            }
        """
    }

    def "falls back when the classes a parent project exports to its children change"() {
        ["1", "2"].each { v ->
            def src = file("lib$v/src/lib/Lib.java")
            src.text = "package lib; public class Lib { public static String v() { return \"$v\"; } }"
            def out = file("lib$v/classes")
            out.mkdirs()
            assert javax.tools.ToolProvider.systemJavaCompiler.run(null, null, null, "-d", out.path, src.path) == 0
            out.zipTo(file("lib${v}.jar"))
        }
        buildFile """
            buildscript { dependencies { classpath(files('lib1.jar')) } }
            tasks.register('show') { doLast { println 'OUT root ' + lib.Lib.v() } }
        """
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('show') { doLast { println 'OUT a ' + lib.Lib.v() } }
        """

        when:
        runIncremental("show")

        then:
        outputContains("OUT a 1")

        when: "a comment in the parent changes"
        buildFile "\n// a comment\n"
        runIncremental("show")

        then:
        partiallyUpdated(":")
        configured(":")
        outputContains("OUT root 1")
        outputContains("OUT a 1")

        when: "the class path of the parent changes"
        file("build.gradle").text = file("build.gradle").text.replace("lib1.jar", "lib2.jar")
        runIncremental("show")

        then:
        notPossible("the classes project ':' exports to its child projects have changed")
        outputContains("OUT root 2")
        outputContains("OUT a 2")
        assertSameTasksAsRecreated("show")
    }

    def "falls back when a task that another project must run after becomes scheduled"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('late') { doLast { println 'OUT late' } }
            tasks.register('t') { doLast { println 'OUT a t' } }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            tasks.register('t') { mustRunAfter(':a:late'); doLast { println 'OUT b t' } }
        """

        when:
        runIncremental("t")

        then:
        outputContains("OUT b t")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace(
            "tasks.register('t') {",
            "tasks.register('t') { dependsOn('late');"
        )
        runIncremental("t")

        then:
        notPossible("task ':a:late' would be scheduled, and a task of another project must or should run after it")
        result.assertTaskOrder(":a:late", ":b:t")
        assertSameTasksAsRecreated("t")
    }

    def "falls back when the publications of a project change: #change"() {
        buildFile "a/build.gradle", """
            plugins { id 'java-library'; id '$plugin' }
            group = 'org'; version = '1'
            publishing { publications { $publications } }
            // Gives the project work in the stored graph, as a partial update needs
            tasks.register('generatePomFileForMavenPublication')
        """
        buildFile "b/build.gradle", """
            plugins { id 'java-library'; id 'maven-publish' }
            group = 'org'; version = '1'
            dependencies { api project(':a') }
            publishing { publications { maven(MavenPublication) { from components.java } } }
        """

        when:
        runIncremental("generatePomFileForMavenPublication")

        then:
        file("b/build/publications/maven/pom-default.xml").text.contains("<artifactId>first</artifactId>")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("first", "second")
        runIncremental("generatePomFileForMavenPublication")

        then:
        notPossible("the publications of project ':a' have changed")
        file("b/build/publications/maven/pom-default.xml").text.contains("<artifactId>second</artifactId>")
        assertSameTasksAsRecreated("generatePomFileForMavenPublication")

        where:
        change              | plugin          | publications
        "maven artifact id" | 'maven-publish' | "lib(MavenPublication) { from components.java; artifactId = 'first' }"
        "ivy module"        | 'ivy-publish'   | "lib(IvyPublication) { from components.java; module = 'first' }"
        "alias publication" | 'maven-publish' | "lib(MavenPublication) { from components.java; artifactId = 'first' }; other(MavenPublication) { artifactId = 'first-other' }"
    }

    def "falls back when a project gets a task with a name that tasks of other projects look up"() {
        // getTaskDependencyFromProjectDependency is deprecated
        executer.beforeExecute { noDeprecationChecks() }
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('t') { doLast { println 'OUT a t' } }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            def depsConfiguration = configurations.dependencyScope('deps')
            dependencies { deps(project(':a')) }
            tasks.register('t') {
                dependsOn(depsConfiguration.get().getTaskDependencyFromProjectDependency(true, 'foo'))
                doLast { println 'OUT b t' }
            }
        """

        when:
        runIncremental("t")

        then:
        outputContains("OUT b t")

        when:
        buildFile "a/build.gradle", """
            tasks.register('foo') { doLast { println 'OUT a foo' } }
        """
        runIncremental("t")

        then:
        notPossible("task 'foo' was added to project ':a', and tasks of other projects look up tasks with this name")
        result.assertTaskOrder(":a:foo", ":b:t")
        assertSameTasksAsRecreated("t")
    }

    def "a partial update that fails before its commit starts a new chain in the next build"() {
        producers()

        when:
        runIncremental("consume")
        file("a/build.gradle") << extraTask("first")
        runIncremental("consume")
        file("a/build.gradle") << extraTask("second")
        fails(ENABLE_CLI, INCREMENTAL, "-D$FAIL_BEFORE_COMMIT=true", "consume")

        then:
        failure.assertHasDescription("Incremental configuration failed before the commit, as requested.")

        when:
        file("a/build").deleteDir()
        file("c/build").deleteDir()
        runIncremental("consume")

        then:
        notPossible("the configuration cache entry is stored from scratch")
        stringTables() == [".strings.work.bin", "_@strings1.work.bin"]
        ["first", "second"].each { outputContains("extra $it ran") }
        file("c/build/consumed.txt").text == "a1,b1"
    }

    def "an abandoned partial update leaves the stored entry usable and its string table is replaced"() {
        producers()

        when:
        runIncremental("consume")
        file("a/build.gradle") << extraTask("first")
        runIncremental("consume")
        def afterFirst = file("a/build.gradle").text
        def stored = copyOfEntry()
        file("a/build.gradle") << extraTask("abandoned")
        runIncremental("consume")
        // As if the process stopped after the update wrote its files and before it committed them
        abandonLastUpdate(stored)

        then:
        stringTables() == [".strings.work.bin", "_@strings1.work.bin", "_@strings2.work.bin", "_@strings3.work.bin"]

        when: "the stored entry does not list the table of the abandoned update"
        file("a/build.gradle").text = afterFirst
        file("a/build").deleteDir()
        file("c/build").deleteDir()
        runIncremental("consume")

        then:
        outputContains("Reusing configuration cache.")
        outputContains("extra first ran")
        outputDoesNotContain("extra abandoned ran")
        file("c/build/consumed.txt").text == "a1,b1"

        when: "the next update writes a table at the position of the abandoned one"
        file("a/build.gradle") << extraTask("next")
        runIncremental("consume")

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated("consume")

        when:
        file("a/build").deleteDir()
        file("c/build").deleteDir()
        runIncremental("consume")

        then:
        outputContains("Reusing configuration cache.")
        ["first", "next"].each { outputContains("extra $it ran") }
        outputDoesNotContain("extra abandoned ran")
        executedTasks().containsAll([":a:extraTaskFirst", ":a:extraTaskNext"])
    }

    def "a full store after partial updates starts a new chain of string tables"() {
        producers()

        when:
        runIncremental("consume")
        file("a/build.gradle") << extraTask("one")
        runIncremental("consume")
        file("a/build.gradle") << extraTask("two")
        runIncremental("consume")

        then:
        partiallyUpdated(":a")
        stringTables() == [".strings.work.bin", "_@strings1.work.bin", "_@strings2.work.bin", "_@strings3.work.bin"]

        when: "a change that needs a full store"
        file("a/build.gradle") << "\nlayout.buildDirectory = file('out')\n"
        runIncremental("consume")

        then:
        notPossible("the build directory or input normalization of project ':a' has changed")
        stringTables() == [".strings.work.bin", "_@strings1.work.bin"]

        when: "the next update continues the new chain"
        file("a/build.gradle") << extraTask("three")
        runIncremental("consume")

        then:
        partiallyUpdated(":a")
        stringTables() == [".strings.work.bin", "_@strings1.work.bin", "_@strings2.work.bin"]
        assertSameTasksAsRecreated("consume")

        when:
        file("a/out").deleteDir()
        file("c/build").deleteDir()
        runIncremental("consume")

        then:
        outputContains("Reusing configuration cache.")
        ["one", "two", "three"].each { outputContains("extra $it ran") }
        file("c/build/consumed.txt").text == "a1,b1"
    }

    def "strings of old and new tables stay right over many updates and hits"() {
        def messages = [a: "a0", b: "b0", c: "c0"]
        messages.each { project, message -> messageTask(project, message) }

        when:
        runIncremental("show")

        then:
        says(messages)

        when:
        ["a", "b", "c", "a", "a", "c", "b", "b", "a", "c"].eachWithIndex { project, i ->
            // Every third message is one that an earlier update of another project already stored
            messages[project] = (i % 3 == 2) ? "message-${i - 1}-new" : "message-$i-new"
            messageTask(project, messages[project])
            runIncremental("show")
            partiallyUpdated(":$project")
            says(messages)
            runIncremental("show")
            outputContains("Reusing configuration cache.")
            says(messages)
        }

        then:
        noExceptionThrown()
    }

    def "a fallback after updates keeps all strings right, also in later updates"() {
        def messages = [a: "a0", b: "b0", c: "c0"]
        messages.each { project, message -> messageTask(project, message) }
        buildFile "tasks.register('other') { doLast { println 'root other ran' } }"

        when:
        runIncremental("show")
        2.times {
            messages.b = "b-update-$it"
            messageTask("b", messages.b)
            runIncremental("show")
            partiallyUpdated(":b")
        }
        messages.a = "a-with-other"
        messageTask("a", messages.a)
        file("a/build.gradle") << "\ntasks.named('show') { dependsOn(':other') }\n"
        runIncremental("show")

        then:
        notPossible("task ':other' of a reused project would be scheduled, but it is not in the stored work graph")
        outputContains("root other ran")
        says(messages)

        when:
        messages.c = "c-after-fallback"
        messageTask("c", messages.c)
        runIncremental("show")

        then:
        partiallyUpdated(":c")
        says(messages)

        when:
        runIncremental("show")

        then:
        outputContains("Reusing configuration cache.")
        outputContains("root other ran")
        says(messages)
    }

    def "switching incremental configuration #first after updates gives the right strings"() {
        def messages = [a: "a0", b: "b0", c: "c0"]
        messages.each { project, message -> messageTask(project, message) }
        def before = { first == "off" ? runIncremental("show") : run(ENABLE_CLI, "show") }
        def after = { first == "off" ? run(ENABLE_CLI, "show") : runIncremental("show") }

        when:
        before()
        2.times {
            messages.b = "b-update-$it"
            messageTask("b", messages.b)
            before()
        }
        after()

        then:
        says(messages)

        when:
        messages.c = "c-after-switch"
        messageTask("c", messages.c)
        after()

        then:
        says(messages)

        when:
        before()

        then:
        says(messages)

        where:
        first << ["off", "on"]
    }

    private void messageTask(String project, String message) {
        file("$project/build.gradle").text = """
            def messages = ['$message', 'shared-by-all', 'only-$project']
            tasks.register('show') {
                def text = messages.join(' ')
                def path = project.path
                doLast { println("\$path says \$text") }
            }
        """
    }

    private void says(Map<String, String> messages) {
        messages.each { project, message ->
            outputContains(":$project says $message shared-by-all only-$project")
        }
    }

    def "updates without string deduplication and writes no string tables"() {
        producers()
        def noDedup = "-Dorg.gradle.internal.configuration-cache.deduplicate-strings=false"

        when:
        run(ENABLE_CLI, INCREMENTAL, noDedup, "consume")
        file("a/build.gradle") << extraTask("one")
        run(ENABLE_CLI, INCREMENTAL, noDedup, "consume")

        then:
        partiallyUpdated(":a")
        stringTables().isEmpty()

        when:
        file("a/build").deleteDir()
        file("c/build").deleteDir()
        run(ENABLE_CLI, INCREMENTAL, noDedup, "consume")

        then:
        outputContains("Reusing configuration cache.")
        outputContains("extra one ran")
        file("c/build/consumed.txt").text == "a1,b1"
    }

    def "writes the nodes of many projects in parallel through one string table"() {
        def projects = (1..20).collect { "p$it" }
        settingsFile "include(${projects.collect { "'$it'" }.join(", ")})"
        projects.each { labeledTask(it, "v1") }

        when:
        runIncremental("labeled")

        then: "the projects have no component metadata, so only the first table is written"
        stringTables() == [".strings.work.bin"]

        when:
        projects.each { labeledTask(it, "v2") }
        runIncremental("labeled")

        then:
        partiallyUpdated(*projects.collect { ":$it" }.sort())
        stringTables() == [".strings.work.bin", "_@strings1.work.bin"]
        assertSameTasksAsRecreated("labeled")

        when:
        runIncremental("labeled")

        then:
        outputContains("Reusing configuration cache.")
        executedTasks().containsAll(projects.collect { ":$it:step_${it}_v2".toString() })
        projects.each { outputContains("label of $it is label-$it-v2") }
    }

    def "the entry is at most a few times the size of the entry without incremental configuration"() {
        def projects = (1..20).collect { "lib$it" }
        settingsFile "include(${projects.collect { "'$it'" }.join(", ")})"
        projects.eachWithIndex { name, i ->
            buildFile "$name/build.gradle", """
                plugins { id('java-library') }
                ${i > 0 ? "dependencies { api(project(':lib$i')) }" : ""}
            """
            javaFile "$name/src/main/java/$name/C.java", "package $name; public class C {}"
        }

        when:
        run(ENABLE_CLI, "assemble", "--dry-run")
        def withoutOption = entrySize()
        file(".gradle/configuration-cache").deleteDir()
        runIncremental("assemble", "--dry-run")
        def withOption = entrySize()
        println("entry size without the option $withoutOption, with the option $withOption")

        then:
        withOption <= 2 * withoutOption
    }

    @Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = "a hit in a new daemon process")
    def "a hit in a new daemon after several partial updates runs the right tasks"() {
        executer.requireDaemon().requireIsolatedDaemons()
        producers()

        when:
        runIncremental("consume")
        ["one", "two", "three"].each {
            file("a/build.gradle") << extraTask(it)
            runIncremental("consume")
        }

        then:
        partiallyUpdated(":a")
        stringTables().size() == 5

        when:
        daemons.killAll()
        file("a/build").deleteDir()
        file("c/build").deleteDir()
        runIncremental("consume")

        then:
        outputContains("Reusing configuration cache.")
        ["one", "two", "three"].each { outputContains("extra $it ran") }
        file("c/build/consumed.txt").text == "a1,b1"
    }

    private static String extraTask(String name) {
        def taskName = "extraTask${name.capitalize()}"
        """
            def $taskName = tasks.register('$taskName') {
                def message = 'extra $name ran'
                inputs.property('message', message)
                doLast { println(message) }
            }
            tasks.named('make') { dependsOn($taskName) }
        """
    }

    private void labeledTask(String project, String version) {
        file("$project/build.gradle").text = """
            def step = tasks.register('step_${project}_$version')
            tasks.register('labeled') {
                dependsOn(step)
                def label = 'label-$project-$version'
                inputs.property('label', label)
                doLast { println("label of $project is " + label) }
            }
        """
    }

    private File entryDir() {
        def dirs = file(".gradle/configuration-cache").listFiles().findAll { new File(it, "work.bin").file }
        assert dirs.size() == 1
        dirs[0]
    }

    private File copyOfEntry() {
        def copy = file("entry-copy")
        copy.deleteDir()
        entryDir().eachFile { java.nio.file.Files.copy(it.toPath(), new File(copy.tap { mkdirs() }, it.name).toPath()) }
        copy
    }

    /**
     * Puts the stored entry back as it was before the last update, and keeps the files that only the last update wrote.
     */
    private void abandonLastUpdate(File stored) {
        def dir = entryDir()
        def storedNames = stored.list() as Set
        dir.eachFile { if (it.name in storedNames) { it.delete() } }
        stored.eachFile { java.nio.file.Files.copy(it.toPath(), new File(dir, it.name).toPath()) }
    }

    private DaemonsFixture getDaemons() {
        new DaemonLogsAnalyzer(executer.daemonBaseDir)
    }

    private List<String> stringTables() {
        stateFileNames().findAll { it.contains("strings") }.sort()
    }

    private long entrySize() {
        long size = 0
        file(".gradle/configuration-cache").eachFileRecurse(groovy.io.FileType.FILES) {
            if (!it.name.endsWith(".lock") && it.name != "gc.properties") {
                size += it.length()
            }
        }
        size
    }

    def "deletes node files that the entry no longer uses"() {
        producers()

        when:
        runIncremental("consume")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'a1'", "'a2'")
        runIncremental("consume")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'a2'", "'a3'")
        runIncremental("consume")

        then:
        partiallyUpdated(":a")
        file("c/build/consumed.txt").text == "a3,b1"
        def names = stateFileNames()
        names.findAll { it.startsWith("_a") && it.endsWith(".work.bin") }.size() == 1
        names.findAll { it.startsWith("_@metadata") && it.endsWith("_a.work.bin") }.size() == 1
        names.findAll { it.startsWith("index@") }.isEmpty()
        // The first table, the table of the stored metadata, and one table for each update that added strings
        names.findAll { it.contains("strings") }.sort() == [".strings.work.bin", "_@strings1.work.bin", "_@strings2.work.bin", "_@strings3.work.bin"]

        when: "a full store replaces the graph of the same entry"
        file("a/build.gradle") << "\nlayout.buildDirectory = file('out')\n"
        runIncremental("consume")

        then:
        notPossible("the build directory or input normalization of project ':a' has changed")
        stateFileNames().findAll { it.contains("@") }.sort() == ["_@metadata0_a.work.bin", "_@metadata0_b.work.bin", "_@strings1.work.bin"]
    }

    def "inputs read while the work of a project is stored are inputs of that project"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            def tree = fileTree(projectDir) { include '*.txt' }
            tasks.register('t') {
                def count = provider { tree.files.size() }
                inputs.property('count', count)
                doLast { println 'OUT a count ' + count.get() }
            }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            tasks.register('t') { doLast { println 'OUT b' } }
        """

        when:
        runIncremental("t")

        then:
        outputContains("OUT a count 0")

        when:
        file("a/one.txt").text = "one"
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        outputContains("OUT a count 1")

        when:
        buildFile "a/build.gradle", "\n// a comment\n"
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        outputContains("OUT a count 1")
        assertSameTasksAsRecreated("t")
    }

    def "updates the middle project of a chain without changing what it publishes"() {
        javaLibraries()

        when:
        runIncremental("assemble")

        then:
        configured(":", ":a", ":b", ":c")
        def tasks = executedTasks()

        when:
        file("b/build.gradle") << "\n// a comment\n"
        runIncremental("assemble")

        then:
        partiallyUpdated(":b")
        configured(":", ":b")
        outputContains("restored the metadata of 1 projects")
        executedTasks() == tasks
        isNormalCacheHitAndSameAsRecreated(tasks, "assemble")
    }

    def "falls back when a lifecycle task looks up tasks of project dependencies"() {
        javaLibraries()

        when:
        executer.noDeprecationChecks()
        runIncremental(":b:buildNeeded")

        then:
        configured(":", ":a", ":b", ":c")

        when:
        file("b/build.gradle") << "\n// a comment\n"
        executer.noDeprecationChecks()
        runIncremental(":b:buildNeeded")

        then:
        notPossible("project ':a' was configured")
        configured(":", ":a", ":b", ":c")
        executedTasks().contains(":a:build")
    }

    def "updates a project for two task arguments"() {
        producers()

        when:
        runIncremental("make", "consume")

        then:
        configured(":", ":a", ":b", ":c")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'a1'", "'a2'")
        runIncremental("make", "consume")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        file("c/build/consumed.txt").text == "a2,b1"
        assertSameTasksAsRecreated("make", "consume")
    }

    def "updates a project for two task arguments given as #description"() {
        twoArguments()

        when:
        runIncremental(*arguments)

        then:
        executedTasks() == expected

        when:
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental(*arguments)

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        executedTasks() == expected
        assertSameTasksAsRecreated(*arguments)
        isNormalCacheHitAndSameAsRecreated(expected, *arguments)

        where:
        description              | arguments                  | expected
        "names"                  | ["first", "second"]        | [":a:first", ":a:second", ":b:first", ":b:second", ":c:first", ":c:second"]
        "shortened names"        | ["fir", "sec"]             | [":a:first", ":a:second", ":b:first", ":b:second", ":c:first", ":c:second"]
        "a name and a path"      | ["second", ":b:first"]     | [":a:second", ":b:first", ":b:second", ":c:second"]
        "a path of the edited"   | [":a:first", "second"]     | [":a:first", ":a:second", ":b:second", ":c:second"]
        "the same task twice"    | ["first", "first"]         | [":a:first", ":b:first", ":c:first"]
        "the same task by path"  | ["first", ":a:first"]      | [":a:first", ":b:first", ":c:first"]
    }

    def "updates when the tasks of one argument are already required by the other (#arguments)"() {
        twoArguments()
        ["a", "b", "c"].each {
            buildFile "$it/build.gradle", """
                tasks.register('all') { dependsOn('first', 'second') }
            """
        }

        when:
        runIncremental(*arguments)
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental(*arguments)

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated(*arguments)

        where:
        arguments << [["all", "second"], ["second", "all"], ["all", "all"]]
    }

    def "updates when an edited project adds a task for the second argument only"() {
        twoArguments()
        ["b", "c"].each { buildFile "$it/build.gradle", "tasks.register('third')" }

        when:
        runIncremental("first", "third")

        then:
        executedTasks() == [":a:first", ":b:first", ":b:third", ":c:first", ":c:third"]

        when:
        file("a/build.gradle") << "tasks.register('third') { doLast { println('running :a:third') } }\n"
        runIncremental("first", "third")

        then:
        executedTasks() == [":a:first", ":a:third", ":b:first", ":b:third", ":c:first", ":c:third"]
        outputContains("running :a:third")
        assertSameTasksAsRecreated("first", "third")
    }

    def "updates when an edited project removes its task of the first argument"() {
        twoArguments()

        when:
        runIncremental("first", "second")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("tasks.register('first')", "tasks.register('firstRenamed')")
        runIncremental("first", "second")

        then:
        executedTasks() == [":a:second", ":b:first", ":b:second", ":c:first", ":c:second"]
        assertSameTasksAsRecreated("first", "second")
    }

    def "falls back and fails like a full run when the only task of the second argument is removed"() {
        twoArguments()
        buildFile "a/build.gradle", "tasks.register('onlyA')"

        when:
        runIncremental("first", "onlyA")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("tasks.register('onlyA')", "")
        failsIncremental("first", "onlyA")
        notPossible("no task matches 'onlyA' exactly")
        def update = whatWentWrong()
        fails(ENABLE_CLI, RECREATE, "first", "onlyA")
        def full = whatWentWrong()

        then:
        update.any { it.contains("Task 'onlyA' not found") }
        update == full
    }

    def "a dependency reachable from both arguments takes the ordinal of a full run (#change)"() {
        twoArguments()
        buildFile "a/build.gradle", """
            def helper = tasks.register('helper') { doLast { println('running :a:helper') } }
            tasks.named('second') { dependsOn(helper) }
            $before
        """

        when:
        runIncremental("first", "second")
        file("a/build.gradle").text = file("a/build.gradle").text.replace(before, after)
        runIncremental("first", "second")

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated("first", "second")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace(after, before)
        runIncremental("first", "second")

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated("first", "second")

        where:
        change                         | before                                         | after
        "comment edit"                 | "tasks.named('first') { dependsOn(helper) }"   | "tasks.named('first') { dependsOn(helper) } // edited"
        "moves to the first argument"  | "// no first dependency"                       | "tasks.named('first') { dependsOn(helper) }"
        "a dependency of a b task"     | "// no first dependency"                       | "tasks.named('first') { dependsOn(':b:second') }"
    }

    def "updates finalizers of tasks of two arguments (#change)"() {
        twoArguments()
        buildFile "a/build.gradle", """
            def fin = tasks.register('fin') { doLast { println('running :a:fin') } }
            def lateFin = tasks.register('lateFin') { dependsOn('second'); doLast { println('running :a:lateFin') } }
            tasks.named('first') { finalizedBy(fin, lateFin) }
            tasks.named('second') { finalizedBy(fin) }
            // marker
        """

        when:
        runIncremental("first", "second")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("// marker", edit)
        runIncremental("first", "second")

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated("first", "second")

        where:
        change               | edit
        "comment edit"       | "// edited"
        "finalizer removed"  | "tasks.named('second') { setFinalizedBy([]) }"
    }

    def "updates ordering between tasks of different arguments (#ordering)"() {
        twoArguments()

        when:
        runIncremental("first", "second")
        file("a/build.gradle") << "tasks.named('first') { $ordering('second') }\n"
        runIncremental("first", "second")

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated("first", "second")

        when:
        file("b/build.gradle") << "tasks.named('first') { $ordering(':a:second') }\n"
        runIncremental("first", "second")

        then:
        assertSameTasksAsRecreated("first", "second")

        where:
        ordering << ["mustRunAfter", "shouldRunAfter"]
    }

    def "updates when one argument is a task that implies its subprojects"() {
        twoArguments()
        buildFile "tasks.named('help') { dependsOn(':a:first') }"

        when:
        runIncremental("help", "second")

        then:
        executedTasks() == [":a:first", ":a:second", ":b:second", ":c:second", ":help"]

        when:
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental("help", "second")

        then:
        partiallyUpdated(":a")
        executedTasks() == [":a:first", ":a:second", ":b:second", ":c:second", ":help"]
        assertSameTasksAsRecreated("help", "second")
    }

    def "runs the tasks of two arguments in the order of a full run with one worker"() {
        twoArguments()
        ["a", "b", "c"].each { buildFile "$it/build.gradle", "tasks.named('second') { dependsOn(':a:helper') }\n" }
        buildFile "a/build.gradle", "tasks.register('helper') { doLast { println('running :a:helper') } }\n"

        when:
        runIncremental("--max-workers=1", "second", "first")
        def fullOrder = executionOrder()
        file("b/build.gradle") << "\n// a comment\n"
        runIncremental("--max-workers=1", "second", "first")

        then:
        partiallyUpdated(":b")
        executionOrder() == fullOrder
        fullOrder == [":a:helper", ":a:second", ":b:second", ":c:second", ":a:first", ":b:first", ":c:first"]

        when:
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental("--max-workers=1", "second", "first")

        then:
        partiallyUpdated(":a")
        executionOrder() == fullOrder
        assertSameTasksAsRecreated("--max-workers=1", "second", "first")
        executionOrder() == fullOrder
    }

    def "several updates and hits in a row with two arguments"() {
        twoArguments()

        when:
        runIncremental("first", "second")
        ["one", "two"].each {
            file("a/build.gradle") << "tasks.register('$it') { doLast { println('running :a:$it') } }; tasks.named('second') { dependsOn('$it') }\n"
            runIncremental("first", "second")
            assert result.output.contains("Incremental configuration: reused ")
            runIncremental("first", "second")
            assert result.output.contains("Reusing configuration cache.")
        }

        then:
        outputContains("running :a:one")
        outputContains("running :a:two")
        assertSameTasksAsRecreated("first", "second")
    }

    @Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = "a hit in a new daemon process")
    def "a hit in a new daemon after several partial updates with two arguments runs the right tasks"() {
        executer.requireDaemon().requireIsolatedDaemons()
        twoArguments()

        when:
        runIncremental("first", "second")
        ["one", "two"].each {
            file("a/build.gradle") << "tasks.register('$it') { doLast { println('running :a:$it') } }; tasks.named('second') { dependsOn('$it') }\n"
            runIncremental("first", "second")
        }

        then:
        partiallyUpdated(":a")

        when:
        daemons.killAll()
        runIncremental("first", "second")

        then:
        outputContains("Reusing configuration cache.")
        outputContains("running :a:one")
        outputContains("running :a:two")
        executedTasks() == [":a:first", ":a:one", ":a:second", ":a:two", ":b:first", ":b:second", ":c:first", ":c:second"]
    }

    def "clean build: #change"() {
        cleanAndBuild()

        when:
        runIncremental("--max-workers=1", "clean", "build")
        file("a/build.gradle") << edit
        runIncremental("--max-workers=1", "clean", "build")
        def updateOrder = executionOrder()

        then:
        partiallyUpdated(":a")
        file("a/build/built.txt").text == "a built"
        file("b/build/built.txt").text == "b built"

        assertSameTasksAsRecreated("--max-workers=1", "clean", "build")
        executionOrder() == updateOrder
        lastWrittenGraph().ordinalNodes["destroyer locations for task group 0"].containsAll(["prepare :a:clean", "prepare :b:clean", "prepare :c:clean"])
        lastWrittenGraph().edges.contains(":a:build DEPENDENCY destroyer locations for task group 0")

        where:
        change             | edit
        "comment edit"     | "\n// a comment\n"
        "adds a producer"  | "tasks.register('extra') { def out = layout.buildDirectory.file('extra.txt'); outputs.file(out); doLast { out.get().asFile.text = 'x' } }; tasks.named('build') { dependsOn('extra') }\n"
        "adds a destroyer" | "tasks.register('cleanExtra', Delete) { delete(layout.buildDirectory.file('extra.txt')) }; tasks.named('clean') { dependsOn('cleanExtra') }\n"
    }

    def "destroyers and producers of #arguments: #change"() {
        cleanAndBuild()

        when:
        runIncremental("--max-workers=1", *arguments)
        file("a/build.gradle") << edit
        runIncremental("--max-workers=1", *arguments)
        def updateOrder = executionOrder()

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated("--max-workers=1", *arguments)
        executionOrder() == updateOrder

        where:
        [arguments, change, edit] << [
            [["build", "clean"], ["clean", "build", "clean"], ["build", "clean", "build"], ["clean", "build", ":a:clean"]],
            [
                ["comment edit", "\n// a comment\n"],
                ["adds a producer", "tasks.register('extra') { def out = layout.buildDirectory.file('extra.txt'); outputs.file(out); doLast { out.get().asFile.text = 'x' } }; tasks.named('build') { dependsOn('extra') }\n"],
                ["adds a destroyer", "tasks.register('cleanExtra', Delete) { delete(layout.buildDirectory.file('extra.txt')) }; tasks.named('clean') { dependsOn('cleanExtra') }\n"],
                ["adds a producer of local state", "tasks.register('cache') { localState.register(layout.buildDirectory.dir('tmp')); doLast {} }; tasks.named('build') { dependsOn('cache') }\n"],
            ]
        ].combinations().collect { args, changeAndEdit -> [args, *changeAndEdit] }
    }

    def "writes the destroyer locations that the stored graph did not have and drops them again"() {
        ["a", "b", "c"].each { name ->
            buildFile "$name/build.gradle", """
                println("configuring :$name")
                tasks.register('one') { doLast { println('running :$name:one') } }
                tasks.register('two') { doLast { println('running :$name:two') } }
            """
        }
        def producer = "tasks.named('two') { def out = layout.buildDirectory.file('two.txt'); outputs.file(out); doLast { out.get().asFile.text = 'two' } }\n"
        def expected = [":a:one", ":a:two", ":b:one", ":b:two", ":c:one", ":c:two"]

        when:
        runIncremental("one", "two")

        then:
        lastWrittenGraph().ordinalNodes.isEmpty()

        when:
        file("a/build.gradle") << producer
        runIncremental("one", "two")

        then:
        partiallyUpdated(":a")
        lastWrittenGraph().ordinalNodes == ["destroyer locations for task group 0": []]
        lastWrittenGraph().edges.contains(":a:two DEPENDENCY destroyer locations for task group 0")

        when:
        file("a/build").deleteDir()
        runIncremental("one", "two")

        then:
        outputContains("Reusing configuration cache.")
        executedTasks() == expected
        file("a/build/two.txt").text == "two"

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace(producer, "")
        runIncremental("one", "two")

        then:
        partiallyUpdated(":a")
        lastWrittenGraph().ordinalNodes.isEmpty()
        isNormalCacheHitAndSameAsRecreated(expected, "one", "two")
    }

    def "clean build: an edited project removes its clean"() {
        cleanAndBuild()

        when:
        runIncremental("--max-workers=1", "clean", "build")
        file("a/build/stale.txt").text = "stale"
        file("a/build.gradle").text = file("a/build.gradle").text.replace("tasks.register('clean', Delete)", "tasks.register('cleanRenamed', Delete)")
        runIncremental("--max-workers=1", "clean", "build")
        def updateOrder = executionOrder()

        then:
        partiallyUpdated(":a")
        file("a/build/stale.txt").exists()
        updateOrder == [":b:clean", ":c:clean", ":a:build", ":b:build", ":c:build"]
        assertSameTasksAsRecreated("--max-workers=1", "clean", "build")
        executionOrder() == updateOrder
    }

    def "two arguments across projects: #description"() {
        twoArguments()
        buildFile "a/build.gradle", """
            def helper = tasks.register('helper') { doLast { println('running :a:helper') } }
            $aScript
            // marker
        """
        buildFile "b/build.gradle", """
            $bScript
        """

        when:
        runIncremental("--max-workers=1", "first", "second")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("// marker", edit)
        runIncremental("--max-workers=1", "first", "second")
        def updateOrder = executionOrder()

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated("--max-workers=1", "first", "second")
        executionOrder() == updateOrder

        where:
        description                                          | aScript                                                                                      | bScript                                                                    | edit
        "a new task moves to the first argument"             | ""                                                                                           | "tasks.named('second') { dependsOn(':a:helper') }"                         | "tasks.named('first') { dependsOn(helper) }"
        "a kept first task depends on an edited second task" | ""                                                                                           | "tasks.named('first') { dependsOn(':a:second') }"                          | "tasks.named('second') { dependsOn(helper) }"
        "a should-run-after cycle with a kept task"          | "tasks.named('first') { shouldRunAfter(':b:second') }"                                       | "tasks.named('second') { dependsOn(':a:first') }"                          | "// edited"
        "a should-run-after cycle in the edited project"     | "tasks.named('first') { shouldRunAfter('second') }; tasks.named('second') { dependsOn('first') }" | ""                                                                    | "// edited"
        "the edit closes a should-run-after cycle"           | ""                                                                                           | "tasks.named('second') { dependsOn(':a:first') }"                          | "tasks.named('first') { shouldRunAfter(':b:second') }"
        "must-run-after against the argument order"          | "tasks.named('first') { mustRunAfter(':b:second') }"                                         | ""                                                                         | "// edited"
        "the edit adds must-run-after against the order"     | ""                                                                                           | ""                                                                         | "tasks.named('first') { mustRunAfter(':b:second', ':c:second') }"
    }

    def "four arguments with destroyers and producers in turn: #change"() {
        ["a", "b", "c"].each { name ->
            buildFile "$name/build.gradle", """
                println("configuring :$name")
                tasks.register('clean', Delete) { delete(layout.buildDirectory.dir('main')) }
                tasks.register('build') {
                    def out = layout.buildDirectory.file('main/built.txt')
                    outputs.file(out)
                    doLast { out.get().asFile.text = '$name built' }
                }
                tasks.register('wipe', Delete) { delete(layout.buildDirectory.dir('gen')) }
                tasks.register('gen') {
                    def out = layout.buildDirectory.file('gen/gen.txt')
                    outputs.file(out)
                    doLast { out.get().asFile.text = '$name gen' }
                }
                // marker
            """
        }
        def arguments = ["--max-workers=1", "clean", "build", "wipe", "gen"] as String[]

        when:
        runIncremental(arguments)
        file("a/build.gradle").text = file("a/build.gradle").text.replace("// marker", edit)
        runIncremental(arguments)
        def updateOrder = executionOrder()

        then:
        partiallyUpdated(":a")
        file("b/build/gen/gen.txt").text == "b gen"
        assertSameTasksAsRecreated(arguments)
        executionOrder() == updateOrder

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace(edit, "// marker")
        runIncremental(arguments)
        updateOrder = executionOrder()

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated(arguments)
        executionOrder() == updateOrder

        where:
        change                                 | edit
        "comment edit"                         | "// edited"
        "gen depends on a new producer"        | "tasks.register('extra') { def out = layout.buildDirectory.file('gen/extra.txt'); outputs.file(out); doLast { out.get().asFile.text = 'x' } }; tasks.named('gen') { dependsOn('extra') }"
        "wipe depends on build"                | "tasks.named('wipe') { dependsOn('build') }"
        "clean depends on a new destroyer"     | "tasks.register('cleanExtra', Delete) { delete(layout.buildDirectory.dir('extra')) }; tasks.named('clean') { dependsOn('cleanExtra') }"
        "gen no longer produces"               | "tasks.replace('gen').configure { doLast { println('gen') } }"
        "build must run after wipe of b"       | "tasks.named('build') { mustRunAfter(':b:wipe') }"
    }

    def "keeps the order of a full run when should-run-after closes a cycle with a kept task (#arguments)"() {
        twoArguments()
        buildFile "a/build.gradle", """
            tasks.named('first') { shouldRunAfter(':b:first', ':c:second') }
        """
        buildFile "b/build.gradle", """
            tasks.named('first') { dependsOn(':a:first') }
        """
        buildFile "c/build.gradle", """
            tasks.named('second') { dependsOn(':a:first') }
        """
        def allArguments = (["--max-workers=1"] + arguments) as String[]

        when:
        runIncremental(allArguments)
        file("a/build.gradle") << "\n// edited\n"
        runIncremental(allArguments)
        def updateOrder = executionOrder()

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated(allArguments)
        executionOrder() == updateOrder

        where:
        arguments << [["first"], ["second"], ["first", "second"], ["second", "first"]]
    }

    def "falls back for two arguments when a task of another project finalizes a task of the edited project (#change)"() {
        twoArguments()
        buildFile "a/build.gradle", """
            tasks.named('first') { finalizedBy(':b:fin') }
            // marker
        """
        buildFile "b/build.gradle", """
            tasks.register('fin') { dependsOn('second'); doLast { println('running :b:fin') } }
        """

        when:
        runIncremental("--max-workers=1", "first", "second")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("// marker", edit)
        runIncremental("--max-workers=1", "first", "second")
        def updateOrder = executionOrder()

        then:
        outputContains("Incremental configuration: not possible because node ':b:fin' of another project finalizes ':a:first'")
        assertSameTasksAsRecreated("--max-workers=1", "first", "second")
        executionOrder() == updateOrder

        where:
        change                  | edit
        "comment edit"          | "// edited"
        "finalizer is dropped"  | "tasks.named('first') { setFinalizedBy([]) }"
    }

    def "clean build: the tasks of the edited project change their kind (#change)"() {
        cleanAndBuild()
        def original = file("a/build.gradle").text

        when:
        runIncremental("--max-workers=1", "clean", "build")
        file("a/build.gradle").text = """
            println("configuring :a")
            $clean
            $build
        """
        runIncremental("--max-workers=1", "clean", "build")
        def updateOrder = executionOrder()

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated("--max-workers=1", "clean", "build")
        executionOrder() == updateOrder

        when:
        file("a/build.gradle").text = original
        runIncremental("--max-workers=1", "clean", "build")
        updateOrder = executionOrder()

        then:
        partiallyUpdated(":a")
        assertSameTasksAsRecreated("--max-workers=1", "clean", "build")
        executionOrder() == updateOrder

        where:
        change                        | clean                                                                                                                                  | build
        "clean no longer destroys"    | "tasks.register('clean') { doLast { println('clean') } }"                                                                              | "tasks.register('build') { def out = layout.buildDirectory.file('built.txt'); outputs.file(out); doLast { out.get().asFile.text = 'a built' } }"
        "build no longer produces"    | "tasks.register('clean', Delete) { delete(layout.buildDirectory) }"                                                                    | "tasks.register('build') { doLast { println('build') } }"
        "build becomes a destroyer"   | "tasks.register('clean', Delete) { delete(layout.buildDirectory) }"                                                                    | "tasks.register('build', Delete) { delete(layout.buildDirectory.dir('other')) }"
        "clean becomes a producer"    | "tasks.register('clean') { def out = layout.buildDirectory.file('c.txt'); outputs.file(out); doLast { out.get().asFile.text = 'c' } }" | "tasks.register('build') { def out = layout.buildDirectory.file('built.txt'); outputs.file(out); doLast { out.get().asFile.text = 'a built' } }"
        "both swap their kind"        | "tasks.register('clean') { def out = layout.buildDirectory.file('c.txt'); outputs.file(out); doLast { out.get().asFile.text = 'c' } }" | "tasks.register('build', Delete) { delete(layout.buildDirectory.dir('other')) }"
        "neither has a kind"          | "tasks.register('clean') { doLast { println('clean') } }"                                                                              | "tasks.register('build') { doLast { println('build') } }"
    }

    def "a settings callback with captured state gives each project the value of a full run"() {
        settingsFile """
            def seen = []
            gradle.beforeProject { p ->
                seen << p.path
                p.ext.index = seen.size()
            }
        """
        ["a", "b", "c"].each { name ->
            buildFile "$name/build.gradle", """
                def index = ext.index
                tasks.register('t') { doLast { println('OUT $name ' + index) } }
            """
        }
        def sequential = "-Dorg.gradle.internal.isolated-projects.parallel=false"

        when:
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, sequential, "t")
        file("c/build.gradle") << "\n// edited\n"
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, sequential, "t")
        notPossible("a callback that is not isolated runs for every project (gradle.beforeProject)")
        def updated = outLines()
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, sequential, RECREATE, "t")

        then:
        updated == outLines()
    }

    def "a task that records in whenReady whether its project has a task in the graph sees the graph of a full run (#change)"() {
        buildFile "a/build.gradle", """
            tasks.register('t') {
                dependsOn(':b:t')
                $before
                doLast { println('running :a:t') }
            }
        """
        buildFile "b/build.gradle", """
            def holder = [hasExtra: null]
            gradle.taskGraph.whenReady { graph -> holder.hasExtra = graph.hasTask(':b:extra') }
            tasks.register('extra') { doLast { println('running :b:extra') } }
            tasks.register('t') { doLast { println('OUT b sees extra in the graph: ' + holder.hasExtra) } }
        """

        when:
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, ":a:t")
        file("a/build.gradle").text = file("a/build.gradle").text.replace(before, after)
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, ":a:t")
        notPossible(reason)
        def updated = outLines()
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, RECREATE, ":a:t")

        then:
        updated == outLines()

        where:
        change                         | before                    | after                   | reason
        "the dependency is removed"    | "dependsOn(':b:extra')"   | "// no extra"           | "the tasks of project ':b' in the task graph change, and the project observes the task graph"
        "the dependency is added"      | "// no extra"             | "dependsOn(':b:extra')" | "task ':b:extra' of a reused project would be scheduled, but it is not in the stored work graph"
    }

    def "a value that one project puts into an object from gradle.extensions.asMap reaches another project as in a full run"() {
        settingsFile """
            gradle.extensions.add('shared', [:])
        """
        buildFile "a/build.gradle", """
            gradle.extensions.asMap['shared']['value'] = 'one'
            tasks.register('t') { doLast { println('running :a:t') } }
        """
        buildFile "b/build.gradle", """
            def value = gradle.extensions.asMap['shared']['value']
            tasks.register('t') { doLast { println('OUT b ' + value) } }
        """
        def sequential = "-Dorg.gradle.internal.isolated-projects.parallel=false"

        when:
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, sequential, "t")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'one'", "'two'")
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, sequential, "t")
        notPossible("project ':a' uses state shared with other projects (gradle.extensions.asMap)")
        def updated = outLines()
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, sequential, RECREATE, "t")

        then:
        updated == outLines()
    }

    def "falls back when an edited project gets a shared build service at configuration time, and updates a project that does not"() {
        holderService()
        buildFile "a/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            holder.get().values['v'] = 'one'
            tasks.register('t') { doLast { println('OUT a') } }
        """
        buildFile "b/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            def value = holder.get().values['v']
            tasks.register('t') { doLast { println('OUT b ' + value) } }
        """
        buildFile "c/build.gradle", """
            tasks.register('t') { doLast { println('OUT c 1') } }
        """
        def sequential = "-Dorg.gradle.internal.isolated-projects.parallel=false"

        when:
        runIncremental(sequential, "t")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'one'", "'two'")
        runIncremental(sequential, "t")

        then:
        notPossible("project ':a' uses state shared with other projects (build service 'holder')")
        outLines() == ["OUT a", "OUT b two", "OUT c 1"]

        when:
        runIncremental(sequential, "t")

        then:
        outputContains("Reusing configuration cache.")
        outLines() == ["OUT a", "OUT b two", "OUT c 1"]

        when: "a project that uses no shared state is edited after the fallback"
        file("c/build.gradle").text = file("c/build.gradle").text.replace("OUT c 1", "OUT c 2")
        runIncremental(sequential, "t")

        then:
        partiallyUpdated(":c")
        outLines() == ["OUT a", "OUT b two", "OUT c 2"]
        assertSameTasksAsRecreated(sequential, "t")

        when: "the project that reads the service is edited after the partial update"
        file("b/build.gradle") << "\n// edited\n"
        runIncremental(sequential, "t")

        then:
        notPossible("project ':b' uses state shared with other projects (build service 'holder')")
        outLines() == ["OUT a", "OUT b two", "OUT c 2"]
    }

    def "the entry that a fallback for shared state writes has the records, and a partial update keeps them"() {
        holderService()
        buildFile "a/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            holder.get().values['a'] = '1'
            tasks.register('t') { doLast { println('OUT a') } }
        """
        buildFile "b/build.gradle", """
            def ignored = gradle.extensions.asMap
            gradle.taskGraph.whenReady { }
            tasks.register('t') { doLast { println('OUT b') } }
        """
        buildFile "c/build.gradle", """
            tasks.register('t') { doLast { println('OUT c 1') } }
        """
        def sharedStateLines = [
            "graphObserver\t:b",
            "sharedState\t:a\tbuild service 'holder'",
            "sharedState\t:b\tgradle.extensions.asMap",
        ]

        when:
        runIncremental("t")

        then:
        sharedStateDump() == sharedStateLines

        when:
        file("a/build.gradle") << "\n// edited\n"
        runIncremental("t")

        then:
        notPossible("project ':a' uses state shared with other projects (build service 'holder')")
        sharedStateDump() == sharedStateLines

        when:
        file("c/build.gradle").text = file("c/build.gradle").text.replace("OUT c 1", "OUT c 2")
        runIncremental("t")

        then:
        partiallyUpdated(":c")
        sharedStateDump() == sharedStateLines
        outLines() == ["OUT a", "OUT b", "OUT c 2"]
    }

    def "a shared build service that projects use only at execution time or as a build event listener allows partial updates"() {
        holderService()
        groovyFile "buildSrc/src/main/groovy/Listening.groovy", """
            import org.gradle.api.services.*
            import org.gradle.tooling.events.*
            abstract class Listening implements BuildService<BuildServiceParameters.None>, OperationCompletionListener {
                void onFinish(FinishEvent e) { println('HEARD ' + e.descriptor.name) }
            }
        """
        buildFile "a/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            tasks.register('t') {
                usesService(holder)
                doLast { holder.get().values['a'] = 'ran'; println('OUT a 1') }
            }
        """
        buildFile "b/build.gradle", """
            interface Registry { @javax.inject.Inject org.gradle.build.event.BuildEventsListenerRegistry getRegistry() }
            def listening = gradle.sharedServices.registerIfAbsent('listening', Listening) {}
            objects.newInstance(Registry).registry.onTaskCompletion(listening)
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            tasks.register('t') {
                usesService(holder)
                dependsOn(':a:t')
                doLast { println('OUT b ' + holder.get().values['a']) }
            }
        """

        when:
        runIncremental("t")

        then:
        outLines() == ["OUT a 1", "OUT b ran"]

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("OUT a 1", "OUT a 2")
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        outLines() == ["OUT a 2", "OUT b ran"]
        outputContains("HEARD :a:t")

        when:
        file("b/build.gradle") << "\n// edited\n"
        runIncremental("t")

        then:
        partiallyUpdated(":b")
        outLines() == ["OUT a 2", "OUT b ran"]
        assertSameTasksAsRecreated("t")
    }

    def "falls back late when the edited project starts to use a shared build service, and updates partially again after it stops"() {
        holderService()
        buildFile "a/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            // no use
            tasks.register('t') { doLast { println('OUT a') } }
        """
        buildFile "b/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            def value = holder.get().values['v']
            tasks.register('t') { doLast { println('OUT b ' + value) } }
        """
        def sequential = "-Dorg.gradle.internal.isolated-projects.parallel=false"

        when:
        runIncremental(sequential, "t")

        then:
        outLines() == ["OUT a", "OUT b null"]

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("// no use", "holder.get().values['v'] = 'one'")
        runIncremental(sequential, "t")
        def updated = outLines()

        then:
        notPossible("project ':a' now uses state shared with other projects (build service 'holder')")
        updated == ["OUT a", "OUT b one"]
        assertSameTasksAsRecreated(sequential, "t")
        outLines() == updated

        when: "the use is removed"
        file("a/build.gradle").text = file("a/build.gradle").text.replace("holder.get().values['v'] = 'one'", "// no use")
        runIncremental(sequential, "t")

        then:
        notPossible("project ':a' uses state shared with other projects (build service 'holder')")
        outLines() == ["OUT a", "OUT b null"]

        when:
        file("a/build.gradle") << "\n// edited\n"
        runIncremental(sequential, "t")

        then:
        partiallyUpdated(":a")
        outLines() == ["OUT a", "OUT b null"]
    }

    def "a shared build service obtained in a task configuration action is attributed to the project of the task"() {
        holderService()
        buildFile "a/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            holder.get().values['v'] = 'one'
            tasks.register('t') { doLast { println('OUT a') } }
        """
        buildFile "b/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            tasks.register('t') {
                def value = holder.get().values['v']
                doLast { println('OUT b ' + value) }
            }
        """

        when:
        runIncremental("t")

        then:
        outLines() == ["OUT a", "OUT b one"]
        sharedStateDump() == [
            "sharedState\t:a\tbuild service 'holder'",
            "sharedState\t:b\tbuild service 'holder'",
        ]

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'one'", "'two'")
        runIncremental("t")
        def updated = outLines()

        then:
        notPossible("project ':a' uses state shared with other projects (build service 'holder')")
        updated == ["OUT a", "OUT b two"]
        assertSameTasksAsRecreated("t")
        outLines() == updated

        when:
        file("b/build.gradle") << "\n// edited\n"
        runIncremental("t")

        then:
        notPossible("project ':b' uses state shared with other projects (build service 'holder')")
    }

    def "a project that reads only the schema of the Gradle extensions, or no Gradle extension, updates partially"() {
        settingsFile """
            gradle.extensions.add('shared', [:])
        """
        buildFile "a/build.gradle", """
            def hasShared = gradle.extensions.extensionsSchema.elements.any { it.name == 'shared' }
            tasks.register('t') { doLast { println('OUT a ' + hasShared + ' 1') } }
        """
        buildFile "b/build.gradle", """
            tasks.register('t') { doLast { println('OUT b 1') } }
        """

        when:
        runIncremental("t")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("' 1'", "' 2'")
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        outLines().contains("OUT a true 2")

        when:
        file("b/build.gradle").text = file("b/build.gradle").text.replace("OUT b 1", "OUT b 2")
        runIncremental("t")

        then:
        partiallyUpdated(":b")
        outLines() == ["OUT a true 2", "OUT b 2"]
    }

    def "a settings callback that is not isolated makes a partial update fall back (#callback)"() {
        settingsFile """
            def seen = []
            $registration
        """
        ["a", "b", "c"].each { name ->
            buildFile "$name/build.gradle", """
                tasks.register('t') {
                    def index = project.ext.has('index') ? project.ext.index : 'none'
                    doLast { println('OUT $name ' + index) }
                }
            """
        }
        def sequential = "-Dorg.gradle.internal.isolated-projects.parallel=false"

        when:
        runIncremental(sequential, "t")
        file("c/build.gradle") << "\n// edited\n"
        runIncremental(sequential, "t")
        def updated = outLines()

        then:
        notPossible(reason)
        assertSameTasksAsRecreated(sequential, "t")
        outLines() == updated

        where:
        callback                       | registration                                                                               | reason
        "gradle.beforeProject"         | "gradle.beforeProject { p -> seen << p.path; p.ext.index = seen.size() }"                  | "a callback that is not isolated runs for every project (gradle.beforeProject)"
        "gradle.afterProject"          | "gradle.afterProject { p -> seen << p.path; p.ext.index = seen.size() }"                   | "a callback that is not isolated runs for every project (gradle.afterProject)"
        // Isolated Projects lets the action only read the other projects
        "gradle.allprojects"           | "gradle.allprojects { p -> seen << p.path }"                                               | "a callback that is not isolated runs for every project (gradle.allprojects)"
        "gradle.projectsEvaluated"     | "gradle.projectsEvaluated { seen << 'evaluated' }"                                         | "a callback that is not isolated sees all projects (gradle.projectsEvaluated)"
        "gradle.addListener"           | "gradle.addListener(new ProjectEvaluationListener() { int count = 0; void beforeEvaluate(Project p) { count++; p.ext.index = count }; void afterEvaluate(Project p, ProjectState s) {} })" | "a callback that is not isolated runs for every project (gradle.addListener)"
    }

    def "an isolated settings callback or a callback for the root project allows a partial update (#callback)"() {
        settingsFile """
            $registration
        """
        ["a", "b", "c"].each { name ->
            buildFile "$name/build.gradle", """
                tasks.register('t') {
                    def index = project.ext.has('index') ? project.ext.index : 'none'
                    doLast { println('OUT $name ' + index + ' 1') }
                }
            """
        }

        when:
        runIncremental("t")
        file("c/build.gradle").text = file("c/build.gradle").text.replace("' 1'", "' 2'")
        runIncremental("t")

        then:
        partiallyUpdated(":c")
        assertSameTasksAsRecreated("t")

        where:
        callback                        | registration
        "gradle.lifecycle.beforeProject" | "gradle.lifecycle.beforeProject { p -> p.ext.index = 'isolated' }"
        "gradle.rootProject"            | "gradle.rootProject { p -> p.ext.index = 'root' }"
    }

    def "a project that observes the task graph allows a partial update of another project when its tasks in the graph do not change"() {
        buildFile "a/build.gradle", """
            tasks.register('t') {
                dependsOn(':b:t')
                doLast { println('OUT a 1') }
            }
        """
        buildFile "b/build.gradle", """
            def holder = [hasT: null]
            gradle.taskGraph.whenReady { graph -> holder.hasT = graph.hasTask(':b:t') }
            tasks.register('t') { doLast { println('OUT b sees t in the graph: ' + holder.hasT + ' 1') } }
        """

        when:
        runIncremental(":a:t")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("OUT a 1", "OUT a 2")
        runIncremental(":a:t")

        then:
        partiallyUpdated(":a")
        outLines() == ["OUT a 2", "OUT b sees t in the graph: true 1"]
        assertSameTasksAsRecreated(":a:t")

        when: "the project that observes the task graph is edited"
        file("b/build.gradle").text = file("b/build.gradle").text.replace("' 1'", "' 2'")
        runIncremental(":a:t")
        def updated = outLines()

        then:
        partiallyUpdated(":b")
        updated == ["OUT a 2", "OUT b sees t in the graph: true 2"]
        assertSameTasksAsRecreated(":a:t")
        outLines() == updated
    }

    def "with shared state ignored, a partial update reuses a value that a shared build service carried to another project"() {
        holderService()
        buildFile "a/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            holder.get().values['v'] = 'one'
            tasks.register('t') { doLast { println('OUT a') } }
        """
        buildFile "b/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            def value = holder.get().values['v']
            tasks.register('t') { doLast { println('OUT b ' + value) } }
        """
        def sequential = "-Dorg.gradle.internal.isolated-projects.parallel=false"
        def ignore = "-Dorg.gradle.internal.isolated-projects.incremental-configuration.ignore-shared-state=true"

        when:
        runIncremental(sequential, ignore, "t")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'one'", "'two'")
        runIncremental(sequential, ignore, "t")

        then:
        partiallyUpdated(":a")
        // Stale: a full run gives 'two'
        outLines() == ["OUT a", "OUT b one"]

        when:
        runIncremental(sequential, ignore, RECREATE, "t")

        then:
        outLines() == ["OUT a", "OUT b two"]
    }

    def "a value that task dependency providers pass through a shared build service is that of a full run"() {
        holderService()
        buildFile "a/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            def dependencies = provider { holder.get().values['v'] = 'one'; [] }
            tasks.register('t') {
                dependsOn(dependencies)
                doLast { println('OUT a') }
            }
        """
        buildFile "b/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            def seen = [v: null]
            def dependencies = provider { seen.v = holder.get().values['v']; [] }
            tasks.register('t') {
                dependsOn(dependencies)
                doLast { println('OUT b ' + seen.v) }
            }
        """

        when:
        runIncremental("t")

        then:
        outLines() == ["OUT a", "OUT b one"]

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'one'", "'two'")
        runIncremental("t")
        def updated = outLines()

        then:
        notPossible("build service 'holder' is used by code that does not belong to a project")

        when:
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, RECREATE, "t")

        then:
        updated == outLines()
    }

    def "an edit that starts to pass a value through a shared build service in task dependency providers gives the value of a full run"() {
        holderService()
        buildFile "a/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            def dependencies = provider { [] }
            tasks.register('t') {
                dependsOn(dependencies)
                doLast { println('OUT a') }
            }
        """
        buildFile "b/build.gradle", """
            tasks.register('t') { doLast { println('OUT b') } }
        """

        when:
        runIncremental("t")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("provider { [] }", "provider { holder.get().values['v'] = 'one'; [] }")
        runIncremental("t")

        then:
        notPossible("build service 'holder' is used by code that does not belong to a project")
        outLines() == ["OUT a", "OUT b"]
        assertSameTasksAsRecreated("t")
    }

    def "an edit that starts to use a shared build service in a task graph callback does not give a wrong result"() {
        holderService()
        buildFile "a/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            def seen = [v: 'none']
            // callback
            tasks.register('t') { doLast { println('OUT a ' + seen.v) } }
        """
        buildFile "b/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            holder.get().values['v'] = 'from b'
            tasks.register('t') { doLast { println('OUT b') } }
        """

        when:
        runIncremental("t")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("// callback", "gradle.taskGraph.whenReady { seen.v = holder.get().values['v'] }")
        fails(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, "t")

        then:
        failure.assertHasDescription("Incremental configuration found shared state after it checked for it")

        when:
        runIncremental("t")

        then:
        outLines() == ["OUT a from b", "OUT b"]
    }

    def "a task graph callback of the settings script that sees all tasks gives each task the value of a full run"() {
        settingsFile """
            gradle.taskGraph.whenReady { graph ->
                def count = graph.allTasks.size()
                graph.allTasks.each { task ->
                    def path = task.path
                    task.doLast { println('OUT ' + path + ' of ' + count) }
                }
            }
        """
        ["a", "b", "c"].each { name ->
            buildFile "$name/build.gradle", """
                tasks.register('t') { doLast { println('running :$name:t') } }
            """
        }

        when:
        runIncremental("t")
        file("a/build.gradle") << "\ntasks.register('extra') { doLast { println('extra') } }; tasks.named('t') { dependsOn('extra') }\n"
        runIncremental("t")
        def updated = outLines()

        then:
        notPossible("a callback that is not isolated sees the tasks of all projects (gradle.taskGraph.whenReady)")

        when:
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, RECREATE, "t")

        then:
        updated == outLines()
    }

    def "a callback of an init script that is not isolated gives each project the value of a full run (#callback)"() {
        file("init.gradle") << """
            def seen = []
            $registration
        """
        ["a", "b", "c"].each { name ->
            buildFile "$name/build.gradle", """
                def index = ext.index
                tasks.register('t') { doLast { println('OUT $name ' + index) } }
            """
        }
        def arguments = [ENABLE_CLI, INCREMENTAL, CHECK_RELINK, "-Dorg.gradle.internal.isolated-projects.parallel=false", "-I", file("init.gradle").absolutePath] as String[]

        when:
        run(*arguments, "t")
        file("c/build.gradle") << "\n// edited\n"
        run(*arguments, "t")
        def updated = outLines()
        run(*arguments, RECREATE, "t")

        then:
        updated == outLines()

        where:
        callback                        | registration
        "beforeProject"                 | "gradle.beforeProject { p -> seen << p.path; p.ext.index = seen.size() }"
        "addProjectEvaluationListener"  | "gradle.addProjectEvaluationListener(new ProjectEvaluationListener() { void beforeEvaluate(Project p) { seen << p.path; p.ext.index = seen.size() }; void afterEvaluate(Project p, ProjectState state) {} })"
    }

    def "falls back late when the edited project starts to read gradle.extensions.asMap"() {
        settingsFile """
            gradle.extensions.add('shared', [value: 'from settings'])
        """
        buildFile "a/build.gradle", """
            def value = 'none'
            tasks.register('t') { doLast { println('OUT a ' + value) } }
        """
        buildFile "b/build.gradle", """
            tasks.register('t') { doLast { println('OUT b') } }
        """

        when:
        runIncremental("t")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'none'", "gradle.extensions.asMap['shared']['value']")
        runIncremental("t")
        def updated = outLines()

        then:
        notPossible("project ':a' now uses state shared with other projects (gradle.extensions.asMap)")
        updated == ["OUT a from settings", "OUT b"]

        when:
        file("b/build.gradle") << "\n// edited\n"
        runIncremental("t")

        then:
        partiallyUpdated(":b")
        outLines() == updated
    }

    def "the root project may use a shared build service when a project that does not use it is edited"() {
        holderService()
        buildFile """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            holder.get().values['v'] = 'root'
            tasks.register('t') { doLast { println('OUT root') } }
        """
        buildFile "b/build.gradle", """
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            def value = holder.get().values['v']
            tasks.register('t') { doLast { println('OUT b ' + value) } }
        """
        buildFile "c/build.gradle", """
            tasks.register('t') { doLast { println('OUT c') } }
        """

        when:
        runIncremental("t")
        file("c/build.gradle") << "\n// edited\n"
        runIncremental("t")
        def updated = outLines()

        then:
        partiallyUpdated(":c")
        updated == ["OUT b root", "OUT c", "OUT root"]
        assertSameTasksAsRecreated("t")
        outLines() == updated

        when:
        buildFile.text = buildFile.text.replace("'root'", "'changed'")
        runIncremental("t")

        then:
        notPossible("project ':' uses state shared with other projects (build service 'holder')")
        outLines() == ["OUT b changed", "OUT c", "OUT root"]
    }

    def "does not update partially when Isolated Projects problems are ignored"() {
        buildFile "a/build.gradle", """
            ext.shared = 'one'
            tasks.register('t') { doLast { println('running :a:t') } }
        """
        buildFile "b/build.gradle", """
            evaluationDependsOn(':a')
            def seen = project(':a').ext.shared
            tasks.register('t') { doLast { println('b sees ' + seen) } }
        """

        when:
        run(ENABLE_CLI, INCREMENTAL, ENABLE_DANGEROUSLY_IGNORE_PROBLEMS, "t")

        then:
        outputContains("b sees one")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'one'", "'two'")
        run(ENABLE_CLI, INCREMENTAL, ENABLE_DANGEROUSLY_IGNORE_PROBLEMS, "t")

        then:
        outputContains("b sees two")
        outputContains("Calculating task graph as no cached configuration is available for tasks: t")
        outputDoesNotContain("Incremental configuration: reused")
    }

    def "updates a project that declares a project dependency it does not resolve"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('t') { doLast { println('running :a:t') } }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            configurations.dependencyScope('extra')
            dependencies { extra(project(':a')) }
            tasks.register('t') { doLast { println('running :b:t 1') } }
        """

        when:
        runIncremental("t")

        then:
        configured(":", ":a", ":b")

        when:
        file("b/build.gradle").text = file("b/build.gradle").text.replace(":b:t 1", ":b:t 2")
        runIncremental("t")

        then:
        partiallyUpdated(":b")
        configured(":", ":b")
        outputContains("running :b:t 2")
        assertSameTasksAsRecreated("t")
    }

    def "retargets dependsOn and mustRunAfter references to tasks of the edited project"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('x') {
                def out = layout.buildDirectory.file('x.txt')
                outputs.file(out)
                doLast { out.get().asFile.text = 'x1' }
            }
            tasks.register('t') {
                doLast { println('running :a:t') }
            }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            tasks.register('t') {
                dependsOn(':a:x')
                mustRunAfter(':a:t')
                doLast { println('running :b:t') }
            }
        """
        buildFile "c/build.gradle", """
            println("configuring :c")
            tasks.register('t') {
                shouldRunAfter(':b:t')
                doLast { println('running :c:t') }
            }
        """

        when:
        runIncremental("t")

        then:
        configured(":", ":a", ":b", ":c")
        def tasks = executedTasks()

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'x1'", "'x2'")
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        executedTasks() == tasks
        result.assertTaskOrder(":a:x", ":b:t")
        result.assertTaskOrder(":a:t", ":b:t")
        file("a/build/x.txt").text == "x2"
        isNormalCacheHitAndSameAsRecreated(tasks, "t")
    }

    def "updates a project when a task of another project has a finalizer"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('x') {
                doLast { println('running :a:x 1') }
            }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            tasks.register('fin') {
                doLast { println('running :b:fin') }
            }
            tasks.register('t') {
                dependsOn(':a:x')
                doLast { println('running :b:t') }
            }
        """
        buildFile "c/build.gradle", """
            println("configuring :c")
            tasks.register('t') {
                finalizedBy(':b:fin')
                doLast { println('running :c:t') }
            }
        """

        when:
        runIncremental("t")

        then:
        configured(":", ":a", ":b", ":c")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("x 1", "x 2")
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        outputContains("running :a:x 2")
        result.assertTaskOrder(":a:x", ":b:t")
        result.assertTaskOrder(":c:t", ":b:fin")
        assertSameTasksAsRecreated("t")
    }

    def "updates a project whose task has a finalizer in the same project"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('prep') {
                doLast { println('running :a:prep') }
            }
            tasks.register('fin') {
                dependsOn('prep')
                doLast { println('running :a:fin 1') }
            }
            tasks.register('x') {
                finalizedBy('fin')
                doLast { println('running :a:x') }
            }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            tasks.register('x') {
                dependsOn(':a:x')
                doLast { println('running :b:x') }
            }
        """

        when:
        runIncremental("x")

        then:
        configured(":", ":a", ":b")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("fin 1", "fin 2")
        runIncremental("x")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        outputContains("running :a:fin 2")
        result.assertTaskOrder(":a:x", ":a:fin")
        result.assertTaskOrder(":a:prep", ":a:fin")
        result.assertTaskOrder(":a:x", ":b:x")
        assertSameTasksAsRecreated("x")
    }

    def "updates a project when the edit adds or removes a finalizer"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('fin') {
                doLast { println('running :a:fin') }
            }
            tasks.register('x') {
                doLast { println('running :a:x') }
            }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            tasks.register('x') {
                dependsOn(':a:x')
                doLast { println('running :b:x') }
            }
        """

        when:
        runIncremental("x")

        then:
        executedTasks() == [":a:x", ":b:x"]

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("tasks.register('x') {", "tasks.register('x') { finalizedBy('fin');")
        runIncremental("x")

        then:
        partiallyUpdated(":a")
        executedTasks() == [":a:fin", ":a:x", ":b:x"]
        result.assertTaskOrder(":a:x", ":a:fin")
        assertSameTasksAsRecreated("x")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("finalizedBy('fin');", "")
        runIncremental("x")

        then:
        partiallyUpdated(":a")
        executedTasks() == [":a:x", ":b:x"]
        assertSameTasksAsRecreated("x")
    }

    def "updates a project whose task finalizes a task of another project"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('fin') {
                doLast { println('running :a:fin 1') }
            }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            tasks.register('t') {
                finalizedBy(':a:fin')
                doLast { println('running :b:t') }
            }
        """

        when:
        runIncremental("t")

        then:
        executedTasks() == [":a:fin", ":b:t"]

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("fin 1", "fin 2")
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        outputContains("running :a:fin 2")
        result.assertTaskOrder(":b:t", ":a:fin")
        assertSameTasksAsRecreated("t")

        when: "the finalizer is removed"
        file("a/build.gradle").text = file("a/build.gradle").text.replace("tasks.register('fin')", "tasks.register('other')")
        failsIncremental("t")

        then:
        notPossible("task ':a:fin', which other projects depend on, no longer exists")
        failure.assertHasDescription("Could not determine the dependencies of task ':b:t'.")
    }

    def "falls back when a task of the edited project is finalized by a task of another project"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('x') {
                finalizedBy(':b:fin')
                doLast { println('running :a:x 1') }
            }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            tasks.register('fin') {
                doLast { println('running :b:fin') }
            }
        """

        when:
        runIncremental("x")

        then:
        executedTasks() == [":a:x", ":b:fin"]

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("x 1", "x 2")
        runIncremental("x")

        then:
        notPossible("node ':b:fin' of another project finalizes ':a:x'")
        configured(":", ":a", ":b")
        outputContains("running :a:x 2")
        result.assertTaskOrder(":a:x", ":b:fin")
        assertSameTasksAsRecreated("x")
    }

    def "updates a project whose tasks are dependencies of a finalizer of another project"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('x') {
                doLast { println('running :a:x 1') }
            }
            tasks.register('y') {
                doLast { println('running :a:y') }
            }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            tasks.register('fin') {
                dependsOn(':a:y')
                doLast { println('running :b:fin') }
            }
            tasks.register('t') {
                dependsOn(':a:x')
                finalizedBy('fin')
                doLast { println('running :b:t') }
            }
        """

        when:
        runIncremental("t")

        then:
        executedTasks() == [":a:x", ":a:y", ":b:fin", ":b:t"]

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("x 1", "x 2")
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        outputContains("running :a:x 2")
        result.assertTaskOrder(":a:x", ":b:t", ":b:fin")
        result.assertTaskOrder(":a:y", ":b:fin")
        assertSameTasksAsRecreated("t")
    }

    def "runs the finalizer when the finalized task fails after a partial update"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('fin') {
                doLast { println('running :a:fin') }
            }
            tasks.register('x') {
                finalizedBy('fin')
                doLast { println('running :a:x') }
            }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            tasks.register('x') {
                dependsOn(':a:x')
                doLast { println('running :b:x') }
            }
        """

        when:
        runIncremental("x")

        then:
        executedTasks() == [":a:fin", ":a:x", ":b:x"]

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("println('running :a:x')", "throw new RuntimeException('broken :a:x')")
        failsIncremental("x")

        then:
        partiallyUpdated(":a")
        failure.assertHasCause("broken :a:x")
        outputContains("running :a:fin")
        outputDoesNotContain("running :b:x")
    }

    def "fails with a cycle that the patched graph closes and runs a full configuration next time"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('fin') {
                doLast { println('running :a:fin') }
            }
            tasks.register('x') {
                doLast { println('running :a:x') }
            }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            tasks.register('t') {
                dependsOn(':a:x')
                finalizedBy(':a:fin')
                doLast { println('running :b:t') }
            }
        """

        when:
        runIncremental("t")

        then:
        result.assertTaskOrder(":a:x", ":b:t", ":a:fin")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("tasks.register('x') {", "tasks.register('x') { dependsOn('fin');")
        failsIncremental("t")

        then:
        failure.assertThatDescription(containsString("Circular dependency between the following tasks: "))
        failure.assertThatDescription(containsString(":a:fin"))

        when:
        failsIncremental("t")

        then:
        outputDoesNotContain("Incremental configuration: reused")
        configured(":", ":a", ":b")
        failure.assertThatDescription(containsString("Circular dependency between the following tasks"))
    }

    def "notices a changed gradle.properties of another project after a partial update: #propertiesFile"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('t') { doLast { println('OUT a 1') } }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            def value = findProperty('greeting')
            tasks.register('t') { doLast { println('OUT b ' + value) } }
        """
        file(propertiesFile).text = "greeting=one"

        when:
        runIncremental("t")

        then:
        outputContains("OUT b one")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("OUT a 1", "OUT a 2")
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        outputContains("OUT a 2")
        outputContains("OUT b one")

        when:
        file(propertiesFile).text = "greeting=two"
        runIncremental("t")

        then:
        outputContains("OUT b two")
        assertSameTasksAsRecreated("t")

        where:
        propertiesFile << ["b/gradle.properties", "gradle.properties"]
    }

    def "an input outside the project directory read once by a shared build service is an input of every project: #usedWhen"() {
        def read = usedWhen == "configuration" ? "def value = svc.get().getValue(sharedFile)" : "def value = provider { svc.get().getValue(sharedFile) }"
        sharedReader()
        ["a", "b"].each { name ->
            buildFile "${name}/build.gradle", """
                println("configuring :${name}")
                def svc = gradle.sharedServices.registerIfAbsent('reader', SharedReader) {}
                def sharedFile = isolated.rootProject.projectDirectory.file('shared.txt').asFile
                $read
                tasks.register('t') {
                    def v = value
                    if (v instanceof Provider) { inputs.property('v', v) }
                    doLast { println('OUT ${name} ' + (v instanceof Provider ? v.get() : v)) }
                }
            """
        }
        file("shared.txt").text = "one"

        when:
        runIncremental("t")

        then:
        outputContains("OUT a one")
        outputContains("OUT b one")

        when:
        file("shared.txt").text = "two"
        runIncremental("t")

        then:
        outputDoesNotContain("Incremental configuration: reused")
        outputContains("OUT a two")
        outputContains("OUT b two")

        where:
        usedWhen << ["configuration", "store"]
    }

    // A file inside the directory of ':a' is private to ':a', but a shared service gives its content to ':b'
    def "a file of one project read once by a shared build service is an input of every project that uses the value"() {
        sharedReader()
        ["a", "b"].each { name ->
            buildFile "${name}/build.gradle", """
                println("configuring :${name}")
                def svc = gradle.sharedServices.registerIfAbsent('reader', SharedReader) {}
                def value = svc.get().getValue(new File(isolated.rootProject.projectDirectory.asFile, 'a/shared.txt'))
                tasks.register('t') {
                    doLast { println('OUT ${name} ' + value) }
                }
            """
        }
        file("a/shared.txt").text = "one"

        when:
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, "-Dorg.gradle.internal.isolated-projects.parallel=false", "t")

        then:
        outputContains("OUT b one")

        when:
        file("a/shared.txt").text = "two"
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, "-Dorg.gradle.internal.isolated-projects.parallel=false", "t")

        then:
        notPossible("project ':a' uses state shared with other projects (build service 'reader')")
        outputContains("OUT a two")
        outputContains("OUT b two")
    }

    private void sharedReader() {
        groovyFile "buildSrc/src/main/groovy/SharedReader.groovy", """
            import org.gradle.api.services.BuildService
            import org.gradle.api.services.BuildServiceParameters

            abstract class SharedReader implements BuildService<BuildServiceParameters.None> {
                private String cached
                synchronized String getValue(File file) {
                    if (cached == null) {
                        cached = file.text
                    }
                    cached
                }
            }
        """
    }

    def "a shared build service registered by two projects uses the parameters of one current script after a full store"() {
        sharedServiceWithParametersFromEachScript()

        when:
        run(ENABLE_CLI, "t")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("a 1", "a 2")
        run(ENABLE_CLI, "t")

        then:
        // The first registration wins, and the order of configuration varies
        serviceLabels().size() == 1
        serviceLabels().first() in ["a 2", "b 1"]
    }

    def "uses the registration of now for a shared build service, which can differ from a full run with sequential configuration"() {
        sharedServiceWithParametersFromEachScript()
        // Sequential configuration registers the parameters of ':a' first in a full run
        def sequential = "-Dorg.gradle.internal.isolated-projects.parallel=false"

        when:
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, sequential, "t")

        then:
        serviceLabels() == ["a 1"] as Set

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("a 1", "a 2")
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, sequential, "t")

        then:
        partiallyUpdated(":a")
        serviceLabels() == ["a 2"] as Set

        when:
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, sequential, "t")

        then:
        configured()
        serviceLabels() == ["a 2"] as Set

        when: "the project that did not win the registration in a full run is edited"
        file("b/build.gradle").text = file("b/build.gradle").text.replace("b 1", "b 2")
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, sequential, "t")

        then:
        partiallyUpdated(":b")
        serviceLabels() == ["b 2"] as Set

        when:
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, sequential, "t")

        then:
        configured()
        serviceLabels() == ["b 2"] as Set
        stateFileNames().findAll { it.startsWith("_@services") }.size() == 1

        when: "a full run registers the parameters of ':a' first"
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, sequential, RECREATE, "t")

        then:
        serviceLabels() == ["a 2"] as Set
    }

    def "falls back when the edited project registers a shared build service with another implementation type"() {
        sharedServiceWithParametersFromEachScript()
        groovyFile "buildSrc/src/main/groovy/OtherLabelService.groovy", """
            import org.gradle.api.services.BuildService

            abstract class OtherLabelService implements BuildService<LabelParams> {
            }
        """
        def sequential = "-Dorg.gradle.internal.isolated-projects.parallel=false"

        when:
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, sequential, "t")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("registerIfAbsent('label', LabelService)", "registerIfAbsent('label', OtherLabelService)")
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, sequential, "t")

        then:
        notPossible("build service 'label' is registered with another implementation type")
        serviceLabels() == ["a 1"] as Set
    }

    def "uses a changed maxParallelUsages of a shared build service in the update and in later hits"() {
        groovyFile "buildSrc/src/main/groovy/Limited.groovy", """
            import org.gradle.api.services.BuildService
            import org.gradle.api.services.BuildServiceParameters

            abstract class Limited implements BuildService<BuildServiceParameters.None> {
            }
        """
        buildFile """
            gradle.sharedServices.registerIfAbsent('limited', Limited) { }
        """
        ["", "a", "b"].each { name ->
            buildFile "${name ? name + '/' : ''}build.gradle", """
                def limited = gradle.sharedServices.registerIfAbsent('limited', Limited) { }
                tasks.register('t') {
                    usesService(limited)
                    def markers = new File(rootDir, 'markers')
                    def taskPath = path
                    doLast {
                        markers.mkdirs()
                        def own = new File(markers, taskPath.replace(':', '_'))
                        own.createNewFile()
                        def deadline = System.currentTimeMillis() + 2000
                        def isOverlapping = false
                        while (!isOverlapping && System.currentTimeMillis() < deadline) {
                            isOverlapping = markers.listFiles().any { it != own }
                            Thread.sleep(20)
                        }
                        own.delete()
                        println("OVERLAP " + isOverlapping)
                    }
                }
            """
        }

        when:
        runIncremental("t")

        then:
        outputContains("OVERLAP true")

        when:
        file("build.gradle").text = file("build.gradle").text.replace("registerIfAbsent('limited', Limited) { }", "registerIfAbsent('limited', Limited) { maxParallelUsages = 1 }")
        runIncremental("t")

        then:
        partiallyUpdated(":")
        outputDoesNotContain("OVERLAP true")

        when:
        runIncremental("t")

        then:
        configured()
        outputDoesNotContain("OVERLAP true")
    }

    private void sharedServiceWithParametersFromEachScript() {
        groovyFile "buildSrc/src/main/groovy/LabelService.groovy", """
            import org.gradle.api.provider.Property
            import org.gradle.api.services.BuildService
            import org.gradle.api.services.BuildServiceParameters

            interface LabelParams extends BuildServiceParameters {
                Property<String> getLabel()
            }

            abstract class LabelService implements BuildService<LabelParams> {
            }
        """
        ["a", "b"].each { name ->
            buildFile "${name}/build.gradle", """
                println("configuring :${name}")
                def svc = gradle.sharedServices.registerIfAbsent('label', LabelService) { parameters.label = '${name} 1' }
                tasks.register('t') {
                    usesService(svc)
                    doLast { println('OUT ${name} uses ' + svc.get().parameters.label.get()) }
                }
            """
        }
    }

    private Set<String> serviceLabels() {
        result.output.readLines().findAll { it.startsWith("OUT ") }.collect { it.substring(it.indexOf(" uses ") + " uses ".length()) }.toSet()
    }

    def "reports a configuration failure of the edited project and recovers after the fix"() {
        producers()

        when:
        runIncremental("consume")

        then:
        configured(":", ":a", ":b", ":c")

        when:
        file("a/build.gradle") << "\nthrow new RuntimeException('broken a')\n"
        fails(ENABLE_CLI, INCREMENTAL, "consume")

        then:
        failure.assertHasCause("broken a")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("throw new RuntimeException('broken a')", "")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'a1'", "'a2'")
        runIncremental("consume")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        file("c/build/consumed.txt").text == "a2,b1"
        assertSameTasksAsRecreated("consume")
    }

    def "configures all projects when the option is off"() {
        producers()

        when:
        isolatedProjectsRun("consume")

        then:
        configured(":", ":a", ":b", ":c")
        def tasks = executedTasks()

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'a1'", "'a2'")
        isolatedProjectsRun("consume")

        then:
        outputDoesNotContain("Incremental configuration")
        configured(":", ":a", ":b", ":c")
        executedTasks() == tasks
        file("c/build/consumed.txt").text == "a2,b1"
    }

    def "a hit sets the last value that the configuration set for a system property: incremental=#incremental"() {
        buildFile "a/build.gradle", """
            System.setProperty('incremental.p', '1')
            System.setProperty('incremental.p', '2')
            tasks.register('t') { doLast { println 'OUT p=' + System.getProperty('incremental.p') } }
        """
        def args = incremental ? [ENABLE_CLI, INCREMENTAL, "t"] : [ENABLE_CLI, "t"]

        when:
        run(*args)

        then:
        outputContains("OUT p=2")

        when:
        System.clearProperty("incremental.p")
        run(*args)

        then:
        outputContains("Reusing configuration cache.")
        outputContains("OUT p=2")

        cleanup:
        System.clearProperty("incremental.p")

        where:
        incremental << [false, true]
    }

    def "keeps the last system property value of the edited project and the order of its changes"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            System.setProperty('incremental.p', '1')
            System.setProperty('incremental.p', '2')
            tasks.register('t') { doLast { println 'OUT p=' + System.getProperty('incremental.p') } }
        """

        when:
        runIncremental("t")
        System.clearProperty("incremental.p")
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        outputContains("OUT p=2")

        when:
        System.clearProperty("incremental.p")
        runIncremental("t")

        then:
        outputContains("Reusing configuration cache.")
        outputContains("OUT p=2")

        cleanup:
        System.clearProperty("incremental.p")
    }

    def "falls back when the edited project changes other system properties"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            System.setProperty('incremental.p', '1')
            tasks.register('t') { doLast { println 'OUT p=' + System.getProperty('incremental.p') } }
        """

        when:
        runIncremental("t")

        then:
        outputContains("OUT p=1")

        when: "the edit no longer sets the property"
        System.clearProperty("incremental.p")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("System.setProperty('incremental.p', '1')", "")
        runIncremental("t")

        then:
        notPossible("the system properties that project ':a' changes have changed")
        outputContains("OUT p=null")

        when:
        System.clearProperty("incremental.p")
        runIncremental("t")

        then:
        outputContains("Reusing configuration cache.")
        outputContains("OUT p=null")

        when: "the edit sets another value"
        file("a/build.gradle") << "\nSystem.setProperty('incremental.p', '3')\n"
        runIncremental("t")

        then:
        notPossible("the system properties that project ':a' changes have changed")
        outputContains("OUT p=3")

        cleanup:
        System.clearProperty("incremental.p")
    }

    def "keeps the system property changes of a reused project"() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            tasks.register('t') { doLast { println 'OUT p=' + System.getProperty('incremental.p') } }
        """
        buildFile "b/build.gradle", """
            System.setProperty('incremental.p', 'b')
        """

        when:
        runIncremental("t")
        System.clearProperty("incremental.p")
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental("t")

        then:
        partiallyUpdated(":a")

        when:
        System.clearProperty("incremental.p")
        runIncremental("t")

        then:
        outputContains("Reusing configuration cache.")
        outputContains("OUT p=b")

        cleanup:
        System.clearProperty("incremental.p")
    }

    def "a task listener service gets the parameters of the edited project"() {
        groovyFile "buildSrc/src/main/groovy/Listening.groovy", """
            import org.gradle.api.provider.*
            import org.gradle.api.services.*
            import org.gradle.tooling.events.*
            interface LP extends BuildServiceParameters { Property<String> getLabel() }
            abstract class Listening implements BuildService<LP>, OperationCompletionListener {
                void onFinish(FinishEvent e) { println('HEARD ' + parameters.label.get()) }
            }
        """
        buildFile "a/build.gradle", """
            println("configuring :a")
            interface Svc { @javax.inject.Inject org.gradle.build.event.BuildEventsListenerRegistry getRegistry() }
            def svc = gradle.sharedServices.registerIfAbsent('listening', Listening) { parameters.label = 'one' }
            objects.newInstance(Svc).registry.onTaskCompletion(svc)
            tasks.register('t') { doLast { } }
        """
        buildFile "b/build.gradle", "tasks.register('t') { doLast { } }"

        when:
        runIncremental("t")

        then:
        heard() == ["HEARD one"] as Set

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'one'", "'two'")
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        heard() == ["HEARD two"] as Set

        when:
        runIncremental("t")

        then:
        outputContains("Reusing configuration cache.")
        heard() == ["HEARD two"] as Set
    }

    def "a reused project uses the new parameters of a service that the edited project registers first"() {
        groovyFile "buildSrc/src/main/groovy/Label.groovy", """
            import org.gradle.api.provider.*
            import org.gradle.api.services.*
            interface LP extends BuildServiceParameters { Property<String> getLabel() }
            abstract class Label implements BuildService<LP> { }
        """
        def sequential = "-Dorg.gradle.internal.isolated-projects.parallel=false"
        buildFile "a/build.gradle", """
            println("configuring :a")
            gradle.sharedServices.registerIfAbsent('label', Label) { parameters.label = 'one' }
            tasks.register('t') { doLast { } }
        """
        buildFile "b/build.gradle", """
            def svc = gradle.sharedServices.registerIfAbsent('label', Label) { parameters.label = 'other' }
            tasks.register('t') { usesService(svc); doLast { println('OUT ' + svc.get().parameters.label.get()) } }
        """

        when:
        runIncremental(sequential, "t")

        then:
        outputContains("OUT one")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'one'", "'two'")
        runIncremental(sequential, "t")

        then:
        partiallyUpdated(":a")
        outputContains("OUT two")

        when:
        runIncremental(sequential, "t")

        then:
        outputContains("Reusing configuration cache.")
        outputContains("OUT two")
    }

    private Set<String> heard() {
        result.output.readLines().findAll { it.startsWith("HEARD") }.toSet()
    }

    def "spreads an added #configuration dependency of a producer to its consumers and keeps an unrelated project"() {
        settingsFile "include('d')"
        javaLibraries()
        buildFile "d/build.gradle", """
            plugins { id('java-library') }
            println("configuring :d")
        """
        mavenRepo.module("org", "lib", "1.0").publish()
        ["a", "b", "c", "d"].each {
            buildFile "$it/build.gradle", "\nrepositories { maven { url = '${mavenRepo.uri}' } }\n"
        }

        when:
        runIncremental("assemble")

        then:
        configured(":", ":a", ":b", ":c", ":d")

        when:
        buildFile "a/build.gradle", "\ndependencies { $configuration('org:lib:1.0') }\n"
        runIncremental("assemble")

        then:
        spread(2)
        partiallyUpdated(":a", ":b", ":c")
        configured(":", ":a", ":b", ":c")
        assertSameTasksAsRecreated("assemble")

        where:
        configuration << ["implementation", "api"]
    }

    def "spreads facts that change in a middle project only because its producer changed"() {
        flavorChain()

        when:
        runIncremental("consume")

        then:
        outputContains("c sees flavor x")

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'x'", "'y'")
        runIncremental("consume")

        then:
        outputContains("Incremental configuration: spreading added 2 projects in 3 rounds, 2 projects have changed facts")
        partiallyUpdated(":a", ":b", ":c")
        configured(":", ":a", ":b", ":c")
        outputContains("b sees flavor y")
        outputContains("c sees flavor y")
        assertSameTasksAsRecreated("consume")
    }

    def "configures instead of restoring a producer that observes a project whose facts may change"() {
        flavorChain()

        when:
        runIncremental("consume")

        then:
        outputContains("c sees flavor x")

        when: "a changes what it publishes, and c resolves b while a is not settled"
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'x'", "'y'")
        file("c/build.gradle") << "\n// a comment\n"
        runIncremental("consume")

        then:
        partiallyUpdated(":a", ":b", ":c")
        configured(":", ":a", ":b", ":c")
        outputContains("c sees flavor y")
        outputContains("restored the metadata of 0 projects")
        assertSameTasksAsRecreated("consume")
    }

    def "updates two edited projects where one changes what it publishes and the other consumes it"() {
        producers()

        when:
        runIncremental("consume")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("outgoing.artifact(make)", "outgoing.artifact(makeOther)")
        file("c/build.gradle") << "\n// a comment\n"
        runIncremental("consume")

        then:
        spread(0)
        partiallyUpdated(":a", ":c")
        configured(":", ":a", ":c")
        file("c/build/consumed.txt").text == "other,b1"
        assertSameTasksAsRecreated("consume")
    }

    def "does not spread to a project that stopped observing the producer"() {
        producers()
        buildFile "b/build.gradle", """
            def textDeps = configurations.dependencyScope('texts')
            def resolvableTexts = configurations.resolvable('resolvableTexts') {
                extendsFrom(textDeps.get())
                attributes.attribute(Attribute.of('kind', String), 'text')
            }
            dependencies { texts(project(':a')) }
            tasks.register('consume') {
                def files = resolvableTexts.get().incoming.files
                inputs.files(files)
                doLast { println("b consumed " + files.files.collect { it.text }) }
            }
        """

        when:
        runIncremental("consume")

        and: "c stops using a in the edit that changes what a publishes"
        file("a/build.gradle").text = file("a/build.gradle").text.replace("outgoing.artifact(make)", "outgoing.artifact(makeOther)")
        file("c/build.gradle").text = file("c/build.gradle").text.replace("texts(project(':a'))", "")
        runIncremental("consume")

        then:
        partiallyUpdated(":a", ":b", ":c")
        file("c/build/consumed.txt").text == "b1"

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("outgoing.artifact(makeOther)", "outgoing.artifact(make)")
        runIncremental("consume")

        then:
        spread(1)
        partiallyUpdated(":a", ":b")
        configured(":", ":a", ":b")
        file("c/build/consumed.txt").text == "b1"
        assertSameTasksAsRecreated("consume")
    }

    def "an edit and its exact revert give the first graph"() {
        producers()

        when:
        runIncremental("consume")
        def first = lastWrittenGraph()
        def original = file("a/build.gradle").text
        file("a/build.gradle").text = original.replace("outgoing.artifact(make)", "outgoing.artifact(makeOther)")
        runIncremental("consume")

        then:
        partiallyUpdated(":a", ":c")
        lastWrittenGraph() != first

        when:
        file("a/build.gradle").text = original
        runIncremental("consume")

        then:
        partiallyUpdated(":a", ":c")
        lastWrittenGraph() == first
        file("c/build/consumed.txt").text == "a1,b1"
    }

    def "reports a configuration failure of a project that spreading adds and recovers after the fix"() {
        flavorChain()
        buildFile "b/build.gradle", """
            if (flavor == 'bad') { throw new GradleException('b cannot use flavor bad') }
        """

        when:
        runIncremental("consume")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'x'", "'bad'")
        failsIncremental("consume")

        then:
        failure.assertHasCause("b cannot use flavor bad")

        when:
        file("b/build.gradle").text = file("b/build.gradle").text.replace("flavor == 'bad'", "flavor == 'worse'")
        runIncremental("consume")

        then:
        partiallyUpdated(":a", ":b", ":c")
        outputContains("c sees flavor bad")
        assertSameTasksAsRecreated("consume")
    }

    def "a consumer resolves the same graph as a full run after an edit of its producer: #name"() {
        resolvingConsumer()

        when:
        runIncremental("see")
        def before = seen()
        file("a/build.gradle").text = file("a/build.gradle").text.replace("//EDIT", edit)
        runIncremental("see")
        def update = seen()
        runIncremental("see")
        def hit = seen()
        run(ENABLE_CLI, RECREATE, "see")
        def full = seen()

        then:
        before != full
        update == full
        hit == full

        where:
        name               | edit
        "extra capability" | "configurations.runtimeElements { outgoing.capability('org.one:a:1.0'); outgoing.capability('org.cap:a:1') }"
        "java version"     | "configurations.api.dependencies.clear(); java { sourceCompatibility = 11; targetCompatibility = 11 }"
    }

    def "reports a resolution failure of a consumer after an edit of its producer like a full run"() {
        resolvingConsumer()

        when:
        runIncremental("see")
        file("a/build.gradle").text = file("a/build.gradle").text.replace("//EDIT", "configurations.runtimeElements { outgoing.capability('org.cap:a:1') }")
        failsIncremental("see")
        def update = failure.error.readLines().findAll { it.trim().startsWith(">") || it.contains("Could not") }
        fails(ENABLE_CLI, RECREATE, "see")
        def full = failure.error.readLines().findAll { it.trim().startsWith(">") || it.contains("Could not") }

        then:
        update.any { it.contains("Could not determine the dependencies of task ':b:see'") }
        update == full
    }

    def "updates with a shortened task name after a comment edit"() {
        greetings()

        when:
        runIncremental("gA")

        then:
        executedTasks() == [":a:greetAll", ":b:greetAll"]

        when:
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental("gA")

        then:
        partiallyUpdated(":a")
        executedTasks() == [":a:greetAll", ":b:greetAll"]
        outputContains("greet a")
        outputContains("greet b")
        assertSameTasksAsRecreated("gA")
        isNormalCacheHitAndSameAsRecreated([":a:greetAll", ":b:greetAll"], "gA")
    }

    def "falls back when the edited project adds a task named like the shortened name"() {
        greetings()

        when:
        runIncremental("gA")
        file("a/build.gradle") << "\ntasks.register('gA') { doLast { println('exact a') } }\n"
        runIncremental("gA")

        then:
        notPossible("'gA' may no longer select the tasks named 'greetAll'")
        executedTasks() == [":a:gA"]
        outputContains("exact a")
        assertSameTasksAsRecreated("gA")
    }

    def "falls back and fails like a full run when the edited project adds a second task that the shortened name matches"() {
        greetings()

        when:
        runIncremental("gA")
        file("a/build.gradle") << "\ntasks.register('greetAny')\n"
        failsIncremental("gA")
        notPossible("'gA' may no longer select the tasks named 'greetAll'")
        def update = whatWentWrong()
        fails(ENABLE_CLI, RECREATE, "gA")
        def full = whatWentWrong()

        then:
        update.any { it.contains("'gA' is ambiguous") }
        update == full
    }

    def "updates when the edited project removes the selected task and another project still has it"() {
        greetings()

        when:
        runIncremental("gA")
        file("a/build.gradle").text = "println('configuring :a')\n"
        runIncremental("gA")

        then:
        partiallyUpdated(":a")
        executedTasks() == [":b:greetAll"]
        outputContains("greet b")
        assertSameTasksAsRecreated("gA")
    }

    def "falls back and fails like a full run when the only project with the selected task removes it"() {
        greetings()
        file("b/build.gradle").text = "println('configuring :b')\n"

        when:
        runIncremental("gA")

        then:
        executedTasks() == [":a:greetAll"]

        when:
        file("a/build.gradle").text = "println('configuring :a')\n"
        failsIncremental("gA")
        notPossible("no task is named 'greetAll', which 'gA' selected")
        def update = whatWentWrong()
        fails(ENABLE_CLI, RECREATE, "gA")
        def full = whatWentWrong()

        then:
        update.any { it.contains("'gA' not found") }
        update == full
    }

    def "updates with a shortened task name from the directory of a project"() {
        greetings()
        executer.beforeExecute { inDirectory(file("a")) }

        when:
        runIncremental("gA")

        then:
        executedTasks() == [":a:greetAll"]

        when:
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental("gA")

        then:
        partiallyUpdated(":a")
        executedTasks() == [":a:greetAll"]
        assertSameTasksAsRecreated("gA")

        when: "the project outside the directory gets a task that the name matches better"
        file("b/build.gradle") << "\ntasks.register('gA')\n"
        runIncremental("gA")

        then:
        notPossible("project ':b' had no work in the stored work")
        executedTasks() == [":a:greetAll"]
        assertSameTasksAsRecreated("gA")
    }

    def "falls back when the edited project adds a task that the shortened name matches better (#match)"() {
        greetings()

        when:
        runIncremental(argument)

        then:
        executedTasks() == [":a:greetAll", ":b:greetAll"]

        when:
        file("a/build.gradle") << "\ntasks.register('$added') { doLast { println('better a') } }\n"
        runIncremental(argument)

        then:
        notPossible("'$argument' may no longer select the tasks named 'greetAll'")
        executedTasks() == [":a:$added".toString()]
        assertSameTasksAsRecreated(argument)

        where:
        match                    | argument | added
        "same name in lowercase" | "gA"     | "ga"
        "whole name, not prefix" | "gre"    | "green"
    }

    def "falls back and fails like a full run when the edited project renames the selected task to another match"() {
        greetings()

        when:
        runIncremental("gA")
        file("a/build.gradle").text = "println('configuring :a')\ntasks.register('greetAny')\n"
        failsIncremental("gA")
        notPossible("'gA' may no longer select the tasks named 'greetAll'")
        def update = whatWentWrong()
        fails(ENABLE_CLI, RECREATE, "gA")
        def full = whatWentWrong()

        then:
        update.any { it.contains("'gA' is ambiguous") }
        update == full
    }

    def "a shortened task name keeps selecting the right tasks over several updates and hits"() {
        greetings()

        when:
        runIncremental("gA")
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental("gA")

        then:
        partiallyUpdated(":a")

        when:
        file("b/build.gradle") << "\ntasks.register('prepare') { doLast { println('prepare b') } }\ntasks.named('greetAll') { dependsOn('prepare') }\n"
        runIncremental("gA")

        then:
        partiallyUpdated(":b")
        executedTasks() == [":a:greetAll", ":b:greetAll", ":b:prepare"]
        isNormalCacheHitAndSameAsRecreated([":a:greetAll", ":b:greetAll", ":b:prepare"], "gA")

        when:
        runIncremental("gA")
        def withoutTask = "println('configuring :a')\n"
        def withTask = file("a/build.gradle").text
        file("a/build.gradle").text = withoutTask
        runIncremental("gA")

        then:
        partiallyUpdated(":a")
        executedTasks() == [":b:greetAll", ":b:prepare"]

        when:
        file("a/build.gradle").text = withTask + "// again\n"
        runIncremental("gA")

        then:
        notPossible("project ':a' had no work in the stored work graph")
        executedTasks() == [":a:greetAll", ":b:greetAll", ":b:prepare"]
        outputContains("greet a")
        isNormalCacheHitAndSameAsRecreated([":a:greetAll", ":b:greetAll", ":b:prepare"], "gA")
    }

    def "does not select a task of an edited project when the task of its parent implies subprojects (#argument)"() {
        greetings()
        buildFile "tasks.named('help') { dependsOn(':a:greetAll') }"

        when:
        runIncremental(argument)

        then:
        executedTasks() == [":a:greetAll", ":help"]

        when:
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental(argument)

        then:
        executedTasks() == [":a:greetAll", ":help"]
        assertSameTasksAsRecreated(argument)

        where:
        argument << ["help", "he"]
    }

    def "falls back when the task of an edited project #change the tasks of its child projects"() {
        greetings()
        def rootTask = { boolean implies -> """
            println("configuring :")
            tasks.register('greetAll') {
                impliesSubProjects = $implies
                doLast { println('greet root') }
            }
        """ }
        buildFile.text = rootTask(!impliesAfter)
        def all = [":a:greetAll", ":b:greetAll", ":greetAll"]

        when:
        runIncremental("gA")

        then:
        executedTasks() == (impliesAfter ? all : [":greetAll"])

        when:
        buildFile.text = rootTask(impliesAfter)
        runIncremental("gA")

        then:
        notPossible("task ':greetAll' $change the tasks of the child projects")
        executedTasks() == (impliesAfter ? [":greetAll"] : all)
        assertSameTasksAsRecreated("gA")

        where:
        change              | impliesAfter
        "now implies"       | true
        "no longer implies" | false
    }

    def "falls back for a shortened task name in a task path"() {
        greetings()

        when:
        runIncremental(":a:gA")
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental(":a:gA")

        then:
        notPossible("task ':a:gA' does not exist")
        executedTasks() == [":a:greetAll"]
        assertSameTasksAsRecreated(":a:gA")
    }

    def "projects that read an equal value source get one value that is obtained once per build"() {
        valueSources()
        readsValueSource("a", "FileValue", "input.txt")
        readsValueSource("b", "FileValue", "input.txt")
        file("input.txt").text = "one"

        when:
        runIncremental("show")

        then:
        configured(":", ":a", ":b")
        outLines() == ["OUT a one", "OUT b one"]
        obtainedCount() == 1

        when:
        file("a/build.gradle") << "\n// a comment\n"
        runIncremental("show")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        outLines() == ["OUT a one", "OUT b one"]
        obtainedCount() == 1
        assertSameTasksAsRecreated("show")
        outLines() == ["OUT a one", "OUT b one"]
    }

    def "an edited project that starts to read a value source gets the value that the check obtained for a reused project"() {
        valueSources()
        buildFile "a/build.gradle", """
            println("configuring :a")
            def value = 'none'
            tasks.register('show') { doLast { println('OUT a ' + value) } }
        """
        readsValueSource("b", "CountingValue", "counter.txt")

        when:
        runIncremental("show")

        then:
        outLines() == ["OUT a none", "OUT b 1"]
        obtainedCount() == 1

        when: "the counter is put back, so the check obtains the stored value again"
        file("counter.txt").text = "0"
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'none'", """providers.of(CountingValue) {
            parameters {
                input = isolated.rootProject.projectDirectory.file('counter.txt')
                log = '${obtainedLog().absolutePath}'
            }
        }.get()""")
        runIncremental("show")

        then:
        partiallyUpdated(":a")
        outLines() == ["OUT a 1", "OUT b 1"]
        obtainedCount() == 1
    }

    def "a changed shared value invalidates every project that read it"() {
        valueSources()
        readsValueSource("a", "FileValue", "input.txt")
        readsValueSource("b", "FileValue", "input.txt")
        file("input.txt").text = "one"

        when:
        runIncremental("show")

        then:
        obtainedCount() == 1

        when:
        file("input.txt").text = "two"
        runIncremental("show")

        then:
        configured(":", ":a", ":b")
        outLines() == ["OUT a two", "OUT b two"]
        obtainedCount() == 1
        assertSameTasksAsRecreated("show")
        outLines() == ["OUT a two", "OUT b two"]
    }

    def "projects agree on a value that changes on every obtain, also after the check obtained a new one"() {
        valueSources()
        readsValueSource("a", "CountingValue", "counter.txt")
        readsValueSource("b", "CountingValue", "counter.txt")

        when:
        runIncremental("show")

        then:
        outLines() == ["OUT a 1", "OUT b 1"]
        obtainedCount() == 1

        when:
        runIncremental("show")

        then:
        configured(":", ":a", ":b")
        outLines() == ["OUT a 2", "OUT b 2"]
        obtainedCount() == 1
    }

    def "obtains value sources of the same type with different parameters separately"() {
        valueSources()
        readsValueSource("a", "FileValue", "input-a.txt")
        readsValueSource("b", "FileValue", "input-b.txt")
        file("input-a.txt").text = "one"
        file("input-b.txt").text = "two"

        when:
        runIncremental("show")

        then:
        outLines() == ["OUT a one", "OUT b two"]
        obtainedCount() == 2
    }

    def "obtains an equal value source for each provider when the option is off"() {
        valueSources()
        readsValueSource("a", "FileValue", "input.txt")
        readsValueSource("b", "FileValue", "input.txt")
        file("input.txt").text = "one"

        when:
        isolatedProjectsRun("show")

        then:
        outLines() == ["OUT a one", "OUT b one"]
        obtainedCount() == 2
    }

    def "a project-scoped build service gives each project its own instance while it configures"() {
        projectScopedServices()
        buildFile "a/build.gradle", """
            println("configuring :a")
            def exchange = gradle.sharedServices.registerIfAbsent('exchange', Exchange) {}
            exchange.get().values['v'] = 'a 1'
            tasks.register('t') { doLast { println('OUT a') } }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            def exchange = gradle.sharedServices.registerIfAbsent('exchange', Exchange) {}
            def seen = exchange.get().values['v'] ?: 'none'
            tasks.register('t') { doLast { println('OUT b ' + seen) } }
        """

        when:
        runIncremental(SEQUENTIAL, "t")

        then:
        configured(":", ":a", ":b")
        outLines() == ["OUT a", "OUT b none"]
        sharedStateDump() == []
        sharedStateUses() == [
            "sharedStateUse\t:a\tbuild service 'exchange' (project instance)",
            "sharedStateUse\t:b\tbuild service 'exchange' (project instance)",
        ]

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("a 1", "a 2")
        runIncremental(SEQUENTIAL, "t")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        outLines() == ["OUT a", "OUT b none"]
        sharedStateDump() == []
        assertSameTasksAsRecreated(SEQUENTIAL, "t")
        outLines() == ["OUT a", "OUT b none"]
    }

    def "a task configuration action gets the instance of its project of a project-scoped build service"() {
        projectScopedServices()
        buildFile "a/build.gradle", """
            def exchange = gradle.sharedServices.registerIfAbsent('exchange', Exchange) {}
            exchange.get().values['v'] = 'one'
            tasks.register('t') { doLast { println('OUT a') } }
        """
        buildFile "b/build.gradle", """
            def exchange = gradle.sharedServices.registerIfAbsent('exchange', Exchange) {}
            exchange.get().values['own'] = 'b'
            tasks.register('t') {
                def values = exchange.get().values
                def seen = values['own'] + ' ' + values['v']
                doLast { println('OUT b ' + seen) }
            }
        """

        when:
        runIncremental("t")

        then:
        outLines() == ["OUT a", "OUT b b null"]

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'one'", "'two'")
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        outLines() == ["OUT a", "OUT b b null"]
        assertSameTasksAsRecreated("t")
        outLines() == ["OUT a", "OUT b b null"]
    }

    def "a project-scoped build service used in task dependency providers is shared, and an update falls back"() {
        projectScopedServices()
        buildFile "a/build.gradle", """
            def exchange = gradle.sharedServices.registerIfAbsent('exchange', Exchange) {}
            def dependencies = provider { exchange.get().values['v'] = 'one'; [] }
            tasks.register('t') {
                dependsOn(dependencies)
                doLast { println('OUT a') }
            }
        """
        buildFile "b/build.gradle", """
            def exchange = gradle.sharedServices.registerIfAbsent('exchange', Exchange) {}
            def seen = [v: null]
            def dependencies = provider { seen.v = exchange.get().values['v']; [] }
            tasks.register('t') {
                dependsOn(dependencies)
                doLast { println('OUT b ' + seen.v) }
            }
        """

        when:
        runIncremental("t")

        then:
        outLines() == ["OUT a", "OUT b one"]

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("'one'", "'two'")
        runIncremental("t")
        def updated = outLines()

        then:
        notPossible("build service 'exchange' is used by code that does not belong to a project")
        updated == ["OUT a", "OUT b two"]
        assertSameTasksAsRecreated("t")
        outLines() == updated
    }

    def "a project-scoped build service that reads a file outside the projects configures all projects when the file changes"() {
        projectScopedServices()
        ["a", "b"].each { name ->
            buildFile "${name}/build.gradle", """
                println("configuring :${name}")
                def lookup = gradle.sharedServices.registerIfAbsent('lookup', Lookup) {
                    parameters.input = isolated.rootProject.projectDirectory.file('lookup.txt')
                }
                def value = lookup.get().content
                tasks.register('t') { doLast { println('OUT ${name} ' + value) } }
            """
        }
        file("lookup.txt").text = "one"

        when:
        runIncremental("t")

        then:
        outLines() == ["OUT a one", "OUT b one"]

        when:
        file("a/build.gradle") << "\n// edited\n"
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        configured(":", ":a")
        outLines() == ["OUT a one", "OUT b one"]

        when:
        file("lookup.txt").text = "two"
        runIncremental("t")

        then: "a file outside the directory of a project is an input of the build, so all projects run"
        outputDoesNotContain("Incremental configuration: reused")
        configured(":", ":a", ":b")
        outLines() == ["OUT a two", "OUT b two"]
        assertSameTasksAsRecreated("t")
    }

    def "tasks share one instance of a project-scoped build service at execution time"() {
        projectScopedServices()
        ["a", "b"].each { name ->
            buildFile "${name}/build.gradle", """
                println("configuring :${name}")
                def ident = gradle.sharedServices.registerIfAbsent('ident', Ident) {}
                def configured = System.identityHashCode(ident.get())
                tasks.register('t') {
                    usesService(ident)
                    doLast { println('ID ${name} ' + configured + ' ' + System.identityHashCode(ident.get())) }
                }
            """
        }

        when:
        runIncremental("t")

        then:
        isSharedAtExecutionOnly()

        when:
        file("a/build.gradle") << "\n// edited\n"
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        isSharedAtExecutionOnly()

        when:
        runIncremental("t")

        then:
        outputContains("Reusing configuration cache.")
        isSharedAtExecutionOnly()
    }

    def "closes each instance of a project-scoped build service once before the first task runs"() {
        projectScopedServices()
        def log = testDirectory.parentFile.file("${testDirectory.name}-closing.log")
        ["a", "b"].each { name ->
            buildFile "${name}/build.gradle", """
                println("configuring :${name}")
                def closing = gradle.sharedServices.registerIfAbsent('closing', Closing) {
                    parameters.log = '${log.absolutePath}'
                }
                closing.get()
                def logFile = new File('${log.absolutePath}')
                tasks.register('t') { doLast { logFile << 'task ${name}\\n' } }
            """
        }

        when:
        runIncremental("t")

        then:
        closedOnceBeforeTasks(log, 2)

        when:
        log.delete()
        file("a/build.gradle") << "\n// edited\n"
        runIncremental("t")

        then:
        partiallyUpdated(":a")
        closedOnceBeforeTasks(log, 1)
    }

    def "every build service gives each project its own instance with the debug option"() {
        holderService()
        buildFile "a/build.gradle", """
            println("configuring :a")
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            holder.get().values['v'] = 'a 1'
            tasks.register('t') { doLast { println('OUT a') } }
        """
        buildFile "b/build.gradle", """
            println("configuring :b")
            def holder = gradle.sharedServices.registerIfAbsent('holder', Holder) {}
            def seen = holder.get().values['v'] ?: 'none'
            tasks.register('t') { doLast { println('OUT b ' + seen) } }
        """

        when:
        runIncremental(SEQUENTIAL, ALL_PROJECT_SCOPED, "t")

        then:
        outLines() == ["OUT a", "OUT b none"]
        sharedStateDump() == []

        when:
        file("a/build.gradle").text = file("a/build.gradle").text.replace("a 1", "a 2")
        runIncremental(SEQUENTIAL, ALL_PROJECT_SCOPED, "t")

        then:
        partiallyUpdated(":a")
        outLines() == ["OUT a", "OUT b none"]
    }

    def "the settings script gets the shared instance of a project-scoped build service"() {
        settingsGetsIdent()
        ["a", "b"].each { name ->
            buildFile "${name}/build.gradle", """
                def ident = gradle.sharedServices.registerIfAbsent('ident', Ident) {}
                println('ID ${name} ' + System.identityHashCode(ident.get()))
                tasks.register('t') {}
            """
        }

        when:
        runIncremental("t")

        then:
        def ids = idLines()
        ids.keySet() == ["settings", "a", "b"] as Set
        ids.values().toSet().size() == 3
    }

    def "a build service marked as project-scoped has one instance when the option is off"() {
        settingsGetsIdent()
        ["a", "b"].each { name ->
            buildFile "${name}/build.gradle", """
                def ident = gradle.sharedServices.registerIfAbsent('ident', Ident) {}
                println('ID ${name} ' + System.identityHashCode(ident.get()))
                tasks.register('t') {}
            """
        }

        when:
        isolatedProjectsRun("t")

        then:
        def ids = idLines()
        ids.keySet() == ["settings", "a", "b"] as Set
        ids.values().toSet().size() == 1
    }

    // The settings script sees the classes of a settings plugin, but not those of buildSrc
    private void settingsGetsIdent() {
        projectScopedServices("services/src/main/groovy")
        buildFile "services/build.gradle", """
            plugins { id('groovy-gradle-plugin') }
        """
        settingsFile "services/settings.gradle", ""
        file("services/src/main/groovy/services.settings.gradle").text = ""
        settingsFile.text = """
            pluginManagement { includeBuild('services') }
            plugins { id('services') }
        """ + settingsFile.text
        settingsFile """
            def ident = gradle.sharedServices.registerIfAbsent('ident', Ident) {}
            println('ID settings ' + System.identityHashCode(ident.get()))
        """
    }

    private void projectScopedServices(String dir = "buildSrc/src/main/groovy") {
        groovyFile "$dir/Exchange.groovy", """
            import org.gradle.api.services.BuildService
            import org.gradle.api.services.BuildServiceParameters
            import org.gradle.api.services.internal.ProjectScopedWhileConfiguring

            @ProjectScopedWhileConfiguring
            abstract class Exchange implements BuildService<BuildServiceParameters.None> {
                final Map<String, String> values = Collections.synchronizedMap([:])
            }
        """
        groovyFile "$dir/Ident.groovy", """
            import org.gradle.api.services.BuildService
            import org.gradle.api.services.BuildServiceParameters
            import org.gradle.api.services.internal.ProjectScopedWhileConfiguring

            @ProjectScopedWhileConfiguring
            abstract class Ident implements BuildService<BuildServiceParameters.None> {
            }
        """
        groovyFile "$dir/Lookup.groovy", """
            import org.gradle.api.file.RegularFileProperty
            import org.gradle.api.services.BuildService
            import org.gradle.api.services.BuildServiceParameters
            import org.gradle.api.services.internal.ProjectScopedWhileConfiguring

            @ProjectScopedWhileConfiguring
            abstract class Lookup implements BuildService<Params> {
                interface Params extends BuildServiceParameters {
                    RegularFileProperty getInput()
                }

                final String content

                Lookup() {
                    content = parameters.input.get().asFile.text.trim()
                }
            }
        """
        groovyFile "$dir/Closing.groovy", """
            import org.gradle.api.provider.Property
            import org.gradle.api.services.BuildService
            import org.gradle.api.services.BuildServiceParameters
            import org.gradle.api.services.internal.ProjectScopedWhileConfiguring

            @ProjectScopedWhileConfiguring
            abstract class Closing implements BuildService<Params>, AutoCloseable {
                interface Params extends BuildServiceParameters {
                    Property<String> getLog()
                }

                Closing() {
                    new File(parameters.log.get()) << "created \${System.identityHashCode(this)}\\n"
                }

                void close() {
                    new File(parameters.log.get()) << "closed \${System.identityHashCode(this)}\\n"
                }
            }
        """
    }

    private List<String> sharedStateUses() {
        file("index-dump.tsv").readLines().findAll { it.startsWith("sharedStateUse\t") }.collect { it.split("\t").take(3).join("\t") }.sort()
    }

    private Map<String, Integer> idLines() {
        result.output.readLines().findAll { it.startsWith("ID ") }.collectEntries { def p = it.split(" "); [p[1], p[2].toInteger()] }
    }

    private boolean isSharedAtExecutionOnly() {
        def lines = result.output.readLines().findAll { it.startsWith("ID ") }.collect { it.split(" ") }
        assert lines.size() == 2
        def configured = lines.collect { it[2] }
        def executed = lines.collect { it[3] }
        assert configured.toSet().size() == 2
        assert executed.toSet().size() == 1
        assert !configured.contains(executed[0])
        return true
    }

    private boolean closedOnceBeforeTasks(File log, int instances) {
        def lines = log.readLines()
        def created = lines.findAll { it.startsWith("created ") }.collect { it.substring("created ".length()) }
        def closed = lines.findAll { it.startsWith("closed ") }.collect { it.substring("closed ".length()) }
        assert created.size() == instances
        assert closed.sort() == created.sort()
        def firstTask = lines.findIndexOf { it.startsWith("task ") }
        assert firstTask >= 0
        assert lines.findLastIndexOf { it.startsWith("closed ") } < firstTask
        return true
    }

    private void greetings() {
        ["a", "b"].each { name ->
            buildFile "$name/build.gradle", """
                println('configuring :$name')
                tasks.register('greetAll') { doLast { println('greet $name') } }
            """
        }
    }

    private List<String> whatWentWrong() {
        failure.error.readLines().findAll { it.trim().startsWith(">") || it.contains("ambiguous") || it.contains("not found") }
    }

    private List<String> seen() {
        result.output.readLines().findAll { it.startsWith("SEE ") }.collect { it.replace(testDirectory.path, "") }.sort()
    }

    private void resolvingConsumer() {
        ["l1.jar", "l2.jar"].each { file("a/$it").text = it }
        groovyFile "buildSrc/src/main/groovy/Rules.groovy", """
            import org.gradle.api.attributes.*
            class AnyRule implements AttributeCompatibilityRule<String> { void execute(CompatibilityCheckDetails<String> d) { d.compatible() } }
        """
        buildFile "a/build.gradle", """
            plugins { id 'java-library' }
            println("configuring :a")
            group = 'org.one'
            version = '1.0'
            dependencies { api project(':c') }
            //EDIT
        """
        buildFile "c/build.gradle", """
            plugins { id 'java-library' }
            println("configuring :c")
        """
        buildFile "b/build.gradle", """
            plugins { id 'java-library' }
            println("configuring :b")
            dependencies { implementation project(':a') }
            def color = Attribute.of('color', String)
            tasks.register('see') {
                def rt = configurations.runtimeClasspath.incoming
                def ct = configurations.compileClasspath.incoming
                def parts = [rt: rt, ct: ct].collectEntries { k, v -> [k, [v.resolutionResult.rootComponent, v.artifacts.resolvedArtifacts]] }
                inputs.files(rt.files, ct.files)
                doLast {
                    parts.each { k, v ->
                        def done = [] as Set
                        def visit
                        visit = { c ->
                            if (!done.add(c.id.displayName)) return
                            println("SEE \$k component \${c.id.displayName} \${c.moduleVersion} reason=\${c.selectionReason.descriptions*.description}")
                            c.variants.each { println("SEE \$k variant \${c.id.displayName} \${it.displayName} \${it.attributes.keySet().collect { a -> a.name + '=' + it.attributes.getAttribute(a) }.sort()} \${it.capabilities.collect { x -> x.group + ':' + x.name + ':' + x.version }.sort()}") }
                            c.dependencies.each { d ->
                                println("SEE \$k edge \${c.id.displayName} -> \${d.requested.displayName} constraint=\${d.constraint} \${d instanceof org.gradle.api.artifacts.result.ResolvedDependencyResult ? d.selected.id.displayName : d.failure?.message}")
                                if (d instanceof org.gradle.api.artifacts.result.ResolvedDependencyResult) visit(d.selected)
                            }
                        }
                        visit(v[0].get())
                        v[1].get().each { println("SEE \$k file \${it.id.displayName} \${it.file} \${it.variant.attributes.keySet().collect { a -> a.name + '=' + it.variant.attributes.getAttribute(a) }.sort()}") }
                    }
                }
            }
        """
    }

    /**
     * Project a publishes a variant with a flavor, b resolves a at configuration time and publishes the same flavor,
     * c resolves b at configuration time and consumes its files.
     */
    private void flavorChain() {
        buildFile "a/build.gradle", """
            println("configuring :a")
            def make = tasks.register('make') {
                def out = layout.buildDirectory.file('made.txt')
                outputs.file(out)
                doLast { out.get().asFile.text = 'a' }
            }
            configurations.consumable('text') {
                attributes.attribute(Attribute.of('kind', String), 'text')
                attributes.attribute(Attribute.of('flavor', String), 'x')
                outgoing.artifact(make)
            }
        """
        ["b": "a", "c": "b"].each { project, producer ->
            buildFile "$project/build.gradle", """
                println("configuring :$project")
                def textDeps = configurations.dependencyScope('texts')
                def resolvableTexts = configurations.resolvable('resolvableTexts') {
                    extendsFrom(textDeps.get())
                    attributes.attribute(Attribute.of('kind', String), 'text')
                }
                dependencies { texts(project(':$producer')) }
                def flavor = resolvableTexts.get().incoming.resolutionResult.root.dependencies.first().resolvedVariant.attributes.getAttribute(Attribute.of('flavor', String))
                println("$project sees flavor " + flavor)
            """
        }
        buildFile "b/build.gradle", """
            def make = tasks.register('make') {
                def files = resolvableTexts.get().incoming.files
                inputs.files(files)
                def out = layout.buildDirectory.file('made.txt')
                outputs.file(out)
                doLast { out.get().asFile.text = 'b' }
            }
            configurations.consumable('text') {
                attributes.attribute(Attribute.of('kind', String), 'text')
                attributes.attribute(Attribute.of('flavor', String), flavor)
                outgoing.artifact(make)
            }
        """
        buildFile "c/build.gradle", """
            tasks.register('consume') {
                def files = resolvableTexts.get().incoming.files
                inputs.files(files)
                doLast { println("c consumed " + files.files.collect { it.text }) }
            }
        """
    }

    private void javaLibraries() {
        buildFile "a/build.gradle", """
            plugins { id('java-library') }
            println("configuring :a")
        """
        buildFile "b/build.gradle", """
            plugins { id('java-library') }
            println("configuring :b")
            dependencies { api(project(':a')) }
        """
        buildFile "c/build.gradle", """
            plugins { id('java-library') }
            println("configuring :c")
            dependencies { implementation(project(':b')) }
        """
        javaFile "a/src/main/java/a/A.java", """
            package a;
            public class A {}
        """
        javaFile "b/src/main/java/b/B.java", """
            package b;
            public class B extends a.A {}
        """
        javaFile "c/src/main/java/c/C.java", """
            package c;
            public class C extends b.B {}
        """
    }

    /**
     * Projects a and b publish a text file through a custom variant, project c consumes both by artifact.
     */
    private void producers() {
        ["a", "b"].each { name ->
            buildFile "$name/build.gradle", """
                println("configuring :$name")
                def make = tasks.register('make') {
                    def out = layout.buildDirectory.file('made.txt')
                    outputs.file(out)
                    doLast { out.get().asFile.text = '${name}1' }
                }
                def makeOther = tasks.register('makeOther') {
                    def out = layout.buildDirectory.file('other.txt')
                    outputs.file(out)
                    doLast { out.get().asFile.text = 'other' }
                }
                configurations.consumable('text') {
                    attributes.attribute(Attribute.of('kind', String), 'text')
                    outgoing.artifact(make)
                }
            """
        }
        buildFile "c/build.gradle", """
            println("configuring :c")
            def textDeps = configurations.dependencyScope('texts')
            def resolvableTexts = configurations.resolvable('resolvableTexts') {
                extendsFrom(textDeps.get())
                attributes.attribute(Attribute.of('kind', String), 'text')
            }
            dependencies {
                texts(project(':a'))
                texts(project(':b'))
            }
            tasks.register('consume') {
                def files = resolvableTexts.get().incoming.files
                inputs.files(files)
                def out = layout.buildDirectory.file('consumed.txt')
                outputs.file(out)
                doLast { out.get().asFile.text = files.files.collect { it.text }.join(',') }
            }
        """
    }

    /**
     * Adds to [project] a consumer of the text variant of [producer], with a task 'consume' that uses the files,
     * or with a configuration-time resolution of the graph only.
     */
    private void withConsumerOf(String project, String producer, String mode = "consumesFiles") {
        buildFile "$project/build.gradle", """
            println("configuring :$project")
            def textDeps = configurations.dependencyScope('texts')
            def resolvableTexts = configurations.resolvable('resolvableTexts') {
                extendsFrom(textDeps.get())
                attributes.attribute(Attribute.of('kind', String), 'text')
            }
            dependencies { texts(project('$producer')) }
        """
        if (mode == "consumesFiles") {
            buildFile "$project/build.gradle", """
                tasks.register('consume') {
                    def files = resolvableTexts.get().incoming.files
                    inputs.files(files)
                    doLast { println("$project consumed " + files.files.collect { it.text }) }
                }
            """
        } else {
            buildFile "$project/build.gradle", """
                println("$project sees " + resolvableTexts.get().incoming.resolutionResult.root.dependencies.size())
            """
        }
    }

    private List<String> stateFileNames() {
        def names = []
        file(".gradle/configuration-cache").eachFileRecurse(groovy.io.FileType.FILES) { names << it.name }
        names
    }

    /**
     * Projects a, b and c each have the tasks 'first' and 'second' that write a file.
     */
    private void twoArguments() {
        ["a", "b", "c"].each { name ->
            buildFile "$name/build.gradle", """
                println("configuring :$name")
                tasks.register('first') {
                    def out = layout.buildDirectory.file('first.txt')
                    outputs.file(out)
                    doLast { println('running :$name:first'); out.get().asFile.text = '$name first' }
                }
                tasks.register('second') {
                    def out = layout.buildDirectory.file('second.txt')
                    outputs.file(out)
                    doLast { println('running :$name:second'); out.get().asFile.text = '$name second' }
                }
            """
        }
    }

    /**
     * Projects a, b and c each have a 'clean' that deletes the build directory and a 'build' that writes to it.
     */
    private void cleanAndBuild() {
        ["a", "b", "c"].each { name ->
            buildFile "$name/build.gradle", """
                println("configuring :$name")
                tasks.register('clean', Delete) { delete(layout.buildDirectory) }
                tasks.register('build') {
                    def out = layout.buildDirectory.file('built.txt')
                    outputs.file(out)
                    doLast { out.get().asFile.text = '$name built' }
                }
            """
        }
    }

    private void valueSources() {
        groovyFile "buildSrc/src/main/groovy/FileValue.groovy", """
            import org.gradle.api.file.RegularFileProperty
            import org.gradle.api.provider.Property
            import org.gradle.api.provider.ValueSource
            import org.gradle.api.provider.ValueSourceParameters

            abstract class FileValue implements ValueSource<String, Params> {
                interface Params extends ValueSourceParameters {
                    RegularFileProperty getInput()
                    Property<String> getLog()
                }

                String obtain() {
                    new File(parameters.log.get()) << "obtained\\n"
                    parameters.input.get().asFile.text.trim()
                }
            }
        """
        groovyFile "buildSrc/src/main/groovy/CountingValue.groovy", """
            import org.gradle.api.provider.ValueSource

            abstract class CountingValue implements ValueSource<String, FileValue.Params> {
                String obtain() {
                    new File(parameters.log.get()) << "obtained\\n"
                    def counter = parameters.input.get().asFile
                    def next = (counter.exists() ? counter.text.toInteger() : 0) + 1
                    counter.text = next.toString()
                    next.toString()
                }
            }
        """
    }

    private void readsValueSource(String project, String type, String input) {
        buildFile "$project/build.gradle", """
            println("configuring :$project")
            def value = providers.of($type) {
                parameters {
                    input = isolated.rootProject.projectDirectory.file('$input')
                    log = '${obtainedLog().absolutePath}'
                }
            }.get()
            tasks.register('show') { doLast { println('OUT $project ' + value) } }
        """
    }

    private File obtainedLog() {
        testDirectory.parentFile.file("${testDirectory.name}-obtained.log")
    }

    /**
     * The number of times the value sources were obtained since the last call.
     */
    private int obtainedCount() {
        def log = obtainedLog()
        def count = log.exists() ? log.readLines().size() : 0
        log.delete()
        count
    }

    private void holderService() {
        groovyFile "buildSrc/src/main/groovy/Holder.groovy", """
            import org.gradle.api.services.BuildService
            import org.gradle.api.services.BuildServiceParameters

            abstract class Holder implements BuildService<BuildServiceParameters.None> {
                final Map<String, String> values = Collections.synchronizedMap([:])
            }
        """
    }

    private List<String> sharedStateDump() {
        file("index-dump.tsv").readLines().findAll { it.startsWith("sharedState\t") || it.startsWith("graphObserver\t") }.sort()
    }

    private List<String> outLines() {
        result.output.readLines().findAll { it.startsWith("OUT ") }.sort()
    }

    private List<String> executionOrder() {
        result.output.readLines().findAll { it.startsWith("> Task :") }.collect { it.substring("> Task ".length()).split(" ")[0] }
    }

    private void runIncremental(String... tasks) {
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, dumpIndex(), *tasks)
    }

    private void failsIncremental(String... tasks) {
        fails(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, dumpIndex(), *tasks)
    }

    private String dumpFingerprint() {
        "-Dorg.gradle.internal.isolated-projects.incremental-configuration.dump-fingerprint=${file("fingerprint-dump.tsv").absolutePath}"
    }

    private Map<String, Integer> fingerprintEntriesByKind() {
        file("fingerprint-dump.tsv").readLines().countBy { it.split("\t").take(2).join(" ") }
    }

    private String dumpIndex() {
        "-Dorg.gradle.internal.isolated-projects.incremental-configuration.dump-index=${file("index-dump.tsv").absolutePath}"
    }

    /**
     * The graph of the last written index by task path: groups, edges between tasks (through other nodes for dependencies),
     * entry tasks and finalizer groups.
     */
    private Map<String, Object> lastWrittenGraph() {
        def kinds = [:]
        def labels = [:]
        def groups = [:]
        def successors = [:].withDefault { [] }
        def entries = []
        def entryOrdinals = [:]
        def finalizers = [:]
        def order = []
        file("index-dump.tsv").readLines().each { line ->
            def p = line.split("\t", -1)
            switch (p[0]) {
                case "finalizer": finalizers[p[1]] = p[2]; break
                case "node":
                    kinds[p[1]] = p[2]; labels[p[1]] = p[3]; groups[p[1]] = p[4]
                    if (p[2] == "TASK") {
                        labels[p[6]] = "prepare ${p[3]}".toString()
                        order << p[3]
                    }
                    break
                case "succ": successors[p[1]] << [p[2], p[3]]; break
                case "entry": entries << p[1]; break
                case "entryOrdinal": entryOrdinals[p[1]] = p[2]; break
            }
        }
        def isOrdinalNode = { String id -> labels[id] ==~ /(destroyer|producer) locations for task group \d+/ }
        def ordinalNodes = kinds.keySet().findAll(isOrdinalNode).collectEntries { id ->
            [(labels[id]): successors[id].collect { labels[it[1]] }.sort()]
        }
        def tasksReachedThrough
        tasksReachedThrough = { String id, Set<String> seen ->
            successors[id].findAll { it[0] == "DEPENDENCY" && seen.add(it[1]) }.collectMany { kind, target ->
                kinds[target] == "TASK" ? [labels[target]] : tasksReachedThrough(target, seen)
            }
        }
        def edges = [] as Set
        kinds.findAll { it.value == "TASK" }.keySet().each { id ->
            successors[id].each { kind, target ->
                if (kinds[target] == "TASK" || isOrdinalNode(target)) {
                    edges << "${labels[id]} $kind ${labels[target]}".toString()
                } else if (kind == "DEPENDENCY") {
                    tasksReachedThrough(target, [target] as Set).each { edges << "${labels[id]} $kind $it".toString() }
                }
            }
        }
        [
            tasks: kinds.findAll { it.value == "TASK" }.collect { "${labels[it.key]}: ${groups[it.key]}".toString() }.sort(),
            edges: edges.sort(),
            entries: entries.collect { labels[it] },
            entryOrdinals: entryOrdinals,
            finalizers: finalizers,
            ordinalNodes: ordinalNodes,
            order: order
        ]
    }

    private void configured(String... projects) {
        def actual = result.output.readLines().findAll { it.startsWith("configuring :") }.collect { it.substring("configuring ".length()) }
        assert actual.sort() == projects.toList().sort()
    }

    private void partiallyUpdated(String... projects) {
        outputContains("Incremental configuration: reused ")
        outputContains(", updated ${projects.collect { "'$it'" }.join(", ")}, restored")
    }

    private void spread(int addedProjects) {
        outputContains("Incremental configuration: spreading added $addedProjects projects in ")
    }

    private void notPossible(String reason) {
        outputContains("Incremental configuration: not possible because $reason")
    }

    private List<String> taskOutcomes() {
        result.output.readLines().findAll { it.startsWith("> Task :") }.sort()
    }

    private List<String> executedTasks() {
        result.output.readLines().findAll { it.startsWith("> Task :") }.collect { it.substring("> Task ".length()).split(" ")[0] }.sort()
    }

    private boolean isNormalCacheHitAndSameAsRecreated(List<String> expectedTasks, String... tasks) {
        runIncremental(tasks)
        outputContains("Reusing configuration cache.")
        assert executedTasks() == expectedTasks
        assertSameTasksAsRecreated(tasks)
        return true
    }

    private void assertSameTasksAsRecreated(String... tasks) {
        def incrementalTasks = executedTasks()
        def incrementalGraph = lastWrittenGraph()
        run(ENABLE_CLI, INCREMENTAL, CHECK_RELINK, dumpIndex(), RECREATE, *tasks)
        assert executedTasks() == incrementalTasks
        def recreatedGraph = lastWrittenGraph()
        COMPARED_GRAPH_PARTS.each {
            assert incrementalGraph[it] == recreatedGraph[it]
        }
    }
}
