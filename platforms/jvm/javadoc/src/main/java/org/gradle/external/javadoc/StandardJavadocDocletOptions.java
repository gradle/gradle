/*
 * Copyright 2009 the original author or authors.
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

import com.google.common.collect.Sets;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.internal.provider.views.ConfigurableFileCollectionListView;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.external.javadoc.internal.GroupsJavadocOptionFileOption;
import org.gradle.external.javadoc.internal.JavadocOptionFile;
import org.gradle.external.javadoc.internal.LinksOfflineJavadocOptionFileOption;
import org.gradle.internal.instrumentation.api.annotations.BytecodeUpgrade;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.gradle.api.tasks.PathSensitivity.NAME_ONLY;

/**
 * Provides the options for the standard Javadoc doclet.
 * @since 0.7
 */
public abstract class StandardJavadocDocletOptions extends CoreJavadocOptions implements MinimalJavadocOptions {
    private static final String OPTION_D = "d";
    private static final String OPTION_USE = "use";
    private static final String OPTION_VERSION = "version";
    private static final String OPTION_AUTHOR = "author";
    private static final String OPTION_SPLITINDEX = "splitindex";
    private static final String OPTION_HEADER = "header";
    private static final String OPTION_WINDOWTITLE = "windowtitle";
    private static final String OPTION_DOCTITLE = "doctitle";
    private static final String OPTION_FOOTER = "footer";
    private static final String OPTION_BOTTOM = "bottom";
    private static final String OPTION_LINK = "link";
    private static final String OPTION_LINKOFFLINE = "linkoffline";
    private static final String OPTION_LINKSOURCE = "linksource";
    private static final String OPTION_GROUP = "group";
    private static final String OPTION_NODEPRECATED = "nodeprecated";
    private static final String OPTION_NODEPRECATEDLIST = "nodeprecatedlist";
    private static final String OPTION_NOSINCE = "nosince";
    private static final String OPTION_NOTREE = "notree";
    private static final String OPTION_NOINDEX = "noindex";
    private static final String OPTION_NOHELP = "nohelp";
    private static final String OPTION_NONAVBAR = "nonavbar";
    private static final String OPTION_HELPFILE = "helpfile";
    private static final String OPTION_STYLESHEETFILE = "stylesheetfile";
    private static final String OPTION_SERIALWARN = "serialwarn";
    private static final String OPTION_CHARSET = "charset";
    private static final String OPTION_DOENCODING = "docencoding";
    private static final String OPTION_KEYWORDS = "keywords";
    private static final String OPTION_TAG = "tag";
    private static final String OPTION_TAGLET = "taglet";
    private static final String OPTION_TAGLETPATH = "tagletpath";
    private static final String OPTION_DOCFILESSUBDIRS = "docfilessubdirs";
    private static final String OPTION_EXCLUDEDOCFILESSUBDIR = "excludedocfilessubdir";
    private static final String OPTION_NOQUALIFIER = "noqualifier";
    private static final String OPTION_NOTIMESTAMP = "notimestamp";
    private static final String OPTION_NOCOMMENT = "nocomment";


    /**
     * Standard options which are known, and have corresponding fields in this class.
     *
     * @since 7.5
     */
    @Incubating
    private final Set<String> knownStandardOptionNames;

    /**
     * Creates a new {@code StandardJavadocDocletOptions}.
     *
     * @since 0.7
     */
    @Inject
    public StandardJavadocDocletOptions() {
        this(new JavadocOptionFile());
    }

    /**
     * Creates a new {@code StandardJavadocDocletOptions}.
     *
     * @since 0.7
     */
    @SuppressWarnings("this-escape")
    public StandardJavadocDocletOptions(JavadocOptionFile javadocOptionFile) {
        super(javadocOptionFile);

        addFileOption(OPTION_D);
        addBooleanOption(OPTION_USE);
        addBooleanOption(OPTION_VERSION);
        addBooleanOption(OPTION_AUTHOR);
        addBooleanOption(OPTION_SPLITINDEX);
        addStringOption(OPTION_HEADER);
        addStringOption(OPTION_WINDOWTITLE);
        addStringOption(OPTION_DOCTITLE);
        addStringOption(OPTION_FOOTER);
        addStringOption(OPTION_BOTTOM);
        addMultilineStringsOption(OPTION_LINK);
        addOption(new LinksOfflineJavadocOptionFileOption(OPTION_LINKOFFLINE, new ArrayList<>()));
        addBooleanOption(OPTION_LINKSOURCE);
        addOption(new GroupsJavadocOptionFileOption(OPTION_GROUP, new LinkedHashMap<>()));
        addBooleanOption(OPTION_NODEPRECATED);
        addBooleanOption(OPTION_NODEPRECATEDLIST);
        addBooleanOption(OPTION_NOSINCE);
        addBooleanOption(OPTION_NOTREE);
        addBooleanOption(OPTION_NOINDEX);
        addBooleanOption(OPTION_NOHELP);
        addBooleanOption(OPTION_NONAVBAR);
        addFileOption(OPTION_HELPFILE);
        addFileOption(OPTION_STYLESHEETFILE);
        addBooleanOption(OPTION_SERIALWARN);
        addStringOption(OPTION_CHARSET);
        addStringOption(OPTION_DOENCODING);
        addBooleanOption(OPTION_KEYWORDS);
        addMultilineStringsOption(OPTION_TAG);
        addMultilineStringsOption(OPTION_TAGLET);
        addPathOption(OPTION_TAGLETPATH);
        addBooleanOption(OPTION_DOCFILESSUBDIRS);
        addStringsOption(OPTION_EXCLUDEDOCFILESSUBDIR, ":");
        addStringsOption(OPTION_NOQUALIFIER, ":");
        addBooleanOption(OPTION_NOTIMESTAMP, true);
        addBooleanOption(OPTION_NOCOMMENT);

        knownStandardOptionNames = Collections.unmodifiableSet(new HashSet<>(Sets.difference(optionFile.getOptions().keySet(), knownCoreOptionNames)));
        optionFile.addKnownOptionNames(knownStandardOptionNames);

        setStandardConventions();
    }

