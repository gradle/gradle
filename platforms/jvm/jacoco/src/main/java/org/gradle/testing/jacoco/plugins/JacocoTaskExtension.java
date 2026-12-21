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
import org.gradle.api.file.RegularFile;
import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.internal.provider.Providers;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.model.ReplacedBy;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.LocalState;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.NotToBeReplacedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
import org.gradle.internal.jacoco.JacocoAgentJar;
import org.gradle.process.JavaForkOptions;
import org.gradle.util.internal.RelativePathUtil;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.util.Collection;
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
    private final JacocoTaskExtensionParameters parameters;

    /**
     * Creates a Jacoco task extension.
     *
     * @param objects the object factory
     * @param agent the agent JAR to use for analysis
     * @param task the task we extend
     */
    @Inject
    public JacocoTaskExtension(ObjectFactory objects, JacocoAgentJar agent, JavaForkOptions task) {
        this.agent = agent;
        this.task = task;
        this.objectFactory = objects;
        this.parameters = objects.newInstance(JacocoTaskExtensionParameters.class);
        parameters.getEnabled().convention(true);
        parameters.getIncludeNoLocationClasses().convention(false);
        parameters.getDumpOnExit().convention(true);
        parameters.getOutput().convention(Output.FILE);
        parameters.getPort().convention(0);
        parameters.getJmx().convention(false);
    }

    static JacocoTaskExtensionParameters parametersOf(JacocoTaskExtension extension) {
        return extension.getParameters();
    }

    // The start of the paths of @BackedByLazyProperty. Private, so that it is no property of the extension
    private JacocoTaskExtensionParameters getParameters() {
        return parameters;
    }

    /**
     * Whether or not the task should generate execution data. Defaults to {@code true}.
     * @since 1.6
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.enabled")
    public boolean isEnabled() {
        return getParameters().getEnabled().get();
    }

    /**
     * Sets the enabled.
     *
     * @since 1.6
     */
    public void setEnabled(boolean enabled) {
        getParameters().getEnabled().set(enabled);
    }

    /**
     * The path for the execution data to be written to.
     * @since 1.7
     */
    @Nullable
    @Optional
    @OutputFile
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.destinationFile")
    public File getDestinationFile() {
        return getParameters().getDestinationFile().getAsFile().getOrNull();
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
        getParameters().getDestinationFile().fileProvider(destinationFile.flatMap(Providers::of));
    }

    /**
     * Sets the destination file.
     *
     * @since 1.7
     */
    public void setDestinationFile(@Nullable File destinationFile) {
        if (destinationFile == null) {
            EagerPropertySupport.setEager(getParameters().getDestinationFile(), (RegularFile) null);
        } else {
            getParameters().getDestinationFile().set(destinationFile);
        }
    }

    /**
     * List of class names that should be included in analysis. Names can use wildcards (* and ?). If left empty, all classes will be included. Defaults to an empty list.
     * @since 1.6
     */
    @Nullable
    @Optional
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.includes")
    public List<String> getIncludes() {
        ListProperty<String> includes = getParameters().getIncludes();
        return includes.isPresent() ? EagerPropertySupport.conventionKeepingView(includes) : null;
    }

    /**
     * Sets the includes.
     *
     * @since 1.6
     */
    public void setIncludes(@Nullable List<String> includes) {
        EagerPropertySupport.setEager(getParameters().getIncludes(), includes);
    }

    /**
     * List of class names that should be excluded from analysis. Names can use wildcard (* and ?). Defaults to an empty list.
     * @since 1.6
     */
    @Nullable
    @Optional
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.excludes")
    public List<String> getExcludes() {
        ListProperty<String> excludes = getParameters().getExcludes();
        return excludes.isPresent() ? EagerPropertySupport.conventionKeepingView(excludes) : null;
    }

    /**
     * Sets the excludes.
     *
     * @since 1.6
     */
    public void setExcludes(@Nullable List<String> excludes) {
        EagerPropertySupport.setEager(getParameters().getExcludes(), excludes);
    }

    /**
     * List of classloader names that should be excluded from analysis. Names can use wildcards (* and ?). Defaults to an empty list.
     * @since 1.6
     */
    @Nullable
    @Optional
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.excludeClassLoaders")
    public List<String> getExcludeClassLoaders() {
        ListProperty<String> excludeClassLoaders = getParameters().getExcludeClassLoaders();
        return excludeClassLoaders.isPresent() ? EagerPropertySupport.conventionKeepingView(excludeClassLoaders) : null;
    }

    /**
     * Sets the exclude class loaders.
     *
     * @since 1.6
     */
    public void setExcludeClassLoaders(@Nullable List<String> excludeClassLoaders) {
        EagerPropertySupport.setEager(getParameters().getExcludeClassLoaders(), excludeClassLoaders);
    }

    /**
     * Whether or not classes without source location should be instrumented. Defaults to {@code false}.
     *
     * This property is only taken into account if the used JaCoCo version supports this option (JaCoCo version &gt;= 0.7.6)
     * @since 2.13
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.includeNoLocationClasses")
    public boolean isIncludeNoLocationClasses() {
        return getParameters().getIncludeNoLocationClasses().get();
    }

    /**
     * Sets the include no location classes.
     *
     * @since 2.13
     */
    public void setIncludeNoLocationClasses(boolean includeNoLocationClasses) {
        getParameters().getIncludeNoLocationClasses().set(includeNoLocationClasses);
    }

    /**
     * An identifier for the session written to the execution data. Defaults to an auto-generated identifier.
     * @since 1.6
     */
    @Nullable
    @Optional
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.sessionId")
    public String getSessionId() {
        return getParameters().getSessionId().getOrNull();
    }

    /**
     * Sets the session id.
     *
     * @since 1.6
     */
    public void setSessionId(@Nullable String sessionId) {
        EagerPropertySupport.setEager(getParameters().getSessionId(), sessionId);
    }

    /**
     * Whether or not to dump the coverage data at VM shutdown. Defaults to {@code true}.
     * @since 1.6
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.dumpOnExit")
    public boolean isDumpOnExit() {
        return getParameters().getDumpOnExit().get();
    }

    /**
     * Sets the dump on exit.
     *
     * @since 1.6
     */
    public void setDumpOnExit(boolean dumpOnExit) {
        getParameters().getDumpOnExit().set(dumpOnExit);
    }

    /**
     * The type of output to generate. Defaults to {@link Output#FILE}.
     * @since 1.6
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.output")
    public Output getOutput() {
        return getParameters().getOutput().getOrNull();
    }

    /**
     * Sets the output.
     *
     * @since 1.6
     */
    public void setOutput(Output output) {
        EagerPropertySupport.setEager(getParameters().getOutput(), output);
    }

    /**
     * IP address or hostname to use with {@link Output#TCP_SERVER} or {@link Output#TCP_CLIENT}. Defaults to localhost.
     * @since 1.6
     */
    @Nullable
    @Optional
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.address")
    public String getAddress() {
        return getParameters().getAddress().getOrNull();
    }

    /**
     * Sets the address.
     *
     * @since 1.6
     */
    public void setAddress(@Nullable String address) {
        EagerPropertySupport.setEager(getParameters().getAddress(), address);
    }

    /**
     * Port to bind to for {@link Output#TCP_SERVER} or {@link Output#TCP_CLIENT}. Defaults to 6300.
     * @since 1.6
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.port")
    public int getPort() {
        return getParameters().getPort().get();
    }

    /**
     * Sets the port.
     *
     * @since 1.6
     */
    public void setPort(int port) {
        getParameters().getPort().set(port);
    }

    /**
     * Path to dump all class files the agent sees are dumped to. Defaults to no dumps.
     *
     * @since 9.7.0
     */
    @Incubating
    @Optional
    @LocalState
    public DirectoryProperty getClassDumpDirectory() {
        return getParameters().getClassDumpDirectory();
    }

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
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.jmx")
    public boolean isJmx() {
        return getParameters().getJmx().get();
    }

    /**
     * Sets the jmx.
     *
     * @since 1.6
     */
    public void setJmx(boolean jmx) {
        getParameters().getJmx().set(jmx);
    }

    /**
     * The Jacoco agent classpath.
     *
     * This contains only one file - the agent jar.
     *
     * @since 4.6
     */
    @Classpath
    @ToBeReplacedByLazyProperty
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
    @ToBeReplacedByLazyProperty
    public String getAsJvmArg() {
        StringBuilder builder = new StringBuilder();
        ArgumentAppender argument = new ArgumentAppender(builder, task.getWorkingDirectory().get().getAsFile());
        builder.append("-javaagent:");
        builder.append(agent.getJar().getAbsolutePath());
        builder.append('=');
        argument.append("destfile", getDestinationFile());
        argument.append("append", true);
        argument.append("includes", getIncludes());
        argument.append("excludes", getExcludes());
        argument.append("exclclassloader", getExcludeClassLoaders());
        if (agent.supportsInclNoLocationClasses()) {
            argument.append("inclnolocationclasses", isIncludeNoLocationClasses());
        }
        argument.append("sessionid", getSessionId());
        argument.append("dumponexit", isDumpOnExit());
        argument.append("output", getOutput().getAsArg());
        argument.append("address", getAddress());
        argument.append("port", getPort());
        argument.append("classdumpdir", getClassDumpDirectory().getAsFile().getOrNull());

        if (agent.supportsJmx()) {
            argument.append("jmx", isJmx());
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
