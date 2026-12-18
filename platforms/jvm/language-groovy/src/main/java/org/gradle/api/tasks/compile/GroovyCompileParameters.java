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

package org.gradle.api.tasks.compile;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link GroovyCompile} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface GroovyCompileParameters extends AbstractCompileParameters {

    /**
     * The lazy form of the Java compilation options.
     *
     * @see GroovyCompile#getOptions()
     * @since 10.0.0
     */
    CompileOptionsParameters getOptions();

    /**
     * Configures the Java compilation options.
     *
     * @since 10.0.0
     */
    default void options(Action<? super CompileOptionsParameters> action) {
        action.execute(getOptions());
    }

    /**
     * The lazy form of the Groovy compilation options.
     *
     * @see GroovyCompile#getGroovyOptions()
     * @since 10.0.0
     */
    GroovyCompileOptionsParameters getGroovyOptions();

    /**
     * Configures the Groovy compilation options.
     *
     * @since 10.0.0
     */
    default void groovyOptions(Action<? super GroovyCompileOptionsParameters> action) {
        action.execute(getGroovyOptions());
    }

    /**
     * The classpath containing the version of Groovy to use for compilation.
     *
     * @see GroovyCompile#getGroovyClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getGroovyClasspath();

    /**
     * The classpath containing AST transformations and their dependencies.
     *
     * <p>The same object as {@link GroovyCompile#getAstTransformationClasspath()}.</p>
     *
     * @since 10.0.0
     */
    ConfigurableFileCollection getAstTransformationClasspath();

    /**
     * The toolchain {@link JavaLauncher} to use for executing the Groovy compiler.
     *
     * <p>The same object as {@link GroovyCompile#getJavaLauncher()}.</p>
     *
     * @since 10.0.0
     */
    Property<JavaLauncher> getJavaLauncher();
}