    /**
     * Creates a new {@code StandardJavadocDocletOptions}.
     *
     * @since 3.4
     */
    public StandardJavadocDocletOptions(StandardJavadocDocletOptions original) {
        this(original, new JavadocOptionFile(original.optionFile));
    }

    /**
     * Creates a new {@code StandardJavadocDocletOptions}.
     *
     * @since 3.4
     */
    @SuppressWarnings("this-escape")
    public StandardJavadocDocletOptions(StandardJavadocDocletOptions original, JavadocOptionFile optionFile) {
        super(original, optionFile);

        knownStandardOptionNames = original.knownStandardOptionNames;

        setStandardConventions();

        getDestinationDirectory().set(original.getDestinationDirectory().getOrNull());
        getUse().set(original.getUse().get());
        getVersion().set(original.getVersion().get());
        getAuthor().set(original.getAuthor().get());
        getSplitIndex().set(original.getSplitIndex().get());
        getHeader().set(original.getHeader().getOrNull());
        getWindowTitle().set(original.getWindowTitle().getOrNull());
        getDocTitle().set(original.getDocTitle().getOrNull());
        getFooter().set(original.getFooter().getOrNull());
        getBottom().set(original.getBottom().getOrNull());
        getLinks().set(original.getLinks().getOrNull());
        getLinksOffline().set(original.getLinksOffline().getOrNull());
        getLinkSource().set(original.getLinkSource().get());
        getGroups().set(original.getGroups().getOrNull());
        getNoDeprecated().set(original.getNoDeprecated().get());
        getNoDeprecatedList().set(original.getNoDeprecatedList().get());
        getNoSince().set(original.getNoSince().get());
        getNoTree().set(original.getNoTree().get());
        getNoIndex().set(original.getNoIndex().get());
        getNoHelp().set(original.getNoHelp().get());
        getNoNavBar().set(original.getNoNavBar().get());
        getHelpFile().set(original.getHelpFile().getOrNull());
        getStylesheetFile().set(original.getStylesheetFile().getOrNull());
        getSerialWarn().set(original.getSerialWarn().get());
        getCharSet().set(original.getCharSet().getOrNull());
        getDocEncoding().set(original.getDocEncoding().getOrNull());
        getKeyWords().set(original.getKeyWords().get());
        getTags().set(original.getTags().getOrNull());
        getTaglets().set(original.getTaglets().getOrNull());
        getTagletPath().setFrom(original.getTagletPath().getFiles());
        getDocFilesSubDirs().set(original.getDocFilesSubDirs().get());
        getExcludeDocFilesSubDir().set(original.getExcludeDocFilesSubDir().getOrNull());
        getNoQualifiers().set(original.getNoQualifiers().getOrNull());
        getNoTimestamp().set(original.getNoTimestamp().get());
        getNoComment().set(original.getNoComment().get());
    }

    private void setStandardConventions() {
        getUse().convention(false);
        getVersion().convention(false);
        getAuthor().convention(false);
        getSplitIndex().convention(false);
        getLinkSource().convention(false);
        getNoDeprecated().convention(false);
        getNoDeprecatedList().convention(false);
        getNoSince().convention(false);
        getNoTree().convention(false);
        getNoIndex().convention(false);
        getNoHelp().convention(false);
        getNoNavBar().convention(false);
        getSerialWarn().convention(false);
        getKeyWords().convention(false);
        getDocFilesSubDirs().convention(false);
        getNoTimestamp().convention(true);
        getNoComment().convention(false);
        getLinks().convention(Collections.emptyList());
        getLinksOffline().convention(Collections.emptyList());
        getTags().convention(Collections.emptyList());
        getTaglets().convention(Collections.emptyList());
        getExcludeDocFilesSubDir().convention(Collections.emptyList());
        getNoQualifiers().convention(Collections.emptyList());
        getGroups().convention(Collections.emptyMap());
    }

    /**
     * Creates a new {@code StandardJavadocDocletOptions}.
     *
     * @since 3.4
     */
    @SuppressWarnings("this-escape")
    public StandardJavadocDocletOptions(MinimalJavadocOptions original) {
        this();

        getOverview().set(original.getOverview().getOrNull());
        getMemberLevel().set(original.getMemberLevel().getOrNull());
        getDoclet().set(original.getDoclet().getOrNull());
        getDocletpath().setFrom(original.getDocletpath().getFiles());
        getSource().set(original.getSource().getOrNull());
        getClasspath().setFrom(original.getClasspath().getFiles());
        getBootClasspath().setFrom(original.getBootClasspath().getFiles());
        getExtDirs().setFrom(original.getExtDirs().getFiles());
        getOutputLevel().set(original.getOutputLevel().getOrNull());
        getBreakIterator().set(original.getBreakIterator().getOrNull());
        getLocale().set(original.getLocale().getOrNull());
        getEncoding().set(original.getEncoding().getOrNull());
        getJFlags().set(original.getJFlags().getOrNull());
        getOptionFiles().setFrom(original.getOptionFiles().getFiles());
        getDestinationDirectory().set(original.getDestinationDirectory().getOrNull());
        getWindowTitle().set(original.getWindowTitle().getOrNull());
        getHeader().set(original.getHeader().getOrNull());
        getSourceNames().set(original.getSourceNames().getOrNull());
    }

    /**
     * Gets a set of all the options that are known to this class and its super class and have separate properties.
     *
     * @return set of property names
     * @since 7.5
     */
    @Incubating
    @Override
    public Set<String> knownOptionNames() {
        return Sets.union(knownCoreOptionNames, knownStandardOptionNames);
    }

