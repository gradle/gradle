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

package org.gradle.api.internal.tasks.compile;

import org.gradle.api.tasks.compile.BaseForkOptions;
import org.gradle.api.tasks.compile.BaseForkOptionsParameters;
import org.gradle.api.tasks.compile.CompileOptions;
import org.gradle.api.tasks.compile.CompileOptionsParameters;
import org.gradle.internal.UncheckedException;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Attaches compile options for owners outside the {@code org.gradle.api.tasks.compile} package, such as the Scala compile task.
 *
 * <p>The attach methods are package-private, so they do not become public API. A callback registered by the public
 * classes would make the public package depend on this internal one, which the package cycle check rejects.</p>
 */
@NullMarked
public final class CompileOptionsAttacher {

    private static final Method ATTACH_COMPILE_OPTIONS = declaredMethod(CompileOptions.class, "attachToTask", CompileOptions.class, CompileOptionsParameters.class);
    private static final Method ATTACH_FORK_OPTIONS = declaredMethod(BaseForkOptions.class, "attach", BaseForkOptionsParameters.class);

    private CompileOptionsAttacher() {
    }

    public static void attachToTask(CompileOptions options, CompileOptionsParameters parameters) {
        invoke(ATTACH_COMPILE_OPTIONS, null, options, parameters);
    }

    public static void attach(BaseForkOptions forkOptions, BaseForkOptionsParameters parameters) {
        invoke(ATTACH_FORK_OPTIONS, forkOptions, parameters);
    }

    private static void invoke(Method method, @Nullable Object target, Object... arguments) {
        try {
            method.invoke(target, arguments);
        } catch (IllegalAccessException e) {
            throw UncheckedException.throwAsUncheckedException(e);
        } catch (InvocationTargetException e) {
            throw UncheckedException.unwrapAndRethrow(e);
        }
    }

    private static Method declaredMethod(Class<?> type, String name, Class<?>... parameterTypes) {
        try {
            Method method = type.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return method;
        } catch (NoSuchMethodException e) {
            throw UncheckedException.throwAsUncheckedException(e);
        }
    }
}
