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

package org.gradle.jvm.application.tasks;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.jvm.ModularitySpec;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.TaskParameters;
import org.gradle.jvm.application.scripts.ScriptGenerator;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link CreateStartScripts} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface CreateStartScriptsParameters extends TaskParameters {

    /**
     * The application's name.
     *
     * @see CreateStartScripts#getApplicationName()
     * @since 10.0.0
     */
    Property<String> getApplicationName();

    /**
     * The environment variable to use to provide additional options to the JVM.
     *
     * <p>Holds only a value that was set. When it has no value, {@link CreateStartScripts#getOptsEnvironmentVar()}
     * derives the name from the application name.</p>
     *
     * @see CreateStartScripts#getOptsEnvironmentVar()
     * @since 10.0.0
     */
    Property<String> getOptsEnvironmentVar();

    /**
     * The directory to write the scripts into in the distribution.
     *
     * @see CreateStartScripts#getExecutableDir()
     * @since 10.0.0
     */
    Property<String> getExecutableDir();

    /**
     * The application's default JVM options.
     *
     * @see CreateStartScripts#getDefaultJvmOpts()
     * @since 10.0.0
     */
    ListProperty<String> getDefaultJvmOpts();

    /**
     * The class path for the application.
     *
     * @see CreateStartScripts#getClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getClasspath();

    /**
     * The main module name used to start the modular Java application.
     *
     * @see CreateStartScripts#getMainModule()
     * @since 10.0.0
     */
    Property<String> getMainModule();

    /**
     * The main class name used to start the Java application.
     *
     * @see CreateStartScripts#getMainClass()
     * @since 10.0.0
     */
    Property<String> getMainClass();

    /**
     * The Git reference of the start script templates.
     *
     * @see CreateStartScripts#getGitRef()
     * @since 10.0.0
     */
    Property<String> getGitRef();

    // @Nested only makes Gradle create the object: the parameters object is not walked for inputs
    /**
     * The module path handling.
     *
     * @see CreateStartScripts#getModularity()
     * @since 10.0.0
     */
    @Nested
    ModularitySpec getModularity();

    /**
     * Configures the module path handling.
     *
     * @since 10.0.0
     */
    default void modularity(Action<? super ModularitySpec> action) {
        action.execute(getModularity());
    }

    /**
     * The directory to write the scripts into.
     *
     * @see CreateStartScripts#getOutputDirectory()
     * @since 10.0.0
     */
    DirectoryProperty getOutputDirectory();

    /**
     * The full path to the Unix script.
     *
     * @see CreateStartScripts#getUnixScriptFile()
     * @since 10.0.0
     */
    RegularFileProperty getUnixScriptFile();

    /**
     * The full path to the Windows script.
     *
     * @see CreateStartScripts#getWindowsScriptFile()
     * @since 10.0.0
     */
    RegularFileProperty getWindowsScriptFile();

    /**
     * The generator of the Unix script.
     *
     * @see CreateStartScripts#getUnixStartScriptGenerator()
     * @since 10.0.0
     */
    Property<ScriptGenerator> getUnixStartScriptGenerator();

    /**
     * The generator of the Windows script.
     *
     * @see CreateStartScripts#getWindowsStartScriptGenerator()
     * @since 10.0.0
     */
    Property<ScriptGenerator> getWindowsStartScriptGenerator();
}