    @Override
    void setKnownOptionValues(JavadocOptionFile resolved) {
        super.setKnownOptionValues(resolved);
        setKnownOptionValue(resolved, OPTION_D, getDestinationDirectory().getAsFile().getOrNull());
        setKnownOptionValue(resolved, OPTION_USE, getUse().get());
        setKnownOptionValue(resolved, OPTION_VERSION, getVersion().get());
        setKnownOptionValue(resolved, OPTION_AUTHOR, getAuthor().get());
        setKnownOptionValue(resolved, OPTION_SPLITINDEX, getSplitIndex().get());
        setKnownOptionValue(resolved, OPTION_HEADER, getHeader().getOrNull());
        setKnownOptionValue(resolved, OPTION_WINDOWTITLE, getWindowTitle().getOrNull());
        setKnownOptionValue(resolved, OPTION_DOCTITLE, getDocTitle().getOrNull());
        setKnownOptionValue(resolved, OPTION_FOOTER, getFooter().getOrNull());
        setKnownOptionValue(resolved, OPTION_BOTTOM, getBottom().getOrNull());
        setKnownOptionValue(resolved, OPTION_LINK, new ArrayList<>(getLinks().get()));
        setKnownOptionValue(resolved, OPTION_LINKOFFLINE, new ArrayList<>(getLinksOffline().get()));
        setKnownOptionValue(resolved, OPTION_LINKSOURCE, getLinkSource().get());
        setKnownOptionValue(resolved, OPTION_GROUP, groupsOf(getGroups()));
        setKnownOptionValue(resolved, OPTION_NODEPRECATED, getNoDeprecated().get());
        setKnownOptionValue(resolved, OPTION_NODEPRECATEDLIST, getNoDeprecatedList().get());
        setKnownOptionValue(resolved, OPTION_NOSINCE, getNoSince().get());
        setKnownOptionValue(resolved, OPTION_NOTREE, getNoTree().get());
        setKnownOptionValue(resolved, OPTION_NOINDEX, getNoIndex().get());
        setKnownOptionValue(resolved, OPTION_NOHELP, getNoHelp().get());
        setKnownOptionValue(resolved, OPTION_NONAVBAR, getNoNavBar().get());
        setKnownOptionValue(resolved, OPTION_HELPFILE, getHelpFile().getAsFile().getOrNull());
        setKnownOptionValue(resolved, OPTION_STYLESHEETFILE, getStylesheetFile().getAsFile().getOrNull());
        setKnownOptionValue(resolved, OPTION_SERIALWARN, getSerialWarn().get());
        setKnownOptionValue(resolved, OPTION_CHARSET, getCharSet().getOrNull());
        setKnownOptionValue(resolved, OPTION_DOENCODING, getDocEncoding().getOrNull());
        setKnownOptionValue(resolved, OPTION_KEYWORDS, getKeyWords().get());
        setKnownOptionValue(resolved, OPTION_TAG, new ArrayList<>(getTags().get()));
        setKnownOptionValue(resolved, OPTION_TAGLET, new ArrayList<>(getTaglets().get()));
        setKnownOptionValue(resolved, OPTION_TAGLETPATH, filesOf(getTagletPath()));
        setKnownOptionValue(resolved, OPTION_DOCFILESSUBDIRS, getDocFilesSubDirs().get());
        setKnownOptionValue(resolved, OPTION_EXCLUDEDOCFILESSUBDIR, new ArrayList<>(getExcludeDocFilesSubDir().get()));
        setKnownOptionValue(resolved, OPTION_NOQUALIFIER, new ArrayList<>(getNoQualifiers().get()));
        setKnownOptionValue(resolved, OPTION_NOTIMESTAMP, getNoTimestamp().get());
        setKnownOptionValue(resolved, OPTION_NOCOMMENT, getNoComment().get());
    }

    private static Map<String, List<String>> groupsOf(MapProperty<String, List<String>> groups) {
        Map<String, List<String>> value = new LinkedHashMap<>();
        groups.get().forEach((name, packages) -> value.put(name, new ArrayList<>(packages)));
        return value;
    }

    /**
     * -d  directory
     * <p>
     * Specifies the destination directory where javadoc saves the generated HTML files. (The "d" means "destination.")
     * Omitting this option causes the files to be saved to the current directory.
     * The value directory can be absolute, or relative to the current working directory.
     * As of 1.4, the destination directory is automatically created when javadoc is run.
     * For example, the following generates the documentation for the package com.mypackage and
     * saves the results in the C:/user/doc/ directory:
     * <p>
     * javadoc -d /user/doc com.mypackage
     */
    @Override
    public abstract DirectoryProperty getDestinationDirectory();

    @Override
    public void setDestinationDirectory(File directory) {
        getDestinationDirectory().fileValue(directory);
    }

    @Override
    public StandardJavadocDocletOptions destinationDirectory(File destinationDirectory) {
        setDestinationDirectory(destinationDirectory);
        return this;
    }

    /**
     * -use
     * <p>
     * Includes one "Use" page for each documented class and package. The page describes what packages, classes, methods,
     * constructors and fields use any API of the given class or package. Given class C,
     * things that use class C would include subclasses of C, fields declared as C, methods that return C,
     * and methods and constructors with parameters of type C.
     * For example, let's look at what might appear on the "Use" page for String.
     * The getName() method in the java.awt.Font class returns type String. Therefore, getName() uses String,
     * and you will find that method on the "Use" page for String.
     * <p>
     * Note that this documents only uses of the API, not the implementation.
     * If a method uses String in its implementation but does not take a string as an argument or return a string,
     * that is not considered a "use" of String.
     * <p>
     * You can access the generated "Use" page by first going to the class or package,
     * then clicking on the "Use" link in the navigation bar.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getUse();

    /**
     * Same as {@link #getUse()}. Kept so that Kotlin {@code isUse = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsUse() {
        return getUse();
    }

    /**
     * Sets the use.
     *
     * @since 0.7
     */
    public void setUse(boolean use) {
        getUse().set(use);
    }

    /**
     * Use.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions use(boolean use) {
        setUse(use);
        return this;
    }

    /**
     * Use.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions use() {
        return use(true);
    }

    /**
     * -version
     * <p>
     * Includes the @version text in the generated docs. This text is omitted by default.
     * To tell what version of the Javadoc tool you are using, use the -J-version option.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getVersion();

    /**
     * Same as {@link #getVersion()}. Kept so that Kotlin {@code isVersion = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsVersion() {
        return getVersion();
    }

    /**
     * Sets the version.
     *
     * @since 0.7
     */
    public void setVersion(boolean version) {
        getVersion().set(version);
    }

