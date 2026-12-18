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

package org.gradle.execution.plan

import com.google.common.collect.ImmutableSet
import org.gradle.api.Task
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.internal.tasks.NodeExecutionContext
import org.gradle.api.internal.tasks.TaskDependencyContainer
import org.gradle.api.internal.tasks.TaskDependencyResolveContext
import org.gradle.api.internal.tasks.TaskDependencyResolveException
import org.gradle.internal.work.ProjectConfinement
import org.gradle.util.Path
import org.jspecify.annotations.Nullable

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.function.Predicate

class ParallelRelationshipResolverTest extends AbstractExecutionPlanSpec {
    def projectA = project(project, "a")
    def projectB = project(project, "b")
    def projectC = project(project, "c")

    def resolvedObjects = new ConcurrentHashMap<Object, Integer>()
    def jobThreads = ConcurrentHashMap.<String> newKeySet()
    def rounds = 0
    def jobsPerRound = []
    def dependencyResolver = new TaskDependencyResolver([new DependencyResolver() {
        @Override
        boolean resolve(Task task, Object node, org.gradle.api.Action<? super Node> resolveAction) {
            if (node instanceof Node) {
                resolveAction.execute(node)
                return true
            }
            return false
        }
    }])
    def pool = Executors.newFixedThreadPool(4)

    def cleanup() {
        pool.shutdownNow()
    }

    def "resolves dependencies of nodes owned by different projects in one round"() {
        def a2 = node("a2", projectA)
        def a1 = node("a1", projectA, a2)
        def b1 = node("b1", projectB)
        def c1 = node("c1", projectC, a1, b1)

        when:
        def result = compute([c1])

        then:
        dependencies(result, c1) == [a1, b1]
        dependencies(result, a1) == [a2]
        dependencies(result, a2) == []
        dependencies(result, b1) == []
        result.nodes as List == [c1, a1, a2, b1]
        // c1 in round 1, a1 (with a2) and b1 in round 2
        jobsPerRound == [["c"], ["a", "b"]]
    }

    def "continues with successors owned by the same project in the same job"() {
        def a3 = node("a3", projectA)
        def a2 = node("a2", projectA, a3)
        def a1 = node("a1", projectA, a2)

        when:
        def result = compute([a1])

        then:
        result.nodes as List == [a1, a2, a3]
        jobsPerRound == [["a"]]
    }

    def "does not resolve nodes that the filter rejects, nor nodes that were already processed"() {
        def a3 = node("a3", projectA)
        def a2 = node("a2", projectA, a3)
        def processed = node("processed", projectA)
        processed.dependenciesProcessed()
        def a1 = node("a1", projectA, a2, processed)

        when:
        def result = compute([a1]) { it != a2 }

        then:
        result.nodes as List == [a1]
        dependencies(result, a1) == [a2, processed]
    }

    def "resolves a dependency owned by another project in a job of that project, once"() {
        def b1 = node("b1", projectB)
        def shared = new Container("shared", b1)
        def a1 = node("a1", projectA, owned(projectB, shared))
        def c1 = node("c1", projectC, owned(projectB, shared))

        when:
        def result = compute([a1, c1])

        then:
        dependencies(result, a1) == [b1]
        dependencies(result, c1) == [b1]
        resolvedObjects[shared] == 1
        result.nodes as List == [a1, c1, b1]
        jobsPerRound == [["a", "c"], ["b"]]
    }

    def "resolves a dependency owned by another project for the task of the first node that uses it, in project order"() {
        def b1 = node("b1", projectB)
        def seenTasks = []
        def shared = new Container("shared", b1) {
            @Override
            void visitDependencies(TaskDependencyResolveContext context) {
                seenTasks << context.task
                super.visitDependencies(context)
            }
        }
        def c1 = task("c1", projectC, owned(projectB, shared))
        def a1 = task("a1", projectA, owned(projectB, shared))

        when:
        def result = compute([c1, a1])

        then:
        dependencies(result, a1) == [b1]
        dependencies(result, c1) == [b1]
        seenTasks == [a1.task]
    }

    def "a dependency owned by the own project is resolved inline"() {
        def a2 = node("a2", projectA)
        def a1 = node("a1", projectA, owned(projectA, new Container("own", a2)))

        when:
        def result = compute([a1])

        then:
        dependencies(result, a1) == [a2]
        jobsPerRound == [["a"]]
    }

