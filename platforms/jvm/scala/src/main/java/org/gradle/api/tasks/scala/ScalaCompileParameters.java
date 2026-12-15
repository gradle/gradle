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

package org.gradle.api.tasks.scala;

import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.model.ManagedType;
import org.gradle.language.scala.tasks.AbstractScalaCompileParameters;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link ScalaCompile} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface ScalaCompileParameters extends AbstractScalaCompileParameters {

    /**
     * The classpath to use to load the Scala compiler.
     *
     * @see ScalaCompile#getScalaClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getScalaClasspath();

    /**
     * The Scala compiler plugins to use.
     *
     * @see ScalaCompile#getScalaCompilerPlugins()
     * @since 10.0.0
     */
    ConfigurableFileCollection getScalaCompilerPlugins();

    /**
     * The classpath to use to load the Zinc incremental compiler.
     *
     * @see ScalaCompile#getZincClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getZincClasspath();
}
