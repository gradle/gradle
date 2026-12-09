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

package org.gradle.api.internal.provider;

import com.google.common.collect.ImmutableList;
import org.gradle.api.internal.tasks.TaskDependencyResolveContext;
import org.gradle.internal.DisplayName;
import org.gradle.internal.state.Managed;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Reports where the value of a provider comes from when it is missing, for the providers that were left out
 * when calculating its execution time value, such as the properties a value is passed through.
 */
public class MissingValuePathProvider<T> extends AbstractMinimalProvider<T> {
    private final ProviderInternal<T> provider;
    private final List<DisplayName> path;

    private MissingValuePathProvider(ProviderInternal<T> provider, List<DisplayName> path) {
        this.provider = provider;
        this.path = path;
    }

    /**
     * Returns a provider with the value of the given one, which adds the given path in front of the path to the origin of a missing value.
     */
    public static <T> ProviderInternal<T> withPath(ProviderInternal<T> provider, List<DisplayName> path) {
        if (path.isEmpty()) {
            return provider;
        }
        if (provider instanceof MissingValuePathProvider) {
            MissingValuePathProvider<T> pathProvider = (MissingValuePathProvider<T>) provider;
            return new MissingValuePathProvider<>(pathProvider.provider, ImmutableList.<DisplayName>builder().addAll(path).addAll(pathProvider.path).build());
        }
        return new MissingValuePathProvider<>(provider, ImmutableList.copyOf(path));
    }

    public ProviderInternal<T> getProvider() {
        return provider;
    }

    public List<DisplayName> getPath() {
        return path;
    }

    @Nullable
    @Override
    public Class<T> getType() {
        return provider.getType();
    }

    @Override
    public ValueProducer getProducer() {
        return provider.getProducer();
    }

    @Override
    public void visitDependencies(TaskDependencyResolveContext context) {
        provider.visitDependencies(context);
    }

    @Override
    public boolean calculatePresence(ValueConsumer consumer) {
        return provider.calculatePresence(consumer);
    }

    @Override
    public ProviderInternal<T> asSupplier(DisplayName owner, Class<? super T> targetType, ValueSanitizer<? super T> sanitizer) {
        return withPath(provider.asSupplier(owner, targetType, sanitizer), path);
    }

    @Override
    public ProviderInternal<T> withFinalValue(ValueConsumer consumer) {
        return withPath(provider.withFinalValue(consumer), path);
    }

    @Override
    public boolean isImmutable() {
        // An immutable provider, like a build service, is passed as is when isolated instead of being unpacked to its value
        return provider instanceof Managed && ((Managed) provider).isImmutable();
    }

    @Override
    public Object unpackState() {
        if (provider instanceof Managed) {
            return ((Managed) provider).unpackState();
        }
        return super.unpackState();
    }

    @Override
    protected Value<? extends T> calculateOwnValue(ValueConsumer consumer) {
        Value<? extends T> value = provider.calculateValue(consumer);
        if (!value.isMissing()) {
            return value;
        }
        return Value.missing(prependPathTo(value.getPathToOrigin()));
    }

    @Override
    public ExecutionTimeValue<? extends T> calculateExecutionTimeValue() {
        ExecutionTimeValue<? extends T> value = provider.calculateExecutionTimeValue();
        if (value.isMissing()) {
            return ExecutionTimeValue.missing(prependPathTo(value.getPathToOrigin()));
        }
        if (value.isChangingValue()) {
            return ExecutionTimeValue.changingValue(withPath(value.getChangingValue(), path));
        }
        return value;
    }

    private List<DisplayName> prependPathTo(List<DisplayName> pathToOrigin) {
        return ImmutableList.<DisplayName>builderWithExpectedSize(path.size() + pathToOrigin.size()).addAll(path).addAll(pathToOrigin).build();
    }

    @Override
    protected String toStringNoReentrance() {
        return provider.toString();
    }
}