    def "resolves a dependency that only the coordinator may resolve between rounds, for the task of the walk"() {
        def b1 = node("b1", projectB)
        Task seenTask = null
        def lookup = new Container("lookup", b1) {
            @Override
            void visitDependencies(TaskDependencyResolveContext context) {
                assert !ProjectConfinement.isInJob()
                seenTask = context.task
                super.visitDependencies(context)
            }
        }
        def a1 = node("a1", projectA, fromCoordinator(lookup))

        when:
        def result = compute([a1])

        then:
        dependencies(result, a1) == [b1]
        seenTask == null
        jobsPerRound == [["a"], ["b"]]
    }

    def "expands nested placeholders in order"() {
        def c1 = node("c1", projectC)
        def b1 = node("b1", projectB)
        def b2 = node("b2", projectB)
        def inC = new Container("in c", c1)
        def inB = new Container("in b", b1, owned(projectC, inC), b2)
        def a0 = node("a0", projectA)
        def a1 = node("a1", projectA, a0, owned(projectB, inB))

        when:
        def result = compute([a1])

        then:
        dependencies(result, a1) == [a0, b1, c1, b2]
    }

    def "expands cyclic placeholders"() {
        def b1 = node("b1", projectB)
        def c1 = node("c1", projectC)
        def inB = new Container("in b", b1)
        def inC = new Container("in c", c1)
        inB.add(owned(projectC, inC))
        inC.add(owned(projectB, inB))
        def a1 = node("a1", projectA, owned(projectB, inB))

        when:
        def result = compute([a1])

        then:
        dependencies(result, a1) == [b1, c1]
        resolvedObjects[inB] == 1
        resolvedObjects[inC] == 1
    }

    def "a failing job stops at its first failure, the other jobs of the round complete, and no further round starts"() {
        def failure = new RuntimeException("broken")
        def afterFailure = new Container("after failure")
        def a1 = node("a1", projectA, new Container("broken", failure))
        def a2 = node("a2", projectA, afterFailure)
        def b2Local = new Container("b2 local")
        def b2 = node("b2", projectB, b2Local)
        def inC = new Container("in c")
        def b1 = node("b1", projectB, b2, owned(projectC, inC))

        when:
        compute([a1, a2, b1])

        then:
        def e = thrown(RuntimeException)
        e.is(failure)
        resolvedObjects[afterFailure] == null
        // The job of :b continues with its own successors, but the placeholder of :c waits for a round that never starts
        resolvedObjects[b2Local] == 1
        resolvedObjects[inC] == null
        jobsPerRound == [["a", "b"]]
    }

    def "throws the failure of the first job in project path order, whatever the order in which jobs complete"() {
        def failureOfA = new RuntimeException("a")
        def failureOfC = new RuntimeException("c")
        def a1 = task("a1", projectA, new Container("broken a", failureOfA))
        def c1 = task("c1", projectC, new Container("broken c", failureOfC))

        when:
        compute([c1, node("b1", projectB), a1], { true }, reverseCompletion)

        then:
        def e = thrown(TaskDependencyResolveException)
        e.message == "Could not determine the dependencies of ${a1.task}."
        e.cause.is(failureOfA)

        where:
        reverseCompletion << [false, true]
    }

    def "a failure of the coordinator ends the phase before the next round"() {
        def failure = new RuntimeException("broken")
        def a1 = node("a1", projectA)
        def free = node("free", null, new Container("broken", failure))

        when:
        compute([free, a1])

        then:
        def e = thrown(RuntimeException)
        e.is(failure)
        jobsPerRound == []
    }

    def "a failed dependency owned by another project is wrapped with the task of the first node that uses it"() {
        def failure = new RuntimeException("broken")
        def broken = new Container("broken", failure)
        def c1 = task("c1", projectC, owned(projectB, broken))
        def a1 = task("a1", projectA, owned(projectB, broken))

        when:
        compute([c1, a1])

        then:
        def e = thrown(TaskDependencyResolveException)
        e.message == "Could not determine the dependencies of ${a1.task}."
        e.cause.is(failure)
        resolvedObjects[broken] == 1
        jobsPerRound == [["a", "c"], ["b"]]
    }

    def "applying a node that was not computed fails"() {
        def a1 = node("a1", projectA)
        def other = node("other", projectA)

        when:
        def result = compute([a1])
        result.applyTo(other)

        then:
        def e = thrown(IllegalStateException)
        e.message.contains("other")
    }

    def "a container reached only through ordering is resolved but its nodes are not traversed"() {
        def b1 = node("b1", projectB)
        def b2 = node("b2", projectB, b1)
        def a1 = orderingNode("a1", projectA, [], [owned(projectB, new Container("must", b2))])

        when:
        def result = compute([a1])

        then:
        result.getRelationships(a1).mustRunAfter as List == [b2]
        // b2 is only an ordering target, its relationships are not needed
        result.nodes as List == [a1]
    }

