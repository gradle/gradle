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

import groovy.lang.Closure;
import org.gradle.api.Action;
import org.gradle.api.Named;
import org.gradle.api.NonExtensible;
import org.gradle.api.Task;
import org.gradle.api.internal.provider.AbstractMinimalProvider;
import org.gradle.api.internal.provider.ProviderInternal;
import org.gradle.api.internal.provider.Providers;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.internal.Cast;
import org.gradle.util.internal.ConfigureUtil;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Provides a registered task as a view of another type. Does not create the task earlier than the wrapped provider does.
 */
@NullMarked
@NonExtensible
public class TaskViewProvider<V extends Task> extends AbstractMinimalProvider<V> implements TaskProvider<V>, Named {

    private final TaskProvider<?> delegate;
    private final Class<V> viewType;

    private TaskViewProvider(TaskProvider<?> delegate, Class<V> viewType) {
        this.delegate = delegate;
        this.viewType = viewType;
    }

    /**
     * Returns the given provider when it already has a value of the requested type.
     */
    public static <V extends Task> TaskProvider<V> of(TaskProvider<?> provider, Class<? super V> requestedType) {
        Class<?> taskType = Providers.internal(provider).getType();
        if (taskType == null || requestedType.isAssignableFrom(taskType)) {
            return Cast.uncheckedNonnullCast(provider);
        }
        Class<V> viewType = Cast.uncheckedNonnullCast(TaskViews.viewTypeOf(taskType));
        return new TaskViewProvider<>(provider, viewType);
    }

    @Override
    public String getName() {
        return delegate.getName();
    }

    @Override
    public Class<V> getType() {
        return viewType;
    }

    @Override
    public void configure(Action<? super V> action) {
        delegate.configure(task -> action.execute(TaskViews.viewAs(task, viewType)));
    }

    // This provider is not decorated, so Groovy would coerce a closure to an Action that does not delegate to the task
    public void configure(Closure<?> configureClosure) {
        configure(ConfigureUtil.<V>configureUsing(configureClosure));
    }

    @Override
    public boolean calculatePresence(ValueConsumer consumer) {
        return delegateInternal().calculatePresence(consumer);
    }

    @Override
    protected Value<? extends V> calculateOwnValue(ValueConsumer consumer) {
        return Value.of(TaskViews.viewAs(delegate.get(), viewType));
    }

    @Override
    public ValueProducer getProducer() {
        return delegateInternal().getProducer();
    }

    @Override
    protected String toStringNoReentrance() {
        return String.format("provider(task '%s', %s)", getName(), viewType);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof TaskViewProvider
            && ((TaskViewProvider<?>) other).delegate.equals(delegate)
            && ((TaskViewProvider<?>) other).viewType == viewType;
    }

    @Override
    public int hashCode() {
        return delegate.hashCode();
    }

    private ProviderInternal<? extends Task> delegateInternal() {
        return Providers.internal(delegate);
    }
}
