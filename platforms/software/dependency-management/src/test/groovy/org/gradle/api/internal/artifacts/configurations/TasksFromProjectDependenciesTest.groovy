/*
 * Copyright 2014 the original author or authors.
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


package org.gradle.api.internal.artifacts.configurations

import org.gradle.api.Task
import org.gradle.api.internal.TaskInternal
import org.gradle.api.internal.artifacts.dependencies.ProjectDependencyInternal
import org.gradle.api.internal.file.TestFiles
import org.gradle.api.internal.project.ProjectIdentity
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.internal.project.ProjectState
import org.gradle.api.internal.project.ProjectStateRegistry
import org.gradle.api.internal.tasks.TaskContainerInternal
import org.gradle.api.internal.tasks.TaskDependencyContainer
import org.gradle.api.internal.tasks.TaskDependencyResolveContext
import org.gradle.test.fixtures.AbstractProjectBuilderSpec
import org.gradle.util.Path

/**
 * Tests {@link TasksFromProjectDependencies}
 */
class TasksFromProjectDependenciesTest extends AbstractProjectBuilderSpec {

    def project1State = Mock(ProjectState)
    def project2State = Mock(ProjectState)
    def project1 = Mock(ProjectInternal)
    def project2 = Mock(ProjectInternal)
    def projectPath1 = Path.path(":project1")
    def projectPath2 = Path.path(":project2")
    def projectId1 = ProjectIdentity.forSubproject(Path.ROOT, projectPath1)
    def projectId2 = ProjectIdentity.forSubproject(Path.ROOT, projectPath2)
    def projectDep1 = Mock(ProjectDependencyInternal) { getTargetProjectIdentity() >> projectId1 }
    def projectDep2 = Mock(ProjectDependencyInternal) { getTargetProjectIdentity() >> projectId2 }
    def tasks1 = Mock(TaskContainerInternal)
    def tasks2 = Mock(TaskContainerInternal)
    ProjectStateRegistry projectStateRegistry

    def setup() {
        _ * project1.tasks >> tasks1
        _ * project2.tasks >> tasks2
        _ * project1State.getMutableModel() >> project1
        _ * project2State.getMutableModel() >> project2
        projectStateRegistry = Mock(ProjectStateRegistry) {
            stateFor(projectPath1) >> project1State
            stateFor(projectPath2) >> project2State
        }
    }

    def "provides tasks from project dependencies"() {
        def tasks = new TasksFromProjectDependencies("buildNeeded", () -> [projectDep1, projectDep2] as Set, TestFiles.taskDependencyFactory(), projectStateRegistry)
        def task = Mock(TaskInternal)
        def context = new RecordingContext()

        when:
        tasks.visitDependencies(context)

        then:
        1 * project1State.ensureConfigured()
        1 * tasks1.findByName("buildNeeded") >> task
        1 * project2State.ensureConfigured()
        1 * tasks2.findByName("buildNeeded") >> null
        context.added == [task]
    }

    def "does not add the task whose dependencies are visited"() {
        def tasks = new TasksFromProjectDependencies("buildNeeded", () -> [projectDep1] as Set, TestFiles.taskDependencyFactory(), projectStateRegistry)
        def task = Mock(TaskInternal)
        def context = new RecordingContext(task)

        when:
        tasks.visitDependencies(context)

        then:
        1 * tasks1.findByName("buildNeeded") >> task
        context.added.isEmpty()
    }

    def "leaves the lookup to the coordinator when the context defers it"() {
        def tasks = new TasksFromProjectDependencies("buildNeeded", () -> [projectDep1, projectDep2] as Set, TestFiles.taskDependencyFactory(), projectStateRegistry)
        def task = Mock(TaskInternal)
        def deferring = new DeferringContext()

        when:
        tasks.visitDependencies(deferring)

        then:
        0 * project1State._
        0 * project2State._
        deferring.added.isEmpty()
        deferring.deferred.size() == 1

        when:
        def coordinator = new RecordingContext()
        deferring.deferred[0].visitDependencies(coordinator)

        then:
        1 * tasks1.findByName("buildNeeded") >> task
        1 * tasks2.findByName("buildNeeded") >> null
        coordinator.added == [task]
    }

    static class RecordingContext implements TaskDependencyResolveContext {
        final Task task
        final List<Object> added = []

        RecordingContext(Task task = null) {
            this.task = task
        }

        @Override
        void add(Object dependency) {
            added << dependency
        }

        @Override
        void visitFailure(Throwable failure) {
            throw failure
        }

        @Override
        Task getTask() {
            return task
        }
    }

    static class DeferringContext extends RecordingContext {
        final List<TaskDependencyContainer> deferred = []

        @Override
        void addFromCoordinator(TaskDependencyContainer dependencies) {
            deferred << dependencies
        }
    }
}
