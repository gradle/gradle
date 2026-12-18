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

import static org.hamcrest.CoreMatchers.containsString

/**
 * Runs each build twice, with the parallel task graph phase off and on, and compares the work graphs.
 * <p>
 * The internal options are not part of the configuration cache key, so the cache is deleted before each run.
 */
class IsolatedProjectsParallelTaskGraphIntegrationTest extends AbstractIsolatedProjectsIntegrationTest {
    private static final String PARALLEL_TASK_GRAPH = "org.gradle.internal.isolated-projects.parallel-task-graph"
    private static final String GRAPH_DUMP = "org.gradle.internal.tasks.graph-dump"
    private static final String JOB_LOG_LINE = "Resolving task graph relationships of "
    private static final String STABLE_NODE_ORDER = "-Dorg.gradle.internal.tasks.stable-node-order=true"
    private static final String NOT_STRICT = "-D${PARALLEL_TASK_GRAPH}.strict=false"

    // Added to the arguments of every run of a test
    private List<String> extraArguments = []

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
        def sequential = runWithDump(false, "t", "--max-workers=4")
        def parallel = runWithDump(true, "t", "--max-workers=4")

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
        fails(*arguments(true, file("graph-dumps/parallel")), ENABLE_DANGEROUSLY_IGNORE_PROBLEMS, ":b:t")

