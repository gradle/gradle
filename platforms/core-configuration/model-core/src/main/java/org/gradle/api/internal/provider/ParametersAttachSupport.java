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

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileCollection;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.HasMultipleValues;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.internal.Cast;
import org.gradle.internal.UncheckedException;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Moves the values of an eager nested object to the parameters object of its owner.
 *
 * <p>An attach never loses a value: it moves only values that were set explicitly, it does not overwrite
 * a value that is set explicitly on the target, and it leaves a target that can no longer change as it is.
 * Conventions are not moved: the owner sets the type defaults on its parameters object when it is created.</p>
 */
public final class ParametersAttachSupport {

    private ParametersAttachSupport() {
    }

    /**
     * Whether a value was set on the lazy property, not only a convention.
     * A file collection counts as set when it has a source.
     */
    public static boolean hasExplicitValue(Object lazyProperty) {
        if (lazyProperty instanceof AbstractProperty) {
            return ((AbstractProperty<?, ?>) lazyProperty).isExplicit();
        }
        if (lazyProperty instanceof ConfigurableFileCollection) {
            return !((ConfigurableFileCollection) lazyProperty).getFrom().isEmpty();
        }
        return false;
    }

    /**
     * Whether a value can be moved to the lazy property without overwriting a value or failing.
     */
    public static boolean canReceive(Object lazyProperty) {
        if (lazyProperty instanceof AbstractProperty && ((AbstractProperty<?, ?>) lazyProperty).isFinalized()) {
            return false;
        }
        return !hasExplicitValue(lazyProperty);
    }

    /**
     * Moves the explicit values of {@code from} to {@code to}, through the getters of {@code type},
     * also for the nested parameters objects.
     */
    public static <T> void transferExplicitValues(T from, T to, Class<T> type) {
        if (from == to) {
            return;
        }
        for (Method getter : type.getMethods()) {
            if (!isGetter(getter)) {
                continue;
            }
            Object source = invoke(getter, from);
            Object target = invoke(getter, to);
            if (source == null || target == null) {
                continue;
            }
            Class<?> returnType = getter.getReturnType();
            if (returnType.isAnnotationPresent(ManagedType.class) && !Provider.class.isAssignableFrom(returnType) && !FileCollection.class.isAssignableFrom(returnType)) {
                transferExplicitValues(source, target, Cast.uncheckedNonnullCast(returnType));
            } else if (hasExplicitValue(source) && canReceive(target)) {
                transferValue(source, target);
            }
        }
    }

    private static void transferValue(Object source, Object target) {
        if (target instanceof Property) {
            Cast.<Property<Object>>uncheckedNonnullCast(target).set(Cast.<Provider<Object>>uncheckedNonnullCast(source));
        } else if (target instanceof HasMultipleValues) {
            Cast.<HasMultipleValues<Object>>uncheckedNonnullCast(target).set(Cast.<Provider<Iterable<Object>>>uncheckedNonnullCast(source));
        } else if (target instanceof MapProperty) {
            Cast.<MapProperty<Object, Object>>uncheckedNonnullCast(target).set(Cast.<Provider<java.util.Map<Object, Object>>>uncheckedNonnullCast(source));
        } else if (target instanceof ConfigurableFileCollection) {
            ((ConfigurableFileCollection) target).setFrom(((ConfigurableFileCollection) source).getFrom());
        }
    }

    private static boolean isGetter(Method method) {
        return method.getParameterCount() == 0
            && !Modifier.isStatic(method.getModifiers())
            && method.getName().startsWith("get")
            && method.getReturnType() != void.class
            && method.getDeclaringClass() != Object.class;
    }

    @Nullable
    private static Object invoke(Method getter, Object target) {
        try {
            return getter.invoke(target);
        } catch (InvocationTargetException e) {
            throw UncheckedException.throwAsUncheckedException(e.getCause());
        } catch (IllegalAccessException e) {
            throw UncheckedException.throwAsUncheckedException(e);
        }
    }
}