    /**
     * Version.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions version(boolean version) {
        setVersion(version);
        return this;
    }

    /**
     * Version.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions version() {
        return version(true);
    }

    /**
     * -author
     * <p>
     * Includes the @author text in the generated docs.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getAuthor();

    /**
     * Same as {@link #getAuthor()}. Kept so that Kotlin {@code isAuthor = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsAuthor() {
        return getAuthor();
    }

    /**
     * Sets the author.
     *
     * @since 0.7
     */
    public void setAuthor(boolean author) {
        getAuthor().set(author);
    }

    /**
     * Author.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions author(boolean author) {
        setAuthor(author);
        return this;
    }

    /**
     * Author.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions author() {
        return author(true);
    }

    /**
     * -splitindex
     * <p>
     * Splits the index file into multiple files, alphabetically, one file per letter,
     * plus a file for any index entries that start with non-alphabetical characters.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getSplitIndex();

    /**
     * Same as {@link #getSplitIndex()}. Kept so that Kotlin {@code isSplitIndex = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsSplitIndex() {
        return getSplitIndex();
    }

    /**
     * Sets the split index.
     *
     * @since 0.7
     */
    public void setSplitIndex(boolean splitIndex) {
        getSplitIndex().set(splitIndex);
    }

    /**
     * Split index.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions splitIndex(boolean splitIndex) {
        setSplitIndex(splitIndex);
        return this;
    }

    /**
     * Split index.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions splitIndex() {
        return splitIndex(true);
    }

    /**
     * -windowtitle  title
     * <p>
     * Specifies the title to be placed in the HTML &lt;title&gt; tag.
     * This appears in the window title and in any browser bookmarks (favorite places) that someone creates for this page.
     * This title should not contain any HTML tags, as the browser will not properly interpret them.
     * Any internal quotation marks within title may have to be escaped. If -windowtitle is omitted,
     * the Javadoc tool uses the value of -doctitle for this option.
     * javadoc -windowtitle "Java 2 Platform" com.mypackage
     */
    @Override
    public abstract Property<String> getWindowTitle();

    @Override
    public void setWindowTitle(String windowTitle) {
        getWindowTitle().set(windowTitle);
    }

    @Override
    public StandardJavadocDocletOptions windowTitle(String windowTitle) {
        setWindowTitle(windowTitle);
        return this;
    }

    /**
     * -header header
     * <p>
     * Specifies the header text to be placed at the top of each output file. The header will be placed to the right of
     * the upper navigation bar. header may contain HTML tags and white space, though if it does, it must be enclosed
     * in quotes. Any internal quotation marks within header may have to be escaped.
     * javadoc -header "<b>Java 2 Platform </b><br>v1.4" com.mypackage
     */
    @Override
    public abstract Property<String> getHeader();

    @Override
    public void setHeader(String header) {
        getHeader().set(header);
    }

    @Override
    public StandardJavadocDocletOptions header(String header) {
        setHeader(header);
        return this;
    }


    /**
     * -doctitle title
     * <p>
     * Specifies the title to be placed near the top of the overview summary file. The title will be placed as a centered,
     * level-one heading directly beneath the upper navigation bar. The title may contain HTML tags and white space,
     * though if it does, it must be enclosed in quotes. Any internal quotation marks within title may have to be escaped.
     * javadoc -doctitle "Java&lt;sup&gt;&lt;font size=\"-2\"&gt;TM&lt;/font&gt;&lt;/sup&gt;" com.mypackage
     * @since 0.7
     */
    @ReplacesEagerProperty
    @Optional @Input
    public abstract Property<String> getDocTitle();

    /**
     * Sets the doc title.
     *
     * @since 0.7
     */
    public void setDocTitle(@Nullable String docTitle) {
        getDocTitle().set(docTitle);
    }

    /**
     * Doc title.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions docTitle(String docTitle) {
        setDocTitle(docTitle);
        return this;
    }

    /**
     * -footer footer
     * <p>
     * Specifies the footer text to be placed at the bottom of each output file.
     * The footer will be placed to the right of the lower navigation bar. footer may contain HTML tags and white space,
     * though if it does, it must be enclosed in quotes. Any internal quotation marks within footer may have to be escaped.
     * @since 0.7
     */
    @ReplacesEagerProperty
    @Optional @Input
    public abstract Property<String> getFooter();

    /**
     * Sets the footer.
     *
     * @since 0.7
     */
    public void setFooter(@Nullable String footer) {
        getFooter().set(footer);
    }

    /**
     * Footer.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions footer(String footer) {
        setFooter(footer);
        return this;
    }

    /**
     * -bottom text
     * <p>
     * Specifies the text to be placed at the bottom of each output file.
     * The text will be placed at the bottom of the page, below the lower navigation bar.
     * The text may contain HTML tags and white space, though if it does, it must be enclosed in quotes.
     * Any internal quotation marks within text may have to be escaped.
     * @since 0.7
     */
    @ReplacesEagerProperty
    @Optional @Input
    public abstract Property<String> getBottom();

    /**
     * Sets the bottom.
     *
     * @since 0.7
     */
    public void setBottom(@Nullable String bottom) {
        getBottom().set(bottom);
    }

    /**
     * Bottom.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions bottom(String bottom) {
        setBottom(bottom);
        return this;
    }

    /**
     * -link extdocURL
     * <p>
     * Creates links to existing javadoc-generated documentation of external referenced classes. It takes one argument:
     * <p>
     * extdocURL is the absolute or relative URL of the directory containing the external javadoc-generated documentation
     * you want to link to. Examples are shown below.
     * The package-list file must be found in this directory (otherwise, use -linkoffline).
     * The Javadoc tool reads the package names from the package-list file and then links to those packages at that URL.
     * When the Javadoc tool is run, the extdocURL value is copied literally into the &lt;A HREF&gt; links that are created.
     * Therefore, extdocURL must be the URL to the directory, not to a file.
     * You can use an absolute link for extdocURL to enable your docs to link to a document on any website,
     * or can use a relative link to link only to a relative location. If relative,
     * the value you pass in should be the relative path from the destination directory (specified with -d) to the directory containing the packages being linked to.
     * <p>
     * When specifying an absolute link you normally use an http: link. However,
     * if you want to link to a file system that has no web server, you can use a file: link -- however,
     * do this only if everyone wanting to access the generated documentation shares the same file system.
     * @since 0.7
     */
    @ReplacesEagerProperty
    @Optional @Input
    public abstract ListProperty<String> getLinks();

