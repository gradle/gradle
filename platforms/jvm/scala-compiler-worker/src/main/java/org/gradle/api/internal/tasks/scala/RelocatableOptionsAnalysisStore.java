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

package org.gradle.api.internal.tasks.scala;

import xsbti.compile.AnalysisContents;
import xsbti.compile.AnalysisStore;
import xsbti.compile.MiniOptions;
import xsbti.compile.MiniSetup;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Stores the compiler options in the analysis with the root directories replaced by their names.
 * <p>
 * Zinc recompiles everything when the options differ from the ones in the analysis, and options like {@code -s} contain absolute paths.
 * The options read from the analysis are only compared to the current ones, so an option that is mapped wrongly costs a full recompilation at most.
 */
final class RelocatableOptionsAnalysisStore implements AnalysisStore {
    private final AnalysisStore delegate;
    private final Map<String, Path> roots;

    RelocatableOptionsAnalysisStore(AnalysisStore delegate, Map<String, Path> roots) {
        this.delegate = delegate;
        this.roots = roots;
    }

    @Override
    public Optional<AnalysisContents> get() {
        return delegate.get().map(contents -> mapOptions(contents, this::withRootPaths));
    }

    @Override
    public AnalysisContents unsafeGet() {
        return mapOptions(delegate.unsafeGet(), this::withRootPaths);
    }

    @Override
    public void set(AnalysisContents contents) {
        delegate.set(mapOptions(contents, this::withRootNames));
    }

    private static AnalysisContents mapOptions(AnalysisContents contents, UnaryOperator<String> mapper) {
        MiniSetup setup = contents.getMiniSetup();
        MiniOptions options = setup.options();
        MiniOptions mappedOptions = options
            .withScalacOptions(mapAll(options.scalacOptions(), mapper))
            .withJavacOptions(mapAll(options.javacOptions(), mapper));
        return AnalysisContents.create(contents.getAnalysis(), setup.withOptions(mappedOptions));
    }

    private static String[] mapAll(String[] options, UnaryOperator<String> mapper) {
        String[] mapped = new String[options.length];
        for (int i = 0; i < options.length; i++) {
            mapped[i] = mapper.apply(options[i]);
        }
        return mapped;
    }

    private String withRootNames(String option) {
        for (Map.Entry<String, Path> root : roots.entrySet()) {
            option = option.replace(root.getValue().toString(), placeholder(root.getKey()));
        }
        return option;
    }

    private String withRootPaths(String option) {
        for (Map.Entry<String, Path> root : roots.entrySet()) {
            option = option.replace(placeholder(root.getKey()), root.getValue().toString());
        }
        return option;
    }

    private static String placeholder(String rootName) {
        return "${" + rootName + "}";
    }
}