        then:
        failure.assertThatCause(containsString("Cannot look up task 'x' of project ':a' on thread "))
    }

    def "takes the lock when a job looks up a task of another project, with problems ignored and strict mode off"() {
        given:
        crossProjectLookup()

        when:
        run(*arguments(true, file("graph-dumps/parallel")), ENABLE_DANGEROUSLY_IGNORE_PROBLEMS, "-D${PARALLEL_TASK_GRAPH}.strict=false", ":b:t")

        then:
        outputContains("Cannot look up task 'x' of project ':a' on thread ")
        outputContains("Taking the lock of the project.")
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

    def "same work graph, with action nodes ordered by label, for an artifact transform between projects"() {
        given:
        extraArguments = [STABLE_NODE_ORDER]
        javaLibraries("a", "b", "c")
        ["b", "c"].each { transformConsumer(it) }

        expect:
        sameWorkGraph("sizes")
    }

    def "same work graph, with action nodes ordered by label, for a diamond of java libraries"() {
        given:
        extraArguments = [STABLE_NODE_ORDER]
        javaLibraries("a", "b", "c", "d")
        dependsOnProject("b", "a")
        dependsOnProject("c", "a")
        dependsOnProject("d", "b")
        dependsOnProject("d", "c")

        expect:
        sameWorkGraph("-m", "compileJava")
    }

    def "consumers see the fully configured task of a producer that another thread is creating"() {
        given:
        probeSettings("z", "q", "c0", "c1", "c2", "c3", "c4", "c5")
        probeProject("z", """
            outC.configure { withDependencies { Thread.sleep(400) } }
            tasks.register('zpack', Gen) { dest = layout.buildDirectory.file('z.txt') }
            artifacts.add('out', tasks.named('zpack').flatMap { it.dest })
        """)
        probeProject("q", """
            dependencies.add('incDeps', dependencies.project(path: ':z', configuration: 'out'))
            tasks.register('pack', Gen) {
                dest.convention(layout.buildDirectory.file('early.txt'))
                // Resolves a configuration with a project dependency, so the lock of this project is released while :z answers
                inc.get().incoming.resolutionResult.root
                dest = layout.buildDirectory.file('late.txt')
            }
            artifacts.add('out', tasks.named('pack').flatMap { it.dest })
            tasks.register('all') { dependsOn('pack') }
        """)
        (0..5).each { probeConsumer("c$it", "q", "") }

        when:
        runWithDump(false, "all", "--rerun-tasks")
        def sequential = consumerInputs()
        runWithDump(true, "all", "--rerun-tasks")
        def parallel = consumerInputs()

        then:
        sequential.size() == 6
        sequential.values().every { it == "[late.txt]" }
        parallel == sequential
    }

    def "fails instead of hanging when two projects need each other's task while they create it, where the sequential build passes"() {
        given:
        probeSettings("p", "q")
        ["p": "q", "q": "p"].each { name, other ->
            probeProject(name, """
                dependencies.add('incDeps', dependencies.project(path: ':${other}', configuration: 'out'))
                tasks.register('pack', Gen) {
                    dest = layout.buildDirectory.file('pack.txt')
                    Thread.sleep(300)
                    inc.get().incoming.artifacts.artifacts.size()
                }
                artifacts.add('out', tasks.named('pack').flatMap { it.dest })
                tasks.register('all') { dependsOn('pack') }
            """)
        }

        when:
        runWithDump(false, "all", "--dry-run")
        fails(*arguments(true, prepareRun(true)), "all", "--dry-run")

        then:
        failure.assertThatCause(containsString("Cyclic task creation across projects"))
    }

    def "fails when a task changes the relationships of another task while it is created"() {
        given:
        orderDependentRelationships()

        when:
        runWithDump(false, ":a:all", "--dry-run")

        then:
        outputContains(":a:extra SKIPPED")

        when:
        fails(*arguments(true, prepareRun(true)), ":a:all", "--dry-run")

        then:
        failure.assertThatCause(containsString("Cannot change the relationships of task :a:y with Task.dependsOn(Object...) while task :a:x is being created"))
        failure.assertThatCause(containsString("The result depends on the order in which tasks are realized."))
    }

    def "warns when a task changes the relationships of another task while it is created, with strict mode off"() {
        given:
        orderDependentRelationships()

        when:
        run(*arguments(true, prepareRun(true)), NOT_STRICT, ":a:all", "--dry-run")

        then:
        outputContains("Cannot change the relationships of task :a:y with Task.dependsOn(Object...) while task :a:x is being created")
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

    def "same failure when a creation fails first in a lookup by the coordinator and then in a lookup by the owner, in both orders"() {
        given:
        settingsFile """
            include("a", "b")
        """
        buildFile "a/build.gradle", """
            tasks.register("bad") {
                throw new RuntimeException("broken configuration")
            }
            tasks.register("t2") {
                dependsOn("bad")
            }
        """
        buildFile "b/build.gradle", """
            tasks.register("t") {
                dependsOn(":a:bad")
            }
        """

        expect:
        sameFailure(":b:t", ":a:t2")
        sameFailure(":a:t2", ":b:t")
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

    def "same failure when a task path fails before a local failure of the same task"() {
        given:
        probeSettings("a", "b")
        probeProject("a", """
            tasks.register('t', Gen) {
                dest = layout.buildDirectory.file('t.txt')
                dependsOn(':b:nope')
                dependsOn { throw new RuntimeException('local failure') }
            }
            tasks.register('all') { dependsOn('t') }
        """)
        probeProject("b", "")

        expect:
        sameFailure(":a:all", "--dry-run")
    }

    def "same failure when the build dependencies of a producer artifact fail before a local finalizer failure of the consumer"() {
        given:
        probeSettings("a", "b")
        probeProject("a", """
            dependencies.add('incDeps', dependencies.project(path: ':b', configuration: 'out'))
            tasks.register('t', Gen) {
                dest = layout.buildDirectory.file('t.txt')
                src.from(inc)
                finalizedBy { throw new RuntimeException('local finalizer failure') }
            }
            tasks.register('all') { dependsOn('t') }
        """)
        probeProject("b", """
            tasks.register('pack', Gen) { dest = layout.buildDirectory.file('pack.txt') }
            artifacts.add('out', layout.buildDirectory.file('pack.txt')) { builtBy({ throw new RuntimeException('producer failure') }) }
        """)

        expect:
        sameFailure(":a:all", "--dry-run")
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
        runWithDump(false, "all", "--dry-run")
        def sequentialVisits = visits.readLines().size()
        visits.delete()
        runWithDump(true, "all", "--dry-run")
        def parallelVisits = visits.readLines().size()

        then:
        sequentialVisits >= 1
        parallelVisits == 1
    }

    def "the same parallel work graph in repeated runs, with a resolve action node that the sequential graph does not have, when a consumer resolves a producer artifact while it is created"() {
        given:
        extraArguments = [STABLE_NODE_ORDER]
        probeSettings("p", "c0", "c1", "c2", "c3")
        probeProject("p", """
            tasks.register('pack', Gen) { dest = layout.buildDirectory.file('pack.txt') }
            artifacts.add('out', tasks.named('pack').flatMap { it.dest })
        """)
        probeConsumer("c0", "p", "Thread.sleep(300); inc.get().files.size()")
        (1..3).each { probeConsumer("c$it", "p", "Thread.sleep(${it * 10})") }

        when:
        def sequential = runWithDump(false, "all", "--dry-run")
        def parallel = runWithDump(true, "all", "--dry-run")
        def parallelAgain = runWithDump(true, "all", "--dry-run")
        def parallelLines = parallel.values().join("\n").readLines()
        def sequentialLines = sequential.values().join("\n").readLines()

        then:
        parallelAgain == parallel
        // The sequential walk resolves the artifact while it creates :c0:use, before any consumer asks for it, so no consumer needs the
        // action that resolves it. The phase adds the action unless the artifact was resolved before the phase started
        def resolveAction = "work action resolve pack.txt (project ':p')"
        parallelLines.count { it.startsWith("  action ${resolveAction}") } == 2
        parallelLines.count { it.startsWith("      ${resolveAction}") } == 8
        withoutNode(parallelLines, resolveAction) == sequentialLines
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
        fails(*arguments(true, prepareRun(true)), ENABLE_DANGEROUSLY_IGNORE_PROBLEMS, ":b:t")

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
        fails(*arguments(true, prepareRun(true)), ENABLE_DANGEROUSLY_IGNORE_PROBLEMS, ":b:t")

        then:
        failure.assertThatCause(containsString("Cannot look up task 'x' of project ':a' on thread "))
    }

    def "a job that looks up a task path of another project inline is caught when path deferral is switched off"() {
        given:
        settingsFile """
            include("a", "b")
        """
        buildFile "a/build.gradle", """
            tasks.register("x")
        """
        buildFile "b/build.gradle", """
            tasks.register("t") {
                dependsOn(":a:x")
            }
        """

        when:
        fails(*arguments(true, prepareRun(true)), "-D${PARALLEL_TASK_GRAPH}.fault=no-path-deferral", ":b:t")

        then:
        // The lookup by path goes through the state of the build, which the coordinating thread holds
        failure.assertThatCause(containsString("Cannot access the state of build ':' on thread "))
    }

    def "logs the time of task graph discovery in both modes"() {
        given:
        settingsFile """
            include("a", "b")
        """
        buildFile "a/build.gradle", """
            tasks.register("t") { dependsOn(":b:t") }
        """
        buildFile "b/build.gradle", """
            tasks.register("t")
        """
        extraArguments = ["-Dorg.gradle.internal.tasks.graph-timing=true"]

        when:
        runWithDump(false, "t")

        then:
        output.find(/Task graph discovery: total \d+ ms, nodes \d+/)
        !output.contains("parallel phase")

        when:
        runWithDump(true, "t")

        then:
        output.find(/Task graph discovery: total \d+ ms, parallel phase \d+ ms, rounds \d+, jobs \d+, link \d+ ms, nodes \d+/)
    }

    /**
     * Removes the block of the node with the given label, and the references to it.
     */
    private static List<String> withoutNode(List<String> lines, String label) {
        def result = []
        def inBlock = false
        lines.each { line ->
            if (line.startsWith("  ") && !line.startsWith("    ")) {
                inBlock = line.endsWith(" ${label}") || line.contains(" ${label} of ")
            }
            if (!inBlock && !line.startsWith("      ${label}")) {
                result << line
            }
        }
        return result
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
        def sequential = runWithDump(false, args)
        def parallel = runWithDump(true, args)
        assert !sequential.isEmpty()
        assert sequential == parallel
        // The dump of the same build is the same
        assert runWithDump(true, args) == parallel
    }

    /**
     * For plans with action nodes or transform nodes. The plan orders action nodes by their identity hash code (see {@code NodeComparator}),
     * and transform nodes by the order in which they were created, so the order of nodes differs between any two builds.
     */
    private void sameWorkGraphIgnoringNodeOrder(String... args) {
        def sequential = runWithDump(false, args)
        def parallel = runWithDump(true, args)
        assert !sequential.isEmpty()
        assert sequential.collectEntries { name, dump -> [name, sortNodes(dump)] } == parallel.collectEntries { name, dump -> [name, sortNodes(dump)] }
    }

    private void sameFailure(String... args) {
        def sequential = failureWithDump(false, args)
        def parallel = failureWithDump(true, args)
        assert sequential.contains("* What went wrong:")
        assert sequential == parallel
    }

    private Map<String, String> runWithDump(boolean parallel, String... args) {
        def dumpDir = prepareRun(parallel)
        run(*arguments(parallel, dumpDir), *args)
        assertPhaseRan(parallel)
        return readDumps(dumpDir)
    }

    private String failureWithDump(boolean parallel, String... args) {
        def dumpDir = prepareRun(parallel)
        fails(*arguments(parallel, dumpDir), *args)
        assertPhaseRan(parallel)
        def error = failure.error
        def start = error.indexOf("* What went wrong:")
        def end = error.indexOf("* Try:")
        assert start >= 0 && end > start: error
        return error.substring(start, end)
    }

    private File prepareRun(boolean parallel) {
        file(".gradle/configuration-cache").deleteDir()
        def dumpDir = file("graph-dumps/${parallel ? "parallel" : "sequential"}")
        dumpDir.deleteDir()
        return dumpDir
    }

    private List<String> arguments(boolean parallel, File dumpDir) {
        return [ENABLE_CLI, "-D${PARALLEL_TASK_GRAPH}=${parallel}", "-D${GRAPH_DUMP}=${dumpDir.absolutePath}", "--info"] + extraArguments
    }

    private void assertPhaseRan(boolean parallel) {
        assert output.contains(JOB_LOG_LINE) == parallel
    }

    private static Map<String, String> readDumps(File dumpDir) {
        def files = dumpDir.listFiles() ?: [] as File[]
        return files.sort { it.name }.collectEntries { [it.name, it.text] }
    }

    /**
     * Sorts the blocks of the scheduled nodes of a dump, each a node line followed by its indented relationships.
     */
    private static String sortNodes(String dump) {
        def lines = dump.readLines()
        def start = lines.indexOf("scheduled nodes:")
        def end = lines.findIndexOf(start + 1) { !it.startsWith("  ") }
        end = end < 0 ? lines.size() : end
        def blocks = []
        lines.subList(start + 1, end).each { line ->
            if (line.startsWith("    ")) {
                blocks[-1] << line
            } else {
                blocks << [line]
            }
        }
        def sorted = blocks.collect { it.join("\n") }.sort()
        return (lines.subList(0, start + 1) + sorted + lines.subList(end, lines.size())).join("\n")
    }

    // endregion
}