    /**
     * Sets the links.
     *
     * @since 0.7
     */
    public void setLinks(@Nullable List<String> links) {
        getLinks().set(links);
    }

    /**
     * Links.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions links(String... links) {
        getLinks().addAll(Arrays.asList(links));
        return this;
    }

    /**
     * Links file.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions linksFile(File linksFile) {
        return (StandardJavadocDocletOptions) optionFiles(linksFile);
    }

    /**
     * -linkoffline extdocURL packagelistLoc
     * <p>
     * This option is a variation of -link; they both create links to javadoc-generated documentation
     * for external referenced classes. Use the -linkoffline option when linking to a document on the web
     * when the Javadoc tool itself is "offline" -- that is, it cannot access the document through a web connection.
     * More specifically, use -linkoffline if the external document's package-list file is not accessible or
     * does not exist at the extdocURL location but does exist at a different location,
     * which can be specified by packageListLoc (typically local). Thus, if extdocURL is accessible only on the World Wide Web,
     * -linkoffline removes the constraint that the Javadoc tool have a web connection when generating the documentation.
     * <p>
     * Another use is as a "hack" to update docs: After you have run javadoc on a full set of packages,
     * then you can run javadoc again on only a smaller set of changed packages,
     * so that the updated files can be inserted back into the original set. Examples are given below.
     * <p>
     * The -linkoffline option takes two arguments -- the first for the string to be embedded in the &lt;a href&gt; links,
     * the second telling it where to find package-list:
     * <p>
     * extdocURL is the absolute or relative URL of the directory containing the external javadoc-generated documentation you want to link to.
     * If relative, the value should be the relative path from the destination directory (specified with -d) to the root of the packages being linked to.
     * For more details, see extdocURL in the -link option.
     * packagelistLoc is the path or URL to the directory containing the package-list file for the external documentation.
     * This can be a URL (http: or file:) or file path, and can be absolute or relative. If relative,
     * make it relative to the current directory from where javadoc was run. Do not include the package-list filename.
     * @since 0.7
     */
    @ReplacesEagerProperty
    @Optional @Input
    public abstract ListProperty<JavadocOfflineLink> getLinksOffline();

    /**
     * Sets the links offline.
     *
     * @since 0.7
     */
    public void setLinksOffline(@Nullable List<JavadocOfflineLink> linksOffline) {
        getLinksOffline().set(linksOffline);
    }

    /**
     * Links offline.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions linksOffline(String extDocUrl, String packageListLoc) {
        getLinksOffline().add(new JavadocOfflineLink(extDocUrl, packageListLoc));
        return this;
    }

    /**
     * Links offline file.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions linksOfflineFile(File linksOfflineFile) {
        return (StandardJavadocDocletOptions) optionFiles(linksOfflineFile);
    }

    /**
     * -linksource
     * <p>
     * Creates an HTML version of each source file (with line numbers) and adds links to them from the standard HTML documentation. Links are created for classes, interfaces, constructors, methods and fields whose declarations are in a source file. Otherwise, links are not created, such as for default constructors and generated classes.
     * This option exposes all private implementation details in the included source files, including private classes, private fields, and the bodies of private methods, regardless of the -public, -package, -protected and -private options. Unless you also use the -private option, not all private classes or interfaces will necessarily be accessible via links.
     * <p>
     * Each link appears on the name of the identifier in its declaration. For example, the link to the source code of the Button class would be on the word "Button":
     * <p>
     * public class Button
     * extends Component
     * implements Accessible
     * and the link to the source code of the getLabel() method in the Button class would be on the word "getLabel":
     * public String getLabel()
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getLinkSource();

    /**
     * Same as {@link #getLinkSource()}. Kept so that Kotlin {@code isLinkSource = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsLinkSource() {
        return getLinkSource();
    }

    /**
     * Sets the link source.
     *
     * @since 0.7
     */
    public void setLinkSource(boolean linkSource) {
        getLinkSource().set(linkSource);
    }

    /**
     * Link source.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions linkSource(boolean linkSource) {
        setLinkSource(linkSource);
        return this;
    }

    /**
     * Link source.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions linkSource() {
        return linkSource(true);
    }

    /**
     * -group groupheading packagepattern:packagepattern:...
     * <p>
     * Separates packages on the overview page into whatever groups you specify, one group per table.
     * You specify each group with a different -group option.
     * The groups appear on the page in the order specified on the command line; packages are alphabetized within a group.
     * For a given -group option, the packages matching the list of packagepattern expressions appear in a table
     * with the heading groupheading.
     * <p>
     * groupheading can be any text, and can include white space. This text is placed in the table heading for the group.
     * packagepattern can be any package name, or can be the start of any package name followed by an asterisk (*).
     * The asterisk is a wildcard meaning "match any characters". This is the only wildcard allowed.
     * Multiple patterns can be included in a group by separating them with colons (:).
     * <p>
     * NOTE: If using an asterisk in a pattern or pattern list, the pattern list must be inside quotes,
     * such as "java.lang*:java.util"
     * <p>
     * If you do not supply any -group option, all packages are placed in one group with the heading "Packages".
     * If the all groups do not include all documented packages,
     * any leftover packages appear in a separate group with the heading "Other Packages".
     * <p>
     * For example, the following option separates the four documented packages into core,
     * extension and other packages. Notice the trailing "dot" does not appear in "java.lang*" -- including the dot,
     * such as "java.lang.*" would omit the java.lang package.
     * <p>
     * javadoc -group "Core Packages" "java.lang*:java.util"
     * -group "Extension Packages" "javax.*"
     * java.lang java.lang.reflect java.util javax.servlet java.new
     * <p>
     * This results in the groupings:
     * <p>
     * Core Packages
     * <br>java.lang
     * <br>java.lang.reflect
     * <br>java.util
     * <p>
     * Extension Packages
     * <br>javax.servlet
     * <p>
     * Other Packages
     * <br>java.new
     * @since 0.7
     */
    @ReplacesEagerProperty
    @Optional @Input
    public abstract MapProperty<String, List<String>> getGroups();

