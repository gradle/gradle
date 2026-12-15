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

package org.gradle.language.scala.tasks;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.compile.AbstractCompileParameters;
import org.gradle.api.tasks.compile.CompileOptionsParameters;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of an {@link AbstractScalaCompile} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface AbstractScalaCompileParameters extends AbstractCompileParameters {

    /**
     * The lazy form of the Java compilation options.
     *
     * @see AbstractScalaCompile#getOptions()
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
     * The lazy form of the Scala compilation options.
     *
     * @see AbstractScalaCompile#getScalaCompileOptions()
     * @since 10.0.0
     */
    BaseScalaCompileOptionsParameters getScalaCompileOptions();

    /**
     * Configures the Scala compilation options.
     *
     * @since 10.0.0
     */
    default void scalaCompileOptions(Action<? super BaseScalaCompileOptionsParameters> action) {
        action.execute(getScalaCompileOptions());
    }

    /**
     * The toolchain {@link JavaLauncher} to use for executing the Scala compiler.
     *
     * <p>The same object as {@link AbstractScalaCompile#getJavaLauncher()}.</p>
     *
     * @since 10.0.0
     */
    Property<JavaLauncher> getJavaLauncher();

    /**
     * The analysis mapping files of other Scala compile tasks, for incremental compilation.
     *
     * <p>The same object as {@link AbstractScalaCompile#getAnalysisFiles()}.</p>
     *
     * @since 10.0.0
     */
    ConfigurableFileCollection getAnalysisFiles();

    /**
     * The analysis mapping file of this task.
     *
     * <p>The same object as {@link AbstractScalaCompile#getAnalysisMappingFile()}.</p>
     *
     * @since 10.0.0
     */
    RegularFileProperty getAnalysisMappingFile();
}