    def "a container reached through ordering and through a dependency is traversed"() {
        def b1 = node("b1", projectB)
        def b2 = node("b2", projectB, b1)
        def container = new Container("both", b2)
        def a1 = orderingNode("a1", projectA, [], [owned(projectB, container)])
        def a2 = node("a2", projectA, owned(projectB, container))

        when:
        def result = compute([a1, a2])

        then:
        resolvedObjects[container] == 1
        result.getRelationships(a1).mustRunAfter as List == [b2]
        dependencies(result, a2) == [b2]
        result.nodes.containsAll([b1, b2])
    }

    def "a finalizer owned by another project is traversed"() {
        def b1 = node("b1", projectB)
        def a1 = orderingNode("a1", projectA, [b1], [])

        when:
        def result = compute([a1])

        then:
        result.getRelationships(a1).finalizedBy as List == [b1]
        result.nodes as List == [a1, b1]
    }

    def "nodes without an owner are resolved by the coordinator"() {
        def a1 = node("a1", projectA)
        def free = node("free", null, a1)

        when:
        def result = compute([free])

        then:
        dependencies(result, free) == [a1]
        jobsPerRound == [["a"]]
    }

    def "the result does not depend on the order in which jobs complete"() {
        def build = { ->
            def nodes = []
            def shared = []
            [projectA, projectB, projectC].each { p ->
                def leaf = node("leaf", p)
                shared << new Container("shared of ${p.name}", leaf)
            }
            [projectA, projectB, projectC].eachWithIndex { p, i ->
                def deps = shared.withIndex().collect { c, j -> owned([projectA, projectB, projectC][j], c) }
                nodes << node("n$i", p, *deps.reverse())
            }
            nodes
        }

        when:
        def first = describe(compute(build(), { true }, true))
        def second = describe(compute(build(), { true }, false))

        then:
        first == second
    }

    def "the coordinator defers a dependency owned by a project, so that it is resolved once"() {
        def b1 = node("b1", projectB)
        def shared = new Container("shared", b1)
        def coordinatorNode = node("coordinator", null, owned(projectB, shared))
        def a1 = node("a1", projectA, owned(projectB, shared))

        when:
        def result = compute([coordinatorNode, a1])

        then:
        dependencies(result, coordinatorNode) == [b1]
        dependencies(result, a1) == [b1]
        resolvedObjects[shared] == 1
    }

    def "the coordinator resolves a dependency that only the coordinator may resolve inline"() {
        def b1 = node("b1", projectB)
        def lookup = new Container("lookup", b1)
        def coordinatorNode = node("coordinator", null, fromCoordinator(lookup))

        when:
        def result = compute([coordinatorNode])

        then:
        dependencies(result, coordinatorNode) == [b1]
        jobsPerRound == [["b"]]
    }

    def "runs jobs of different projects on several threads"() {
        def a1 = node("a1", projectA)
        def b1 = node("b1", projectB)
        def c1 = node("c1", projectC)

        when:
        compute([a1, b1, c1])

        then:
        !jobThreads.isEmpty()
        ProjectConfinement.current() == null
    }

    def "leaves no confinement state behind when a job fails fatally"() {
        def a1 = node("a1", projectA, new Container("fatal", new OutOfMemoryError("fatal")))

        when:
        compute([a1])

        then:
        thrown(OutOfMemoryError)
        ProjectConfinement.current() == null
        !ProjectConfinement.isAnyPhaseActive()
    }

    // region Helpers

    private ParallelRelationshipResolver.ComputedRelationships compute(List<Node> entryNodes, Predicate<Node> filter = { true }, boolean reverseCompletion = false) {
        def resolver = new ParallelRelationshipResolver(
            dependencyResolver,
            Path.ROOT,
            { Path path -> projectStates.get(path) },
            { projectStates.values() },
            { List<ParallelRelationshipResolver.Job> jobs ->
                rounds++
                jobsPerRound << jobs.collect { it.displayName - "Resolve task graph relationships of project :" }
                def ordered = reverseCompletion ? jobs.reverse() : jobs
                def futures = ordered.collect { job ->
                    pool.submit {
                        jobThreads << Thread.currentThread().name
                        job.run()
                    }
                }
                futures.each {
                    try {
                        it.get()
                    } catch (java.util.concurrent.ExecutionException e) {
                        throw e.cause
                    }
                }
            },
            true
        )
        assert resolver.canRun()
        return resolver.computeRelationships(entryNodes, filter)
    }

