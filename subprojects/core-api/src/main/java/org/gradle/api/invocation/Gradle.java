/*
 * Copyright 2009 the original author or authors.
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
package org.gradle.api.invocation;

import groovy.lang.Closure;
import groovy.lang.DelegatesTo;
import org.gradle.BuildListener;
import org.gradle.BuildResult;
import org.gradle.StartParameter;
import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.Project;
import org.gradle.api.ProjectEvaluationListener;
import org.gradle.api.UnknownDomainObjectException;
import org.gradle.api.execution.TaskExecutionGraph;
import org.gradle.api.initialization.IncludedBuild;
import org.gradle.api.initialization.Settings;
import org.gradle.api.plugins.ExtensionAware;
import org.gradle.api.plugins.PluginAware;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.services.BuildServiceRegistry;
import org.gradle.internal.HasInternalProtocol;
import org.gradle.internal.accesscontrol.ForExternalUse;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.Collection;

/**
 * Represents an invocation of Gradle.
 *
 * <p>You can obtain a {@code Gradle} instance by calling {@link Project#getGradle()}.</p>
 * @since 0.8
 */
@HasInternalProtocol
// Public `Gradle` service shadowed at the project scope by the IP reporting wrapper
@ServiceScope({Scope.Build.class, Scope.Project.class})
public interface Gradle extends PluginAware, ExtensionAware {

    /**
     * Get the path of this build relative to the root build.
     *
     * @since 9.1.0
     */
    String getBuildPath();

    /**
     * Returns the current Gradle version.
     *
     * @return The Gradle version. Never returns null.
     * @since 0.8
     */
    String getGradleVersion();

    /**
     * Returns the Gradle user home directory.
     *
     * This directory is used to cache downloaded resources, compiled build scripts and so on.
     *
     * @return The user home directory. Never returns null.
     * @since 0.8
     */
    File getGradleUserHomeDir();

    /**
     * Returns the Gradle home directory, if any.
     *
     * This directory is the directory containing the Gradle distribution executing this build.
     * <p>
     * When using the "Gradle Daemon", this may not be the same Gradle distribution that the build was started with.
     * If an existing daemon process is running that is deemed compatible (e.g. has the desired JVM characteristics)
     * then this daemon may be used instead of starting a new process and it may have been started from a different "gradle home".
     * However, it is guaranteed to be the same version of Gradle. For more information on the Gradle Daemon, please consult the
     * <a href="https://docs.gradle.org/current/userguide/gradle_daemon.html" target="_top">User Manual</a>.
     *
     * @return The home directory. May return null.
     * @since 0.8
     */
    @Nullable
    File getGradleHomeDir();

    /**
     * Returns the parent build of this build, if any.
     *
     * @return The parent build. May return null.
     * @since 0.9
     */
    @Nullable
    Gradle getParent();

    /**
     * Returns the root project of this build.
     *
     * @return The root project. Never returns null.
     * @throws IllegalStateException When called before the root project is available.
     * @since 0.8
     */
    @ForExternalUse
    Project getRootProject() throws IllegalStateException;

    /**
     * Adds an action to execute against the root project of this build.
     *
     * If the root project is already available, the action
     * is executed immediately. Otherwise, the action is executed when the root project becomes available.
     *
     * @param action The action to execute.
     * @since 1.0
     */
    void rootProject(Action<? super Project> action);

    /**
     * Adds an action to execute against all projects of this build.
     *
     * The action is executed immediately against all projects which are
     * already available. It is also executed as subsequent projects are added to this build.
     *
     * @param action The action to execute.
     * @since 1.0
     */
    void allprojects(Action<? super Project> action);

    /**
     * Returns the {@link TaskExecutionGraph} for this build.
     *
     * @return The task graph. Never returns null.
     * @since 0.8
     */
    TaskExecutionGraph getTaskGraph();

    /**
     * Returns the {@link StartParameter} used to start this build.
     *
     * @return The start parameter. Never returns null.
     * @since 0.8
     */
    StartParameter getStartParameter();

    /**
     * Adds a listener to this build, to receive notifications as projects are evaluated.
     *
     * @param listener The listener to add. Does nothing if this listener has already been added.
     * @return The added listener.
     * @since 0.8
     */
    ProjectEvaluationListener addProjectEvaluationListener(ProjectEvaluationListener listener);

    /**
     * Removes the given listener from this build.
     *
     * @param listener The listener to remove. Does nothing if this listener has not been added.
     * @since 0.8
     */
    void removeProjectEvaluationListener(ProjectEvaluationListener listener);

    /**
     * Gives access to the new Gradle build lifecycle callbacks.
     *
     * @since 8.8
     */
    @Incubating
    GradleLifecycle getLifecycle();

