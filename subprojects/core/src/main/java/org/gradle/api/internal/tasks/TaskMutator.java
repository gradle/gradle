/*
 * Copyright 2012 the original author or authors.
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

package org.gradle.api.internal.tasks;

import groovy.util.ObservableList;
import org.gradle.api.internal.TaskInternal;
import org.gradle.internal.work.ProjectConfinement;

import java.beans.PropertyChangeEvent;
import java.util.concurrent.Callable;

import static org.gradle.internal.UncheckedException.uncheckedCall;

public class TaskMutator {
    private final TaskInternal task;

    public TaskMutator(TaskInternal task) {
        this.task = task;
    }

    public void mutate(String method, Runnable action) {
        assertMutable(method);
        action.run();
    }

    public <T> T mutate(String method, Callable<T> action) {
        assertMutable(method);
        return uncheckedCall(action);
    }

    private void assertMutable(String method) {
        if (ProjectConfinement.isAnyPhaseActive()) {
            TaskCreationTracker.checkChange(task.getTaskIdentity(), method);
        }
        if (!task.getState().isConfigurable()) {
            throw new IllegalStateException(format(method));
        }
        if (task.getState().isNotifyingLifecycleListeners()) {
            throw new IllegalStateException(formatForLifecycleListener(method));
        }
    }

    public void assertMutable(String listname, PropertyChangeEvent evt) {
        boolean isMutable = task.getState().isConfigurable() && !task.getState().isNotifyingLifecycleListeners();
        if (isMutable && !ProjectConfinement.isAnyPhaseActive()) {
            return;
        }

        String method = null;
        if (evt instanceof ObservableList.ElementEvent) {
            switch (((ObservableList.ElementEvent) evt).getChangeType()) {
                case ADDED:
                    method = String.format("%s.%s", listname, "add()");
                    break;
                case UPDATED:
                    method = String.format("%s.%s", listname, "set(int, Object)");
                    break;
                case REMOVED:
                    method = String.format("%s.%s", listname, "remove()");
                    break;
                case CLEARED:
                    method = String.format("%s.%s", listname, "clear()");
                    break;
                case MULTI_ADD:
                    method = String.format("%s.%s", listname, "addAll()");
                    break;
                case MULTI_REMOVE:
                    method = String.format("%s.%s", listname, "removeAll()");
                    break;
                case NONE:
                default:
                    break;
            }
        }
        if (method == null) {
            return;
        }
        TaskCreationTracker.checkChange(task.getTaskIdentity(), method);
        if (isMutable) {
            return;
        }

        throw new IllegalStateException(task.getState().isConfigurable() ? formatForLifecycleListener(method) : format(method));
    }

    private String format(String method) {
        return String.format("Cannot call %s on %s after task has started execution.", method, task);
    }

    private String formatForLifecycleListener(String method) {
        return String.format("Cannot call %s on %s from a task lifecycle listener. Only the values of task inputs can be changed.", method, task);
    }
}
