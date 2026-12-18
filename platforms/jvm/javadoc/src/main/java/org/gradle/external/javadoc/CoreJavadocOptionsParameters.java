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


package org.gradle.external.javadoc;

import org.gradle.api.Incubating;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.jspecify.annotations.NullMarked;

import java.io.File;

/**
 * The lazy form of {@link CoreJavadocOptions}.
 *
 * <p>The options of a {@link org.gradle.api.tasks.javadoc.Javadoc} task are reached through
 * {@code javadoc.parameters.options}. The eager getters and setters of {@code javadoc.options} read and write the same values.</p>
 *
 * <p>Options added with {@link CoreJavadocOptions#addStringOption(String, String)} and the other {@code add...Option} methods
 * have no lazy form.</p>
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface CoreJavadocOptionsParameters {

    /**
     * The {@code -overview} file, as a path.
     *
     * @see CoreJavadocOptions#getOverview()
     * @since 10.0.0
     */
    Property<String> getOverview();

    /**
     * The lowest visibility of the members to document.
     *
     * @see CoreJavadocOptions#getMemberLevel()
     * @since 10.0.0
     */
    Property<JavadocMemberLevel> getMemberLevel();

    /**
     * The class name of the doclet.
     *
     * @see CoreJavadocOptions#getDoclet()
     * @since 10.0.0
     */
    Property<String> getDoclet();

    /**
     * The class path of the doclet. Relative files and duplicates are kept as they are set.
     *
     * @see CoreJavadocOptions#getDocletpath()
     * @since 10.0.0
     */
    ListProperty<File> getDocletpath();

    /**
     * The Java language version of the source, {@code -source}.
     *
     * @see CoreJavadocOptions#getSource()
     * @since 10.0.0
     */
    Property<String> getSource();

    /**
     * The {@code -classpath} of the options. The task sets it when it runs.
     *
     * @see CoreJavadocOptions#getClasspath()
     * @since 10.0.0
     */
    ListProperty<File> getClasspath();

    /**
     * The {@code --module-path} of the options. The task sets it when it runs.
     *
     * @see CoreJavadocOptions#getModulePath()
     * @since 10.0.0
     */
    ListProperty<File> getModulePath();

    /**
     * The {@code -bootclasspath}.
     *
     * @see CoreJavadocOptions#getBootClasspath()
     * @since 10.0.0
     */
    ListProperty<File> getBootClasspath();

    /**
     * The {@code -extdirs}.
     *
     * @see CoreJavadocOptions#getExtDirs()
     * @since 10.0.0
     */
    ListProperty<File> getExtDirs();

    /**
     * The output level of the tool. The convention is {@link JavadocOutputLevel#QUIET}.
     *
     * @see CoreJavadocOptions#getOutputLevel()
     * @since 10.0.0
     */
    Property<JavadocOutputLevel> getOutputLevel();

    /**
     * Whether {@code -breakiterator} is passed. The convention is {@code false}.
     *
     * @see CoreJavadocOptions#isBreakIterator()
     * @since 10.0.0
     */
    Property<Boolean> getBreakIterator();

    /**
     * The {@code -locale}.
     *
     * @see CoreJavadocOptions#getLocale()
     * @since 10.0.0
     */
    Property<String> getLocale();

    /**
     * The encoding of the source files.
     *
     * @see CoreJavadocOptions#getEncoding()
     * @since 10.0.0
     */
    Property<String> getEncoding();

    /**
     * The flags for the JVM of the tool, without the {@code -J} prefix.
     *
     * @see CoreJavadocOptions#getJFlags()
     * @since 10.0.0
     */
    ListProperty<String> getJFlags();

    /**
     * Additional option files, passed with {@code @}.
     *
     * @see CoreJavadocOptions#getOptionFiles()
     * @since 10.0.0
     */
    ListProperty<File> getOptionFiles();

    /**
     * The names of the source files. The task sets them when it runs.
     *
     * @see CoreJavadocOptions#getSourceNames()
     * @since 10.0.0
     */
    ListProperty<String> getSourceNames();
}
