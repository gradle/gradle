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

package org.gradle.api.internal.tasks.properties;

import org.gradle.api.Task;
import org.gradle.api.internal.GeneratedSubclasses;
import org.gradle.api.internal.project.ProjectInternal;
import org.gradle.api.internal.provider.PropertyInternal;
import org.gradle.api.internal.tasks.properties.annotations.AbstractOutputPropertyAnnotationHandler;
import org.gradle.api.plugins.ExtensionAware;
import org.gradle.api.tasks.TaskParameters;
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.gradle.internal.properties.annotations.LazyPropertyPathResolver;
import org.gradle.internal.reflect.PropertyAccessorType;
import org.gradle.internal.state.ModelObject;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * The entry point for a parameters object that a plugin creates after the task, such as the lazy form of a task extension.
 *
 * <p>The parameters object of a task and the objects in it get the producer of their outputs when the task is created.
 * An object that a plugin adds later misses that step, so it gets it here.</p>
 */
public final class LateTaskParameters {

    private LateTaskParameters() {
    }

    /**
     * Adds {@code parameters} under {@code name} to the parameters object of {@code task}, and makes the task the producer
     * of the outputs that the getters of {@code eagerView} declare with a {@link BackedByLazyProperty} path.
     *
     * @return false, and nothing is changed, when the task has no parameters object
     */
    public static <T> boolean add(Task task, String name, Class<T> publicType, T parameters, Object eagerView) {
        TaskParameters taskParameters = parametersOf(task);
        if (taskParameters == null) {
            return false;
        }
        ((ExtensionAware) taskParameters).getExtensions().add(publicType, name, parameters);
        attachOutputs(task, eagerView);
        return true;
    }

    @Nullable
    private static TaskParameters parametersOf(Task task) {
        Method getter;
        try {
            getter = task.getClass().getMethod("getParameters");
        } catch (NoSuchMethodException e) {
            return null;
        }
        if (!TaskParameters.class.isAssignableFrom(getter.getReturnType()) || Modifier.isStatic(getter.getModifiers())) {
            return null;
        }
        try {
            return (TaskParameters) getter.invoke(task);
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException("Could not read the parameters of " + task, e);
        }
    }

    private static void attachOutputs(Task task, Object eagerView) {
        Iterable<AbstractOutputPropertyAnnotationHandler> outputHandlers = ((ProjectInternal) task.getProject()).getServices().getAll(AbstractOutputPropertyAnnotationHandler.class);
        for (Method method : GeneratedSubclasses.unpackType(eagerView).getMethods()) {
            PropertyAccessorType accessorType = PropertyAccessorType.of(method);
            BackedByLazyProperty backedBy = method.getAnnotation(BackedByLazyProperty.class);
            if (accessorType == null || backedBy == null || !isOutput(method, outputHandlers)) {
                continue;
            }
            Object property = LazyPropertyPathResolver.resolve(eagerView, accessorType.propertyNameFor(method), backedBy.value());
            if (property instanceof PropertyInternal) {
                ((PropertyInternal<?>) property).attachProducer((ModelObject) task);
            }
        }
    }

    private static boolean isOutput(Method getter, Iterable<AbstractOutputPropertyAnnotationHandler> outputHandlers) {
        for (AbstractOutputPropertyAnnotationHandler handler : outputHandlers) {
            if (getter.isAnnotationPresent(handler.getAnnotationType())) {
                return true;
            }
        }
        return false;
    }
}
