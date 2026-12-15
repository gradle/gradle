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
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.jspecify.annotations.NullMarked;

import java.io.File;
import java.util.List;

/**
 * The lazy form of {@link StandardJavadocDocletOptions}.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface StandardJavadocDocletOptionsParameters extends CoreJavadocOptionsParameters {

    /**
     * The {@code -d} directory. When it has no value, the task uses its own destination directory.
     *
     * @see StandardJavadocDocletOptions#getDestinationDirectory()
     * @since 10.0.0
     */
    Property<File> getDestinationDirectory();

    /**
     * Whether {@code -use} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isUse()
     * @since 10.0.0
     */
    Property<Boolean> getUse();

    /**
     * Whether {@code -version} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isVersion()
     * @since 10.0.0
     */
    Property<Boolean> getVersion();

    /**
     * Whether {@code -author} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isAuthor()
     * @since 10.0.0
     */
    Property<Boolean> getAuthor();

    /**
     * Whether {@code -splitindex} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isSplitIndex()
     * @since 10.0.0
     */
    Property<Boolean> getSplitIndex();

    /**
     * The {@code -windowtitle}. When it has no value, the task uses its title.
     *
     * @see StandardJavadocDocletOptions#getWindowTitle()
     * @since 10.0.0
     */
    Property<String> getWindowTitle();

    /**
     * The {@code -header}.
     *
     * @see StandardJavadocDocletOptions#getHeader()
     * @since 10.0.0
     */
    Property<String> getHeader();

    /**
     * The {@code -doctitle}. When it has no value, the task uses its title.
     *
     * @see StandardJavadocDocletOptions#getDocTitle()
     * @since 10.0.0
     */
    Property<String> getDocTitle();

    /**
     * The {@code -footer}.
     *
     * @see StandardJavadocDocletOptions#getFooter()
     * @since 10.0.0
     */
    Property<String> getFooter();

    /**
     * The {@code -bottom}.
     *
     * @see StandardJavadocDocletOptions#getBottom()
     * @since 10.0.0
     */
    Property<String> getBottom();

    /**
     * The URLs passed with {@code -link}.
     *
     * @see StandardJavadocDocletOptions#getLinks()
     * @since 10.0.0
     */
    ListProperty<String> getLinks();

    /**
     * The links passed with {@code -linkoffline}.
     *
     * @see StandardJavadocDocletOptions#getLinksOffline()
     * @since 10.0.0
     */
    ListProperty<JavadocOfflineLink> getLinksOffline();

    /**
     * Whether {@code -linksource} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isLinkSource()
     * @since 10.0.0
     */
    Property<Boolean> getLinkSource();

    /**
     * The package groups passed with {@code -group}, by group name.
     *
     * @see StandardJavadocDocletOptions#getGroups()
     * @since 10.0.0
     */
    MapProperty<String, List<String>> getGroups();

    /**
     * Whether {@code -nodeprecated} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isNoDeprecated()
     * @since 10.0.0
     */
    Property<Boolean> getNoDeprecated();

    /**
     * Whether {@code -nodeprecatedlist} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isNoDeprecatedList()
     * @since 10.0.0
     */
    Property<Boolean> getNoDeprecatedList();

    /**
     * Whether {@code -nosince} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isNoSince()
     * @since 10.0.0
     */
    Property<Boolean> getNoSince();

    /**
     * Whether {@code -notree} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isNoTree()
     * @since 10.0.0
     */
    Property<Boolean> getNoTree();

    /**
     * Whether {@code -noindex} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isNoIndex()
     * @since 10.0.0
     */
    Property<Boolean> getNoIndex();

    /**
     * Whether {@code -nohelp} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isNoHelp()
     * @since 10.0.0
     */
    Property<Boolean> getNoHelp();

    /**
     * Whether {@code -nonavbar} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isNoNavBar()
     * @since 10.0.0
     */
    Property<Boolean> getNoNavBar();

    /**
     * The {@code -helpfile}. A relative file is kept as it is set.
     *
     * @see StandardJavadocDocletOptions#getHelpFile()
     * @since 10.0.0
     */
    Property<File> getHelpFile();

    /**
     * The {@code -stylesheetfile}. A relative file is kept as it is set.
     *
     * @see StandardJavadocDocletOptions#getStylesheetFile()
     * @since 10.0.0
     */
    Property<File> getStylesheetFile();

    /**
     * Whether {@code -serialwarn} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isSerialWarn()
     * @since 10.0.0
     */
    Property<Boolean> getSerialWarn();

    /**
     * The {@code -charset}.
     *
     * @see StandardJavadocDocletOptions#getCharSet()
     * @since 10.0.0
     */
    Property<String> getCharSet();

    /**
     * The {@code -docencoding}.
     *
     * @see StandardJavadocDocletOptions#getDocEncoding()
     * @since 10.0.0
     */
    Property<String> getDocEncoding();

    /**
     * Whether {@code -keywords} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isKeyWords()
     * @since 10.0.0
     */
    Property<Boolean> getKeyWords();

    /**
     * The custom tags passed with {@code -tag}.
     *
     * @see StandardJavadocDocletOptions#getTags()
     * @since 10.0.0
     */
    ListProperty<String> getTags();

    /**
     * The taglet classes passed with {@code -taglet}.
     *
     * @see StandardJavadocDocletOptions#getTaglets()
     * @since 10.0.0
     */
    ListProperty<String> getTaglets();

    /**
     * The {@code -tagletpath}. Relative files and duplicates are kept as they are set.
     *
     * @see StandardJavadocDocletOptions#getTagletPath()
     * @since 10.0.0
     */
    ListProperty<File> getTagletPath();

    /**
     * Whether {@code -docfilessubdirs} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isDocFilesSubDirs()
     * @since 10.0.0
     */
    Property<Boolean> getDocFilesSubDirs();

    /**
     * The {@code -excludedocfilessubdir} names.
     *
     * @see StandardJavadocDocletOptions#getExcludeDocFilesSubDir()
     * @since 10.0.0
     */
    ListProperty<String> getExcludeDocFilesSubDir();

    /**
     * The {@code -noqualifier} packages.
     *
     * @see StandardJavadocDocletOptions#getNoQualifiers()
     * @since 10.0.0
     */
    ListProperty<String> getNoQualifiers();

    /**
     * Whether {@code -notimestamp} is passed. The convention is {@code true}.
     *
     * @see StandardJavadocDocletOptions#isNoTimestamp()
     * @since 10.0.0
     */
    Property<Boolean> getNoTimestamp();

    /**
     * Whether {@code -nocomment} is passed. The convention is {@code false}.
     *
     * @see StandardJavadocDocletOptions#isNoComment()
     * @since 10.0.0
     */
    Property<Boolean> getNoComment();
}