    /**
     * Sets the groups.
     *
     * @since 0.7
     */
    public void setGroups(@Nullable Map<String, List<String>> groups) {
        getGroups().set(groups);
    }

    /**
     * Group.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions group(Map<String, List<String>> groups) {
        setGroups(groups);
        return this;
    }

    /**
     * Group.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions group(String groupName, List<String> packagePatterns) {
        getGroups().put(groupName, packagePatterns);
        return this;
    }

    /**
     * Group.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions group(String groupName, String... packagePatterns) {
        return group(groupName, Arrays.asList(packagePatterns));
    }

    /**
     * Groups file.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions groupsFile(File groupsFile) {
        return (StandardJavadocDocletOptions) optionFiles(groupsFile);
    }

    /**
     * -nodeprecated
     * <p>
     * Prevents the generation of any deprecated API at all in the documentation.
     * This does what -nodeprecatedlist does, plus it does not generate any deprecated API throughout the rest of the documentation.
     * This is useful when writing code and you don't want to be distracted by the deprecated code.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getNoDeprecated();

    /**
     * Same as {@link #getNoDeprecated()}. Kept so that Kotlin {@code isNoDeprecated = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsNoDeprecated() {
        return getNoDeprecated();
    }

    /**
     * Sets the no deprecated.
     *
     * @since 0.7
     */
    public void setNoDeprecated(boolean noDeprecated) {
        getNoDeprecated().set(noDeprecated);
    }

    /**
     * No deprecated.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noDeprecated(boolean noDeprecated) {
        setNoDeprecated(noDeprecated);
        return this;
    }

    /**
     * No deprecated.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noDeprecated() {
        return noDeprecated(true);
    }

    /**
     * -nodeprecatedlist
     * <p>
     * Prevents the generation of the file containing the list of deprecated APIs (deprecated-list.html) and
     * the link in the navigation bar to that page.
     * (However, javadoc continues to generate the deprecated API throughout the rest of the document.)
     * This is useful if your source code contains no deprecated API, and you want to make the navigation bar cleaner.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getNoDeprecatedList();

    /**
     * Same as {@link #getNoDeprecatedList()}. Kept so that Kotlin {@code isNoDeprecatedList = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsNoDeprecatedList() {
        return getNoDeprecatedList();
    }

    /**
     * Sets the no deprecated list.
     *
     * @since 0.7
     */
    public void setNoDeprecatedList(boolean noDeprecatedList) {
        getNoDeprecatedList().set(noDeprecatedList);
    }

    /**
     * No deprecated list.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noDeprecatedList(boolean noDeprecatedList) {
        setNoDeprecatedList(noDeprecatedList);
        return this;
    }

    /**
     * No deprecated list.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noDeprecatedList() {
        return noDeprecatedList(true);
    }

    /**
     * -nosince
     * <p>
     * Omits from the generated docs the "Since" sections associated with the @since tags.
     *
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getNoSince();

    /**
     * Same as {@link #getNoSince()}. Kept so that Kotlin {@code isNoSince = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsNoSince() {
        return getNoSince();
    }

    /**
     * Sets the no since.
     *
     * @since 0.7
     */
    public void setNoSince(boolean noSince) {
        getNoSince().set(noSince);
    }

    /**
     * No since.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noSince(boolean noSince) {
        setNoSince(noSince);
        return this;
    }

    /**
     * No since.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noSince() {
        return noSince(true);
    }

    /**
     * -notree
     * <p>
     * Omits the class/interface hierarchy pages from the generated docs.
     * These are the pages you reach using the "Tree" button in the navigation bar.
     * The hierarchy is produced by default.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getNoTree();

    /**
     * Same as {@link #getNoTree()}. Kept so that Kotlin {@code isNoTree = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsNoTree() {
        return getNoTree();
    }

    /**
     * Sets the no tree.
     *
     * @since 0.7
     */
    public void setNoTree(boolean noTree) {
        getNoTree().set(noTree);
    }

    /**
     * No tree.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noTree(boolean noTree) {
        setNoTree(noTree);
        return this;
    }

    /**
     * No tree.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noTree() {
        return noTree(true);
    }

    /**
     * -noindex
     * <p>
     * Omits the index from the generated docs. The index is produced by default.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getNoIndex();

    /**
     * Same as {@link #getNoIndex()}. Kept so that Kotlin {@code isNoIndex = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsNoIndex() {
        return getNoIndex();
    }

    /**
     * Sets the no index.
     *
     * @since 0.7
     */
    public void setNoIndex(boolean noIndex) {
        getNoIndex().set(noIndex);
    }

    /**
     * No index.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noIndex(boolean noIndex) {
        setNoIndex(noIndex);
        return this;
    }

    /**
     * No index.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noIndex() {
        return noIndex(true);
    }

    /**
     * -nohelp
     * <p>
     * Omits the HELP link in the navigation bars at the top and bottom of each page of output.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getNoHelp();

    /**
     * Same as {@link #getNoHelp()}. Kept so that Kotlin {@code isNoHelp = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsNoHelp() {
        return getNoHelp();
    }

    /**
     * Sets the no help.
     *
     * @since 0.7
     */
    public void setNoHelp(boolean noHelp) {
        getNoHelp().set(noHelp);
    }

    /**
     * No help.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noHelp(boolean noHelp) {
        setNoHelp(noHelp);
        return this;
    }

    /**
     * No help.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noHelp() {
        return noHelp(true);
    }

    /**
     * -nonavbar
     * <p>
     * Prevents the generation of the navigation bar, header and footer,
     * otherwise found at the top and bottom of the generated pages. Has no affect on the "bottom" option.
     * The -nonavbar option is useful when you are interested only in the content and have no need for navigation,
     * such as converting the files to PostScript or PDF for print only.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getNoNavBar();

    /**
     * Same as {@link #getNoNavBar()}. Kept so that Kotlin {@code isNoNavBar = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsNoNavBar() {
        return getNoNavBar();
    }

    /**
     * Sets the no nav bar.
     *
     * @since 0.7
     */
    public void setNoNavBar(boolean noNavBar) {
        getNoNavBar().set(noNavBar);
    }

