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

package org.gradle;

import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import org.apache.commons.lang3.builder.EqualsBuilder;
import org.apache.commons.lang3.builder.HashCodeBuilder;
import org.gradle.api.Incubating;
import org.gradle.api.artifacts.verification.DependencyVerificationMode;
import org.gradle.api.launcher.cli.WelcomeMessageConfiguration;
import org.gradle.api.launcher.cli.WelcomeMessageDisplayMode;
import org.gradle.api.logging.LogLevel;
import org.gradle.api.logging.configuration.ConsoleOutput;
import org.gradle.api.logging.configuration.ConsoleUnicodeSupport;
import org.gradle.api.logging.configuration.LoggingConfiguration;
import org.gradle.api.logging.configuration.ShowStacktrace;
import org.gradle.api.logging.configuration.WarningMode;
import org.gradle.concurrent.ParallelismConfiguration;
import org.gradle.initialization.BuildLayoutParameters;
import org.gradle.initialization.CompositeInitScriptFinder;
import org.gradle.initialization.DistributionInitScriptFinder;
import org.gradle.initialization.UserHomeInitScriptFinder;
import org.gradle.internal.DefaultTaskExecutionRequest;
import org.gradle.internal.FileUtils;
import org.gradle.internal.HasInternalProtocol;
import org.gradle.internal.RunDefaultTasksExecutionRequest;
import org.gradle.internal.collect.InterceptingList;
import org.gradle.internal.collect.InterceptingMap;
import org.gradle.internal.collect.InterceptingSet;
import org.gradle.internal.concurrent.DefaultParallelismConfiguration;
import org.gradle.internal.deprecation.StartParameterDeprecations;
import org.gradle.internal.logging.DefaultLoggingConfiguration;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static java.util.Collections.emptyList;

/**
 * <p>{@code StartParameter} defines the configuration used by a Gradle instance to execute a build. The properties of {@code StartParameter} generally correspond to the command-line options of
 * Gradle.
 *
 * <p>The {@code StartParameter} for a build is provided by Gradle, e.g. via {@link org.gradle.api.invocation.Gradle#getStartParameter()}. It is not intended to be created or copied directly.</p>
 * @since 0.7
 */
@HasInternalProtocol
public class StartParameter implements LoggingConfiguration, ParallelismConfiguration, Serializable {
    /**
     * The gradle user home property key.
     *
     * @since 0.9
     */
    public static final String GRADLE_USER_HOME_PROPERTY_KEY = BuildLayoutParameters.GRADLE_USER_HOME_PROPERTY_KEY;

    /**
     * The default user home directory.
     * @since 0.9
     */
    public static final File DEFAULT_GRADLE_USER_HOME = new BuildLayoutParameters().getGradleUserHomeDir();

    private final DefaultLoggingConfiguration loggingConfiguration = new DefaultLoggingConfiguration();
    private final DefaultParallelismConfiguration parallelismConfiguration = new DefaultParallelismConfiguration();
    // May be replaced or mutated by tooling model builders (e.g. during IDE sync) while parallel
    // configuration is reading it concurrently: volatile makes the wholesale replacement by the
    // setters safe to read, copy-on-write makes iterating the list safe during element mutation.
    private volatile List<TaskExecutionRequest> taskRequests = new CopyOnWriteArrayList<>();
    private Set<String> excludedTaskNames = new LinkedHashSet<>();
    private boolean buildProjectDependencies = true;
    private File currentDir;
    private File projectDir;
    private Map<String, String> projectProperties = new HashMap<>();
    private Map<String, String> systemPropertiesArgs = new HashMap<>();
    private File gradleUserHomeDir;
    /**
     * The gradle home dir.
     *
     * @since 4.8
     */
    protected File gradleHomeDir;
    private File settingsFile;
    private File buildFile;
    private List<File> initScripts = new ArrayList<>();
    private boolean dryRun;
    private boolean rerunTasks;
    private boolean taskGraph;
    private int taskGraphLimit = Integer.MAX_VALUE;
    private boolean profile;
    private boolean continueOnFailure;
    private boolean offline;
    private File projectCacheDir;
    private boolean refreshDependencies;
    private boolean buildCacheEnabled;
    private boolean buildCacheDebugLogging;
    private boolean configureOnDemand;
    private boolean continuous;
    private List<File> includedBuilds = new ArrayList<>();
    private boolean buildScan;
    private boolean noBuildScan;
    private boolean writeDependencyLocks;
    private List<String> writeDependencyVerifications = emptyList();
    private List<String> lockedDependenciesToUpdate = emptyList();
    private DependencyVerificationMode verificationMode = DependencyVerificationMode.STRICT;
    private boolean refreshKeys;
    private boolean exportKeys;
    private WelcomeMessageConfiguration welcomeMessageConfiguration = new WelcomeMessageConfiguration(WelcomeMessageDisplayMode.ONCE);

