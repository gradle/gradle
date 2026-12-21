/*
 * Copyright 2013 the original author or authors.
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

package org.gradle.testing.jacoco.plugins;

import com.google.common.base.Joiner;
import org.apache.commons.lang3.StringUtils;
import org.gradle.api.Incubating;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileSystemLocation;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.internal.provider.Providers;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.model.ReplacedBy;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.LocalState;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.internal.instrumentation.api.annotations.NotToBeReplacedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;
import org.gradle.internal.jacoco.JacocoAgentJar;
import org.gradle.process.JavaForkOptions;
import org.gradle.util.internal.RelativePathUtil;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Extension for tasks that should run with a Jacoco agent to generate coverage execution data.
 * @since 1.6
 */
public abstract class JacocoTaskExtension {

    /**
     * The types of output that the agent can use for execution data.
     * @since 1.6
     */
    public enum Output {
        /**
         * The agent writes execution data to a local file.
         *
         * @since 1.6
         */
        FILE,
        /**
         * The agent listens for TCP connections to serve execution data.
         *
         * @since 1.6
         */
        TCP_SERVER,
        /**
         * The agent connects to a TCP server to send execution data.
         *
         * @since 1.6
         */
        TCP_CLIENT,
        /**
         * The agent does not produce any execution data output.
         *
         * @since 1.6
         */
        NONE;

        /**
         * Gets type in format of agent argument.
         * @since 1.6
         */
        public String getAsArg() {
            return toString().toLowerCase(Locale.US).replaceAll("_", "");
        }
    }

    private final JacocoAgentJar agent;
    private final JavaForkOptions task;
    private final ObjectFactory objectFactory;

    private final RegularFileProperty destinationFile;

    /**
     * Creates a Jacoco task extension.
     *
     * @param objects the object factory
     * @param agent the agent JAR to use for analysis
     * @param task the task we extend
     */
    @Inject
    @SuppressWarnings("this-escape")
    public JacocoTaskExtension(ObjectFactory objects, JacocoAgentJar agent, JavaForkOptions task) {
        this.agent = agent;
        this.task = task;
        this.objectFactory = objects;
        destinationFile = objects.fileProperty();
        getEnabled().convention(true);
        getIncludes().convention(Collections.emptyList());
        getExcludes().convention(Collections.emptyList());
        getExcludeClassLoaders().convention(Collections.emptyList());
        getIncludeNoLocationClasses().convention(false);
        getDumpOnExit().convention(true);
        getOutput().convention(Output.FILE);
        getPort().convention(0);
        getJmx().convention(false);
    }

    /**
     * Whether or not the task should generate execution data. Defaults to {@code true}.
     * @since 1.6
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getEnabled();

    /**
     * Same as {@link #getEnabled()}. Kept so that Kotlin {@code isEnabled = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsEnabled() {
        return getEnabled();
    }

    /**
     * Sets the enabled.
     *
     * @since 1.6
     */
    public void setEnabled(boolean enabled) {
        getEnabled().set(enabled);
    }

    /**
     * The path for the execution data to be written to.
     * @since 1.7
     */
    @Optional
    @OutputFile
    @ReplacesEagerProperty
    public RegularFileProperty getDestinationFile() {
        return destinationFile;
    }

    /**
     * Set the provider for calculating the destination file.
     *
     * @param destinationFile Destination file provider
     * @since 4.0
     */
    public void setDestinationFile(Provider<File> destinationFile) {
        // TODO: This is a workaround for behavior in AGP.
        // see https://github.com/gradle/gradle/issues/33389
        // This can be removed once we've fixed RegularFileProperty.fileProvider(...) to work properly
        // Groovy also dispatches `destinationFile = other.destinationFile` here, with a provider of RegularFile
        Provider<?> location = destinationFile;
        this.destinationFile.fileProvider(location.flatMap(value -> Providers.of(asFile(value))));
    }

    private static File asFile(Object location) {
        return location instanceof FileSystemLocation ? ((FileSystemLocation) location).getAsFile() : (File) location;
    }

    /**
     * Sets the destination file.
     *
     * @since 1.7
     */
    public void setDestinationFile(@Nullable File destinationFile) {
        this.destinationFile.set(destinationFile);
    }

    /**
     * List of class names that should be included in analysis. Names can use wildcards (* and ?). If left empty, all classes will be included. Defaults to an empty list.
     * @since 1.6
     */
    @Optional
    @Input
    @ReplacesEagerProperty
    public abstract ListProperty<String> getIncludes();