    /**
     * Adds a closure to be called immediately before a project is evaluated. The project is passed to the closure as a
     * parameter.
     *
     * @param closure The closure to execute.
     * @since 0.8
     */
    void beforeProject(Closure closure);

    /**
     * Adds an action to be called immediately before a project is evaluated.
     *
     * @param action The action to execute.
     * @since 3.4
     */
    void beforeProject(Action<? super Project> action);

    /**
     * Adds a closure to be called immediately after a project is evaluated.
     *
     * The project is passed to the closure as the first parameter. The project evaluation failure, if any,
     * is passed as the second parameter. Both parameters are optional.
     *
     * @param closure The closure to execute.
     * @since 0.8
     */
    void afterProject(Closure closure);

    /**
     * Adds an action to be called immediately after a project is evaluated.
     *
     * @param action The action to execute.
     * @since 3.4
     */
    void afterProject(Action<? super Project> action);

    /**
     * Adds an action to be called before the build settings have been loaded and evaluated.
     *
     * @param closure The action to execute.
     * @since 6.0
     */
    void beforeSettings(@DelegatesTo(Settings.class) Closure<?> closure);

    /**
     * Adds an action to be called before the build settings have been loaded and evaluated.
     *
     * @param action The action to execute.
     * @since 6.0
     */
    void beforeSettings(Action<? super Settings> action);

    /**
     * Adds a closure to be called when the build settings have been loaded and evaluated.
     *
     * The settings object is fully configured and is ready to use to load the build projects. The
     * {@link org.gradle.api.initialization.Settings} object is passed to the closure as a parameter.
     *
     * <p>If you call this method within a <code>settingsEvaluated</code> closure, the passed closure executes after
     * all previously added <code>settingsEvaluated</code> closures finish executing.</p>
     *
     * @param closure The closure to execute.
     * @since 0.9
     */
    void settingsEvaluated(Closure closure);

    /**
     * Adds an action to be called when the build settings have been loaded and evaluated.
     *
     * The settings object is fully configured and is ready to use to load the build projects.
     *
     * <p>If you call this method within a <code>settingsEvaluated</code> action, the passed action executes after
     * all previously added <code>settingsEvaluated</code> actions finish executing.</p>
     *
     * @param action The action to execute.
     * @since 3.4
     */
    void settingsEvaluated(Action<? super Settings> action);

    /**
     * Adds a closure to be called when the projects for the build have been created from the settings.
     *
     * None of the projects have been evaluated. This {@code Gradle} instance is passed to the closure as a parameter.
     * <p>
     * An example of hooking into the projectsLoaded to configure buildscript classpath from the init script.
     * <pre class='autoTested'>
     * //init.gradle
     * gradle.projectsLoaded {
     *   rootProject.buildscript {
     *     repositories {
     *       //...
     *     }
     *     dependencies {
     *       //...
     *     }
     *   }
     * }
     * </pre>
     *
     * @param closure The closure to execute.
     * @since 0.9
     */
    void projectsLoaded(Closure closure);

    /**
     * Adds an action to be called when the projects for the build have been created from the settings.
     *
     * None of the projects have been evaluated.
     *
     * @param action The action to execute.
     * @since 3.4
     */
    void projectsLoaded(Action<? super Gradle> action);

    /**
     * Adds a closure to be called when all projects for the build have been evaluated.
     *
     * The project objects are fully configured and are ready to use to populate the task graph.
     * This {@code Gradle} instance is passed to the closure as a parameter.
     *
     * @param closure The closure to execute.
     * @since 0.9
     */
    void projectsEvaluated(Closure closure);

    /**
     * Adds an action to be called when all projects for the build have been evaluated.
     *
     * The project objects are fully configured and are ready to use to populate the task graph.
     *
     * @param action The action to execute.
     * @since 3.4
     */
    void projectsEvaluated(Action<? super Gradle> action);

    /**
     * Adds a closure to be called when the build is completed.
     *
     * All selected tasks have been executed.
     * A {@link BuildResult} instance is passed to the closure as a parameter.
     *
     * @param closure The closure to execute.
     * @see org.gradle.api.flow.FlowProviders#getBuildWorkResult()
     * @deprecated This method is not supported when configuration caching is enabled.
     * @since 0.9
     */
    @Deprecated
    void buildFinished(Closure closure);

    /**
     * Adds an action to be called when the build is completed.
     *
     * All selected tasks have been executed.
     *
     * @param action The action to execute.
     * @see org.gradle.api.flow.FlowProviders#getBuildWorkResult()
     * @since 3.4
     * @deprecated This method is not supported when configuration caching is enabled.
     */
    @Deprecated
    void buildFinished(Action<? super BuildResult> action);

