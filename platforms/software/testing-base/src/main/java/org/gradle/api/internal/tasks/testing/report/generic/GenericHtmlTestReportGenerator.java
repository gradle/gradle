/*
 * Copyright 2025 the original author or authors.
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

package org.gradle.api.internal.tasks.testing.report.generic;

import com.google.common.base.Predicates;
import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.ImmutableListMultimap;
import com.google.common.collect.Iterables;
import com.google.common.collect.ListMultimap;
import com.google.common.collect.Multimaps;
import org.gradle.api.file.ConfigurableFileTree;
import org.gradle.api.file.EmptyFileVisitor;
import org.gradle.api.file.FileVisitDetails;
import org.gradle.api.internal.file.FileCollectionFactory;
import org.gradle.api.internal.tasks.testing.GeneratedTestReport;
import org.gradle.api.internal.tasks.testing.TestReportGenerator;
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResult;
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResultStore;
import org.gradle.api.internal.tasks.testing.results.serializable.TestOutputReader;
import org.gradle.api.internal.tasks.testing.worker.TestEventSerializer;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.api.problems.Problem;
import org.gradle.api.problems.Problems;
import org.gradle.api.tasks.testing.TestOutputEvent;
import org.gradle.api.tasks.testing.TestReportEntryContext;
import org.gradle.internal.SafeFileLocationUtils;
import org.gradle.internal.UncheckedException;
import org.gradle.internal.concurrent.CompositeStoppable;
import org.gradle.internal.exceptions.MultiCauseException;
import org.gradle.internal.file.Deleter;
import org.gradle.internal.operations.BuildOperationContext;
import org.gradle.internal.operations.BuildOperationDescriptor;
import org.gradle.internal.operations.BuildOperationExecutor;
import org.gradle.internal.operations.BuildOperationQueue;
import org.gradle.internal.operations.BuildOperationRunner;
import org.gradle.internal.operations.RunnableBuildOperation;
import org.gradle.internal.serialize.Serializer;
import org.gradle.internal.time.Time;
import org.gradle.internal.time.Timer;
import org.gradle.reporting.HtmlReportBuilder;
import org.gradle.reporting.HtmlReportRenderer;
import org.gradle.reporting.ReportRenderer;

import javax.inject.Inject;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Generates an HTML report based on test results based on binary results from {@link SerializableTestResultStore}.
 *
 * <p>
 * The root results are recorded into `index.html`, and then each parent tells its children to generate starting at `{childName}/index.html`.
 */
public abstract class GenericHtmlTestReportGenerator implements TestReportGenerator {

    private static final Logger LOG = Logging.getLogger(GenericHtmlTestReportGenerator.class);

    private final BuildOperationRunner buildOperationRunner;
    private final BuildOperationExecutor buildOperationExecutor;
    private final Deleter deleter;
    private final FileCollectionFactory fileCollectionFactory;
    private final SerializableTestResult.Codec resultCodec;
    private final Problems problems;
    private final Path reportsDirectory;
    private final List<IsolatedCustomEntry> customEntries;

    @Inject
    public GenericHtmlTestReportGenerator(
        BuildOperationRunner buildOperationRunner,
        BuildOperationExecutor buildOperationExecutor,
        Deleter deleter,
        FileCollectionFactory fileCollectionFactory,
        SerializableTestResult.Codec resultCodec,
        Problems problems,
        Path reportsDirectory,
        List<IsolatedCustomEntry> customEntries
    ) {
        this.buildOperationRunner = buildOperationRunner;
        this.buildOperationExecutor = buildOperationExecutor;
        this.deleter = deleter;
        this.fileCollectionFactory = fileCollectionFactory;
        this.resultCodec = resultCodec;
        this.problems = problems;
        this.reportsDirectory = reportsDirectory;
        this.customEntries = customEntries;
    }

    @Override
    public GeneratedTestReport generate(List<Path> resultsDirectories) {
        List<SerializableTestResultStore> stores = resultsDirectories.stream()
            .distinct()
            .map(resultsDir -> new SerializableTestResultStore(resultsDir, resultCodec))
            .filter(SerializableTestResultStore::hasResults)
            .collect(Collectors.toList());

        try {
            Files.createDirectories(reportsDirectory);
        } catch (IOException e) {
            throw UncheckedException.throwAsUncheckedException(e);
        }
        Serializer<TestOutputEvent> testOutputEventSerializer = TestEventSerializer.create().build(TestOutputEvent.class);
        List<TestOutputReader> outputReaders = new ArrayList<>(stores.size());
        try {
            for (SerializableTestResultStore store : stores) {
                outputReaders.add(store.createOutputReader(testOutputEventSerializer));
            }

            TestTreeModel root = TestTreeModel.loadModelFromStores(stores);
            generateReport(root, outputReaders);
        } catch (Exception e) {
            throw UncheckedException.throwAsUncheckedException(e);
        } finally {
            CompositeStoppable.stoppable(outputReaders).stop();
        }
        return new GeneratedTestReport(GeneratedTestReport.Kind.HTML, reportsDirectory.resolve("index.html"));
    }

