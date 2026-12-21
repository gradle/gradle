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

package org.gradle.external.javadoc.internal;

import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.external.javadoc.JavadocOptionFileOption;
import org.gradle.external.javadoc.StandardJavadocDocletOptionsParameters;
import org.gradle.internal.Cast;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * The option file of the options object that a {@link org.gradle.api.tasks.javadoc.Javadoc} task creates.
 *
 * <p>The built-in options of the options classes store their values in the task's parameters. Each one binds
 * when the options class adds it in its constructor. An option that is added later, also one with the name of
 * a built-in option, is a plain option, as before.</p>
 *
 * <p>The initial value of a built-in option becomes the convention of its property.</p>
 */
@NullMarked
public final class ParametersBackedJavadocOptionFile extends JavadocOptionFile {

    private static final Map<String, Function<StandardJavadocDocletOptionsParameters, Object>> PROPERTIES = new HashMap<>();

    static {
        PROPERTIES.put("overview", StandardJavadocDocletOptionsParameters::getOverview);
        PROPERTIES.put("memberLevel", StandardJavadocDocletOptionsParameters::getMemberLevel);
        PROPERTIES.put("doclet", StandardJavadocDocletOptionsParameters::getDoclet);
        PROPERTIES.put("docletpath", StandardJavadocDocletOptionsParameters::getDocletpath);
        PROPERTIES.put("source", StandardJavadocDocletOptionsParameters::getSource);
        PROPERTIES.put("classpath", StandardJavadocDocletOptionsParameters::getClasspath);
        PROPERTIES.put("-module-path", StandardJavadocDocletOptionsParameters::getModulePath);
        PROPERTIES.put("bootclasspath", StandardJavadocDocletOptionsParameters::getBootClasspath);
        PROPERTIES.put("extdirs", StandardJavadocDocletOptionsParameters::getExtDirs);
        PROPERTIES.put("outputLevel", StandardJavadocDocletOptionsParameters::getOutputLevel);
        PROPERTIES.put("breakiterator", StandardJavadocDocletOptionsParameters::getBreakIterator);
        PROPERTIES.put("locale", StandardJavadocDocletOptionsParameters::getLocale);
        PROPERTIES.put("encoding", StandardJavadocDocletOptionsParameters::getEncoding);
        PROPERTIES.put("d", StandardJavadocDocletOptionsParameters::getDestinationDirectory);
        PROPERTIES.put("use", StandardJavadocDocletOptionsParameters::getUse);
        PROPERTIES.put("version", StandardJavadocDocletOptionsParameters::getVersion);
        PROPERTIES.put("author", StandardJavadocDocletOptionsParameters::getAuthor);
        PROPERTIES.put("splitindex", StandardJavadocDocletOptionsParameters::getSplitIndex);
        PROPERTIES.put("windowtitle", StandardJavadocDocletOptionsParameters::getWindowTitle);
        PROPERTIES.put("header", StandardJavadocDocletOptionsParameters::getHeader);
        PROPERTIES.put("doctitle", StandardJavadocDocletOptionsParameters::getDocTitle);
        PROPERTIES.put("footer", StandardJavadocDocletOptionsParameters::getFooter);
        PROPERTIES.put("bottom", StandardJavadocDocletOptionsParameters::getBottom);
        PROPERTIES.put("link", StandardJavadocDocletOptionsParameters::getLinks);
        PROPERTIES.put("linkoffline", StandardJavadocDocletOptionsParameters::getLinksOffline);
        PROPERTIES.put("linksource", StandardJavadocDocletOptionsParameters::getLinkSource);
        PROPERTIES.put("group", StandardJavadocDocletOptionsParameters::getGroups);
        PROPERTIES.put("nodeprecated", StandardJavadocDocletOptionsParameters::getNoDeprecated);
        PROPERTIES.put("nodeprecatedlist", StandardJavadocDocletOptionsParameters::getNoDeprecatedList);
        PROPERTIES.put("nosince", StandardJavadocDocletOptionsParameters::getNoSince);
        PROPERTIES.put("notree", StandardJavadocDocletOptionsParameters::getNoTree);
        PROPERTIES.put("noindex", StandardJavadocDocletOptionsParameters::getNoIndex);
        PROPERTIES.put("nohelp", StandardJavadocDocletOptionsParameters::getNoHelp);
        PROPERTIES.put("nonavbar", StandardJavadocDocletOptionsParameters::getNoNavBar);
        PROPERTIES.put("helpfile", StandardJavadocDocletOptionsParameters::getHelpFile);
        PROPERTIES.put("stylesheetfile", StandardJavadocDocletOptionsParameters::getStylesheetFile);
        PROPERTIES.put("serialwarn", StandardJavadocDocletOptionsParameters::getSerialWarn);
        PROPERTIES.put("charset", StandardJavadocDocletOptionsParameters::getCharSet);
        PROPERTIES.put("docencoding", StandardJavadocDocletOptionsParameters::getDocEncoding);
        PROPERTIES.put("keywords", StandardJavadocDocletOptionsParameters::getKeyWords);
        PROPERTIES.put("tag", StandardJavadocDocletOptionsParameters::getTags);
        PROPERTIES.put("taglet", StandardJavadocDocletOptionsParameters::getTaglets);
        PROPERTIES.put("tagletpath", StandardJavadocDocletOptionsParameters::getTagletPath);
        PROPERTIES.put("docfilessubdirs", StandardJavadocDocletOptionsParameters::getDocFilesSubDirs);
        PROPERTIES.put("excludedocfilessubdir", StandardJavadocDocletOptionsParameters::getExcludeDocFilesSubDir);
        PROPERTIES.put("noqualifier", StandardJavadocDocletOptionsParameters::getNoQualifiers);
        PROPERTIES.put("notimestamp", StandardJavadocDocletOptionsParameters::getNoTimestamp);
        PROPERTIES.put("nocomment", StandardJavadocDocletOptionsParameters::getNoComment);
    }

