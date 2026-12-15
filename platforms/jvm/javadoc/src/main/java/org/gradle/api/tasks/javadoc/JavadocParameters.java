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


package org.gradle.api.tasks.javadoc;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.jvm.ModularitySpec;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.SourceTaskParameters;
import org.gradle.external.javadoc.StandardJavadocDocletOptionsParameters;
import org.gradle.jvm.toolchain.JavadocTool;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link Javadoc} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface JavadocParameters extends SourceTaskParameters {

    /**
     * The directory to generate the documentation into.
     *
     * <p>The same object as {@link Javadoc#getDestinationDirectory()}.</p>
     *
     * @since 10.0.0
     */
    DirectoryProperty getDestinationDirectory();

    /**
     * The amount of memory allocated to the tool.
     *
     * @see Javadoc#getMaxMemory()
     * @since 10.0.0
     */
    Property<String> getMaxMemory();

    /**
     * The title for the generated documentation.
     *
     * @see Javadoc#getTitle()
     * @since 10.0.0
     */
    Property<String> getTitle();

    /**
     * The classpath to use to resolve type references in the source code.
     *
     * @see Javadoc#getClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getClasspath();

    /**
     * Whether the task fails when the tool reports errors. The convention is {@code true}.
     *
     * @see Javadoc#isFailOnError()
     * @since 10.0.0
     */
    Property<Boolean> getFailOnError();

    /**
     * The Javadoc executable to use.
     *
     * @see Javadoc#getExecutable()
     * @since 10.0.0
     */
    Property<String> getExecutable();

    /**
     * The Javadoc tool to use.
     *
     * <p>The same object as {@link Javadoc#getJavadocTool()}.</p>
     *
     * @since 10.0.0
     */
    Property<JavadocTool> getJavadocTool();

    // @Nested only makes Gradle create the object: the parameters object is not walked for inputs
    /**
     * The module path handling.
     *
     * <p>The same object as {@link Javadoc#getModularity()}.</p>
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

    /**
     * The lazy form of the options of the tool.
     *
     * <p>The task always uses the standard doclet options, so this is the lazy form of {@link org.gradle.external.javadoc.StandardJavadocDocletOptions}.</p>
     *
     * @see Javadoc#getOptions()
     * @since 10.0.0
     */
    StandardJavadocDocletOptionsParameters getOptions();

    /**
     * Configures the options of the tool.
     *
     * @since 10.0.0
     */
    default void options(Action<? super StandardJavadocDocletOptionsParameters> action) {
        action.execute(getOptions());
    }
}
