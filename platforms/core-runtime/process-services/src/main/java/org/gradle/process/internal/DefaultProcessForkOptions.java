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
package org.gradle.process.internal;

import org.gradle.api.file.Directory;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemLocation;
import org.gradle.api.internal.file.DefaultFileCollectionFactory;
import org.gradle.api.internal.file.DefaultFilePropertyFactory;
import org.gradle.api.internal.file.FileCollectionFactory;
import org.gradle.api.internal.file.FileResolver;
import org.gradle.api.internal.file.collections.DefaultDirectoryFileTreeFactory;
import org.gradle.api.internal.lambdas.SerializableLambdas.SerializableTransformer;
import org.gradle.api.internal.provider.DefaultMapProperty;
import org.gradle.api.internal.provider.DefaultProperty;
import org.gradle.api.internal.provider.MapPropertyInternal;
import org.gradle.api.internal.provider.PropertyHost;
import org.gradle.api.internal.provider.Providers;
import org.gradle.api.internal.tasks.DefaultTaskDependencyFactory;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.util.internal.PatternSets;
import org.gradle.internal.file.PathToFileResolver;
import org.gradle.internal.nativeintegration.services.FileSystems;
import org.gradle.process.ProcessForkOptions;
import org.jspecify.annotations.NullMarked;

