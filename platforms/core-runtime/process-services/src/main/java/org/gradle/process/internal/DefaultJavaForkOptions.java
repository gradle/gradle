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

import org.apache.commons.lang3.StringUtils;
import org.gradle.api.Action;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileCollection;
import org.gradle.api.internal.file.FileCollectionFactory;
import org.gradle.api.internal.provider.CollectionPropertyInternal;
import org.gradle.api.internal.provider.DefaultProvider;
import org.gradle.api.internal.provider.MapPropertyInternal;
import org.gradle.api.internal.provider.Providers;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.internal.deprecation.DeprecationLogger;
import org.gradle.internal.file.PathToFileResolver;
import org.gradle.internal.jvm.Jvm;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.process.JavaDebugOptions;
import org.gradle.process.JavaForkOptions;
import org.gradle.process.internal.JvmDebugSpec.JavaDebugOptionsBackedSpec;
import org.gradle.util.internal.GUtil;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.gradle.process.internal.JvmOptions.FILE_ENCODING_KEY;
import static org.gradle.process.internal.JvmOptions.IMMUTABLE_SYSTEM_PROPERTIES;

public class DefaultJavaForkOptions extends DefaultProcessForkOptions implements JavaForkOptionsInternal {
    private static final String XMS_PREFIX = "-Xms";
    private static final String XMX_PREFIX = "-Xmx";
    private static final String BOOTCLASSPATH_PREFIX = "-Xbootclasspath:";

    private final FileCollectionFactory fileCollectionFactory;
    private final MapProperty<String, Object> systemProperties;
    /**
     * The JVM-wide system properties set by the user, except {@code file.encoding}, which is {@link #defaultCharacterEncoding}.
     */
    private final Map<String, @Nullable Object> immutableSystemProperties = new TreeMap<>();
    private final Property<String> defaultCharacterEncoding;
    private final Property<String> minHeapSize;
    private final Property<String> maxHeapSize;
    private final ListProperty<String> jvmArgs;
    private final ListProperty<CommandLineArgumentProvider> jvmArgumentProviders;
    private final ConfigurableFileCollection bootstrapClasspath;
    private final Property<Boolean> enableAssertions;
    private final JavaDebugOptions debugOptions;

    @Inject
    @SuppressWarnings("this-escape")
    public DefaultJavaForkOptions(
        ObjectFactory objectFactory,
        PathToFileResolver resolver,
        FileCollectionFactory fileCollectionFactory
    ) {
        super(objectFactory, resolver);
        this.fileCollectionFactory = fileCollectionFactory;
        this.systemProperties = objectFactory.mapProperty(String.class, Object.class).convention(Collections.emptyMap());
        this.defaultCharacterEncoding = objectFactory.property(String.class).convention(Charset.defaultCharset().name());
        this.minHeapSize = objectFactory.property(String.class);
        this.maxHeapSize = objectFactory.property(String.class);
        this.jvmArgs = objectFactory.listProperty(String.class).convention(Collections.emptyList());
        this.jvmArgumentProviders = objectFactory.listProperty(CommandLineArgumentProvider.class).convention(Collections.emptyList());
        this.bootstrapClasspath = fileCollectionFactory.configurableFiles("bootstrap classpath");
        this.enableAssertions = objectFactory.property(Boolean.class).convention(false);
        this.debugOptions = objectFactory.newInstance(DefaultJavaDebugOptions.class, objectFactory);
        getEnvironment().convention(Providers.changing(DefaultJavaForkOptions::inheritableEnvironment));
    }

    private static Map<String, ?> inheritableEnvironment() {
        // Filter out any environment variables that should not be inherited.
        return Jvm.getInheritableEnvironmentVariables(System.getenv());
    }

    @Override
    public Provider<List<String>> getAllJvmArgs() {
        return new DefaultProvider<>(() -> toJvmOptions(fileCollectionFactory, true).getAllJvmArgs());
    }

    @Override
    @Deprecated
    public void setAllJvmArgs(List<String> arguments) {
        DeprecationLogger.deprecateMethod(DefaultJavaForkOptions.class, "setAllJvmArgs")
            .withAdvice("Use `jvmArgs()`, `setJvmArgs()`, or `getJvmArgumentProviders()` instead to set JVM arguments.")
            .willBeRemovedInGradle10()
            .withUpgradeGuideSection(9, "set-all-jvm-args")
            .nagUser();
        replaceAllJvmArgs(arguments);
    }

    @Override
    @Deprecated
    public void setAllJvmArgs(Iterable<?> arguments) {
        DeprecationLogger.deprecateMethod(DefaultJavaForkOptions.class, "setAllJvmArgs")
            .withAdvice("Use `jvmArgs()`, `setJvmArgs()`, or `getJvmArgumentProviders()` instead to set JVM arguments.")
            .willBeRemovedInGradle10()
            .withUpgradeGuideSection(9, "set-all-jvm-args")
            .nagUser();
        replaceAllJvmArgs(arguments);
    }