    private void generateReport(TestTreeModel root, List<TestOutputReader> outputReaders) {
        LOG.info("Generating HTML test report...");

        Timer clock = Time.startTimer();
        generateFiles(root, outputReaders);
        LOG.info("Finished generating test html results ({}) into: {}", clock.getElapsed(), reportsDirectory);
    }

    private void generateFiles(TestTreeModel model, final List<TestOutputReader> outputReaders) {
        try {
            HtmlReportRenderer htmlRenderer = new HtmlReportRenderer();
            buildOperationRunner.run(new DeleteOldReportOperation(fileCollectionFactory, deleter, reportsDirectory));
            final String basePath = reportsDirectory.toAbsolutePath().toString();
            final boolean shrink = HtmlTestReportPathBuilder.needsShrinking(
                new SafeFileLocationUtils.PathLimitChecker(basePath), model
            );

            ListMultimap<String, Integer> namesToIndexes = ArrayListMultimap.create();
            List<String> rootDisplayNames = new ArrayList<>(model.getPerRootInfo().size());
            for (int i = 0; i < model.getPerRootInfo().size(); i++) {
                // Roots should always have exactly one PerRootInfo entry
                String displayName = getDisplayName(model, i);
                rootDisplayNames.add(displayName);
                namesToIndexes.put(displayName, i);
            }
            Multimaps.asMap(namesToIndexes).forEach((name, indexes) -> {
                if (indexes.size() > 1) {
                    // Rename affected roots to avoid conflicts: name (1), name (2), etc.
                    for (int nameRepeatIndex = 0; nameRepeatIndex < indexes.size(); nameRepeatIndex++) {
                        int rootIndex = indexes.get(nameRepeatIndex);
                        rootDisplayNames.set(rootIndex, name + " (" + (nameRepeatIndex + 1) + ")");
                    }
                }
            });

            htmlRenderer.render(model, new ReportRenderer<>() {
                @Override
                public void render(final TestTreeModel model, final HtmlReportBuilder output) {
                    buildOperationExecutor.runAll(queue -> queueTree(queue, model, output));
                }

                private void queueTree(BuildOperationQueue<RunnableBuildOperation> queue, TestTreeModel tree, HtmlReportBuilder output) {
                    for (TestTreeModel childTree : tree.getChildren()) {
                        if (!childTree.getChildren().isEmpty()) {
                            queueTree(queue, childTree, output);
                        }
                    }
                    // This is mostly I/O, so run it unconstrained to allow more parallelism
                    queue.addUnconstrained(new HtmlReportFileGenerator(
                        shrink,
                        tree,
                        output,
                        outputReaders,
                        rootDisplayNames,
                        customEntries
                    ));
                }
            }, reportsDirectory.toFile());
        } catch (Exception e) {
            GenericHtmlReportGenerationException failure = new GenericHtmlReportGenerationException(
                String.format("Could not generate test report to '%s'.", reportsDirectory),
                e
            );
            List<Problem> renderProblems = new ArrayList<>();
            collectCustomEntryRenderProblems(e, renderProblems);
            if (!renderProblems.isEmpty()) {
                throw problems.getReporter().throwing(failure, renderProblems);
            }
            throw failure;
        }
    }

    private void collectCustomEntryRenderProblems(Throwable failure, List<Problem> renderProblems) {
        if (failure instanceof CustomEntryRenderException renderFailure) {
            renderProblems.add(CustomEntryProblems.createProblem(
                problems,
                CustomEntryProblems.RENDERING_FAILED,
                renderFailure.getMessage(),
                renderFailure.getSolutions()
            ));
            return;
        }
        if (failure instanceof MultiCauseException multiCauseFailure) {
            for (Throwable cause : multiCauseFailure.getCauses()) {
                collectCustomEntryRenderProblems(cause, renderProblems);
            }
        } else if (failure.getCause() != null) {
            collectCustomEntryRenderProblems(failure.getCause(), renderProblems);
        }
    }

    private static String getDisplayName(TestTreeModel model, int rootIndex) {
        List<PerRootInfo> perRootInfos = model.getPerRootInfo().get(rootIndex);
        if (perRootInfos.isEmpty()) {
            throw new IllegalStateException("Root model is missing display name info for root index " + rootIndex);
        }
        if (perRootInfos.size() > 1) {
            throw new IllegalStateException("Root model has multiple display name infos for root index " + rootIndex + ": " + Iterables.toString(perRootInfos));
        }
        return SerializableTestResult.getCombinedDisplayName(perRootInfos.get(0).getResults());
    }

