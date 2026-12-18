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

package org.gradle.process.internal;

import org.gradle.api.internal.provider.CollectionPropertyInternal;
import org.gradle.api.internal.provider.Providers;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Provider;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.util.internal.CollectionUtils;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The argument handling of {@link org.gradle.process.ExecSpec} and {@link org.gradle.process.JavaExecSpec}, as Gradle 9 did it in {@link ProcessArgumentsSpec}.
 */
@NullMarked
final class ExecArguments {

    private ExecArguments() {
    }

    static void add(ListProperty<String> arguments, Object @Nullable [] values) {
        if (values == null) {
            throw new IllegalArgumentException("args == null!");
        }
        add(arguments, Arrays.asList(values));
    }

    /**
     * Gradle 9 stored the objects and called {@code toString()} on them when the arguments were read, usually at execution.
     */
    @SuppressWarnings("unchecked")
    static void add(ListProperty<String> arguments, Iterable<?> values) {
        CollectionPropertyInternal<String, ?> target = (CollectionPropertyInternal<String, ?>) arguments;
        for (Object value : values) {
            if (value == null) {
                throw new IllegalArgumentException("Illegal null value provided in this collection: " + values);
            }
            if (value instanceof String) {
                target.append((String) value);
            } else {
                target.append(Providers.changing(value::toString));
            }
        }
    }

    static void set(ListProperty<String> arguments, Iterable<?> values) {
        arguments.empty();
        add(arguments, values);
    }

    /**
     * The executable, which is {@code null} when not set, followed by the arguments and the arguments of the providers.
     */
    @SuppressWarnings("unchecked")
    static Provider<List<String>> commandLine(Provider<String> executable, Provider<List<String>> arguments, Provider<List<CommandLineArgumentProvider>> argumentProviders) {
        return Providers.changing(() -> {
            List<@Nullable String> commandLine = new ArrayList<>();
            commandLine.add(executable.getOrNull());
            commandLine.addAll(allArguments(arguments, argumentProviders));
            return (List<String>) (List<?>) commandLine;
        });
    }

    static List<String> allArguments(Provider<List<String>> arguments, Provider<List<CommandLineArgumentProvider>> argumentProviders) {
        List<String> allArguments = new ArrayList<>(arguments.get());
        for (CommandLineArgumentProvider argumentProvider : argumentProviders.get()) {
            allArguments.addAll(CollectionUtils.toStringList(argumentProvider.asArguments()));
        }
        return allArguments;
    }
}
