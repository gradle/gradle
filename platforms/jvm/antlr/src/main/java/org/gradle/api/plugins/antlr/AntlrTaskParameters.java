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

package org.gradle.api.plugins.antlr;

import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.SourceTaskParameters;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of an {@link AntlrTask}.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface AntlrTaskParameters extends SourceTaskParameters {

    /**
     * Whether ANTLR prints a trace of the generated parser at run time.
     *
     * @see AntlrTask#isTrace()
     * @since 10.0.0
     */
    Property<Boolean> getTrace();

    /**
     * Whether ANTLR prints a trace of the generated lexer at run time.
     *
     * @see AntlrTask#isTraceLexer()
     * @since 10.0.0
     */
    Property<Boolean> getTraceLexer();

    /**
     * Whether ANTLR prints a trace of the generated parser rules at run time.
     *
     * @see AntlrTask#isTraceParser()
     * @since 10.0.0
     */
    Property<Boolean> getTraceParser();

    /**
     * Whether ANTLR prints a trace of the generated tree walker at run time.
     *
     * @see AntlrTask#isTraceTreeWalker()
     * @since 10.0.0
     */
    Property<Boolean> getTraceTreeWalker();

    /**
     * The maximum heap size for the ANTLR worker process.
     *
     * @see AntlrTask#getMaxHeapSize()
     * @since 10.0.0
     */
    Property<String> getMaxHeapSize();

    /**
     * The additional arguments passed to ANTLR.
     *
     * @see AntlrTask#getArguments()
     * @since 10.0.0
     */
    ListProperty<String> getArguments();

    /**
     * The directory to generate the parser source files into.
     *
     * @see AntlrTask#getOutputDirectory()
     * @since 10.0.0
     */
    DirectoryProperty getOutputDirectory();

    /**
     * The class path containing the ANTLR library to be used.
     *
     * @see AntlrTask#getAntlrClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getAntlrClasspath();

    /**
     * The package name of the generated files.
     *
     * <p>The same object as {@link AntlrTask#getPackageName()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getPackageName();
}