    private void replaceAllJvmArgs(Iterable<?> arguments) {
        systemProperties.empty();
        minHeapSize.set((String) null);
        maxHeapSize.set((String) null);
        jvmArgs.empty();
        enableAssertions.set(false);
        debugOptions.getEnabled().set(false);
        jvmArgs(arguments);
        jvmArgumentProviders.empty();
    }

    @Override
    public ListProperty<String> getJvmArgs() {
        return jvmArgs;
    }

    @Override
    public void setJvmArgs(List<String> arguments) {
        setJvmArgs((Iterable<?>) arguments);
    }

    @Override
    public void setJvmArgs(Iterable<?> arguments) {
        jvmArgs.empty();
        jvmArgs(arguments);
    }

    @Override
    public JavaForkOptions jvmArgs(Iterable<?> arguments) {
        for (Object argument : arguments) {
            addJvmArg(argument.toString());
        }
        checkDebugConfiguration(arguments);
        return this;
    }

    @Override
    public JavaForkOptions jvmArgs(Object... arguments) {
        jvmArgs(Arrays.asList(arguments));
        return this;
    }

    /**
     * Same parsing as {@link JvmOptions#jvmArgs(Iterable)}, at call time as in Gradle 9.
     */
    @SuppressWarnings("unchecked")
    private void addJvmArg(String argument) {
        if (argument.equals("-ea") || argument.equals("-enableassertions")) {
            enableAssertions.set(true);
        } else if (argument.equals("-da") || argument.equals("-disableassertions")) {
            enableAssertions.set(false);
        } else if (argument.startsWith(XMS_PREFIX)) {
            minHeapSize.set(argument.substring(XMS_PREFIX.length()));
        } else if (argument.startsWith(XMX_PREFIX)) {
            maxHeapSize.set(argument.substring(XMX_PREFIX.length()));
        } else if (argument.startsWith(BOOTCLASSPATH_PREFIX)) {
            String[] bootClasspath = StringUtils.split(argument.substring(BOOTCLASSPATH_PREFIX.length()), File.pathSeparatorChar);
            bootstrapClasspath.setFrom((Object[]) bootClasspath);
        } else if (argument.startsWith("-D")) {
            String keyValue = argument.substring(2);
            int equalsIndex = keyValue.indexOf("=");
            if (equalsIndex == -1) {
                systemProperty(keyValue, "");
            } else {
                systemProperty(keyValue.substring(0, equalsIndex), keyValue.substring(equalsIndex + 1));
            }
        } else {
            ((CollectionPropertyInternal<String, ?>) jvmArgs).append(argument);
        }
    }

    @Override
    public ListProperty<CommandLineArgumentProvider> getJvmArgumentProviders() {
        return jvmArgumentProviders;
    }

    @Override
    public MapProperty<String, Object> getSystemProperties() {
        return systemProperties;
    }

    @Override
    public void setSystemProperties(Map<String, ? extends @Nullable Object> properties) {
        Map<String, Object> mutableSystemProperties = new LinkedHashMap<>();
        properties.forEach((name, value) -> {
            if (IMMUTABLE_SYSTEM_PROPERTIES.contains(name)) {
                immutableSystemProperty(name, value);
            } else {
                mutableSystemProperties.put(name, nullAsEmpty(value));
            }
        });
        systemProperties.set(mutableSystemProperties);
    }

    @Override
    public JavaForkOptions systemProperties(Map<String, ? extends @Nullable Object> properties) {
        properties.forEach(this::systemProperty);
        return this;
    }

    @Override
    @SuppressWarnings("unchecked")
    public JavaForkOptions systemProperty(String name, @Nullable Object value) {
        if (IMMUTABLE_SYSTEM_PROPERTIES.contains(name)) {
            immutableSystemProperty(name, value);
        } else {
            ((MapPropertyInternal<String, Object>) systemProperties).insert(name, nullAsEmpty(value));
        }
        return this;
    }

    private void immutableSystemProperty(String name, @Nullable Object value) {
        if (FILE_ENCODING_KEY.equals(name)) {
            Object encoding = nullAsEmpty(value);
            if (encoding instanceof String) {
                defaultCharacterEncoding.set((String) encoding);
            } else {
                defaultCharacterEncoding.set(Providers.changing(encoding::toString));
            }
        } else {
            immutableSystemProperties.put(name, value);
        }
    }

    /**
     * Gradle 9 kept {@code null} and passed {@code -Dname} to the process, as it does for an empty value.
     */
    private static Object nullAsEmpty(@Nullable Object value) {
        return value == null ? "" : value;
    }

    @Override
    public ConfigurableFileCollection getBootstrapClasspath() {
        return bootstrapClasspath;
    }

    @Override
    public void setBootstrapClasspath(FileCollection classpath) {
        bootstrapClasspath.setFrom(classpath);
    }