    /**
     * Adds a {@link BuildListener} to this Build instance.
     *
     * The listener is notified of events which occur during the execution of the build.
     *
     * <p>{@link BuildListener} is not supported when the
     * configuration cache is enabled. Check the individual
     * methods of {@link BuildListener} for compatible replacements.
     *
     * @param buildListener The listener to add.
     * @since 0.8
     */
    void addBuildListener(BuildListener buildListener);

    /**
     * Adds the given listener to this build. The listener may implement any of the given listener interfaces:
     *
     * <ul>
     * <li>{@link org.gradle.api.execution.TaskExecutionGraphListener}
     * <li>{@link org.gradle.api.ProjectEvaluationListener}
     * <li>{@link org.gradle.api.artifacts.DependencyResolutionListener}
     * </ul>
     *
     * <p>The following listener types can be used, but are not supported when configuration caching is enabled.
     * Their usage is deprecated and adding a listener of these types become an error in a future Gradle version:</p>
     *
     * <ul>
     * <li>{@link org.gradle.BuildListener}
     * <li>{@link org.gradle.api.execution.TaskExecutionListener}
     * <li>{@link org.gradle.api.execution.TaskActionListener}
     * <li>{@link org.gradle.api.tasks.testing.TestListener}
     * <li>{@link org.gradle.api.tasks.testing.TestOutputListener}
     * </ul>
     *
     * @param listener The listener to add. Does nothing if this listener has already been added.
     * @since 0.8
     */
    void addListener(Object listener);

    /**
     * Removes the given listener from this build.
     *
     * @param listener The listener to remove. Does nothing if this listener has not been added.
     * @since 0.8
     */
    void removeListener(Object listener);

    /**
     * Uses the given object as a logger.
     *
     * The logger object may implement any of the listener interfaces supported by
     * {@link #addListener(Object)}.
     * <p>
     * Each listener interface has exactly one associated logger. When you call this
     * method with a logger of a given listener type, the new logger will replace whichever logger is currently
     * associated with the listener type. This allows you to selectively replace the standard logging which Gradle
     * provides with your own implementation, for certain types of events.
     *
     * @param logger The logger to use.
     * @deprecated Will be removed in Gradle 10. Logging customization through listeners is no longer supported.
     * @since 0.9
     */
    @Deprecated
    void useLogger(Object logger);

    /**
     * Returns this {@code Gradle} instance.
     *
     * This method is useful in init scripts to explicitly access Gradle
     * properties and methods. For example, using <code>gradle.parent</code> can express your intent better than using
     * <code>parent</code>. This property also allows you to access Gradle properties from a scope where the property
     * may be hidden, such as, for example, from a method or closure.
     *
     * @return this. Never returns null.
     * @since 0.8
     */
    Gradle getGradle();

    /**
     * Returns the build services that are shared by all projects of this build.
     *
     * @since 6.1
     */
    BuildServiceRegistry getSharedServices();

    /**
     * Returns the included builds for this build.
     *
     * <p>The {@code buildSrc} build, if present, is not included in the returned collection,
     * even though it can be looked up by name via {@link #includedBuild(String)}. Use
     * {@link #getBuildLogicIncludedBuilds()} to obtain the builds that contribute build logic,
     * including {@code buildSrc}.</p>
     *
     * @since 3.1
     */
    Collection<IncludedBuild> getIncludedBuilds();

    /**
     * Returns the included build with the specified name for this build.
     *
     * <p>If this build has a {@code buildSrc} build, it can be looked up by passing
     * {@code "buildSrc"} as the name, even though it does not appear in
     * {@link #getIncludedBuilds()}. This allows referencing tasks in {@code buildSrc} via
     * {@link IncludedBuild#task(String)} the same way as for any other included build.</p>
     *
     * @throws UnknownDomainObjectException when there is no build with the given name
     * @since 3.1
     */
    IncludedBuild includedBuild(String name) throws UnknownDomainObjectException;

    /**
     * Returns the builds that contribute build logic to this build.
     *
     * <p>This is the subset of builds that exist to provide plugins rather than libraries, namely
     * the builds registered via {@code pluginManagement { includeBuild(...) }} together with the
     * {@code buildSrc} build, if present. Unlike {@link #getIncludedBuilds()}, this collection
     * includes {@code buildSrc} and excludes regular library {@code includeBuild(...)} builds.</p>
     *
     * @return the build logic builds for this build
     * @since 9.7.0
     */
    @Incubating
    Collection<IncludedBuild> getBuildLogicIncludedBuilds();

    /**
     * Provides access to methods to create various kinds of {@link org.gradle.api.provider.Provider} instances.
     *
     * @return the provider factory. Never returns null.
     * @since 9.4.0
     */
    @Incubating
    ProviderFactory getProviders();
}