    /**
     * No nav bar.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noNavBar(boolean noNavBar) {
        setNoNavBar(noNavBar);
        return this;
    }

    /**
     * No nav bar.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noNavBar() {
        return noNavBar(true);
    }

    /**
     * -helpfile  path/filename
     * <p>
     * Specifies the path of an alternate help file path\filename that the HELP link in the top and bottom navigation bars link to. Without this option, the Javadoc tool automatically creates a help file help-doc.html that is hard-coded in the Javadoc tool. This option enables you to override this default. The filename can be any name and is not restricted to help-doc.html -- the Javadoc tool will adjust the links in the navigation bar accordingly. For example:
     * <p>
     * javadoc -helpfile C:/user/myhelp.html java.awt
     * @since 0.7
     */
    @ReplacesEagerProperty
    @Optional @PathSensitive(NAME_ONLY) @InputFile
    public abstract RegularFileProperty getHelpFile();

    /**
     * Sets the help file.
     *
     * @since 0.7
     */
    public void setHelpFile(@Nullable File helpFile) {
        getHelpFile().fileValue(helpFile);
    }

    /**
     * Help file.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions helpFile(File helpFile) {
        setHelpFile(helpFile);
        return this;
    }

    /**
     * -stylesheetfile  path\filename
     * <p>
     * Specifies the path of an alternate HTML stylesheet file. Without this option, the Javadoc tool automatically creates a stylesheet file stylesheet.css that is hard-coded in the Javadoc tool. This option enables you to override this default. The filename can be any name and is not restricted to stylesheet.css. For example:
     * <p>
     * javadoc -stylesheetfile C:/user/mystylesheet.css com.mypackage
     * @since 0.7
     */
    @ReplacesEagerProperty
    @Optional @PathSensitive(NAME_ONLY) @InputFile
    public abstract RegularFileProperty getStylesheetFile();

    /**
     * Sets the stylesheet file.
     *
     * @since 0.7
     */
    public void setStylesheetFile(@Nullable File stylesheetFile) {
        getStylesheetFile().fileValue(stylesheetFile);
    }

    /**
     * Stylesheet file.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions stylesheetFile(File stylesheetFile) {
        setStylesheetFile(stylesheetFile);
        return this;
    }

    /**
     * -serialwarn
     * <p>
     * Generates compile-time warnings for missing @serial tags.
     * By default, Javadoc 1.2.2 (and later versions) generates no serial warnings.
     * (This is a reversal from earlier versions.) Use this option to display the serial warnings,
     * which helps to properly document default serializable fields and writeExternal methods.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getSerialWarn();

    /**
     * Same as {@link #getSerialWarn()}. Kept so that Kotlin {@code isSerialWarn = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsSerialWarn() {
        return getSerialWarn();
    }

    /**
     * Sets the serial warn.
     *
     * @since 0.7
     */
    public void setSerialWarn(boolean serialWarn) {
        getSerialWarn().set(serialWarn);
    }

    /**
     * Serial warn.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions serialWarn(boolean serialWarn) {
        setSerialWarn(serialWarn);
        return this;
    }

    /**
     * Serial warn.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions serialWarn() {
        return serialWarn(true);
    }

    /**
     * -charset  name
     * Specifies the HTML character set for this document. The name should be a preferred MIME name as given in the IANA Registry. For example:
     * <p>
     * javadoc -charset "iso-8859-1" mypackage
     * <p>
     * would insert the following line in the head of every generated page:
     * <p>
     * &lt;META http-equiv="Content-Type" content="text/html; charset=ISO-8859-1"&gt;
     * <p>
     * This META tag is described in the HTML standard. (4197265 and 4137321)
     * <p>
     * Also see -encoding and -docencoding.
     * @since 0.7
     */
    @ReplacesEagerProperty
    @Optional @Input
    public abstract Property<String> getCharSet();

    /**
     * Sets the char set.
     *
     * @since 0.7
     */
    public void setCharSet(@Nullable String charSet) {
        getCharSet().set(charSet);
    }

    /**
     * Char set.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions charSet(String charSet) {
        setCharSet(charSet);
        return this;
    }

    /**
     * -docencoding  name
     * <p>
     * Specifies the encoding of the generated HTML files. The name should be a preferred MIME name as given in the IANA Registry. If you omit this option but use -encoding, then the encoding of the generated HTML files is determined by -encoding. Example:
     * <p>
     * % javadoc -docencoding "ISO-8859-1" mypackage
     * <p>
     * Also see -encoding and -charset.
     * @since 0.7
     */
    @ReplacesEagerProperty
    @Optional @Input
    public abstract Property<String> getDocEncoding();

    /**
     * Sets the doc encoding.
     *
     * @since 0.7
     */
    public void setDocEncoding(@Nullable String docEncoding) {
        getDocEncoding().set(docEncoding);
    }

    /**
     * Doc encoding.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions docEncoding(String docEncoding) {
        setDocEncoding(docEncoding);
        return this;
    }

    /**
     * -keywords.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getKeyWords();

    /**
     * Same as {@link #getKeyWords()}. Kept so that Kotlin {@code isKeyWords = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsKeyWords() {
        return getKeyWords();
    }

    /**
     * Sets the key words.
     *
     * @since 0.7
     */
    public void setKeyWords(boolean keyWords) {
        getKeyWords().set(keyWords);
    }

    /**
     * Key words.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions keyWords(boolean keyWords) {
        setKeyWords(keyWords);
        return this;
    }

    /**
     * Key words.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions keyWords() {
        return keyWords(true);
    }

    /**
     * -tag tagname:Xaoptcmf:"taghead".
     * @since 0.7
     */
    @ReplacesEagerProperty
    @Optional @Input
    public abstract ListProperty<String> getTags();

