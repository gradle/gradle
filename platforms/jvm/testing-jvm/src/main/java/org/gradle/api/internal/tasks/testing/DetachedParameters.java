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

package org.gradle.api.internal.tasks.testing;

import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.internal.file.BaseDirFileResolver;
import org.gradle.api.internal.file.DefaultFileCollectionFactory;
import org.gradle.api.internal.file.DefaultFilePropertyFactory;
import org.gradle.api.internal.file.FileResolver;
import org.gradle.api.internal.file.collections.DefaultDirectoryFileTreeFactory;
import org.gradle.api.internal.provider.DefaultListProperty;
import org.gradle.api.internal.provider.DefaultMapProperty;
import org.gradle.api.internal.provider.DefaultProperty;
import org.gradle.api.internal.provider.DefaultSetProperty;
import org.gradle.api.internal.provider.PropertyHost;
import org.gradle.api.internal.tasks.DefaultTaskDependencyFactory;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.util.internal.PatternSets;
import org.gradle.internal.Cast;
import org.gradle.internal.nativeintegration.services.FileSystems;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.Map;

/**
 * A parameters object for an eager object that no task attached and that has no services to create one,
 * such as the options of a test framework that a plugin copies.
 */
@NullMarked
public final class DetachedParameters {

    private DetachedParameters() {
    }

    public static <T> T create(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, new Handler(type, null)));
    }

    public static <T> T create(Class<T> type, File baseDir) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, new Handler(type, new BaseDirFileResolver(baseDir.getAbsoluteFile()))));
    }

    private static final class Handler implements InvocationHandler {
        private final Class<?> type;
        @Nullable
        private final FileResolver resolver;
        private final Map<String, Object> values = new HashMap<>();

        Handler(Class<?> type, @Nullable FileResolver resolver) {
            this.type = type;
            this.resolver = resolver;
        }

        @Override
        @Nullable
        public Object invoke(Object proxy, Method method, @Nullable Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                switch (method.getName()) {
                    case "equals":
                        return args != null && proxy == args[0];
                    case "hashCode":
                        return System.identityHashCode(proxy);
                    default:
                        return "detached " + type.getSimpleName();
                }
            }
            if (method.isDefault()) {
                return InvocationHandler.invokeDefault(proxy, method, args);
            }
            Object value = values.get(method.getName());
            if (value == null) {
                value = create(method.getGenericReturnType());
                values.put(method.getName(), value);
            }
            return value;
        }

        private Object create(Type returnType) {
            Class<?> raw = rawType(returnType);
            if (raw == Property.class) {
                return new DefaultProperty<>(PropertyHost.NO_OP, rawType(typeArgument(returnType, 0)));
            }
            if (raw == SetProperty.class) {
                return new DefaultSetProperty<>(PropertyHost.NO_OP, rawType(typeArgument(returnType, 0)));
            }
            if (raw == ListProperty.class) {
                return new DefaultListProperty<>(PropertyHost.NO_OP, rawType(typeArgument(returnType, 0)));
            }
            if (raw == MapProperty.class) {
                return new DefaultMapProperty<>(PropertyHost.NO_OP, rawType(typeArgument(returnType, 0)), rawType(typeArgument(returnType, 1)));
            }
            if (raw == DirectoryProperty.class) {
                return filePropertyFactory().newDirectoryProperty();
            }
            if (raw == RegularFileProperty.class) {
                return filePropertyFactory().newFileProperty();
            }
            if (raw.isInterface() && raw.isAnnotationPresent(ManagedType.class)) {
                return Proxy.newProxyInstance(raw.getClassLoader(), new Class<?>[]{raw}, new Handler(raw, resolver));
            }
            throw new UnsupportedOperationException("Cannot create a detached value of type " + returnType);
        }

        @SuppressWarnings("deprecation")
        private DefaultFilePropertyFactory filePropertyFactory() {
            FileResolver resolver = this.resolver;
            if (resolver == null) {
                throw new UnsupportedOperationException("A detached " + type.getSimpleName() + " has no base directory for its file properties.");
            }
            DefaultFileCollectionFactory fileCollectionFactory = new DefaultFileCollectionFactory(
                resolver,
                DefaultTaskDependencyFactory.withNoAssociatedProject(),
                new DefaultDirectoryFileTreeFactory(),
                PatternSets.getNonCachingPatternSetFactory(),
                PropertyHost.NO_OP,
                FileSystems.getDefault()
            );
            return new DefaultFilePropertyFactory(PropertyHost.NO_OP, resolver, fileCollectionFactory);
        }

        private static Type typeArgument(Type type, int index) {
            return ((ParameterizedType) type).getActualTypeArguments()[index];
        }

        private static Class<Object> rawType(Type type) {
            if (type instanceof ParameterizedType) {
                return Cast.uncheckedNonnullCast(((ParameterizedType) type).getRawType());
            }
            return Cast.uncheckedNonnullCast(type);
        }
    }
}
