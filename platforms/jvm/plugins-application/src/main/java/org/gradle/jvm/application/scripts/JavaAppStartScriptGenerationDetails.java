/*
 * Copyright 2024 the original author or authors.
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

package org.gradle.jvm.application.scripts;

import org.gradle.api.Incubating;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Details for generating Java-based application start scripts.
 * @since 2.4
 */
public interface JavaAppStartScriptGenerationDetails {

    /**
     * The display name of the application
     * @since 2.4
     */
    String getApplicationName();

    /**
     * The Git revision or tag
     *
     * @since 9.4.0
     */
    @Incubating
    String getGitRef();

    /**
     * The environment variable to use to provide additional options to the JVM
     * @since 2.4
     */
    String getOptsEnvironmentVar();

    /**
     * The name of an environment variable for custom templates to use to control the exit value (Windows only).
     * It is derived from the application name, for example {@code MY_APP_EXIT_CONSOLE} for an application named {@code myApp}.
     * The default start scripts don't use it.
     *
     * @since 2.4
     * @deprecated Deprecated in Gradle 10.1.0 and will be removed in Gradle 11.0.0. Custom templates should write the environment variable name directly.
     */
    @Deprecated
    String getExitEnvironmentVar();

    /**
     * Returns the main class name.
     *
     * @since 2.4
     */
    String getMainClassName();

    /**
     * The default JVM options that are always passed to the application.
     *
     * @return the default JVM options
     * @since 2.4
     */
    List<String> getDefaultJvmOpts();

    /**
     * The classpath, relative to the application home directory.
     * @since 2.4
     */
    List<String> getClasspath();

    /**
     * The module path, relative to the application home directory.
     *
     * @since 6.4
     */
    List<String> getModulePath();

    /**
     * The path of the script, relative to the application home directory.
     * @since 2.4
     */
    String getScriptRelPath();

    /**
     * This system property to use to pass the script name to the application. May be null.
     * @since 2.4
     */
    @Nullable
    String getAppNameSystemProperty();
}