    /**
     * Sets the tags.
     *
     * @since 0.7
     */
    public void setTags(@Nullable List<String> tags) {
        getTags().set(tags);
    }

    /**
     * Tags.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions tags(List<String> tags) {
        getTags().addAll(new ArrayList<>(tags));
        return this;
    }

    /**
     * Tags.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions tags(String... tags) {
        return tags(Arrays.asList(tags));
    }

    /**
     * Tags file.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions tagsFile(File tagsFile) {
        return (StandardJavadocDocletOptions) optionFiles(tagsFile);
    }

    /**
     * -taglet class.
     * @since 1.0
     */
    @ReplacesEagerProperty
    @Optional @Input
    public abstract ListProperty<String> getTaglets();

    /**
     * Sets the taglets.
     *
     * @since 1.0
     */
    public void setTaglets(@Nullable List<String> taglets) {
        getTaglets().set(taglets);
    }

    /**
     * Taglets.
     *
     * @since 1.0
     */
    public StandardJavadocDocletOptions taglets(List<String> taglets) {
        getTaglets().addAll(new ArrayList<>(taglets));
        return this;
    }

    /**
     * Taglets.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions taglets(String... taglets) {
        return taglets(Arrays.asList(taglets));
    }

    /**
     * -tagletpath tagletpathlist.
     * @since 0.7
     */
    @ReplacesEagerProperty(adapter = TagletPathAdapter.class)
    @Optional @Classpath
    public abstract ConfigurableFileCollection getTagletPath();

    @NullMarked
    static class TagletPathAdapter {
        @BytecodeUpgrade
        static List<File> getTagletPath(StandardJavadocDocletOptions self) {
            return new ConfigurableFileCollectionListView(self.getTagletPath());
        }
    }

    /**
     * Sets the taglet path.
     *
     * @since 0.7
     */
    public void setTagletPath(@Nullable List<File> tagletPath) {
        setFiles(getTagletPath(), tagletPath);
    }

    /**
     * Taglet path.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions tagletPath(List<File> tagletPath) {
        getTagletPath().from(tagletPath.toArray());
        return this;
    }

    /**
     * Taglet path.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions tagletPath(File... tagletPath) {
        return tagletPath(Arrays.asList(tagletPath));
    }

    /**
     * -docfilessubdirs.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getDocFilesSubDirs();

    /**
     * Same as {@link #getDocFilesSubDirs()}. Kept so that Kotlin {@code isDocFilesSubDirs = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsDocFilesSubDirs() {
        return getDocFilesSubDirs();
    }

    /**
     * Sets the doc files sub dirs.
     *
     * @since 0.7
     */
    public void setDocFilesSubDirs(boolean docFilesSubDirs) {
        getDocFilesSubDirs().set(docFilesSubDirs);
    }

    /**
     * Doc files sub dirs.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions docFilesSubDirs(boolean docFilesSubDirs) {
        setDocFilesSubDirs(docFilesSubDirs);
        return this;
    }

    /**
     * Doc files sub dirs.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions docFilesSubDirs() {
        return docFilesSubDirs(true);
    }

    /**
     * -excludedocfilessubdir name1:name2...
     * @since 0.7
     */
    @ReplacesEagerProperty
    @Optional @Input
    public abstract ListProperty<String> getExcludeDocFilesSubDir();

    /**
     * Sets the exclude doc files sub dir.
     *
     * @since 0.7
     */
    public void setExcludeDocFilesSubDir(@Nullable List<String> excludeDocFilesSubDir) {
        getExcludeDocFilesSubDir().set(excludeDocFilesSubDir);
    }

    /**
     * Exclude doc files sub dir.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions excludeDocFilesSubDir(List<String> excludeDocFilesSubDir) {
        getExcludeDocFilesSubDir().addAll(new ArrayList<>(excludeDocFilesSubDir));
        return this;
    }

    /**
     * Exclude doc files sub dir.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions excludeDocFilesSubDir(String... excludeDocFilesSubDir) {
        return excludeDocFilesSubDir(Arrays.asList(excludeDocFilesSubDir));
    }

    /**
     * -noqualifier all | packagename1:packagename2:...
     * @since 0.7
     */
    @ReplacesEagerProperty
    @Optional @Input
    public abstract ListProperty<String> getNoQualifiers();

    /**
     * Sets the no qualifiers.
     *
     * @since 0.7
     */
    public void setNoQualifiers(@Nullable List<String> noQualifiers) {
        getNoQualifiers().set(noQualifiers);
    }

    /**
     * No qualifier.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noQualifier(List<String> noQualifiers) {
        getNoQualifiers().addAll(new ArrayList<>(noQualifiers));
        return this;
    }

    /**
     * No qualifiers.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noQualifiers(String... noQualifiers) {
        return noQualifier(Arrays.asList(noQualifiers));
    }

    /**
     * Returns whether no timestamp is set.
     *
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getNoTimestamp();

    /**
     * Same as {@link #getNoTimestamp()}. Kept so that Kotlin {@code isNoTimestamp = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsNoTimestamp() {
        return getNoTimestamp();
    }

    /**
     * Sets the no timestamp.
     *
     * @since 0.7
     */
    public void setNoTimestamp(boolean noTimestamp) {
        getNoTimestamp().set(noTimestamp);
    }

    /**
     * No timestamp.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noTimestamp(boolean noTimestamp) {
        setNoTimestamp(noTimestamp);
        return this;
    }

    /**
     * No timestamp.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noTimestamp() {
        return noTimestamp(true);
    }

    /**
     * -nocomment.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getNoComment();

    /**
     * Same as {@link #getNoComment()}. Kept so that Kotlin {@code isNoComment = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsNoComment() {
        return getNoComment();
    }

    /**
     * Sets the no comment.
     *
     * @since 0.7
     */
    public void setNoComment(boolean noComment) {
        getNoComment().set(noComment);
    }

    /**
     * No comment.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noComment(boolean noComment) {
        setNoComment(noComment);
        return this;
    }

    /**
     * No comment.
     *
     * @since 0.7
     */
    public StandardJavadocDocletOptions noComment() {
        return noComment(true);
    }
}
