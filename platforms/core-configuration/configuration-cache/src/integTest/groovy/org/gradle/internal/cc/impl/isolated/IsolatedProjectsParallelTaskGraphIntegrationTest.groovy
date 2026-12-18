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

import org.gradle.integtests.fixtures.BuildOperationsFixture
import org.gradle.internal.taskgraph.CalculateTaskGraphBuildOperationType

import static org.hamcrest.CoreMatchers.containsString

/**
 * Runs each build twice, with the parallel task graph phase off and on, and compares the work graphs that the build operations report.
 * <p>
 * The internal options are not part of the configuration cache key, so the cache is deleted before each run.
 */
class IsolatedProjectsParallelTaskGraphIntegrationTest extends AbstractIsolatedProjectsIntegrationTest {
    private static final String PARALLEL_TASK_GRAPH = "org.gradle.internal.isolated-projects.parallel-task-graph"
    private static final String JOB_LOG_LINE = "Resolving task graph relationships of "

    def buildOperations = new BuildOperationsFixture(executer, testDirectoryProvider)

    def "same work graph, apart from the order of nodes, for a chain of java libraries"() {
        given:
        javaLibraries("a", "b", "c")
        dependsOnProject("b", "a")
        dependsOnProject("c", "b")

        expect:
        sameWorkGraphIgnoringNodeOrder("assemble")
    }

    def "same work graph, apart from the order of nodes, for a diamond of java libraries"() {
        given:
        javaLibraries("a", "b", "c", "d")
        dependsOnProject("b", "a")
        dependsOnProject("c", "a")
        dependsOnProject("d", "b")
        dependsOnProject("d", "c")

        expect:
        sameWorkGraphIgnoringNodeOrder("-m", "compileJava")
    }

    def "same work graph for task paths that point to other projects"() {
        given:
        settingsFile """
            include("a", "b", "c")
        """
        buildFile "a/build.gradle", """
            tasks.register("t")
            tasks.register("local")
        """
        buildFile "b/build.gradle", """
            tasks.register("t") {
                dependsOn(":a:t", "local", ":c:t")
            }
            tasks.register("local")
        """
        buildFile "c/build.gradle", """
            tasks.register("t") {
                dependsOn(":a:local")
            }
        """

        expect:
        sameWorkGraph("t")
    }

    def "same work graph for ordering and finalizers across projects"() {
        given:
        settingsFile """
            include("a", "b", "c")
        """
        buildFile "a/build.gradle", """
            tasks.register("t") {
                mustRunAfter(":b:t")
                shouldRunAfter(":c:t")
                finalizedBy(":c:fin")
            }
        """
        buildFile "b/build.gradle", """
            tasks.register("t") {
                finalizedBy(":c:fin")
            }
        """
        buildFile "c/build.gradle", """
            tasks.register("t")
            tasks.register("fin") {
                mustRunAfter(":b:t")
            }
        """

        expect:
        sameWorkGraph("t")
    }

    def "same work graph, apart from the order of nodes, when a task that others depend on is excluded"() {
        given:
        javaLibraries("a", "b", "c")
        dependsOnProject("b", "a")
        dependsOnProject("c", "b")

        expect:
        sameWorkGraphIgnoringNodeOrder("-m", "compileJava", "-x", ":a:compileJava")
    }

    def "same work graph when a task whose dependencies cannot be resolved is excluded"() {
        given:
        settingsFile """
            include("a", "b")
        """
        buildFile "a/build.gradle", """
            tasks.register("broken") {
                dependsOn(provider { throw new RuntimeException("cannot resolve") })
            }
            tasks.register("t") {
                dependsOn("broken")
            }
        """
        buildFile "b/build.gradle", """
            tasks.register("t") {
                dependsOn(":a:broken")
            }
        """

        expect:
        sameWorkGraph("t", "-x", ":a:broken")
    }