    private final StandardJavadocDocletOptionsParameters parameters;
    private final Set<String> bound = new HashSet<>();

    public ParametersBackedJavadocOptionFile(StandardJavadocDocletOptionsParameters parameters) {
        super(
            new SourceNames(JavadocOptionValue.clearingList(withEmptyConvention(parameters.getSourceNames()))),
            JavadocOptionValue.nullableList(withEmptyConvention(parameters.getJFlags())),
            JavadocOptionValue.nullableList(withEmptyConvention(parameters.getOptionFiles()))
        );
        this.parameters = parameters;
    }

    public StandardJavadocDocletOptionsParameters getParameters() {
        return parameters;
    }

    @Override
    public <T> JavadocOptionFileOption<T> addOption(JavadocOptionFileOptionInternal<T> option) {
        Function<StandardJavadocDocletOptionsParameters, Object> property = PROPERTIES.get(option.getOption());
        if (property != null && option instanceof AbstractJavadocOptionFileOption && bound.add(option.getOption())) {
            return super.addOption(new PropertyBackedJavadocOptionFileOption<>(option, valueOf(option, property.apply(parameters))));
        }
        return super.addOption(option);
    }

    private static <T> JavadocOptionValue<T> valueOf(JavadocOptionFileOptionInternal<T> option, Object property) {
        T initialValue = option.getValue();
        if (option instanceof AbstractListJavadocOptionFileOption) {
            ListProperty<Object> list = Cast.uncheckedNonnullCast(property);
            list.convention(new ArrayList<>(Cast.<List<?>>uncheckedNonnullCast(initialValue)));
            return Cast.uncheckedNonnullCast(JavadocOptionValue.clearingList(list));
        }
        if (option instanceof LinksOfflineJavadocOptionFileOption) {
            ListProperty<Object> list = Cast.uncheckedNonnullCast(property);
            list.convention(new ArrayList<>(Cast.<List<?>>uncheckedNonnullCast(initialValue)));
            return Cast.uncheckedNonnullCast(JavadocOptionValue.nullableList(list));
        }
        if (option instanceof GroupsJavadocOptionFileOption) {
            MapProperty<Object, Object> map = Cast.uncheckedNonnullCast(property);
            map.convention(new LinkedHashMap<>(Cast.<Map<?, ?>>uncheckedNonnullCast(initialValue)));
            return Cast.uncheckedNonnullCast(JavadocOptionValue.nullableMap(map));
        }
        Property<T> scalar = Cast.uncheckedNonnullCast(property);
        if (initialValue != null) {
            scalar.convention(initialValue);
        }
        return JavadocOptionValue.of(scalar);
    }

    private static <E> ListProperty<E> withEmptyConvention(ListProperty<E> property) {
        return property.convention(new ArrayList<>());
    }

    private static final class SourceNames implements OptionLessJavadocOptionFileOptionInternal<List<String>> {
        private final JavadocOptionValue<List<String>> value;

        SourceNames(JavadocOptionValue<List<String>> value) {
            this.value = value;
        }

        @Override
        @Nullable
        public List<String> getValue() {
            return value.get();
        }

        @Override
        public void setValue(@Nullable List<String> value) {
            this.value.set(value);
        }

        @Override
        public void write(JavadocOptionFileWriterContext writerContext) throws IOException {
            duplicate().write(writerContext);
        }

        @Override
        public OptionLessStringsJavadocOptionFileOption duplicate() {
            return new OptionLessStringsJavadocOptionFileOption(new ArrayList<>(value.get()));
        }
    }
}
