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

package org.gradle.api.internal.tasks;

import org.gradle.api.DefaultTask;
import org.gradle.api.Task;
import org.gradle.api.internal.collections.ElementTypeAdapter;
import org.gradle.internal.Cast;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Optional;

/**
 * Maps between a task type with eager properties and its lazy counterpart.
 *
 * <p>Each task has one object that runs. The object of the other type is a view that shares the state of that task.</p>
 */
@NullMarked
public final class TaskViews implements ElementTypeAdapter {

    public static final TaskViews INSTANCE = new TaskViews();

    private static final ClassValue<Optional<Class<? extends Task>>> COUNTERPARTS = new ClassValue<Optional<Class<? extends Task>>>() {
        @Override
        protected Optional<Class<? extends Task>> computeValue(Class<?> type) {
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                LazyTaskType lazy = current.getDeclaredAnnotation(LazyTaskType.class);
                if (lazy != null) {
                    return Optional.of(lazy.value());
                }
                EagerTaskType eager = current.getDeclaredAnnotation(EagerTaskType.class);
                if (eager != null) {
                    return Optional.of(eager.value());
                }
            }
            return Optional.empty();
        }
    };

    private TaskViews() {
    }

    /**
     * The type of the view that a task of the given type can have, or null when there is none.
     */
    public static @Nullable Class<? extends Task> viewTypeOf(Class<?> taskType) {
        return COUNTERPARTS.get(taskType).orElse(null);
    }

    /**
     * The type to create when the given type is registered.
     * A subclass of an eager type is created as is.
     */
    public static Class<? extends Task> implementationTypeOf(Class<? extends Task> registeredType) {
        LazyTaskType lazy = registeredType.getDeclaredAnnotation(LazyTaskType.class);
        return lazy == null ? registeredType : lazy.value();
    }

    /**
     * Whether a view of the given type holds the state of its task.
     */
    public static boolean isStateHolder(Class<?> viewType) {
        return viewType.isAnnotationPresent(EagerTaskType.class);
    }

    public static <T> T viewAs(Task task, Class<T> type) {
        T view = INSTANCE.adapt(type, task);
        if (view == null) {
            throw new IllegalArgumentException(String.format("%s cannot be viewed as %s.", task, type.getName()));
        }
        return view;
    }

    /**
     * The task object that runs.
     */
    public static Task unwrap(Task task) {
        return task instanceof DefaultTask && ((DefaultTask) task).hasViewedTask() ? ((DefaultTask) task).unwrapView() : task;
    }

    /**
     * The task in the type it was registered with, the same object that the task container gives out.
     */
    public static Task asRegistered(Task task) {
        Task running = unwrap(task);
        return running instanceof DefaultTask && ((DefaultTask) running).shouldGiveOutView() ? ((DefaultTask) running).counterpartView() : running;
    }

    @Override
    public boolean isCompatible(Class<?> requestedType, Class<?> elementType) {
        if (requestedType.isAssignableFrom(elementType)) {
            return true;
        }
        Class<?> viewType = viewTypeOf(elementType);
        return viewType != null && requestedType.isAssignableFrom(viewType);
    }

    @Override
    public <T> @Nullable T adapt(Class<T> requestedType, @Nullable Object element) {
        if (requestedType.isInstance(element)) {
            return requestedType.cast(element);
        }
        if (!(element instanceof DefaultTask)) {
            return null;
        }
        Task task = unwrap((DefaultTask) element);
        if (requestedType.isInstance(task)) {
            return requestedType.cast(task);
        }
        return isCompatible(requestedType, task.getClass()) ? Cast.uncheckedCast(((DefaultTask) task).counterpartView()) : null;
    }
}
