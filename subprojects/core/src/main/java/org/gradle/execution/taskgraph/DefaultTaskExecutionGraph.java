/*
 * Copyright 2010 the original author or authors.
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

package org.gradle.execution.taskgraph;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Iterables;
import groovy.lang.Closure;
import org.gradle.api.Action;
import org.gradle.api.Task;
import org.gradle.api.execution.TaskExecutionAdapter;
import org.gradle.api.execution.TaskExecutionGraph;
import org.gradle.api.execution.TaskExecutionGraphListener;
import org.gradle.api.internal.BuildScopeListenerRegistrationListener;
import org.gradle.api.internal.GradleInternal;
import org.gradle.api.internal.tasks.TaskViews;
import org.gradle.api.tasks.TaskState;
import org.gradle.configuration.internal.ListenerBuildOperationDecorator;
import org.gradle.execution.plan.FinalizedExecutionPlan;
import org.gradle.execution.plan.Node;
import org.gradle.execution.plan.TaskNode;
import org.gradle.internal.Cast;
import org.gradle.internal.InternalListener;
import org.gradle.internal.event.ListenerBroadcast;
import org.gradle.internal.event.ListenerManager;
import org.gradle.internal.lazy.Lazy;
import org.gradle.internal.operations.BuildOperationContext;
import org.gradle.internal.operations.BuildOperationDescriptor;
import org.gradle.internal.operations.BuildOperationRunner;
import org.gradle.internal.operations.RunnableBuildOperation;
import org.gradle.listener.ClosureBackedMethodInvocationDispatch;
import org.gradle.util.Path;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Set;

@SuppressWarnings("deprecation")
@NullMarked
public class DefaultTaskExecutionGraph implements TaskExecutionGraphInternal {

    private static final Logger LOGGER = LoggerFactory.getLogger(DefaultTaskExecutionGraph.class);

    private final GradleInternal gradleInternal;
    private final ListenerBroadcast<TaskExecutionGraphListener> graphListeners;
    private final ListenerBroadcast<TaskExecutionGraphExecutionListener> internalGraphListeners;
    private final ListenerBroadcast<org.gradle.api.execution.TaskExecutionListener> taskListeners;
    private final BuildScopeListenerRegistrationListener buildScopeListenerRegistrationListener;
    private final BuildOperationRunner buildOperationRunner;
    private final ListenerBuildOperationDecorator listenerBuildOperationDecorator;
    private @Nullable FinalizedExecutionPlan executionPlan;
    private volatile TasksSnapshot tasks = TasksSnapshot.EMPTY;
    private boolean hasFiredWhenReady;

    public DefaultTaskExecutionGraph(
        BuildOperationRunner buildOperationRunner,
        ListenerBuildOperationDecorator listenerBuildOperationDecorator,
        GradleInternal gradleInternal,
        ListenerBroadcast<TaskExecutionGraphListener> graphListeners,
        ListenerBroadcast<TaskExecutionGraphExecutionListener> internalGraphListeners,
        ListenerBroadcast<org.gradle.api.execution.TaskExecutionListener> taskListeners,
        BuildScopeListenerRegistrationListener buildScopeListenerRegistrationListener
    ) {
        this.buildOperationRunner = buildOperationRunner;
        this.listenerBuildOperationDecorator = listenerBuildOperationDecorator;
        this.gradleInternal = gradleInternal;
        this.graphListeners = graphListeners;
        this.internalGraphListeners = internalGraphListeners;
        this.taskListeners = taskListeners;
        this.buildScopeListenerRegistrationListener = buildScopeListenerRegistrationListener;
    }

    @Override
    public void populate(FinalizedExecutionPlan plan) {
        // TODO: Only store the execution plan for as long as we are executing whenReady
        //  callbacks. We do not own the execution plan and should not store long-lived
        //  references to it.
        executionPlan = plan;
        // Take a snapshot of all tasks, so they remain queryable after the plan is discarded
        // at the end of execution.
        // TODO: Deprecate querying the plan outside of a whenReady callback so we can avoid
        // retaining this snapshot.
        tasks = new TasksSnapshot(ImmutableSet.copyOf(executionPlan.getContents().getTasks()));
        if (!hasFiredWhenReady) {
            fireWhenReady();
            hasFiredWhenReady = true;
        } else if (!graphListeners.isEmpty()) {
            LOGGER.info("Ignoring listeners of task graph ready event, as this build ({}) has already executed work.", gradleInternal.getIdentityPath());
        }
    }

    @Override
    public void depopulate() {
        executionPlan = null;
    }

    @Override
    public void addTaskExecutionGraphListener(TaskExecutionGraphListener listener) {
        graphListeners.add(
            decorateListener("TaskExecutionGraph.addTaskExecutionGraphListener", listener)
        );
    }

    private TaskExecutionGraphListener decorateListener(String registrationPoint, TaskExecutionGraphListener listener) {
        return listenerBuildOperationDecorator.decorate(
            registrationPoint,
            TaskExecutionGraphListener.class,
            listener
        );
    }

    @Override
    public void removeTaskExecutionGraphListener(TaskExecutionGraphListener listener) {
        graphListeners.remove(listener);
    }

    @Override
    public void whenReady(final Closure closure) {
        graphListeners.add(
            new ClosureBackedMethodInvocationDispatch(
                "graphPopulated",
                listenerBuildOperationDecorator.decorate(
                    "TaskExecutionGraph.whenReady",
                    Cast.<Closure<?>>uncheckedCast(closure)
                )
            )
        );
    }

    @Override
    public void whenReady(final Action<TaskExecutionGraph> action) {
        graphListeners.add(
            decorateListener("TaskExecutionGraph.whenReady", action::execute)
        );
    }

    @Override
    public void addExecutionListener(TaskExecutionGraphExecutionListener listener) {
        internalGraphListeners.add(listener);
    }

    @Override
    public void removeExecutionListener(TaskExecutionGraphExecutionListener listener) {
        internalGraphListeners.remove(listener);
    }

    @Override
    public TaskExecutionGraphExecutionListener getGraphExecutionListeners() {
        return internalGraphListeners.getSource();
    }

    @Override
    public void addTaskExecutionListener(org.gradle.api.execution.TaskExecutionListener listener) {
        notifyListenerRegistration("TaskExecutionGraph.addTaskExecutionListener", listener);
        taskListeners.add(listener);
    }

    @Override
    public void removeTaskExecutionListener(org.gradle.api.execution.TaskExecutionListener listener) {
        taskListeners.remove(listener);
    }

    @Override
    public void beforeTask(final Closure closure) {
        notifyListenerRegistration("TaskExecutionGraph.beforeTask", closure);
        taskListeners.add(new ClosureBackedMethodInvocationDispatch("beforeExecute", closure));
    }

    @Override
    public void beforeTask(final Action<Task> action) {
        notifyListenerRegistration("TaskExecutionGraph.beforeTask", action);
        taskListeners.add(new TaskExecutionAdapter() {
            @Override
            public void beforeExecute(Task task) {
                action.execute(task);
            }
        });
    }

    @Override
    public void afterTask(final Closure closure) {
        notifyListenerRegistration("TaskExecutionGraph.afterTask", closure);
        taskListeners.add(new ClosureBackedMethodInvocationDispatch("afterExecute", closure));
    }

    @Override
    public void afterTask(final Action<Task> action) {
        notifyListenerRegistration("TaskExecutionGraph.afterTask", action);
        taskListeners.add(new TaskExecutionAdapter() {
            @Override
            public void afterExecute(Task task, TaskState state) {
                action.execute(task);
            }
        });
    }

    private void notifyListenerRegistration(String registrationPoint, Object listener) {
        if (listener instanceof InternalListener) {
            return;
        }
        buildScopeListenerRegistrationListener.onBuildScopeListenerRegistration(
            listener,
            registrationPoint,
            this
        );
    }

    @Override
    public boolean hasTask(Task task) {
        // TODO: Deprecate calling this method outside of a whenReady callback
        return tasks.getAllTasks().contains(task);
    }

    @Nullable
    @Override
    public Task findTask(String path) {
        Task task = tasks.findTask(path);
        return task == null ? null : TaskViews.asRegistered(task);
    }

    @Override
    public boolean hasTask(String path) {
        // TODO: Deprecate calling this method outside of a whenReady callback
        return findTask(path) != null;
    }

    @Override
    public List<Task> getAllTasks() {
        // TODO: Deprecate calling this method outside of a whenReady callback
        return tasks.getRegisteredTasks();
    }

    @Override
    public @Nullable FinalizedExecutionPlan getExecutionPlan() {
        return executionPlan;
    }

    @Override
    public Set<Task> getDependencies(Task task) {
        // TODO: Deprecate calling this method outside of a whenReady callback
        if (executionPlan == null) {
            throw new IllegalStateException("Task graph has not been populated yet.");
        }

        Node node = executionPlan.getContents().getNode(task);
        ImmutableSet.Builder<Task> builder = ImmutableSet.builder();
        for (Node dependencyNode : node.getDependencySuccessors()) {
            if (dependencyNode instanceof TaskNode) {
                builder.add(TaskViews.asRegistered(((TaskNode) dependencyNode).getTask()));
            }
        }
        return builder.build();
    }

    @Override
    public void resetState() {
        internalGraphListeners.removeAll();
        graphListeners.removeAll();
        taskListeners.removeAll();
        executionPlan = null;
        tasks = TasksSnapshot.EMPTY;
    }

    @Override
    public org.gradle.api.execution.TaskExecutionListener getLegacyTaskListenerBroadcast() {
        org.gradle.api.execution.TaskExecutionListener source = taskListeners.getSource();
        return new org.gradle.api.execution.TaskExecutionListener() {
            @Override
            public void beforeExecute(Task task) {
                source.beforeExecute(asRegisteredForListeners(task));
            }

            @Override
            public void afterExecute(Task task, TaskState state) {
                source.afterExecute(asRegisteredForListeners(task), state);
            }
        };
    }

    /**
     * Creates no view of the task when there is no listener to give it to.
     */
    private Task asRegisteredForListeners(Task task) {
        // The broadcast always holds one dispatch, the one that forwards to the listener manager
        boolean hasListeners = taskListeners.size() > 1 || gradleInternal.getServices().get(ListenerManager.class).hasListeners(org.gradle.api.execution.TaskExecutionListener.class);
        return hasListeners ? TaskViews.asRegistered(task) : task;
    }

    private void fireWhenReady() {
        // We know that we're running single-threaded here, so we can use coarse grained project locks
        gradleInternal.getOwner().getProjects().withMutableStateOfAllProjects(
            () -> buildOperationRunner.run(
                new NotifyTaskGraphWhenReady(DefaultTaskExecutionGraph.this, graphListeners.getSource(), gradleInternal)
            )
        );
    }

    private static class NotifyTaskGraphWhenReady implements RunnableBuildOperation {

        private final TaskExecutionGraph taskExecutionGraph;
        private final TaskExecutionGraphListener graphListener;
        private final GradleInternal gradleInternal;

        private NotifyTaskGraphWhenReady(TaskExecutionGraph taskExecutionGraph, TaskExecutionGraphListener graphListener, GradleInternal gradleInternal) {
            this.taskExecutionGraph = taskExecutionGraph;
            this.graphListener = graphListener;
            this.gradleInternal = gradleInternal;
        }

        @Override
        public void run(BuildOperationContext context) {
            graphListener.graphPopulated(taskExecutionGraph);
            context.setResult(NotifyTaskGraphWhenReadyBuildOperationType.RESULT);
        }

        @Override
        public BuildOperationDescriptor.Builder description() {
            return BuildOperationDescriptor.displayName("Notify task graph whenReady listeners").owner(gradleInternal.getOwner())
                .progressDisplayName("Running task graph ready listeners")
                .details(
                    new NotifyTaskGraphWhenReadyDetails(
                        gradleInternal.getIdentityPath()
                    )
                );
        }
    }

    private static class NotifyTaskGraphWhenReadyDetails implements NotifyTaskGraphWhenReadyBuildOperationType.Details {

        private final Path buildPath;

        NotifyTaskGraphWhenReadyDetails(Path buildPath) {
            this.buildPath = buildPath;
        }

        @Override
        public String getBuildPath() {
            return buildPath.asString();
        }

    }

    /**
     * The tasks of the most recently populated plan.
     */
    private static final class TasksSnapshot {

        static final TasksSnapshot EMPTY = new TasksSnapshot(ImmutableSet.of());

        private final ImmutableSet<Task> tasks;
        private final Lazy<ImmutableMap<String, Task>> tasksByPath;
        private final Lazy<ImmutableList<Task>> registeredTasks;

        TasksSnapshot(ImmutableSet<Task> tasks) {
            this.tasks = tasks;
            this.registeredTasks = Lazy.locking().of(() -> ImmutableList.copyOf(Iterables.transform(tasks, TaskViews::asRegistered)));
            this.tasksByPath = Lazy.locking().of(() -> {
                ImmutableMap.Builder<String, Task> builder = ImmutableMap.builderWithExpectedSize(tasks.size());
                for (Task task : tasks) {
                    builder.put(task.getPath(), task);
                }
                return builder.build();
            });
        }

        ImmutableSet<Task> getAllTasks() {
            return tasks;
        }

        ImmutableList<Task> getRegisteredTasks() {
            return registeredTasks.get();
        }

        @Nullable Task findTask(String path) {
            return tasksByPath.get().get(path);
        }

    }

}
