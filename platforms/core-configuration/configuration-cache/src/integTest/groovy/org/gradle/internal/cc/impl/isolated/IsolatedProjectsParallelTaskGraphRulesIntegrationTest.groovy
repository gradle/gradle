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

/**
 * The rules that the parallel task graph planner enforces on the build: it fails the build on a violation that the sequential planner accepts.
 * With the rules report, the sequential planner logs the violation and builds the same tasks.
 * <p>
 * The internal options are not part of the configuration cache key, so the cache is deleted before each run.
 */
class IsolatedProjectsParallelTaskGraphRulesIntegrationTest extends AbstractIsolatedProjectsIntegrationTest {
    private static final String PARALLEL_TASK_GRAPH = "-Dorg.gradle.internal.isolated-projects.parallel-task-graph=true"
    private static final String HINT = " To build the task graph sequentially, disable 'org.gradle.internal.isolated-projects.parallel-task-graph'."
    private static final String JOB_LOG_LINE = "Resolving task graph relationships of "
    private static final String RULES_REPORT = "-Dorg.gradle.internal.tasks.graph-rules-report=true"
    private static final String REPORT_LINE = "Task graph rule violated ("

    def setup() {
        settingsFile """
            include("a")
        """
    }

    def "parallel planner fails and rules report logs #rule for #violation"() {
        given:
        projectA(script)

        expect:
        sequentialReports("Task graph rule violated (${rule}): ${message}")
        parallelFails(message + HINT)

        where:
        violation                               | rule                       | message                                                                                                                                                                             | script
        "dependsOn of another task"             | "task-change"              | "Cannot change task :a:y with Task.dependsOn(Object...) while the task graph is built and task :a:x is being created. A task configuration action must change only its own task." | "tasks.register('x') { project.tasks.getByName('y').dependsOn('z') }"
        "doLast of another task"                | "task-change"              | "Cannot change task :a:y with Task.doLast(Action) while the task graph is built and task :a:x is being created. A task configuration action must change only its own task."       | "tasks.register('x') { project.tasks.getByName('y').doLast(new Action<Task>() { void execute(Task t) {} }) }"
        "property of another task"              | "task-change"              | "Cannot change task :a:y with property 'text' while the task graph is built and task :a:x is being created. A task configuration action must change only its own task."          | "tasks.register('x') { project.tasks.getByName('y').text = 'changed' }"
        "file collection of another task"       | "task-change"              | "Cannot change task :a:y with property 'src' while the task graph is built and task :a:x is being created. A task configuration action must change only its own task."           | "tasks.register('x') { project.tasks.getByName('y').src.from('in.txt') }"
        "task change outside of a creation"     | "task-change"              | "Cannot change task :a:y with Task.dependsOn(Object...) while the task graph is built. Code that runs while the task graph is built must not change tasks."                    | "def y = tasks.named('y'); tasks.register('x') { dependsOn(provider { y.get().dependsOn('z'); [] }) }"
        "configure of a registered task"        | "task-change"              | "Cannot change task :a:u with TaskProvider.configure(Action) while the task graph is built. Code that runs while the task graph is built must not change tasks."               | "tasks.register('u', Gen); def u = tasks.named('u'); tasks.register('x') { dependsOn(provider { u.configure { }; [] }) }"
        "configure of a realized task"          | "task-change"              | "Cannot change task :a:u with TaskProvider.configure(Action) while the task graph is built. Code that runs while the task graph is built must not change tasks."               | "tasks.register('u', Gen); def u = tasks.named('u'); u.get(); tasks.register('x') { dependsOn(provider { u.configure { }; [] }) }"
        "configure of an eager task"            | "task-change"              | "Cannot change task :a:u with TaskProvider.configure(Action) while the task graph is built. Code that runs while the task graph is built must not change tasks."               | "tasks.create('u', Gen); def u = tasks.named('u'); tasks.register('x') { dependsOn(provider { u.configure { }; [] }) }"
        "dependencies of a configuration"       | "configuration-change"     | "Cannot change the dependencies of configuration ':a:c' while the task graph is built. Code that runs while the task graph is built must not change configurations."              | "def c = configurations.create('c'); tasks.register('x') { dependsOn(provider { c.dependencies.add(project.dependencies.create(files('lib.jar'))); [] }) }"
        "configuration in a creation"           | "configuration-change"     | "Cannot change the dependencies of configuration ':a:c' while the task graph is built and task :a:x is being created. Code that runs while the task graph is built must not change configurations." | "configurations.create('c'); tasks.register('x') { project.configurations.getByName('c').dependencies.add(project.dependencies.create(files('lib.jar'))) }"
        "configuration of a finished creation"  | "configuration-change"     | "Cannot change the dependencies of configuration ':a:fromV' while the task graph is built and task :a:w is being created. Code that runs while the task graph is built must not change configurations." | "tasks.register('v', Gen) { src.from(project.configurations.create('fromV')) }; tasks.register('w') { mustRunAfter('v'); project.configurations.getByName('fromV').dependencies.add(project.dependencies.create(files('lib.jar'))) }; tasks.register('x') { dependsOn('v', 'w') }"
        "configuration created without a creation" | "configuration-change"     | "Cannot change the dependencies of configuration ':a:c' while the task graph is built. Code that runs while the task graph is built must not change configurations." | "tasks.register('x') { dependsOn(provider { def c = project.configurations.create('c'); c.dependencies.add(project.dependencies.create(files('lib.jar'))); [] }) }"
        "registered configuration realized in a creation" | "configuration-change"     | "Cannot change the dependencies of configuration ':a:incDeps' while the task graph is built and task :a:x is being created. Code that runs while the task graph is built must not change configurations." | "def incDeps = configurations.dependencyScope('incDeps'); def inc = configurations.resolvable('inc') { extendsFrom(incDeps.get()) }; tasks.named('y') { src.from(inc) }; tasks.register('x') { project.dependencies.add('incDeps', project.files('local.txt')); dependsOn('y') }"
        "configuration registered and realized in the same creation, conservatively" | "configuration-change"     | "Cannot change the dependencies of configuration ':a:own' while the task graph is built and task :a:x is being created. Code that runs while the task graph is built must not change configurations." | "tasks.register('x') { project.configurations.dependencyScope('own').get().dependencies.add(project.dependencies.create(project.files('lib.jar'))) }"
        "legacy registered configuration realized in a creation"                     | "configuration-change"     | "Cannot change the dependencies of configuration ':a:legacy' while the task graph is built and task :a:x is being created. Code that runs while the task graph is built must not change configurations." | "configurations.register('legacy'); tasks.register('x') { project.configurations.getByName('legacy').dependencies.add(project.dependencies.create(project.files('lib.jar'))) }"
        "whenReady"                             | "listener-registration"    | "Cannot register a listener with TaskExecutionGraph.whenReady while the task graph is built. Register it when the project is configured."                                         | "def graph = gradle.taskGraph; tasks.register('x') { dependsOn(provider { graph.whenReady { }; [] }) }"
        "graph listener"                        | "listener-registration"    | "Cannot register a listener with TaskExecutionGraph.addTaskExecutionGraphListener while the task graph is built. Register it when the project is configured."                     | "def graph = gradle.taskGraph; tasks.register('x') { dependsOn(provider { graph.addTaskExecutionGraphListener({ g -> } as TaskExecutionGraphListener); [] }) }"
        "resolution in a creation"              | "resolve-in-creation"      | "Cannot resolve configuration ':a:inc' while the task graph is built and task ':a:x' is being created. A task configuration action must not resolve dependencies."         | "configurations.resolvable('inc'); tasks.register('x') { project.configurations.getByName('inc').files }"
        "lock release in a creation"            | "lock-release-in-creation" | "Cannot release the lock of project ':a' while the task graph is built and task ':a:x' is being created. A task configuration action must not wait for another project."  | "tasks.register('x') { project.services.get(org.gradle.internal.work.WorkerLeaseService).runAsIsolatedTask({ } as Runnable) }"
    }