    /**
     * Hook invoked by every setter when this start parameter is mutated. It is intentionally a no-op
     * here: a plain {@code StartParameter} is a freely mutable value object, and this module knows
     * nothing about how a mutation should be reported. {@code StartParameterInternal} overrides it to
     * notify a listener, but only the running build's own start parameter has such a listener armed
     * (after settings have been evaluated), so detached copies (e.g. one derived via {@link #newInstance}
     * or the copy a {@code GradleBuild} task configures) stay silent.
     *
     * @param methodSignature the source-level signature of the setter that was called
     *
     * @since 9.7.0
     */
    protected void onMutableCall(String methodSignature) {
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LogLevel getLogLevel() {
        return loggingConfiguration.getLogLevel();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setLogLevel(LogLevel logLevel) {
        onMutableCall("setLogLevel(LogLevel)");
        loggingConfiguration.setLogLevel(logLevel);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ShowStacktrace getShowStacktrace() {
        return loggingConfiguration.getShowStacktrace();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setShowStacktrace(ShowStacktrace showStacktrace) {
        onMutableCall("setShowStacktrace(ShowStacktrace)");
        loggingConfiguration.setShowStacktrace(showStacktrace);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ConsoleOutput getConsoleOutput() {
        return loggingConfiguration.getConsoleOutput();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ConsoleUnicodeSupport getConsoleUnicodeSupport() {
        return loggingConfiguration.getConsoleUnicodeSupport();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setConsoleOutput(ConsoleOutput consoleOutput) {
        onMutableCall("setConsoleOutput(ConsoleOutput)");
        loggingConfiguration.setConsoleOutput(consoleOutput);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setConsoleUnicodeSupport(ConsoleUnicodeSupport unicodeSupport) {
        onMutableCall("setConsoleUnicodeSupport(ConsoleUnicodeSupport)");
        loggingConfiguration.setConsoleUnicodeSupport(unicodeSupport);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public WarningMode getWarningMode() {
        return loggingConfiguration.getWarningMode();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isInteractive() {
        return loggingConfiguration.isInteractive();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setInteractive(boolean interactive) {
        onMutableCall("setInteractive(boolean)");
        this.loggingConfiguration.setInteractive(interactive);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setWarningMode(WarningMode warningMode) {
        onMutableCall("setWarningMode(WarningMode)");
        loggingConfiguration.setWarningMode(warningMode);
    }

    /**
     * Sets the project's cache location. Set to null to use the default location.
     * @since 1.0
     */
    public void setProjectCacheDir(@Nullable File projectCacheDir) {
        onMutableCall("setProjectCacheDir(File)");
        this.projectCacheDir = projectCacheDir;
    }

    /**
     * Returns the project's cache dir.
     *
     * <p>Note that this directory is managed by Gradle, and it assumes full ownership of its contents.
     * Plugins and build logic should not store or modify any files or directories within this cache directory.
     *
     * @return project's cache dir, or null if the default location is to be used.
     * @since 1.0
     */
    @Nullable
    public File getProjectCacheDir() {
        return projectCacheDir;
    }

    /**
     * Creates a {@code StartParameter} with default values. This is roughly equivalent to running Gradle on the command-line with no arguments.
     *
     * @deprecated The {@code StartParameter} for a build is provided by Gradle (e.g. {@code gradle.startParameter}) and is not intended to be created directly.
     * @since 0.7
     */
    @Deprecated
    public StartParameter() {
        this(new BuildLayoutParameters());
        // Only direct construction reaches here; Gradle's own construction goes through the protected
        // constructors, so this nags third-party callers without nagging internal usage.
        StartParameterDeprecations.nagOnStartParameterConstructor();
    }

    /**
     * Creates a {@code StartParameter} initialized from the given {@link BuildLayoutParameters}.
     *
     * @since 7.0
     */
    @SuppressWarnings("this-escape")
    protected StartParameter(BuildLayoutParameters layoutParameters) {
        gradleHomeDir = layoutParameters.getGradleInstallationHomeDir();
        currentDir = layoutParameters.getCurrentDir();
        projectDir = layoutParameters.getProjectDir();
        gradleUserHomeDir = layoutParameters.getGradleUserHomeDir();
        setTaskNames(null);
    }

    /**
     * Duplicates this {@code StartParameter} instance.
     *
     * @return the new parameters.
     * @deprecated The {@code StartParameter} for a build is provided by Gradle and is not intended to be copied.
     * @since 0.7
     */
    @Deprecated
    public StartParameter newInstance() {
        StartParameterDeprecations.nagOnStartParameterCopy("newInstance()");
        return prepareNewInstance(createStartParameter());
    }

    private static StartParameter createStartParameter() {
        return new StartParameter(new BuildLayoutParameters());
    }

    /**
     * Prepare new instance.
     *
     * @since 1.9
     */
    protected StartParameter prepareNewInstance(StartParameter p) {
        prepareNewBuild(p);
        p.setWarningMode(getWarningMode());
        p.buildFile = buildFile;
        p.projectDir = projectDir;
        p.settingsFile = settingsFile;
        p.taskRequests = new CopyOnWriteArrayList<>(taskRequests);
        p.excludedTaskNames = new LinkedHashSet<>(excludedTaskNames);
        p.buildProjectDependencies = buildProjectDependencies;
        p.currentDir = currentDir;
        p.projectProperties = new HashMap<>(projectProperties);
        p.systemPropertiesArgs = new HashMap<>(systemPropertiesArgs);
        p.initScripts = new ArrayList<>(initScripts);
        p.includedBuilds = new ArrayList<>(includedBuilds);
        p.projectCacheDir = projectCacheDir;
        return p;
    }

    /**
     * <p>Creates the parameters for a new build, using these parameters as a template. Copies the environmental properties from this parameter (eg Gradle user home dir, etc), but does not copy the
     * build specific properties (eg task names).</p>
     *
     * @return The new parameters.
     * @deprecated The {@code StartParameter} for a build is provided by Gradle and is not intended to be copied.
     * @since 0.7
     */
    @Deprecated
    public StartParameter newBuild() {
        StartParameterDeprecations.nagOnStartParameterCopy("newBuild()");
        return prepareNewBuild(createStartParameter());
    }

    /**
     * Prepare new build.
     *
     * @since 1.9
     */
    protected StartParameter prepareNewBuild(StartParameter p) {
        p.gradleUserHomeDir = gradleUserHomeDir;
        p.gradleHomeDir = gradleHomeDir;
        p.setLogLevel(getLogLevel());
        p.setConsoleOutput(getConsoleOutput());
        p.setConsoleUnicodeSupport(getConsoleUnicodeSupport());
        p.setShowStacktrace(getShowStacktrace());
        p.setWarningMode(getWarningMode());
        p.profile = profile;
        p.continueOnFailure = continueOnFailure;
        p.offline = offline;
        p.rerunTasks = rerunTasks;
        p.refreshDependencies = refreshDependencies;
        p.setParallelProjectExecutionEnabled(isParallelProjectExecutionEnabled());
        p.buildCacheEnabled = buildCacheEnabled;
        p.configureOnDemand = configureOnDemand;
        p.setMaxWorkerCount(getMaxWorkerCount());
        p.systemPropertiesArgs = new HashMap<>(systemPropertiesArgs);
        p.writeDependencyLocks = writeDependencyLocks;
        p.writeDependencyVerifications = writeDependencyVerifications;
        p.lockedDependenciesToUpdate = new ArrayList<>(lockedDependenciesToUpdate);
        p.verificationMode = verificationMode;
        p.refreshKeys = refreshKeys;
        p.exportKeys = exportKeys;
        p.welcomeMessageConfiguration = welcomeMessageConfiguration;
        p.dryRun = dryRun;
        p.taskGraph = taskGraph;
        p.taskGraphLimit = taskGraphLimit;
        return p;
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        return EqualsBuilder.reflectionEquals(this, obj);
    }

    @Override
    public int hashCode() {
        return HashCodeBuilder.reflectionHashCode(this);
    }

    /**
     * Returns the names of the tasks to execute in this build. When empty, the default tasks for the project will be executed. If {@link TaskExecutionRequest}s are set for this build then names from these task parameters are returned.
     * <p>
     * <strong>Note that this will also return entries for each task ARGUMENT as well.</strong>>
     *
     * @return the names of the tasks to execute in this build. Never returns null.
     * @since 0.7
     */
    public List<String> getTaskNames() {
        List<String> taskNames = new ArrayList<>();
        for (TaskExecutionRequest taskRequest : taskRequests) {
            taskNames.addAll(taskRequest.getArgs());
        }
        return taskNames;
    }

    /**
     * <p>Sets the tasks to execute in this build. Set to an empty list, or null, to execute the default tasks for the project. The tasks are executed in the order provided, subject to dependency
     * between the tasks.</p>
     *
     * @param taskNames the names of the tasks to execute in this build.
     * @since 1.0
     */
    public void setTaskNames(@Nullable Iterable<String> taskNames) {
        if (taskNames == null) {
            this.taskRequests = Collections.singletonList(new RunDefaultTasksExecutionRequest());
        } else {
            this.taskRequests = Collections.singletonList(DefaultTaskExecutionRequest.of(taskNames));
        }
    }

    /**
     * Returns the tasks to execute in this build. When empty, the default tasks for the project will be executed.
     *
     * @return the tasks to execute in this build. Never returns null.
     * @since 2.1
     */
    public List<TaskExecutionRequest> getTaskRequests() {
        return new InterceptingList<>(taskRequests, sig -> onMutableCall("getTaskRequests()." + sig));
    }

    /**
     * <p>Sets the task parameters to execute in this build. Set to an empty list, to execute the default tasks for the project. The tasks are executed in the order provided, subject to dependency
     * between the tasks.</p>
     *
     * @param taskParameters the tasks to execute in this build.
     * @since 2.1
     */
    public void setTaskRequests(Iterable<? extends TaskExecutionRequest> taskParameters) {
        this.taskRequests = new CopyOnWriteArrayList<>(Lists.newArrayList(taskParameters));
    }

    /**
     * Returns the names of the tasks to be excluded from this build. When empty, no tasks are excluded from the build.
     *
     * @return The names of the excluded tasks. Returns an empty set if there are no such tasks.
     * @since 0.8
     */
    public Set<String> getExcludedTaskNames() {
        return new InterceptingSet<>(excludedTaskNames, sig -> onMutableCall("getExcludedTaskNames()." + sig));
    }

    /**
     * Sets the tasks to exclude from this build.
     *
     * @param excludedTaskNames The task names.
     * @since 1.0
     */
    public void setExcludedTaskNames(Iterable<String> excludedTaskNames) {
        onMutableCall("setExcludedTaskNames(Iterable)");
        this.excludedTaskNames = Sets.newLinkedHashSet(excludedTaskNames);
    }

    /**
     * Returns the directory to use to select the default project, and to search for the settings file.
     *
     * @return The current directory. Never returns null.
     * @since 0.7
     */
    public File getCurrentDir() {
        return currentDir;
    }

    /**
     * Sets the directory to use to select the default project, and to search for the settings file. Set to null to use the default current directory.
     *
     * @param currentDir The directory. Set to null to use the default.
     * @since 0.7
     */
    public void setCurrentDir(@Nullable File currentDir) {
        onMutableCall("setCurrentDir(File)");
        if (currentDir != null) {
            this.currentDir = FileUtils.canonicalize(currentDir);
        } else {
            this.currentDir = new BuildLayoutParameters().getCurrentDir();
        }
    }

    /**
     * Key-value map of project properties. These are derived from the command-line arguments (-P) and do not reflect the final project properties available.
     *
     * Changing these properties may be too late to impact the build configuration.
     *
     * @return map of properties
     * @since 0.7
     */
    public Map<String, String> getProjectProperties() {
        return new InterceptingMap<>(projectProperties, sig -> onMutableCall("getProjectProperties()." + sig));
    }

    /**
     * Sets the project properties. This completely replaces the map of project properties.
     *
     * Changing these properties may be too late to impact the build configuration.
     *
     * @param projectProperties new map of properties
     * @since 0.7
     */
    public void setProjectProperties(Map<String, String> projectProperties) {
        onMutableCall("setProjectProperties(Map)");
        this.projectProperties = projectProperties;
    }


    /**
     * Key-value map of system properties. These are derived from the command-line arguments (-D) and do not reflect the final system properties available.
     *
     * Changing these properties may be too late to impact the build configuration.
     *
     * @return map of properties
     * @since 0.7
     */
    public Map<String, String> getSystemPropertiesArgs() {
        return new InterceptingMap<>(systemPropertiesArgs, sig -> onMutableCall("getSystemPropertiesArgs()." + sig));
    }

    /**
     * Sets the system properties. This completely replaces the map of system properties.
     *
     * Changing these properties may be too late to impact the build configuration.
     *
     * @param systemPropertiesArgs new map of properties
     * @since 0.7
     */
    public void setSystemPropertiesArgs(Map<String, String> systemPropertiesArgs) {
        onMutableCall("setSystemPropertiesArgs(Map)");
        this.systemPropertiesArgs = systemPropertiesArgs;
    }

    /**
     * Returns the directory to use as the user home directory.
     *
     * @return The home directory.
     * @since 0.7
     */
    public File getGradleUserHomeDir() {
        return gradleUserHomeDir;
    }

    /**
     * Sets the directory to use as the user home directory. Set to null to use the default directory.
     *
     * @param gradleUserHomeDir The home directory. May be null.
     * @since 0.7
     */
    public void setGradleUserHomeDir(@Nullable File gradleUserHomeDir) {
        onMutableCall("setGradleUserHomeDir(File)");
        this.gradleUserHomeDir = gradleUserHomeDir == null ? new BuildLayoutParameters().getGradleUserHomeDir() : FileUtils.canonicalize(gradleUserHomeDir);
    }

    /**
     * Returns true if project dependencies are to be built, false if they should not be. The default is true.
     * @since 1.0
     */
    public boolean isBuildProjectDependencies() {
        return buildProjectDependencies;
    }

    /**
     * Specifies whether project dependencies should be built. Defaults to true.
     *
     * @return this
     * @since 1.0
     */
    public StartParameter setBuildProjectDependencies(boolean build) {
        onMutableCall("setBuildProjectDependencies(boolean)");
        this.buildProjectDependencies = build;
        return this;
    }

    /**
     * Is the build running as a dry-run? Dry-run means task actions do not execute for the root build.
     *
     * @return true if the build is running as a dry-run
     * @since 0.7
     */
    public boolean isDryRun() {
        return dryRun;
    }

    /**
     * Enables or disables dry-run.
     *
     * @param dryRun true if the build should run as a dry-run
     * @since 0.7
     */
    public void setDryRun(boolean dryRun) {
        onMutableCall("setDryRun(boolean)");
        this.dryRun = dryRun;
    }

    /**
     * Adds the given file to the list of init scripts that are run before the build starts.  This list is in addition to the default init scripts.
     *
     * @param initScriptFile The init scripts.
     * @since 0.8
     */
    public void addInitScript(File initScriptFile) {
        onMutableCall("addInitScript(File)");
        initScripts.add(initScriptFile);
    }

    /**
     * Sets the list of init scripts to be run before the build starts. This list is in addition to the default init scripts.
     *
     * @param initScripts The init scripts.
     * @since 0.8
     */
    public void setInitScripts(List<File> initScripts) {
        onMutableCall("setInitScripts(List)");
        this.initScripts = initScripts;
    }

    /**
     * Returns all explicitly added init scripts that will be run before the build starts.  This list does not contain the user init script located in ${user.home}/.gradle/init.gradle, even though
     * that init script will also be run.
     *
     * @return list of all explicitly added init scripts.
     * @since 0.8
     */
    public List<File> getInitScripts() {
        return Collections.unmodifiableList(initScripts);
    }

    /**
     * Returns all init scripts, including explicit init scripts and implicit init scripts.
     *
     * @return All init scripts, including explicit init scripts and implicit init scripts.
     * @since 1.4
     */
    public List<File> getAllInitScripts() {
        CompositeInitScriptFinder initScriptFinder = new CompositeInitScriptFinder(
            new UserHomeInitScriptFinder(getGradleUserHomeDir()),
            new DistributionInitScriptFinder(gradleHomeDir)
        );

        List<File> scripts = new ArrayList<>(getInitScripts());
        initScriptFinder.findScripts(scripts);
        return Collections.unmodifiableList(scripts);
    }

    /**
     * Sets the project directory to use to select the default project. Use null to use the default criteria for selecting the default project.
     *
     * @param projectDir The project directory. May be null.
     * @since 0.7
     */
    public void setProjectDir(@Nullable File projectDir) {
        onMutableCall("setProjectDir(File)");
        if (projectDir == null) {
            setCurrentDir(null);
            this.projectDir = null;
        } else {
            File canonicalFile = FileUtils.canonicalize(projectDir);
            currentDir = canonicalFile;
            this.projectDir = canonicalFile;
        }
    }

    /**
     * Returns the project dir to use to select the default project.
     *
     * Returns null when the build file is not used to select the default project
     *
     * @return The project dir. May be null.
     * @since 1.0
     */
    @Nullable
    public File getProjectDir() {
        return projectDir;
    }

    /**
     * Specifies if a profile report should be generated.
     *
     * @param profile true if a profile report should be generated
     * @since 0.9
     */
    public void setProfile(boolean profile) {
        onMutableCall("setProfile(boolean)");
        this.profile = profile;
    }

    /**
     * Returns true if a profile report will be generated.
     * @since 0.9
     */
    public boolean isProfile() {
        return profile;
    }

    /**
     * Specifies whether the build should continue after any task failure. The default is false.
     * <p>
     * When false, the build still continues after a {@link org.gradle.api.tasks.VerificationException},
     * such as failing tests, unless continuing is explicitly disabled with {@code --no-continue}.
     *
     * @since 1.0
     */
    public boolean isContinueOnFailure() {
        return continueOnFailure;
    }

    /**
     * Specifies whether the build should continue after any task failure. The default is false.
     *
     * @see #isContinueOnFailure()
     * @since 1.0
     */
    public void setContinueOnFailure(boolean continueOnFailure) {
        onMutableCall("setContinueOnFailure(boolean)");
        this.continueOnFailure = continueOnFailure;
    }

    /**
     * Specifies whether the build should be performed offline (ie without network access).
     * @since 1.0
     */
    public boolean isOffline() {
        return offline;
    }

    /**
     * Specifies whether the build should be performed offline (ie without network access).
     * @since 1.0
     */
    public void setOffline(boolean offline) {
        onMutableCall("setOffline(boolean)");
        this.offline = offline;
    }

    /**
     * Specifies whether the dependencies should be refreshed..
     * @since 1.0
     */
    public boolean isRefreshDependencies() {
        return refreshDependencies;
    }

    /**
     * Specifies whether the dependencies should be refreshed..
     * @since 1.0
     */
    public void setRefreshDependencies(boolean refreshDependencies) {
        onMutableCall("setRefreshDependencies(boolean)");
        this.refreshDependencies = refreshDependencies;
    }

    /**
     * Specifies whether the cached task results should be ignored and each task should be forced to be executed.
     * @since 1.0
     */
    public boolean isRerunTasks() {
        return rerunTasks;
    }

    /**
     * Specifies whether the cached task results should be ignored and each task should be forced to be executed.
     * @since 1.0
     */
    public void setRerunTasks(boolean rerunTasks) {
        onMutableCall("setRerunTasks(boolean)");
        this.rerunTasks = rerunTasks;
    }

    /**
     * Specifies whether the task graph should be printed.
     *
     * @since 9.1.0
     */
    public boolean isTaskGraph() {
        return taskGraph;
    }

    /**
     * Specifies whether the task graph should be printed.
     *
     * @since 9.1.0
     */
    public void setTaskGraph(boolean taskGraph) {
        onMutableCall("setTaskGraph(boolean)");
        this.taskGraph = taskGraph;
    }

    /**
     * Returns the maximum depth of the task graph printed by {@code --task-graph}.
     * Defaults to {@link Integer#MAX_VALUE} (unlimited).
     *
     * @since 9.9.0
     */
    @Incubating
    public int getTaskGraphLimit() {
        return taskGraphLimit;
    }

    /**
     * Sets the maximum depth of the task graph printed by {@code --task-graph}.
     * A value of {@link Integer#MAX_VALUE} means unlimited.
     *
     * @param taskGraphLimit the maximum depth; must be a positive integer
     * @since 9.9.0
     */
    @Incubating
    public void setTaskGraphLimit(int taskGraphLimit) {
        onMutableCall("setTaskGraphLimit(int)");
        this.taskGraphLimit = taskGraphLimit;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isParallelProjectExecutionEnabled() {
        return parallelismConfiguration.isParallelProjectExecutionEnabled();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setParallelProjectExecutionEnabled(boolean parallelProjectExecution) {
        onMutableCall("setParallelProjectExecutionEnabled(boolean)");
        parallelismConfiguration.setParallelProjectExecutionEnabled(parallelProjectExecution);
    }

    /**
     * Returns true if the build cache is enabled.
     *
     * @since 3.5
     */
    public boolean isBuildCacheEnabled() {
        return buildCacheEnabled;
    }

    /**
     * Enables/disables the build cache.
     * <p>
     * Calling this on the start parameter of a running build is deprecated: use the {@code org.gradle.caching}
     * Gradle property instead. It is not annotated as deprecated because it remains the only way to configure the
     * build a {@code GradleBuild} task runs.
     *
     * @since 3.5
     */
    public void setBuildCacheEnabled(boolean buildCacheEnabled) {
        onMutableCall("setBuildCacheEnabled(boolean)");
        this.buildCacheEnabled = buildCacheEnabled;
    }

    /**
     * Whether build cache debug logging is enabled.
     *
     * @since 4.6
     */
    public boolean isBuildCacheDebugLogging() {
        return buildCacheDebugLogging;
    }

    /**
     * Whether build cache debug logging is enabled.
     *
     * @since 4.6
     */
    public void setBuildCacheDebugLogging(boolean buildCacheDebugLogging) {
        onMutableCall("setBuildCacheDebugLogging(boolean)");
        this.buildCacheDebugLogging = buildCacheDebugLogging;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int getMaxWorkerCount() {
        return parallelismConfiguration.getMaxWorkerCount();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setMaxWorkerCount(int maxWorkerCount) {
        onMutableCall("setMaxWorkerCount(int)");
        parallelismConfiguration.setMaxWorkerCount(maxWorkerCount);
    }

    /**
     * If the configure-on-demand mode is active
     * @since 1.4
     */
    @Incubating
    public boolean isConfigureOnDemand() {
        return configureOnDemand;
    }

    @Override
    public String toString() {
        return "StartParameter{"
            + "taskRequests=" + taskRequests
            + ", excludedTaskNames=" + excludedTaskNames
            + ", buildProjectDependencies=" + buildProjectDependencies
            + ", currentDir=" + currentDir
            + ", projectDir=" + projectDir
            + ", projectProperties=" + projectProperties
            + ", systemPropertiesArgs=" + systemPropertiesArgs
            + ", gradleUserHomeDir=" + gradleUserHomeDir
            + ", gradleHome=" + gradleHomeDir
            + ", logLevel=" + getLogLevel()
            + ", showStacktrace=" + getShowStacktrace()
            + ", settingsFile=" + settingsFile
            + ", buildFile=" + buildFile
            + ", initScripts=" + initScripts
            + ", dryRun=" + dryRun
            + ", rerunTasks=" + rerunTasks
            + ", taskGraph=" + taskGraph
            + ", taskGraphLimit=" + taskGraphLimit
            + ", profile=" + profile
            + ", continueOnFailure=" + continueOnFailure
            + ", offline=" + offline
            + ", projectCacheDir=" + projectCacheDir
            + ", refreshDependencies=" + refreshDependencies
            + ", buildCacheEnabled=" + buildCacheEnabled
            + ", buildCacheDebugLogging=" + buildCacheDebugLogging
            + ", parallelProjectExecution=" + isParallelProjectExecutionEnabled()
            + ", configureOnDemand=" + configureOnDemand
            + ", continuous=" + continuous
            + ", maxWorkerCount=" + getMaxWorkerCount()
            + ", includedBuilds=" + includedBuilds
            + ", buildScan=" + buildScan
            + ", noBuildScan=" + noBuildScan
            + ", writeDependencyLocks=" + writeDependencyLocks
            + ", writeDependencyVerifications=" + writeDependencyVerifications
            + ", lockedDependenciesToUpdate=" + lockedDependenciesToUpdate
            + ", verificationMode=" + verificationMode
            + ", refreshKeys=" + refreshKeys
            + ", exportKeys=" + exportKeys
            + ", welcomeMessageConfiguration=" + welcomeMessageConfiguration
            + '}';
    }

    /**
     * Package scope for testing purposes.
     * @since 0.7
     */
    void setGradleHomeDir(File gradleHomeDir) {
        onMutableCall("setGradleHomeDir(File)");
        this.gradleHomeDir = gradleHomeDir;
    }

    /**
     * Sets the configure on demand.
     *
     * @since 1.5
     */
    @Incubating
    public void setConfigureOnDemand(boolean configureOnDemand) {
        onMutableCall("setConfigureOnDemand(boolean)");
        this.configureOnDemand = configureOnDemand;
    }

    /**
     * Returns whether continuous is set.
     *
     * @since 2.5
     */
    public boolean isContinuous() {
        return continuous;
    }

    /**
     * Sets the continuous.
     *
     * @since 2.5
     */
    public void setContinuous(boolean enabled) {
        onMutableCall("setContinuous(boolean)");
        this.continuous = enabled;
    }

    /**
     * Include build.
     *
     * @since 3.1
     */
    public void includeBuild(File includedBuild) {
        onMutableCall("includeBuild(File)");
        includedBuilds.add(includedBuild);
    }

    /**
     * Sets the included builds.
     *
     * @since 3.1
     */
    public void setIncludedBuilds(List<File> includedBuilds) {
        onMutableCall("setIncludedBuilds(List)");
        this.includedBuilds = includedBuilds;
    }

    /**
     * Returns the included builds.
     *
     * @since 3.1
     */
    public List<File> getIncludedBuilds() {
        return Collections.unmodifiableList(includedBuilds);
    }

    /**
     * Returns true if a Build Scan should be created.
     *
     * @since 3.4
     */
    public boolean isBuildScan() {
        return buildScan;
    }

    /**
     * Specifies whether a Build Scan should be created.
     *
     * @since 3.4
     */
    public void setBuildScan(boolean buildScan) {
        onMutableCall("setBuildScan(boolean)");
        this.buildScan = buildScan;
    }

    /**
     * Returns true when Build Scan creation is explicitly disabled.
     *
     * @since 3.4
     */
    public boolean isNoBuildScan() {
        return noBuildScan;
    }

    /**
     * Specifies whether Build Scan creation is explicitly disabled.
     *
     * @since 3.4
     */
    public void setNoBuildScan(boolean noBuildScan) {
        onMutableCall("setNoBuildScan(boolean)");
        this.noBuildScan = noBuildScan;
    }

    /**
     * Specifies whether dependency resolution needs to be persisted for locking
     *
     * @since 4.8
     */
    public void setWriteDependencyLocks(boolean writeDependencyLocks) {
        onMutableCall("setWriteDependencyLocks(boolean)");
        this.writeDependencyLocks = writeDependencyLocks;
    }

    /**
     * Returns true when dependency resolution is to be persisted for locking
     *
     * @since 4.8
     */
    public boolean isWriteDependencyLocks() {
        return writeDependencyLocks;
    }

    /**
     * Indicates that specified dependencies are to be allowed to update their version.
     * Implicitly activates dependency locking persistence.
     *
     * @param lockedDependenciesToUpdate the modules to update
     * @see #isWriteDependencyLocks()
     * @since 4.8
     */
    public void setLockedDependenciesToUpdate(List<String> lockedDependenciesToUpdate) {
        onMutableCall("setLockedDependenciesToUpdate(List)");
        this.lockedDependenciesToUpdate = Lists.newArrayList(lockedDependenciesToUpdate);
        this.writeDependencyLocks = true;
    }

    /**
     * Indicates if a dependency verification metadata file should be written at the
     * end of this build. If the list is not empty, then it means we need to generate
     * or update the dependency verification file with the checksums specified in the
     * list.
     *
     * @since 6.1
     */
    public List<String> getWriteDependencyVerifications() {
        return new InterceptingList<>(writeDependencyVerifications, sig -> onMutableCall("getWriteDependencyVerifications()." + sig));
    }

    /**
     * Tells if a dependency verification metadata file should be written at the end
     * of this build.
     *
     * @param checksums the list of checksums to generate
     * @since 6.1
     */
    public void setWriteDependencyVerifications(List<String> checksums) {
        onMutableCall("setWriteDependencyVerifications(List)");
        this.writeDependencyVerifications = checksums;
    }

    /**
     * Returns the list of modules that are to be allowed to update their version compared to the lockfile.
     *
     * @return a list of modules allowed to have a version update
     * @since 4.8
     */
    public List<String> getLockedDependenciesToUpdate() {
        return new InterceptingList<>(lockedDependenciesToUpdate, sig -> onMutableCall("getLockedDependenciesToUpdate()." + sig));
    }

    /**
     * Sets the dependency verification mode. There are three different modes:
     * <ul>
     *     <li><i>strict</i>, the default, verification is enabled as soon as a dependency verification file is present.</li>
     *     <li><i>lenient</i>, in this mode, failure to verify a checksum, missing checksums or signatures will be logged
     *     but will not fail the build. This mode should only be used when updating dependencies as it is inherently unsafe.</li>
     *     <li><i>off</i>, this mode disables all verifications</li>
     * </ul>
     *
     * @param verificationMode the verification mode to use
     * @since 6.2
     */
    public void setDependencyVerificationMode(DependencyVerificationMode verificationMode) {
        onMutableCall("setDependencyVerificationMode(DependencyVerificationMode)");
        this.verificationMode = verificationMode;
    }

    /**
     * Returns the dependency verification mode.
     *
     * @since 6.2
     */
    public DependencyVerificationMode getDependencyVerificationMode() {
        return verificationMode;
    }

    /**
     * Sets the key refresh flag.
     *
     * @param refresh If set to true, missing keys will be checked again. By default missing keys are cached for 24 hours.
     * @since 6.2
     */
    public void setRefreshKeys(boolean refresh) {
        onMutableCall("setRefreshKeys(boolean)");
        refreshKeys = refresh;
    }

    /**
     * If true, Gradle will try to download missing keys again.
     *
     * @since 6.2
     */
    public boolean isRefreshKeys() {
        return refreshKeys;
    }

    /**
     * If true, after writing the dependency verification file, a public keyring
     * file will be generated with all keys seen during generation of the file.
     *
     * This file can then be used as a source for public keys instead of reaching
     * out public key servers.
     *
     * @return true if keys should be exported
     * @since 6.2
     */
    public boolean isExportKeys() {
        return exportKeys;
    }

    /**
     * If true, after writing the dependency verification file, a public keyring
     * file will be generated with all keys seen during generation of the file.
     *
     * This file can then be used as a source for public keys instead of reaching
     * out public key servers.
     *
     * @param exportKeys set to true if keys should be exported
     * @since 6.2
     */
    public void setExportKeys(boolean exportKeys) {
        onMutableCall("setExportKeys(boolean)");
        this.exportKeys = exportKeys;
    }

    /**
     * Returns when to display a welcome message on the command line.
     *
     * @return The welcome message configuration.
     * @see WelcomeMessageDisplayMode
     * @since 7.5
     */
    @Incubating
    public WelcomeMessageConfiguration getWelcomeMessageConfiguration() {
        return welcomeMessageConfiguration;
    }

    /**
     * Updates when to display a welcome message on the command line.
     *
     * @param welcomeMessageConfiguration The welcome message configuration.
     * @see WelcomeMessageDisplayMode
     * @since 7.5
     */
    @Incubating
    public void setWelcomeMessageConfiguration(WelcomeMessageConfiguration welcomeMessageConfiguration) {
        onMutableCall("setWelcomeMessageConfiguration(WelcomeMessageConfiguration)");
        this.welcomeMessageConfiguration = welcomeMessageConfiguration;
    }

    /**
     * Returns true if configuration caching has been requested. Note that the configuration cache may not necessarily be used even when requested, for example
     * it may be disabled due to the presence of configuration cache problems. It is also currently not used during an IDE import/sync.
     *
     * @since 7.6
     * @deprecated Use {@link org.gradle.api.configuration.BuildFeatures#getConfigurationCache() Configuration Cache build feature} instead.
     */
    @Incubating
    @Deprecated
    public boolean isConfigurationCacheRequested() {
        StartParameterDeprecations.nagOnIsConfigurationCacheRequested();
        return false;
    }
}
