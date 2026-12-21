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
import org.gradle.api.jvm.ModularitySpec;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Nested;
import org.gradle.jvm.toolchain.JavaCompiler;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link JavaCompile} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface JavaCompileParameters extends AbstractCompileParameters {

    /**
     * The lazy form of the compilation options.
     *
     * @see JavaCompile#getOptions()
     * @since 10.0.0
     */
    CompileOptionsParameters getOptions();

    /**
     * Configures the compilation options.
     *
     * @since 10.0.0
     */
    default void options(Action<? super CompileOptionsParameters> action) {
        action.execute(getOptions());
    }

    /**
     * The compiler to use.
     *
     * <p>The same object as {@link JavaCompile#getJavaCompiler()}.</p>
     *
     * @since 10.0.0
     */
    Property<JavaCompiler> getJavaCompiler();

    // @Nested only makes Gradle create the object: the parameters object is not walked for inputs
    /**
     * The module path handling.
     *
     * <p>The same object as {@link JavaCompile#getModularity()}.</p>
     *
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
}