    def "same work graph, apart from the order of nodes, for several requested tasks"() {
        given:
        javaLibraries("a", "b", "c")
        dependsOnProject("b", "a")
        dependsOnProject("c", "b")

        expect:
        sameWorkGraphIgnoringNodeOrder("-m", ":c:compileJava", "jar", ":a:javadoc")
    }

    def "same work graph for buildNeeded, apart from the order of nodes"() {
        given:
        javaLibraries("a", "b", "c")
        dependsOnProject("b", "a")
        dependsOnProject("c", "b")

        expect:
        sameWorkGraphIgnoringNodeOrder("-m", ":b:buildNeeded")
    }

    def "same work graph, apart from the order of nodes, for a library from an included build"() {
        given:
        settingsFile """
            includeBuild("lib")
            include("a", "b")
        """
        settingsFile "lib/settings.gradle", """
            rootProject.name = "lib"
        """
        buildFile "lib/build.gradle", """
            plugins { id("java-library") }
            group = "org.test"
            version = "1.0"
        """
        javaFile "lib/src/main/java/lib/Lib.java", "package lib; public class Lib {}"
        ["a", "b"].each { name ->
            buildFile "${name}/build.gradle", """
                plugins { id("java-library") }
                dependencies { implementation("org.test:lib:1.0") }
            """
            javaFile "${name}/src/main/java/${name}/${name.toUpperCase()}.java", "package ${name}; public class ${name.toUpperCase()} { lib.Lib lib; }"
        }

        expect:
        sameWorkGraphIgnoringNodeOrder("-m", "compileJava")
    }

    def "same work graph, apart from the order of nodes, for an artifact transform between projects"() {
        given:
        javaLibraries("a", "b", "c")
        ["b", "c"].each { name ->
            buildFile "${name}/build.gradle", """
                abstract class Size implements TransformAction<org.gradle.api.artifacts.transform.TransformParameters.None> {
                    @InputArtifact
                    abstract Provider<FileSystemLocation> getInputArtifact()

                    void transform(TransformOutputs outputs) {
                        def input = inputArtifact.get().asFile
                        outputs.file(input.name + ".size").text = String.valueOf(input.length())
                    }
                }

                def artifactType = Attribute.of("artifactType", String)
                dependencies {
                    implementation(project(":a"))
                    registerTransform(Size) {
                        from.attribute(artifactType, "jar")
                        to.attribute(artifactType, "size")
                    }
                }

                tasks.register("sizes") {
                    def files = configurations.runtimeClasspath.incoming.artifactView {
                        attributes.attribute(artifactType, "size")
                    }.files
                    inputs.files(files)
                    doLast {
                        files.each { println("size file " + it.name) }
                    }
                }
            """
        }

        expect:
        sameWorkGraphIgnoringNodeOrder("sizes")
    }

    def "same work graph, apart from the order of nodes, for a file dependency built by a task of the producer"() {
        given:
        javaLibraries("a", "b", "c")
        buildFile "a/build.gradle", """
            def gen = tasks.register("gen") {
                def out = layout.buildDirectory.file("gen.txt")
                outputs.file(out)
                doLast { out.get().asFile.text = "gen" }
            }
            dependencies {
                api(files(layout.buildDirectory.file("gen.txt")).builtBy(gen))
            }
        """
        dependsOnProject("b", "a")
        dependsOnProject("c", "a")

        expect:
        sameWorkGraphIgnoringNodeOrder("-m", "compileJava")
    }