    def "rules report logs a violation without isolated projects"() {
        given:
        projectA("tasks.register('x') { project.tasks.getByName('y').dependsOn('z') }")

        when:
        executer.withStackTraceChecksDisabled()
        run(RULES_REPORT, "--info", ":a:all")

        then:
        outputContains("Task graph rule violated (task-change): Cannot change task :a:y with Task.dependsOn(Object...) while the task graph is built and task :a:x is being created. A task configuration action must change only its own task.")
        // The info line carries the stack trace of the violation
        outputContains("java.lang.IllegalStateException: Task graph rule violated (task-change): Cannot change task :a:y")
        outputContains("at org.gradle.api.internal.tasks.TaskMutator.")
    }

    def "passes when tasks change only themselves while they are created"() {
        given:
        projectA("""
            tasks.register('x', Gen) {
                text = 'x'
                src.from('in.txt')
                inputs.property('p', 'v')
                outputs.upToDateWhen { true }
                dependsOn('z')
                mustRunAfter('z')
                doLast { }
                // A nested creation that changes only the nested task
                project.tasks.getByName('nested')
            }
            tasks.register('nested', Gen) { text = 'nested'; dependsOn('z') }
            tasks.named('x').configure { text = 'configured' }
            tasks.withType(Gen).configureEach { src.from('more.txt') }
        """)

        expect:
        parallelPasses()

        when:
        deleteConfigurationCache()
        run(ENABLE_CLI, RULES_REPORT, ":a:all")

        then:
        outputDoesNotContain(REPORT_LINE)
    }

    def "passes when a task changes a configuration that #creator created during the same task creation"() {
        given:
        projectA("""
            tasks.register('w', Gen) { src.from(project.configurations.create('fromW')) }
            tasks.register('x', Gen) {
                ${creator == "the task" ? "def conf = project.configurations.create('own')" : "project.tasks.getByName('w'); def conf = project.configurations.getByName('fromW')"}
                conf.canBeConsumed = false
                conf.dependencies.add(project.dependencies.create(files('lib.jar')))
                conf.resolutionStrategy.cacheChangingModulesFor(0, 'seconds')
                src.from(conf)
                doLast { println("inputs: " + src.files*.name) }
            }
        """)

        expect:
        sameResultInEveryMode("inputs: [lib.jar]")

        where:
        creator << ["the task", "a nested task creation"]
    }