import javax.inject.Inject;
import java.io.File;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public class DefaultProcessForkOptions implements ProcessForkOptions {
    protected final PathToFileResolver resolver;
    private final Property<String> executable;
    private final DirectoryProperty workingDir;
    private final MapProperty<String, Object> environment;

    /**
     * Kept for backward compatibility with some external plugins (e.g. KGP). Use {@link #DefaultProcessForkOptions(ObjectFactory, PathToFileResolver)} instead.
     *
     * @deprecated Use {@link #DefaultProcessForkOptions(ObjectFactory, PathToFileResolver)} instead.
     */
    @Deprecated
    public DefaultProcessForkOptions(PathToFileResolver resolver) {
        this(
            resolver,
            new DefaultProperty<>(PropertyHost.NO_OP, String.class),
            SimplePropertyFactory.directoryProperty((FileResolver) resolver),
            SimplePropertyFactory.directoryProperty((FileResolver) resolver),
            new DefaultMapProperty<>(PropertyHost.NO_OP, String.class, Object.class)
        );
    }

    @Inject
    public DefaultProcessForkOptions(ObjectFactory objectFactory, PathToFileResolver resolver) {
        this(
            resolver,
            objectFactory.property(String.class),
            objectFactory.directoryProperty(),
            objectFactory.directoryProperty(),
            objectFactory.mapProperty(String.class, Object.class)
        );
    }

    private DefaultProcessForkOptions(
        PathToFileResolver resolver,
        Property<String> executable,
        DirectoryProperty defaultWorkingDir,
        DirectoryProperty workingDir,
        MapProperty<String, Object> environment
    ) {
        this.resolver = resolver;
        this.executable = executable;
        this.workingDir = workingDir.convention(defaultWorkingDir.fileProvider(Providers.changing(() -> resolver.resolve("."))));
        this.environment = environment.convention(Providers.changing(DefaultProcessForkOptions::currentEnvironment));
    }

    private static Map<String, ?> currentEnvironment() {
        return System.getenv();
    }

    @Override
    public Property<String> getExecutable() {
        return executable;
    }

    @Override
    public void setExecutable(String executable) {
        getExecutable().set(executable);
    }

    @Override
    public void setExecutable(Object executable) {
        executable(executable);
    }

    @Override
    public ProcessForkOptions executable(Object executable) {
        if (executable == null || executable instanceof String) {
            getExecutable().set((String) executable);
        } else if (executable instanceof Provider) {
            getExecutable().set(((Provider<?>) executable).map(String::valueOf));
        } else {
            // Resolved on read, as Gradle 9 did with the stored object
            getExecutable().set(Providers.changing(executable::toString));
        }
        return this;
    }

    @Override
    public DirectoryProperty getWorkingDirectory() {
        return workingDir;
    }

    @Override
    public File getWorkingDir() {
        return getWorkingDirectory().get().getAsFile();
    }

    @Override
    public void setWorkingDir(File dir) {
        // We call resolver to resolve "." in some scopes
        getWorkingDirectory().set(resolver.resolve(dir));
    }

    @Override
    public void setWorkingDir(Object dir) {
        workingDir(dir);
    }

    @Override
    public ProcessForkOptions workingDir(Object dir) {
        if (dir instanceof DirectoryProperty) {
            getWorkingDirectory().set((DirectoryProperty) dir);
        } else if (dir instanceof Directory) {
            getWorkingDirectory().set((Directory) dir);
        } else if (dir instanceof Provider) {
            getWorkingDirectory().fileProvider(((Provider<?>) dir).map((SerializableTransformer<File, Object>) value -> {
                if (value instanceof FileSystemLocation) {
                    return resolver.resolve(((FileSystemLocation) value).getAsFile());
                } else {
                    return resolver.resolve(value);
                }
            }));
        } else {
            getWorkingDirectory().set(resolver.resolve(dir));
        }
        return this;
    }

    @Override
    public MapProperty<String, Object> getEnvironment() {
        return environment;
    }

    protected Map<String, ?> getInheritableEnvironment() {
        return currentEnvironment();
    }

    public Map<String, String> getActualEnvironment() {
        return getActualEnvironment(this);
    }

    public static Map<String, String> getActualEnvironment(ProcessForkOptions forkOptions) {
        Map<String, String> actual = new HashMap<>();
        for (Map.Entry<String, Object> entry : forkOptions.getEnvironment().get().entrySet()) {
            actual.put(entry.getKey(), String.valueOf(entry.getValue()));
        }
        return actual;
    }

    @Override
    public void setEnvironment(Map<String, ?> environmentVariables) {
        Map<String, Object> environment = new LinkedHashMap<>();
        environmentVariables.forEach((name, value) -> environment.put(name, nullAsString(value)));
        getEnvironment().set(environment);
    }

    @Override
    @SuppressWarnings("unchecked")
    public ProcessForkOptions environment(String name, Object value) {
        MapPropertyInternal<String, Object> environment = (MapPropertyInternal<String, Object>) getEnvironment();
        if (value instanceof Provider) {
            environment.insert(name, (Provider<?>) value);
        } else {
            environment.insert(name, nullAsString(value));
        }
        return this;
    }

    /**
     * Gradle 9 kept a {@code null} value, and the process received it as the string {@code "null"}. A map property cannot hold {@code null}.
     */
    private static Object nullAsString(Object value) {
        return value == null ? String.valueOf((Object) null) : value;
    }

    @Override
    public ProcessForkOptions environment(Map<String, ?> environmentVariables) {
        environmentVariables.forEach(this::environment);
        return this;
    }

    @Override
    public ProcessForkOptions copyTo(ProcessForkOptions target) {
        target.setExecutable((Object) getExecutable().getOrNull());
        target.getWorkingDirectory().set(getWorkingDirectory());
        target.setEnvironment(getEnvironment().get());
        return this;
    }

    /**
     * Creates a {@link DirectoryProperty} backed only by a {@link FileResolver}, so that the working directory can be
     * exposed as a lazy property even when no {@link org.gradle.api.model.ObjectFactory} is available (e.g. for the
     * legacy {@code DefaultProcessForkOptions(PathToFileResolver)} constructor).
     */
    @NullMarked
    static class SimplePropertyFactory {
        @SuppressWarnings("deprecation")
        public static DirectoryProperty directoryProperty(FileResolver fileResolver) {
            FileCollectionFactory fileCollectionFactory = new DefaultFileCollectionFactory(
                fileResolver,
                DefaultTaskDependencyFactory.withNoAssociatedProject(),
                new DefaultDirectoryFileTreeFactory(),
                PatternSets.getNonCachingPatternSetFactory(),
                PropertyHost.NO_OP,
                FileSystems.getDefault()
            );
            return new DefaultFilePropertyFactory(
                PropertyHost.NO_OP,
                fileResolver,
                fileCollectionFactory
            ).newDirectoryProperty();
        }
    }
}