    def "runs jobs of several projects on several threads"() {
        given:
        def projects = (1..6).collect { "p$it" }
        settingsFile """
            include(${projects.collect { "'$it'" }.join(", ")})
        """
        projects.each { name ->
            buildFile "${name}/build.gradle", """
                tasks.register("t") {
                    // Slow resolution, so that the jobs of other projects start on other threads
                    dependsOn(provider { Thread.sleep(300); [] })
                }
            """
        }

        when:
        def sequential = runWithPlans(false, "t", "--max-workers=4")
        def parallel = runWithPlans(true, "t", "--max-workers=4")

        then:
        sequential == parallel
        def threads = (output =~ /${JOB_LOG_LINE}project '[^']+' on thread '([^']+)'/).collect { it[1] } as Set
        threads.size() > 1
    }

    def "same failure for a task whose lazy configuration fails, reached from two projects"() {
        given:
        javaLibraries("a", "b", "c")
        buildFile "a/build.gradle", """
            tasks.named("jar") {
                throw new RuntimeException("broken jar configuration")
            }
        """
        dependsOnProject("b", "a")
        dependsOnProject("c", "a")

        expect:
        sameFailure("-m", "compileJava")
    }

    def "same failure for a task path dependency on a task whose lazy configuration fails, reached from two projects"() {
        given:
        settingsFile """
            include("a", "b", "c")
        """
        buildFile "a/build.gradle", """
            tasks.register("bad") {
                throw new RuntimeException("broken configuration")
            }
        """
        ["b", "c"].each { name ->
            buildFile "${name}/build.gradle", """
                tasks.register("t") {
                    dependsOn(":a:bad")
                }
            """
        }

        expect:
        sameFailure("t")
    }

    def "same failure for a missing task path"() {
        given:
        settingsFile """
            include("a", "b")
        """
        buildFile "a/build.gradle", """
            tasks.register("t")
        """
        buildFile "b/build.gradle", """
            tasks.register("t") {
                dependsOn(":a:missing")
            }
        """

        expect:
        sameFailure("t")
    }

    def "same failure for an unresolvable project dependency"() {
        given:
        settingsFile """
            include("a", "b")
        """
        buildFile "a/build.gradle", """
            configurations.consumable("other") {
                attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage, "not-java"))
            }
        """
        buildFile "b/build.gradle", """
            plugins { id("java-library") }
            dependencies { implementation(project(":a")) }
        """
        javaFile "b/src/main/java/b/B.java", "package b; public class B {}"

        expect:
        sameFailure("compileJava")
    }

    def "same failure for a dependency cycle between tasks of two projects"() {
        given:
        settingsFile """
            include("a", "b")
        """
        buildFile "a/build.gradle", """
            tasks.register("t") {
                dependsOn(":b:t")
            }
        """
        buildFile "b/build.gradle", """
            tasks.register("t") {
                dependsOn(":a:t")
            }
        """

        expect:
        sameFailure("t")
    }

    def "same failure for two lookups by name of a task whose lazy configuration fails"() {
        given:
        settingsFile """
            include("a", "b")
        """
        buildFile "a/build.gradle", """
            tasks.register("bad") {
                throw new RuntimeException("broken configuration")
            }
            tasks.register("t1") {
                dependsOn("bad")
            }
            tasks.register("t2") {
                dependsOn("bad")
            }
        """
        buildFile "b/build.gradle", """
            tasks.register("t1")
        """

        expect:
        sameFailure("t2", "t1")
    }

    def "fails when a job looks up a task of another project, with problems ignored"() {
        given:
        crossProjectLookup()

        when:
        fails(*arguments(true), ENABLE_DANGEROUSLY_IGNORE_PROBLEMS, ":b:t")

        then:
        failure.assertThatCause(containsString("Cannot look up task 'x' of project ':a' on thread "))
    }

    private void crossProjectLookup() {
        settingsFile """
            include("a", "b")
        """
        buildFile "a/build.gradle", """
            tasks.register("x")
        """
        buildFile "b/build.gradle", """
            tasks.register("t") {
                def other = project(":a")
                dependsOn(provider { other.tasks.getByName("x") })
            }
        """
    }

    // region Stage 2

    def "same failure for any number of workers when the dependencies of tasks of two projects fail"() {
        given:
        settingsFile """
            include("a", "b")
        """
        buildFile "a/build.gradle", """
            tasks.register("t") {
                dependsOn { Thread.sleep(500); throw new RuntimeException("broken in a") }
            }
        """
        buildFile "b/build.gradle", """
            tasks.register("t") {
                dependsOn { throw new RuntimeException("broken in b") }
            }
        """

        when:
        def failures = [2, 4, 8].collect { failureOf(true, "--max-workers=$it", "t") }

        then:
        failures.every { it == failures[0] }
        failures[0].contains("Could not determine the dependencies of task ':a:t'.")
    }

    def "same failure for any number of workers when a job looks up by name a task whose creation failed in another job"() {
        given:
        probeSettings("b", "p")
        probeProject("p", """
            tasks.register('pack') { throw new RuntimeException('broken pack') }
            artifacts.add('out', layout.buildDirectory.file('pack.txt')) { builtBy('pack') }
            tasks.register('t') { dependsOn('pack') }
        """)
        // With one worker, the job of :b realizes :p:pack first. With more workers, the job of :p realizes it while :b sleeps
        probeProject("b", """
            dependencies.add('incDeps', dependencies.project(path: ':p', configuration: 'out'))
            tasks.register('t') { dependsOn { Thread.sleep(1000); inc.get().buildDependencies.getDependencies(null); [] } }
        """)

        when:
        def failures = [1, 4].collect { failureOf(true, "--max-workers=$it", "t") }

        then:
        failures[0] == failures[1]
        failures[0].contains("Could not determine the dependencies of task ':b:t'.")
    }

    def "fails when a task configuration action resolves a configuration with a project dependency, where the sequential build passes"() {
        given:
        resolvesWhileCreated()

        when:
        runWithPlans(false, "all", "--dry-run")
        prepareRun()
        fails(*arguments(true), "all", "--dry-run")

        then:
        failure.assertThatCause(containsString(
            "Cannot resolve configuration ':q:inc' while task ':q:use' is being created while the task graph is built. " +
                "A task configuration action must not resolve dependencies. " +
                "To build the task graph sequentially, disable 'org.gradle.internal.isolated-projects.parallel-task-graph'."
        ))
    }

    def "same work graph when a task configuration action reads a configuration that was resolved at configuration time"() {
        given:
        probeSettings("p", "q")
        probeProject("p", """
            tasks.register('pack', Gen) { dest = layout.buildDirectory.file('pack.txt') }
            artifacts.add('out', tasks.named('pack').flatMap { it.dest })
        """)
        probeProject("q", """
            dependencies.add('incDeps', dependencies.project(path: ':p', configuration: 'out'))
            def root = inc.get().incoming.resolutionResult.root
            tasks.register('use', Gen) {
                dest = layout.buildDirectory.file('use.txt')
                println("same resolution result: " + inc.get().incoming.resolutionResult.root.is(root))
            }
            tasks.register('all') { dependsOn('use') }
        """)

        when:
        sameWorkGraph("all", "--dry-run")

        then:
        outputContains("same resolution result: true")
    }

    private void resolvesWhileCreated() {
        probeSettings("p", "q")
        probeProject("p", """
            tasks.register('pack', Gen) { dest = layout.buildDirectory.file('pack.txt') }
            artifacts.add('out', tasks.named('pack').flatMap { it.dest })
        """)
        probeProject("q", """
            dependencies.add('incDeps', dependencies.project(path: ':p', configuration: 'out'))
            tasks.register('use', Gen) {
                dest = layout.buildDirectory.file('use.txt')
                inc.get().incoming.resolutionResult.root
            }
            tasks.register('all') { dependsOn('use') }
        """)
    }

    def "fails when a task changes the relationships of another task while it is created"() {
        given:
        orderDependentRelationships()

        when:
        runWithPlans(false, ":a:all", "--dry-run")

        then:
        outputContains(":a:extra SKIPPED")

        when:
        prepareRun()
        fails(*arguments(true), ":a:all", "--dry-run")

        then:
        failure.assertHasCause("Cannot change task :a:y with Task.dependsOn(Object...) while task :a:x is being created while the task graph is built. " +
            "A task configuration action must change only its own task. " +
            "To build the task graph sequentially, disable 'org.gradle.internal.isolated-projects.parallel-task-graph'.")
    }

    def "same work graph for tasks that configure their own relationships"() {
        given:
        settingsFile """
            include("a", "b")
        """
        buildFile "a/build.gradle", """
            tasks.register("y")
            tasks.register("x") { dependsOn("y") }
            tasks.register("w")
            tasks.named("w").configure { dependsOn("y"); mustRunAfter(":b:t") }
            tasks.register("z")
            tasks.configureEach { if (name == "z") { dependsOn("x"); finalizedBy("w") } }
            tasks.register("t") { dependsOn("z", "w"); shouldRunAfter("x") }
        """
        buildFile "b/build.gradle", """
            tasks.register("t") { dependsOn(":a:x", ":a:z") }
        """

        expect:
        sameWorkGraph("t")
    }

    def "same work graph for a lookup by name of a task whose creation failed and was caught before the phase"() {
        given:
        settingsFile """
            include("a", "b")
        """
        buildFile "a/build.gradle", """
            tasks.register("bad") {
                throw new RuntimeException("broken configuration")
            }
            try {
                tasks.named("bad").get()
            } catch (Exception e) {
                println("caught: " + e.message)
            }
            tasks.register("t") {
                dependsOn("bad")
            }
        """
        buildFile "b/build.gradle", """
            tasks.register("t") {
                dependsOn(":a:bad")
            }
        """

        expect:
        sameWorkGraph("-m", "t")
    }

    def "visits the build dependencies of a producer artifact at most once in parallel"() {
        given:
        probeSettings("p", "c0", "c1", "c2")
        probeProject("p", """
            def visits = file('visits.log')
            tasks.register('pack', Gen) { dest = layout.buildDirectory.file('pack.txt') }
            artifacts.add('out', layout.buildDirectory.file('pack.txt')) { builtBy({ visits << 'visit\\n'; 'pack' }) }
        """)
        (0..2).each { probeConsumer("c$it", "p", "") }
        def visits = file("p/visits.log")

        when:
        runWithPlans(false, "all", "--dry-run")
        def sequentialVisits = visits.readLines().size()
        visits.delete()
        runWithPlans(true, "all", "--dry-run")
        def parallelVisits = visits.readLines().size()

        then:
        sequentialVisits >= 1
        parallelVisits == 1
    }

    def "fails when a job iterates over the tasks of another project, with problems ignored"() {
        given:
        settingsFile """
            include("a", "b")
        """
        buildFile "a/build.gradle", """
            tasks.register("x")
        """
        buildFile "b/build.gradle", """
            tasks.register("t") {
                def other = project(":a")
                dependsOn(provider { other.tasks.withType(DefaultTask).toList(); [] })
            }
        """

        when:
        prepareRun()
        fails(*arguments(true), ENABLE_DANGEROUSLY_IGNORE_PROBLEMS, ":b:t")

        then:
        failure.assertThatCause(containsString("Cannot iterate over the tasks of project ':a' on thread "))
    }

    def "fails when a job looks up a task of another project by named, with problems ignored"() {
        given:
        settingsFile """
            include("a", "b")
        """
        buildFile "a/build.gradle", """
            tasks.register("x")
        """
        buildFile "b/build.gradle", """
            tasks.register("t") {
                def other = project(":a")
                dependsOn(provider { other.tasks.named("x").get() })
            }
        """

        when:
        prepareRun()
        fails(*arguments(true), ENABLE_DANGEROUSLY_IGNORE_PROBLEMS, ":b:t")

        then:
        failure.assertThatCause(containsString("Cannot look up task 'x' of project ':a' on thread "))
    }

    private void orderDependentRelationships() {
        probeSettings("a", "b")
        probeProject("a", """
            tasks.register('extra', Gen) { dest = layout.buildDirectory.file('extra.txt') }
            tasks.register('y', Gen) { dest = layout.buildDirectory.file('y.txt') }
            tasks.register('x', Gen) {
                dest = layout.buildDirectory.file('x.txt')
                // Changes another task of the same project while it is created
                project.tasks.getByName('y').dependsOn('extra')
            }
            tasks.register('m', Gen) { dest = layout.buildDirectory.file('m.txt'); dependsOn(':b:k') }
            tasks.register('all') { dependsOn('m'); dependsOn('y') }
        """)
        probeProject("b", """
            tasks.register('k', Gen) { dest = layout.buildDirectory.file('k.txt'); dependsOn(':a:x') }
        """)
    }

    private void transformConsumer(String name) {
        buildFile "${name}/build.gradle", """
            abstract class Size implements TransformAction<org.gradle.api.artifacts.transform.TransformParameters.None> {
                @InputArtifact
                abstract Provider<FileSystemLocation> getInputArtifact()

                void transform(TransformOutputs outputs) {
                    def input = inputArtifact.get().asFile
                    outputs.file(input.name + ".size").text = String.valueOf(input.length())
                }
            }

            def artifactType = Attribute.of("artifactType", String)
            dependencies {
                implementation(project(":a"))
                registerTransform(Size) {
                    from.attribute(artifactType, "jar")
                    to.attribute(artifactType, "size")
                }
            }

            tasks.register("sizes") {
                def files = configurations.runtimeClasspath.incoming.artifactView {
                    attributes.attribute(artifactType, "size")
                }.files
                inputs.files(files)
                doLast {
                    files.each { println("size file " + it.name) }
                }
            }
        """
    }

    private void probeSettings(String... names) {
        settingsFile """
            include(${names.collect { "'$it'" }.join(", ")})
        """
        buildFile """
            tasks.register('all')
        """
    }

    /**
     * A project with a consumable configuration 'out' and a resolvable configuration 'inc', and a task type that prints its input files.
     */
    private void probeProject(String name, String body) {
        buildFile "${name}/build.gradle", """
            abstract class Gen extends DefaultTask {
                @OutputFile abstract RegularFileProperty getDest()
                @InputFiles @Optional abstract ConfigurableFileCollection getSrc()
                @TaskAction void run() {
                    println(path + " inputs=" + src.files.collect { it.name }.sort())
                    dest.get().asFile.text = name
                }
            }

            def outDeps = configurations.dependencyScope('outDeps')
            def outC = configurations.consumable('out') { extendsFrom(outDeps.get()); attributes.attribute(Attribute.of('kind', String), 'raw') }
            def incDeps = configurations.dependencyScope('incDeps')
            def inc = configurations.resolvable('inc') { extendsFrom(incDeps.get()); attributes.attribute(Attribute.of('kind', String), 'raw') }
            ${body}
            if (tasks.names.contains('all') == false) { tasks.register('all') }
        """
    }

    private void probeConsumer(String name, String producer, String extraConfiguration) {
        probeProject(name, """
            dependencies.add('incDeps', dependencies.project(path: ':${producer}', configuration: 'out'))
            tasks.register('use', Gen) { dest = layout.buildDirectory.file('use.txt'); src.from(inc); ${extraConfiguration} }
            tasks.register('all') { dependsOn('use') }
        """)
    }

    private Map<String, String> consumerInputs() {
        return (output =~ /(:c\d:use) inputs=(\[[^\]]*\])/).collect { it }.collectEntries { [it[1], it[2]] }
    }