    /**
     * Sets the includes.
     *
     * @since 1.6
     */
    public void setIncludes(@Nullable List<String> includes) {
        getIncludes().set(includes);
    }

    /**
     * List of class names that should be excluded from analysis. Names can use wildcard (* and ?). Defaults to an empty list.
     * @since 1.6
     */
    @Optional
    @Input
    @ReplacesEagerProperty
    public abstract ListProperty<String> getExcludes();

    /**
     * Sets the excludes.
     *
     * @since 1.6
     */
    public void setExcludes(@Nullable List<String> excludes) {
        getExcludes().set(excludes);
    }

    /**
     * List of classloader names that should be excluded from analysis. Names can use wildcards (* and ?). Defaults to an empty list.
     * @since 1.6
     */
    @Optional
    @Input
    @ReplacesEagerProperty
    public abstract ListProperty<String> getExcludeClassLoaders();

    /**
     * Sets the exclude class loaders.
     *
     * @since 1.6
     */
    public void setExcludeClassLoaders(@Nullable List<String> excludeClassLoaders) {
        getExcludeClassLoaders().set(excludeClassLoaders);
    }

    /**
     * Whether or not classes without source location should be instrumented. Defaults to {@code false}.
     *
     * This property is only taken into account if the used JaCoCo version supports this option (JaCoCo version &gt;= 0.7.6)
     * @since 2.13
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getIncludeNoLocationClasses();

    /**
     * Same as {@link #getIncludeNoLocationClasses()}. Kept so that Kotlin {@code isIncludeNoLocationClasses = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsIncludeNoLocationClasses() {
        return getIncludeNoLocationClasses();
    }

    /**
     * Sets the include no location classes.
     *
     * @since 2.13
     */
    public void setIncludeNoLocationClasses(boolean includeNoLocationClasses) {
        getIncludeNoLocationClasses().set(includeNoLocationClasses);
    }

    /**
     * An identifier for the session written to the execution data. Defaults to an auto-generated identifier.
     * @since 1.6
     */
    @Optional
    @Input
    @ReplacesEagerProperty
    public abstract Property<String> getSessionId();

    /**
     * Sets the session id.
     *
     * @since 1.6
     */
    public void setSessionId(@Nullable String sessionId) {
        getSessionId().set(sessionId);
    }

    /**
     * Whether or not to dump the coverage data at VM shutdown. Defaults to {@code true}.
     * @since 1.6
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getDumpOnExit();

    /**
     * Same as {@link #getDumpOnExit()}. Kept so that Kotlin {@code isDumpOnExit = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsDumpOnExit() {
        return getDumpOnExit();
    }

    /**
     * Sets the dump on exit.
     *
     * @since 1.6
     */
    public void setDumpOnExit(boolean dumpOnExit) {
        getDumpOnExit().set(dumpOnExit);
    }

    /**
     * The type of output to generate. Defaults to {@link Output#FILE}.
     * @since 1.6
     */
    @Input
    @ReplacesEagerProperty
    public abstract Property<Output> getOutput();

    /**
     * Sets the output.
     *
     * @since 1.6
     */
    public void setOutput(Output output) {
        getOutput().set(output);
    }

    /**
     * IP address or hostname to use with {@link Output#TCP_SERVER} or {@link Output#TCP_CLIENT}. Defaults to localhost.
     * @since 1.6
     */
    @Optional
    @Input
    @ReplacesEagerProperty
    public abstract Property<String> getAddress();

    /**
     * Sets the address.
     *
     * @since 1.6
     */
    public void setAddress(@Nullable String address) {
        getAddress().set(address);
    }

    /**
     * Port to bind to for {@link Output#TCP_SERVER} or {@link Output#TCP_CLIENT}. Defaults to 6300.
     * @since 1.6
     */
    @Input
    @ReplacesEagerProperty(originalType = int.class)
    public abstract Property<Integer> getPort();

    /**
     * Sets the port.
     *
     * @since 1.6
     */
    public void setPort(int port) {
        getPort().set(port);
    }

    /**
     * Path to dump all class files the agent sees are dumped to. Defaults to no dumps.
     *
     * @since 9.7.0
     */
    @Incubating
    @Optional
    @LocalState
    public abstract DirectoryProperty getClassDumpDirectory();

