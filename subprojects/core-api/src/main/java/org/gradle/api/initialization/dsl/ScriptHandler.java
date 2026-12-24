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
package org.gradle.api.initialization.dsl;

import groovy.lang.Closure;
import groovy.lang.DelegatesTo;
import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.artifacts.ConfigurationContainer;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.artifacts.dsl.DependencyLockingHandler;
import org.gradle.api.artifacts.dsl.RepositoryHandler;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.net.URI;

/**
 * <p>A {@code ScriptHandler} allows you to manage the compilation and execution of a build script. You can declare the
 * classpath used to compile and execute a build script. This classpath is also used to load the plugins which the build
 * script uses.</p>
 *
 * <p>You can obtain a {@code ScriptHandler} instance using {@link org.gradle.api.Project#getBuildscript()} or {@link
 * org.gradle.api.Script#getBuildscript()}.</p>
 *
 * <p>To declare the script classpath, you use the {@link org.gradle.api.artifacts.dsl.DependencyHandler} provided by
 * {@link #getDependencies()} to attach dependencies to the {@value #CLASSPATH_CONFIGURATION} configuration. These
 * dependencies are resolved just prior to script compilation, and assembled into the classpath for the script.</p>
 *
 * <p>For most external dependencies you will also need to declare one or more repositories where the dependencies can
 * be found, using the {@link org.gradle.api.artifacts.dsl.RepositoryHandler} provided by {@link
 * #getRepositories()}.</p>
 * @since 0.7
 */
public interface ScriptHandler {
    /**
     * The name of the configuration used to assemble the script classpath.
     * @since 0.7
     */
    String CLASSPATH_CONFIGURATION = "classpath";

    /**
     * Returns the file containing the source for the script, if any.
     *
     * @return The source file. Returns null if the script source is not a file.
     * @since 0.9
     */
    @Nullable
    File getSourceFile();

    /**
     * Returns the URI for the script source, if any.
     *
     * @return The source URI. Returns null if the script source has no URI.
     * @since 0.9
     */
    @Nullable
    URI getSourceURI();

    /**
     * Returns a handler to create repositories which are used for retrieving dependencies for the script classpath.
     *
     * @return the repository handler. Never returns null.
     * @since 0.7
     */
    RepositoryHandler getRepositories();

    /**
     * Configures the repositories for the script dependencies. Executes the given closure against the {@link
     * RepositoryHandler} for this handler. The {@link RepositoryHandler} is passed to the closure as the closure's
     * delegate.
     *
     * @param configureClosure the closure to use to configure the repositories.
     * @since 0.7
     */
    void repositories(@DelegatesTo(value=RepositoryHandler.class, strategy=Closure.DELEGATE_FIRST) Closure configureClosure);

    /**
     * Configures the repositories for the script dependencies. Executes the given action against the {@link
     * RepositoryHandler} for this handler.
     *
     * @param action the action to use to configure the repositories.
     * @since 9.4.0
     */
    void repositories(Action<? super RepositoryHandler> action);

    /**
     * Returns the dependencies of the script. The returned dependency handler instance can be used for adding new
     * dependencies. For accessing already declared dependencies, the configurations can be used.
     *
     * @return the dependency handler. Never returns null.
     * @see #getConfigurations()
     * @since 0.7
     */
    DependencyHandler getDependencies();

    /**
     * Configures the dependencies for the script. Executes the given closure against the {@link DependencyHandler} for
     * this handler. The {@link DependencyHandler} is passed to the closure as the closure's delegate.
     *
     * @param configureClosure the closure to use to configure the dependencies.
     * @since 0.7
     */
    void dependencies(@DelegatesTo(value=DependencyHandler.class, strategy=Closure.DELEGATE_FIRST) Closure configureClosure);

    /**
     * Configures the dependencies for the script. Executes the given action against the {@link DependencyHandler} for
     * this handler.
     *
     * @param configureAction the action to use to configure the dependencies.
     * @since 10.0.0
     */
    @Incubating
    @kotlin.internal.LowPriorityInOverloadResolution // Kotlin callers keep resolving `dependencies {}` to the `DependencyHandlerScope` of `ScriptHandlerScope`
    void dependencies(Action<? super DependencyHandler> configureAction);

    /**
     * Returns the configurations of this handler. This usually contains a single configuration, called {@value
     * #CLASSPATH_CONFIGURATION}.
     *
     * @return The configuration of this handler.
     * @since 0.7
     */
    ConfigurationContainer getConfigurations();

    /**
     * Configures the configurations for the script. Executes the given action against the {@link ConfigurationContainer} for
     * this handler.
     *
     * @param action The action used to configure the script configurations.
     *
     * @since 8.4
     */
    void configurations(Action<? super ConfigurationContainer> action);

    /**
     * Provides access to configuring dependency locking
     *
     * @return the {@link DependencyLockingHandler}
     *
     * @since 6.1
     */
    DependencyLockingHandler getDependencyLocking();

    /**
     * Configures dependency locking for the script. Executes the given closure against the {@link DependencyLockingHandler} for
     * this handler. The {@link DependencyLockingHandler} is passed to the closure as the closure's delegate.
     *
     * @param configureClosure the closure to use to configure dependency locking.
     * @since 6.1
     */
    void dependencyLocking(@DelegatesTo(value=DependencyLockingHandler.class, strategy=Closure.DELEGATE_FIRST) Closure configureClosure);

    /**
     * Configures dependency locking for the script. Executes the given action against the {@link DependencyLockingHandler} for
     * this handler.
     *
     * @param action the action to use to configure dependency locking.
     * @since 9.4.0
     */
    void dependencyLocking(Action<? super DependencyLockingHandler> action);

    /**
     * Returns the {@code ClassLoader} which contains the classpath for this script.
     *
     * @return The ClassLoader. Never returns null.
     * @since 0.7
     */
    ClassLoader getClassLoader();
}