    // endregion

    // region Helpers

    private void javaLibraries(String... names) {
        settingsFile """
            include(${names.collect { "'$it'" }.join(", ")})
        """
        names.each { name ->
            buildFile "${name}/build.gradle", """
                plugins { id("java-library") }
            """
            javaFile "${name}/src/main/java/${name}/${name.toUpperCase()}.java", "package ${name}; public class ${name.toUpperCase()} {}"
        }
    }

    private void dependsOnProject(String consumer, String producer) {
        buildFile "${consumer}/build.gradle", """
            dependencies { api(project(":${producer}")) }
        """
    }

    private void sameWorkGraph(String... args) {
        def sequential = runWithPlans(false, args)
        def parallel = runWithPlans(true, args)
        assert !sequential.isEmpty()
        assert sequential == parallel
        // The plan of the same build is the same
        assert runWithPlans(true, args) == parallel
    }

    /**
     * For plans with action nodes or transform nodes. The plan orders action nodes by their identity hash code (see {@code NodeComparator}),
     * and transform nodes by the order in which they were created, so the order of nodes differs between any two builds.
     */
    private void sameWorkGraphIgnoringNodeOrder(String... args) {
        def sequential = runWithPlans(false, args)
        def parallel = runWithPlans(true, args)
        assert !sequential.isEmpty()
        assert sequential.collect { it.findAll { key, value -> key != "taskOrder" } } == parallel.collect { it.findAll { key, value -> key != "taskOrder" } }
    }

