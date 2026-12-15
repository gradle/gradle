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

import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.resources.TextResource;
import org.gradle.api.tasks.SourceTaskParameters;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link Groovydoc} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface GroovydocParameters extends SourceTaskParameters {

    /**
     * The directory to generate the documentation into.
     *
     * <p>The same object as {@link Groovydoc#getDestinationDirectory()}.</p>
     *
     * @since 10.0.0
     */
    DirectoryProperty getDestinationDirectory();

    /**
     * The classpath containing the Groovy library to be used.
     *
     * @see Groovydoc#getGroovyClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getGroovyClasspath();

    /**
     * The classpath used to locate classes referenced by the documented sources.
     *
     * @see Groovydoc#getClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getClasspath();

    /**
     * Whether to create class and package usage pages.
     *
     * @see Groovydoc#isUse()
     * @since 10.0.0
     */
    Property<Boolean> getUse();

    /**
     * Whether to leave out the timestamp in the hidden comment of each generated page.
     *
     * @see Groovydoc#isNoTimestamp()
     * @since 10.0.0
     */
    Property<Boolean> getNoTimestamp();

    /**
     * Whether to leave out the version stamp in the hidden comment of each generated page.
     *
     * @see Groovydoc#isNoVersionStamp()
     * @since 10.0.0
     */
    Property<Boolean> getNoVersionStamp();

    /**
     * The browser window title for the documentation.
     *
     * @see Groovydoc#getWindowTitle()
     * @since 10.0.0
     */
    Property<String> getWindowTitle();

    /**
     * The title for the package index (first) page.
     *
     * @see Groovydoc#getDocTitle()
     * @since 10.0.0
     */
    Property<String> getDocTitle();

    /**
     * The HTML header for each page.
     *
     * @see Groovydoc#getHeader()
     * @since 10.0.0
     */
    Property<String> getHeader();

    /**
     * The HTML footer for each page.
     *
     * @see Groovydoc#getFooter()
     * @since 10.0.0
     */
    Property<String> getFooter();

    /**
     * The text of the overview page.
     *
     * @see Groovydoc#getOverviewText()
     * @since 10.0.0
     */
    Property<TextResource> getOverviewText();

    /**
     * The links to Groovydoc or Javadoc output at the given URLs.
     *
     * @see Groovydoc#getLinks()
     * @since 10.0.0
     */
    SetProperty<Groovydoc.Link> getLinks();

    /**
     * The most restrictive access level to include in the documentation.
     *
     * <p>The same object as {@link Groovydoc#getAccess()}.</p>
     *
     * @since 10.0.0
     */
    Property<GroovydocAccess> getAccess();

    /**
     * Whether to include author paragraphs.
     *
     * <p>The same object as {@link Groovydoc#getIncludeAuthor()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getIncludeAuthor();

    /**
     * Whether to process scripts.
     *
     * <p>The same object as {@link Groovydoc#getProcessScripts()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getProcessScripts();

    /**
     * Whether to include the main method for scripts.
     *
     * <p>The same object as {@link Groovydoc#getIncludeMainForScripts()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getIncludeMainForScripts();

    /**
     * The Java version to use when parsing sources.
     *
     * <p>The same object as {@link Groovydoc#getJavaVersion()}.</p>
     *
     * @since 10.0.0
     */
    Property<JavaLanguageVersion> getJavaVersion();

    /**
     * Whether to show internal classes and members.
     *
     * <p>The same object as {@link Groovydoc#getShowInternal()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getShowInternal();

    /**
     * Whether to leave out the index page.
     *
     * <p>The same object as {@link Groovydoc#getNoIndex()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getNoIndex();

    /**
     * Whether to leave out the deprecated list page.
     *
     * <p>The same object as {@link Groovydoc#getNoDeprecatedList()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getNoDeprecatedList();

    /**
     * Whether to leave out the help page.
     *
     * <p>The same object as {@link Groovydoc#getNoHelp()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getNoHelp();

    /**
     * The syntax highlighter to use.
     *
     * <p>The same object as {@link Groovydoc#getSyntaxHighlighter()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getSyntaxHighlighter();

    /**
     * The theme to use.
     *
     * <p>The same object as {@link Groovydoc#getTheme()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getTheme();

    /**
     * The language of preformatted code blocks.
     *
     * <p>The same object as {@link Groovydoc#getPreLanguage()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getPreLanguage();

    /**
     * Additional style sheets.
     *
     * <p>The same object as {@link Groovydoc#getAdditionalStylesheets()}.</p>
     *
     * @since 10.0.0
     */
    ConfigurableFileCollection getAdditionalStylesheets();

    /**
     * The toolchain {@link JavaLauncher} to use for executing Groovydoc.
     *
     * <p>The same object as {@link Groovydoc#getJavaLauncher()}.</p>
     *
     * @since 10.0.0
     */
    Property<JavaLauncher> getJavaLauncher();

    /**
     * The amount of memory allocated to the Groovydoc process.
     *
     * <p>The same object as {@link Groovydoc#getMaxMemory()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getMaxMemory();
}