    private static List<Node> dependencies(ParallelRelationshipResolver.ComputedRelationships result, Node node) {
        def relationships = result.getRelationships(node)
        assert relationships != null: "no relationships for $node"
        return relationships.dependencies as List
    }

    private static List<String> describe(ParallelRelationshipResolver.ComputedRelationships result) {
        result.nodes.collect { node -> "$node -> ${result.getRelationships(node)?.dependencies}".toString() }
    }

    private TestNode node(String name, @Nullable ProjectInternal owner, Object... dependencies) {
        new TestNode(name, owner, null, dependencies as List, [], [])
    }

    private TestNode task(String name, ProjectInternal owner, Object... dependencies) {
        new TestNode(name, owner, createTask(name, owner), dependencies as List, [], [])
    }

    private TestNode orderingNode(String name, ProjectInternal owner, List<Object> finalizedBy, List<Object> mustRunAfter) {
        new TestNode(name, owner, null, [], finalizedBy, mustRunAfter)
    }

    private static Object owned(ProjectInternal project, Object dependency) {
        return new Owned(project.identityPath, dependency)
    }

    private static Object fromCoordinator(TaskDependencyContainer dependency) {
        return new FromCoordinator(dependency)
    }

    private static void visit(TaskDependencyResolveContext context, Object dependency) {
        if (dependency instanceof Owned) {
            context.addOwnedByProject(dependency.project, dependency.dependency)
        } else if (dependency instanceof FromCoordinator) {
            context.addFromCoordinator(dependency.dependency)
        } else {
            context.add(dependency)
        }
    }

    private static class Owned {
        final Path project
        final Object dependency

        Owned(Path project, Object dependency) {
            this.project = project
            this.dependency = dependency
        }
    }

    private static class FromCoordinator {
        final TaskDependencyContainer dependency

        FromCoordinator(TaskDependencyContainer dependency) {
            this.dependency = dependency
        }
    }

    /**
     * A container that counts how often it is visited, and that throws its failure when visited.
     */
    private class Container implements TaskDependencyContainer {
        final String name
        final List<Object> dependencies = []
        final @Nullable Throwable failure

        Container(String name, Object... dependencies) {
            this.name = name
            this.dependencies.addAll(dependencies)
            this.failure = null
        }

        Container(String name, Throwable failure) {
            this.name = name
            this.failure = failure
        }

        void add(Object dependency) {
            dependencies << dependency
        }

        @Override
        void visitDependencies(TaskDependencyResolveContext context) {
            resolvedObjects.merge(this, 1, Integer::sum)
            if (failure != null) {
                throw failure
            }
            dependencies.each { visit(context, it) }
        }

        @Override
        String toString() {
            return name
        }
    }

    private static class TestNode extends Node {
        final String name
        final @Nullable ProjectInternal owner
        final @Nullable Task task
        final List<Object> dependencies
        final List<Object> finalizedBy
        final List<Object> mustRunAfter

        TestNode(String name, @Nullable ProjectInternal owner, @Nullable Task task, List<Object> dependencies, List<Object> finalizedBy, List<Object> mustRunAfter) {
            this.name = name
            this.owner = owner
            this.task = task
            this.dependencies = dependencies
            this.finalizedBy = finalizedBy
            this.mustRunAfter = mustRunAfter
        }

        @Override
        NodeRelationships computeRelationships(TaskDependencyResolver resolver) {
            return NodeRelationships.ofTask(
                resolve(resolver, dependencies),
                ImmutableSet.of(),
                resolve(resolver, finalizedBy),
                resolve(resolver, mustRunAfter),
                ImmutableSet.of()
            )
        }

        private Set<Node> resolve(TaskDependencyResolver resolver, List<Object> objects) {
            if (objects.isEmpty()) {
                return ImmutableSet.of()
            }
            TaskDependencyContainer container = { TaskDependencyResolveContext context -> objects.each { visit(context, it) } }
            return resolver.resolveDependenciesFor(task, container)
        }

        @Override
        void applyRelationships(NodeRelationships relationships) {
            relationships.dependencies.each { addDependencySuccessor(it) }
        }

        @Override
        ProjectInternal getRelationshipsOwner() {
            return owner
        }

        @Override
        Task getRelationshipsTask() {
            return task
        }

        @Override
        Throwable getNodeFailure() {
            return null
        }

        @Override
        void execute(NodeExecutionContext context) {
        }

        @Override
        void resolveDependencies(TaskDependencyResolver dependencyResolver) {
            throw new UnsupportedOperationException()
        }

        @Override
        String getDisplayName() {
            return owner == null ? name : "${owner.identityPath}:$name"
        }
    }

    // endregion
}