    private void sameFailure(String... args) {
        def sequential = failureOf(false, args)
        def parallel = failureOf(true, args)
        assert sequential.contains("* What went wrong:")
        assert sequential == parallel
    }

    private List<Map<String, Object>> runWithPlans(boolean parallel, String... args) {
        prepareRun()
        run(*arguments(parallel), *args)
        assertPhaseRan(parallel)
        return plans()
    }

    /**
     * The plans of the build: the nodes with their dependencies, as sets, and the order of the tasks.
     * Task ids and transform step ids are left out, as they differ between builds.
     */
    private List<Map<String, Object>> plans() {
        return buildOperations.all(CalculateTaskGraphBuildOperationType).collect { op ->
            def taskPlan = op.result.taskPlan as List<Map<String, ?>>
            [
                build: op.details.buildPath,
                requested: op.result.requestedTaskPaths,
                excluded: op.result.excludedTaskPaths,
                nodes: (op.result.executionPlan as List<Map<String, ?>>).collectEntries { [stableId(it.nodeIdentity), stableIds(it.nodeDependencies)] },
                taskOrdering: taskPlan.collectEntries { [stableId(it.task), [stableIds(it.mustRunAfter), stableIds(it.shouldRunAfter), stableIds(it.finalizedBy)]] },
                taskOrder: taskPlan.collect { stableId(it.task) }
            ] as Map<String, Object>
        }.sort { it.toString() }
    }

    private static Set<String> stableIds(List<Map<String, ?>> identities) {
        return identities.collect { stableId(it) } as Set
    }

    private static String stableId(Map<String, ?> identity) {
        return new TreeMap(identity.findAll { key, value -> !(key in ["taskId", "transformStepNodeId"]) }).toString()
    }

    private String failureOf(boolean parallel, String... args) {
        prepareRun()
        fails(*arguments(parallel), *args)
        assertPhaseRan(parallel)
        def error = failure.error
        def start = error.indexOf("* What went wrong:")
        def end = error.indexOf("* Try:")
        assert start >= 0 && end > start: error
        return error.substring(start, end)
    }

    private void prepareRun() {
        file(".gradle/configuration-cache").deleteDir()
    }

    private List<String> arguments(boolean parallel) {
        return [ENABLE_CLI, "-D${PARALLEL_TASK_GRAPH}=${parallel}", "--info"]
    }

    private void assertPhaseRan(boolean parallel) {
        assert output.contains(JOB_LOG_LINE) == parallel
    }

    // endregion
}