    @Override
    public JavaForkOptions bootstrapClasspath(Object... classpath) {
        bootstrapClasspath.from(classpath);
        return this;
    }

    @Override
    public Property<String> getMinHeapSize() {
        return minHeapSize;
    }

    @Override
    public void setMinHeapSize(String heapSize) {
        minHeapSize.set(heapSize);
    }

    @Override
    public Property<String> getMaxHeapSize() {
        return maxHeapSize;
    }

    @Override
    public void setMaxHeapSize(String heapSize) {
        maxHeapSize.set(heapSize);
    }

    @Override
    public Property<String> getDefaultCharacterEncoding() {
        return defaultCharacterEncoding;
    }

    @Override
    public void setDefaultCharacterEncoding(String defaultCharacterEncoding) {
        this.defaultCharacterEncoding.set(GUtil.isTrue(defaultCharacterEncoding) ? defaultCharacterEncoding : null);
    }

    @Override
    public Property<Boolean> getEnableAssertions() {
        return enableAssertions;
    }

    @Override
    public void setEnableAssertions(boolean enabled) {
        enableAssertions.set(enabled);
    }

    @Override
    public Property<Boolean> getDebug() {
        return debugOptions.getEnabled();
    }

    @Override
    public void setDebug(boolean enabled) {
        debugOptions.getEnabled().set(enabled);
    }

    @Override
    public JavaDebugOptions getDebugOptions() {
        return debugOptions;
    }

    @Override
    public void debugOptions(Action<JavaDebugOptions> action) {
        action.execute(getDebugOptions());
    }

    @Override
    protected Map<String, ?> getInheritableEnvironment() {
        return inheritableEnvironment();
    }

    @Override
    public JavaForkOptions copyTo(JavaForkOptions target) {
        copyTo(target, jvmArgs.get());
        return this;
    }

    /**
     * Copies these options to the target, with the given JVM arguments in place of {@link #getJvmArgs()}.
     */
    protected void copyTo(JavaForkOptions target, Iterable<?> jvmArguments) {
        super.copyTo(target);
        toJvmOptions(fileCollectionFactory, jvmArguments, false).copyTo(target);
        for (CommandLineArgumentProvider jvmArgumentProvider : jvmArgumentProviders.get()) {
            target.jvmArgs(jvmArgumentProvider.asArguments());
        }
    }

    @Override
    public void checkDebugConfiguration(Iterable<?> arguments) {
        new JvmOptions(fileCollectionFactory, new JavaDebugOptionsBackedSpec(debugOptions)).checkDebugConfiguration(arguments);
    }

    @Override
    public EffectiveJavaForkOptions toEffectiveJavaForkOptions(FileCollectionFactory fileCollectionFactory) {
        return new EffectiveJavaForkOptions(
            getExecutable().getOrNull(),
            getWorkingDirectory().get().getAsFile(),
            getEnvironment().get(),
            toJvmOptions(fileCollectionFactory, true)
        );
    }

    protected JvmOptions toJvmOptions(FileCollectionFactory fileCollectionFactory, boolean withArgumentProviders) {
        return toJvmOptions(fileCollectionFactory, jvmArgs.get(), withArgumentProviders);
    }

    /**
     * Builds the options of Gradle 9 from the properties. The JVM arguments go through the same parsing as in Gradle 9,
     * so a heap size, system property or assertion flag among them wins over the dedicated property.
     */
    protected JvmOptions toJvmOptions(FileCollectionFactory fileCollectionFactory, Iterable<?> jvmArguments, boolean withArgumentProviders) {
        JvmOptions options = new JvmOptions(fileCollectionFactory);
        options.getMutableSystemProperties().putAll(systemProperties.get());
        options.getImmutableSystemProperties().putAll(immutableSystemProperties);
        options.getImmutableSystemProperties().put(FILE_ENCODING_KEY, defaultCharacterEncoding.get());
        options.setMinHeapSize(minHeapSize.getOrNull());
        options.setMaxHeapSize(maxHeapSize.getOrNull());
        options.setBootstrapClasspath(bootstrapClasspath.getFiles());
        options.setEnableAssertions(enableAssertions.get());
        copyDebugOptions(new JavaDebugOptionsBackedSpec(debugOptions), options.getDebugSpec());
        options.jvmArgs(jvmArguments);
        if (withArgumentProviders) {
            for (CommandLineArgumentProvider jvmArgumentProvider : jvmArgumentProviders.get()) {
                options.jvmArgs(jvmArgumentProvider.asArguments());
            }
        }
        return options;
    }

    private static void copyDebugOptions(JvmDebugSpec from, JvmDebugSpec to) {
        to.setEnabled(from.isEnabled());
        to.setHost(from.getHost());
        to.setPort(from.getPort());
        to.setServer(from.isServer());
        to.setSuspend(from.isSuspend());
    }
}