    def "passes when the constructor of a task type creates and changes a configuration"() {
        given:
        projectA("""
            abstract class WithConfiguration extends DefaultTask {
                @InputFiles abstract ConfigurableFileCollection getSources()

                WithConfiguration() {
                    def conf = project.configurations.maybeCreate('fromConstructor')
                    conf.canBeConsumed = false
                    conf.dependencies.add(project.dependencies.create(project.files('lib.jar')))
                    sources.from(conf)
                }

                @TaskAction void run() { println("inputs: " + sources.files*.name) }
            }
            tasks.register('x', WithConfiguration)
        """)

        expect:
        sameResultInEveryMode("inputs: [lib.jar]")
    }

    def "passes when #method changes its configuration while it is resolved during the phase"() {
        given:
        projectA("""
            def deps = configurations.create('deps')
            def inc = configurations.create('inc') { extendsFrom(deps) }
            ${changing}.${method} { it.add(project.dependencies.create(files('lib.jar'))) }
            tasks.register('x', Gen) { src.from(inc) }
        """)

        expect:
        parallelPasses()

        where:
        method              | changing
        "defaultDependencies" | "inc"
        "defaultDependencies" | "deps"
        "withDependencies"    | "inc"
        "withDependencies"    | "deps"
    }

    def "a composite build where both builds compute their plan with the parallel planner passes with the same result as the sequential planner"() {
        given:
        settingsFile """
            includeBuild("lib")
            include("b")
        """
        settingsFile "lib/settings.gradle", """
            rootProject.name = "lib"
            include("core")
        """
        buildFile "lib/build.gradle", """
            plugins { id("java-library") }
            group = "org.test"
            version = "1.0"
            dependencies { api(project(":core")) }
        """
        buildFile "lib/core/build.gradle", """
            plugins { id("java-library") }
        """
        javaFile "lib/core/src/main/java/core/Core.java", "package core; public class Core {}"
        javaFile "lib/src/main/java/lib/Lib.java", "package lib; public class Lib { core.Core core; }"
        ["a", "b"].each { name ->
            buildFile "${name}/build.gradle", """
                plugins { id("java-library") }
                dependencies { implementation("org.test:lib:1.0") }
            """
            javaFile "${name}/src/main/java/${name}/${name.toUpperCase()}.java", "package ${name}; public class ${name.toUpperCase()} { lib.Lib lib; }"
        }

        when:
        deleteConfigurationCache()
        run(ENABLE_CLI, "compileJava")
        def sequential = result.executedTasks.toSorted()
        deleteConfigurationCache()
        run(ENABLE_CLI, PARALLEL_TASK_GRAPH, "--info", "compileJava")

        then:
        result.executedTasks.toSorted() == sequential
        sequential.containsAll([":lib:compileJava", ":lib:core:compileJava", ":a:compileJava", ":b:compileJava"])
        outputContains(JOB_LOG_LINE + "project ':a'")
        outputContains(JOB_LOG_LINE + "project ':lib:core'")
    }

    private void deleteConfigurationCache() {
        file(".gradle/configuration-cache").deleteDir()
    }

    private void parallelFails(String message) {
        deleteConfigurationCache()
        fails(ENABLE_CLI, PARALLEL_TASK_GRAPH, ":a:all")
        failure.assertHasCause(message)
    }

    private void parallelPasses() {
        deleteConfigurationCache()
        run(ENABLE_CLI, PARALLEL_TASK_GRAPH, "--info", ":a:all")
        outputContains(JOB_LOG_LINE)
    }

    private void sameResultInEveryMode(String expectedOutput) {
        deleteConfigurationCache()
        run(ENABLE_CLI, ":a:all")
        def tasks = result.executedTasks
        outputContains(expectedOutput)
        parallelPasses()
        assert result.executedTasks == tasks
        outputContains(expectedOutput)
        deleteConfigurationCache()
        run(ENABLE_CLI, RULES_REPORT, ":a:all")
        assert result.executedTasks == tasks
        outputContains(expectedOutput)
        outputDoesNotContain(REPORT_LINE)
    }

    private void sequentialReports(String line) {
        deleteConfigurationCache()
        run(ENABLE_CLI, ":a:all")
        def tasks = result.executedTasks
        outputDoesNotContain(REPORT_LINE)
        deleteConfigurationCache()
        run(ENABLE_CLI, RULES_REPORT, ":a:all")
        assert result.executedTasks == tasks
        outputContains(line)
        assert output.count(REPORT_LINE) == 1
    }

    private void projectA(String body) {
        buildFile "a/build.gradle", """
            abstract class Gen extends DefaultTask {
                @Input @Optional abstract Property<String> getText()
                @InputFiles @Optional abstract ConfigurableFileCollection getSrc()
                @TaskAction void run() { }
            }

            tasks.register('z')
            tasks.register('y', Gen)
            ${body}
            tasks.register('all') { dependsOn('x') }
        """
    }
}