    private static final class HtmlReportFileGenerator implements RunnableBuildOperation {
        private final boolean shrink;
        private final TestTreeModel container;
        private final HtmlReportBuilder output;
        private final List<TestOutputReader> outputReaders;
        private final List<String> rootDisplayNames;
        private final List<IsolatedCustomEntry> customEntries;

        HtmlReportFileGenerator(
            boolean shrink,
            TestTreeModel container,
            HtmlReportBuilder output,
            List<TestOutputReader> outputReaders,
            List<String> rootDisplayNames,
            List<IsolatedCustomEntry> customEntries
        ) {
            this.shrink = shrink;
            this.container = container;
            this.output = output;
            this.outputReaders = outputReaders;
            this.rootDisplayNames = rootDisplayNames;
            this.customEntries = customEntries;
        }

        @Override
        public BuildOperationDescriptor.Builder description() {
            return BuildOperationDescriptor.displayName("Generate generic HTML test report for " + container.getPath());
        }

        @Override
        public void run(BuildOperationContext context) {
            // A leaf is only linked from the page of its container, so rendering the leaves first is enough to know which
            // of them have a page when rendering the container
            Set<TestTreeModel> leavesWithPages = Collections.newSetFromMap(new IdentityHashMap<>());
            for (TestTreeModel child : container.getChildren()) {
                if (child.getChildren().isEmpty()) {
                    ListMultimap<PerRootInfo, IsolatedCustomEntry.Renderer> renderersByRun = collectCustomEntryRenderers(child);
                    // Skip generating separate HTML files for leaves that don't need them
                    if (child.hasUsefulDetails() || !renderersByRun.isEmpty()) {
                        // Leaves have no children to link to
                        renderPage(child, renderersByRun, Predicates.alwaysFalse());
                        leavesWithPages.add(child);
                    }
                }
            }
            renderPage(
                container,
                collectCustomEntryRenderers(container),
                model -> !model.getChildren().isEmpty() || leavesWithPages.contains(model)
            );
        }

        /**
         * Returns the renderers of the custom entries for each run of the test, in the order the entries were registered.
         */
        private ListMultimap<PerRootInfo, IsolatedCustomEntry.Renderer> collectCustomEntryRenderers(TestTreeModel model) {
            if (customEntries.isEmpty()) {
                return ImmutableListMultimap.of();
            }
            ImmutableListMultimap.Builder<PerRootInfo, IsolatedCustomEntry.Renderer> renderersByRun = ImmutableListMultimap.builder();
            for (List<PerRootInfo> infos : model.getPerRootInfo()) {
                for (PerRootInfo info : infos) {
                    TestReportEntryContext context = DefaultTestReportEntryContext.create(info, info.getOverallResultType());
                    for (IsolatedCustomEntry entry : customEntries) {
                        IsolatedCustomEntry.Renderer renderer = entry.rendererFor(context);
                        if (renderer != null) {
                            renderersByRun.put(info, renderer);
                        }
                    }
                }
            }
            return renderersByRun.build();
        }

        private void renderPage(
            TestTreeModel model,
            ListMultimap<PerRootInfo, IsolatedCustomEntry.Renderer> customEntryRenderers,
            Predicate<TestTreeModel> hasPage
        ) {
            output.renderHtmlPage(
                HtmlTestReportPathBuilder.buildFilePathForModel(shrink, model),
                model,
                new GenericPageRenderer(shrink, outputReaders, rootDisplayNames, customEntryRenderers, hasPage)
            );
        }
    }

    private static final class DeleteOldReportOperation implements RunnableBuildOperation {
        private final FileCollectionFactory fileCollectionFactory;
        private final Deleter deleter;
        private final Path reportsDirectory;

        private DeleteOldReportOperation(FileCollectionFactory fileCollectionFactory, Deleter deleter, Path reportsDirectory) {
            this.fileCollectionFactory = fileCollectionFactory;
            this.deleter = deleter;
            this.reportsDirectory = reportsDirectory;
        }

        @Override
        public void run(BuildOperationContext context) {
            // Delete all HTML files in the reports directory
            // This avoids deleting files from other report types that may be in the same directory
            ConfigurableFileTree oldHtmlReports = fileCollectionFactory.fileTree();
            oldHtmlReports.setDir(reportsDirectory);
            oldHtmlReports.include("**/*.html");
            oldHtmlReports.visit(new EmptyFileVisitor() {
                @Override
                public void visitFile(FileVisitDetails fileDetails) {
                    try {
                        deleter.delete(fileDetails.getFile());
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }
            });
        }

        @Override
        public BuildOperationDescriptor.Builder description() {
            return BuildOperationDescriptor.displayName("Delete old generic HTML results");
        }
    }
}