    /**
     * Path to dump all class files the agent sees are dumped to. Defaults to no dumps.
     *
     * @since 3.4
     */
    @ReplacedBy("classDumpDirectory")
    @Nullable
    @NotToBeReplacedByLazyProperty(because = "Bridge for backward compatibility, use getClassDumpDirectory() instead", willBeDeprecated = true)
    public File getClassDumpDir() {
        return getClassDumpDirectory().isPresent() ? getClassDumpDirectory().get().getAsFile() : null;
    }

    /**
     * Sets path to dump all class files the agent sees are dumped to. Defaults to no dumps.
     *
     * @since 3.4
     */
    public void setClassDumpDir(@Nullable File classDumpDir) {
        getClassDumpDirectory().set(classDumpDir);
        getClassDumpDirectory().convention(objectFactory.directoryProperty().fileValue(classDumpDir));
    }

    /**
     * Whether or not to expose functionality via JMX under {@code org.jacoco:type=Runtime}. Defaults to {@code false}.
     *
     * The configuration of the jmx property is only taken into account if the used JaCoCo version supports this option (JaCoCo version &gt;= 0.6.2)
     * @since 1.6
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getJmx();

    /**
     * Same as {@link #getJmx()}. Kept so that Kotlin {@code isJmx = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsJmx() {
        return getJmx();
    }

    /**
     * Sets the jmx.
     *
     * @since 1.6
     */
    public void setJmx(boolean jmx) {
        getJmx().set(jmx);
    }

    /**
     * The Jacoco agent classpath.
     *
     * This contains only one file - the agent jar.
     *
     * @since 4.6
     */
    @Classpath
    @NotToBeReplacedByLazyProperty(because = "Read-only classpath of the agent configuration")
    public FileCollection getAgentClasspath() {
        return agent.getAgentConf();
    }

    /**
     * Gets all properties in the format expected of the agent JVM argument.
     *
     * @return state of extension in a JVM argument
     * @since 1.6
     */
    @Internal
    @ReplacesEagerProperty
    public Provider<String> getAsJvmArg() {
        return Providers.changing(this::computeAsJvmArg);
    }

    private String computeAsJvmArg() {
        StringBuilder builder = new StringBuilder();
        ArgumentAppender argument = new ArgumentAppender(builder, task.getWorkingDirectory().get().getAsFile());
        builder.append("-javaagent:");
        builder.append(agent.getJar().getAbsolutePath());
        builder.append('=');
        argument.append("destfile", getDestinationFile().getAsFile().getOrNull());
        argument.append("append", true);
        argument.append("includes", getIncludes().getOrNull());
        argument.append("excludes", getExcludes().getOrNull());
        argument.append("exclclassloader", getExcludeClassLoaders().getOrNull());
        if (agent.supportsInclNoLocationClasses()) {
            argument.append("inclnolocationclasses", getIncludeNoLocationClasses().get());
        }
        argument.append("sessionid", getSessionId().getOrNull());
        argument.append("dumponexit", getDumpOnExit().get());
        argument.append("output", getOutput().get().getAsArg());
        argument.append("address", getAddress().getOrNull());
        argument.append("port", getPort().get());
        argument.append("classdumpdir", getClassDumpDirectory().getAsFile().getOrNull());

        if (agent.supportsJmx()) {
            argument.append("jmx", getJmx().get());
        }

        return builder.toString();
    }

    private static class ArgumentAppender {

        private final StringBuilder builder;
        private final File workingDirectory;
        private boolean anyArgs;

        public ArgumentAppender(StringBuilder builder, File workingDirectory) {
            this.builder = builder;
            this.workingDirectory = workingDirectory;
        }

        public void append(String name, @Nullable Object value) {
            if (value != null
                && !((value instanceof Collection) && ((Collection) value).isEmpty())
                && !((value instanceof String) && StringUtils.isEmpty((String) value))
                && !((value instanceof Integer) && ((Integer) value == 0))) {
                if (anyArgs) {
                    builder.append(',');
                }
                builder.append(name).append('=');
                if (value instanceof Collection) {
                    builder.append(Joiner.on(':').join((Collection<?>) value));
                } else if (value instanceof File) {
                    builder.append(RelativePathUtil.relativePath(workingDirectory, (File) value));
                } else {
                    builder.append(value);
                }
                anyArgs = true;
            }
        }
    }
}
