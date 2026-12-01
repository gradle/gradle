/*
 * Copyright 2011 the original author or authors.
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

import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Iterables;
import com.google.common.collect.ListMultimap;
import com.google.common.io.Resources;
import com.google.common.net.UrlEscapers;
import org.gradle.api.internal.tasks.testing.results.serializable.OutputEntry;
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResult;
import org.gradle.api.internal.tasks.testing.results.serializable.TestOutputReader;
import org.gradle.api.tasks.testing.TestFileAttachmentDataEvent;
import org.gradle.api.tasks.testing.TestKeyValueDataEvent;
import org.gradle.api.tasks.testing.TestOutputEvent;
import org.gradle.internal.html.SimpleHtmlWriter;
import org.gradle.reporting.ReportRenderer;
import org.gradle.reporting.TabbedPageRenderer;
import org.gradle.reporting.TabsRenderer;
import org.gradle.util.Path;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

public final class GenericPageRenderer extends TabbedPageRenderer<TestTreeModel> {
    private static final URL STYLE_URL = Resources.getResource(GenericPageRenderer.class, "style.css");

    private enum BuiltInTab {
        CHILDREN("children"),
        FAILURE("failure"),
        SKIP_REASON("skip reason"),
        STANDARD_OUTPUT("standard output"),
        ERROR_OUTPUT("error output"),
        DATA("data"),
        ATTACHMENTS("attachments");

        private final String tabName;

        BuiltInTab(String tabName) {
            this.tabName = tabName;
        }

        String getTabName() {
            return tabName;
        }
    }

    /**
     * Names of the tabs rendered by Gradle.
     */
    public static final ImmutableSet<String> BUILT_IN_TAB_NAMES = Arrays.stream(BuiltInTab.values())
        .map(BuiltInTab::getTabName)
        .collect(ImmutableSet.toImmutableSet());

    public static String getUrlTo(
        boolean shrink,
        Path originatingPath, boolean isOriginatingPathLeaf,
        Path targetPath, boolean isTargetPathLeaf
    ) {
        if (originatingPath.equals(targetPath) && isOriginatingPathLeaf == isTargetPathLeaf) {
            return "#";
        }
        // We know we're emitting to the file system, so let's just use NIO Path to do the path manipulation.
        // We need the `.` for relative resolution to work properly
        java.nio.file.Path relativePath = Paths.get("./" + HtmlTestReportPathBuilder.buildFilePath(shrink, originatingPath, isOriginatingPathLeaf)).getParent()
            .relativize(Paths.get("./" + HtmlTestReportPathBuilder.buildFilePath(shrink, targetPath, isTargetPathLeaf)));
        // Escape things that aren't `/` for the URL
        StringBuilder url = new StringBuilder();
        for (java.nio.file.Path segment : relativePath) {
            url.append(UrlEscapers.urlPathSegmentEscaper().escape(segment.toString()));
            url.append('/');
        }
        // Remove trailing `/`
        return url.substring(0, url.length() - 1);
    }

    /**
     * Returns the tab for the failure details of the given info, or {@code null} if there are no details to show.
     * Only non-successful leaves with at least one failure or an assumption failure have details.
     */
    @Nullable
    private static BuiltInTab getFailureTab(PerRootInfo info) {
        if (!info.isLeaf()) {
            return null;
        }
        SerializableTestResult result = info.getResults().get(0);
        if (result.getFailures().isEmpty() && result.getAssumptionFailure() == null) {
            return null;
        }
        return switch (info.getOverallResultType()) {
            case FAILURE -> BuiltInTab.FAILURE;
            case SKIPPED -> BuiltInTab.SKIP_REASON;
            case SUCCESS -> null;
        };
    }

    private final boolean shrink;
    private final List<TestOutputReader> outputReaders;
    private final List<String> rootDisplayNames;
    private final ListMultimap<PerRootInfo, IsolatedCustomEntry.Renderer> customEntryRenderers;
    private final Predicate<TestTreeModel> hasPage;

    GenericPageRenderer(
        boolean shrink,
        List<TestOutputReader> outputReaders,
        List<String> rootDisplayNames,
        ListMultimap<PerRootInfo, IsolatedCustomEntry.Renderer> customEntryRenderers,
        Predicate<TestTreeModel> hasPage
    ) {
        this.shrink = shrink;
        this.outputReaders = outputReaders;
        this.rootDisplayNames = rootDisplayNames;
        this.customEntryRenderers = customEntryRenderers;
        this.hasPage = hasPage;
    }

    private void renderBreadcrumbs(SimpleHtmlWriter htmlWriter) throws IOException {
        Path path = getModel().getPath();
        if (path.equals(Path.ROOT)) {
            return;
        }
        htmlWriter.startElement("div").attribute("class", "breadcrumbs");
        for (Path ancestorPath : path.ancestors()) {
            String title = ancestorPath.equals(Path.ROOT) ? "all" : ancestorPath.getName();
            htmlWriter.startElement("a")
                .attribute("class", "breadcrumb")
                .attribute("href", getUrlTo(
                    shrink,
                    path, getModel().getChildren().isEmpty(),
                    ancestorPath, false
                ))
                .characters(title)
                .endElement();
            htmlWriter.characters(" > ");
        }
        htmlWriter.startElement("span")
            .attribute("class", "breadcrumb")
            .characters(path.getName())
            .endElement();
        htmlWriter.endElement();
    }

    @Override
    protected URL getStyleUrl() {
        return STYLE_URL;
    }

    @Override
    protected String getTitle() {
        // Show "All Results" in the root, otherwise show nothing, the display name will be provided in each root.
        return buildTitle("All Results", name -> "");
    }

    @Override
    protected String getPageTitle() {
        return buildTitle("Test results - All Results", name -> "Test results - " + name);
    }

    private String buildTitle(String rootTitle, Function<String, String> buildTitleFromName) {
        String name = getModel().getPath().getName();
        if (name == null) {
            return rootTitle;
        }
        return buildTitleFromName.apply(name);
    }

    @Override
    protected ReportRenderer<TestTreeModel, SimpleHtmlWriter> getHeaderRenderer() {
        return new ReportRenderer<TestTreeModel, SimpleHtmlWriter>() {
            @Override
            public void render(TestTreeModel model, SimpleHtmlWriter htmlWriter) throws IOException {
                renderBreadcrumbs(htmlWriter);
            }
        };
    }

    @Override
    protected ReportRenderer<TestTreeModel, SimpleHtmlWriter> getContentRenderer() {
        TabsRenderer<TestTreeModel> rootTabsRenderer = new TabsRenderer<>();
        List<List<PerRootInfo>> perRootInfo = getModel().getPerRootInfo();
        for (int rootIndex = 0; rootIndex < perRootInfo.size(); rootIndex++) {
            List<PerRootInfo> infos = perRootInfo.get(rootIndex);
            if (infos.isEmpty()) {
                continue;
            }
            List<ReportRenderer<TestTreeModel, SimpleHtmlWriter>> perRootInfoRenderers = new ArrayList<>(infos.size());
            for (int perRootInfoIndex = 0; perRootInfoIndex < infos.size(); perRootInfoIndex++) {
                PerRootInfo info = infos.get(perRootInfoIndex);

                ReportRenderer<TestTreeModel, SimpleHtmlWriter> summaryRenderer = new PerRootTabRenderer.ForSummary(rootIndex, perRootInfoIndex);
                TabsRenderer<TestTreeModel> perRootInfoTabsRenderer = new TabsRenderer<>();
                boolean hasTabs = false;
                if (!info.isLeaf()) {
                    perRootInfoTabsRenderer.add(BuiltInTab.CHILDREN.getTabName(), new PerRootTabRenderer.ForChildren(shrink, hasPage, rootIndex, perRootInfoIndex));
                    hasTabs = true;
                }
                BuiltInTab failureTab = getFailureTab(info);
                if (failureTab != null) {
                    perRootInfoTabsRenderer.add(failureTab.getTabName(), new PerRootTabRenderer.ForFailure(rootIndex, perRootInfoIndex));
                    hasTabs = true;
                }
                TestOutputReader outputReader = outputReaders.get(rootIndex);
                boolean hasStdout = false;
                boolean hasStderr = false;
                for (OutputEntry outputEntry : info.getOutputEntries()) {
                    if (outputReader.hasOutput(outputEntry, TestOutputEvent.Destination.StdOut)) {
                        hasStdout = true;
                    }
                    if (outputReader.hasOutput(outputEntry, TestOutputEvent.Destination.StdErr)) {
                        hasStderr = true;
                    }

                    // Early exit if we have both
                    if (hasStdout && hasStderr) {
                        break;
                    }
                }
                if (hasStdout) {
                    perRootInfoTabsRenderer.add(BuiltInTab.STANDARD_OUTPUT.getTabName(), new PerRootTabRenderer.ForOutput(rootIndex, perRootInfoIndex, outputReader, TestOutputEvent.Destination.StdOut));
                    hasTabs = true;
                }
                if (hasStderr) {
                    perRootInfoTabsRenderer.add(BuiltInTab.ERROR_OUTPUT.getTabName(), new PerRootTabRenderer.ForOutput(rootIndex, perRootInfoIndex, outputReader, TestOutputEvent.Destination.StdErr));
                    hasTabs = true;
                }
                // TODO: This should be handled differently so that the renders know what to expect vs the GenericPageRenderer doing something special
                if (Iterables.any(info.getMetadatas(), event -> event instanceof TestKeyValueDataEvent)) {
                    perRootInfoTabsRenderer.add(BuiltInTab.DATA.getTabName(), new PerRootTabRenderer.ForKeyValues(rootIndex, perRootInfoIndex));
                    hasTabs = true;
                }
                if (Iterables.any(info.getMetadatas(), event -> event instanceof TestFileAttachmentDataEvent)) {
                    perRootInfoTabsRenderer.add(BuiltInTab.ATTACHMENTS.getTabName(), new PerRootTabRenderer.ForFileAttachments(rootIndex, perRootInfoIndex));
                    hasTabs = true;
                }
                for (IsolatedCustomEntry.Renderer entryRenderer : customEntryRenderers.get(info)) {
                    perRootInfoTabsRenderer.add(entryRenderer.getName(), entryRenderer);
                    hasTabs = true;
                }

                boolean renderTabs = hasTabs;
                perRootInfoRenderers.add(new ReportRenderer<>() {
                    @Override
                    public void render(TestTreeModel model, SimpleHtmlWriter output) throws IOException {
                        summaryRenderer.render(model, output);
                        if (renderTabs) {
                            perRootInfoTabsRenderer.render(model, output);
                        }
                    }
                });
            }

            // If necessary, render each run in its own tab
            ReportRenderer<TestTreeModel, SimpleHtmlWriter> directlyBelowRootRenderer;
            if (perRootInfoRenderers.size() == 1) {
                directlyBelowRootRenderer = perRootInfoRenderers.get(0);
            } else {
                TabsRenderer<TestTreeModel> runTabsRenderer = new TabsRenderer<>();
                for (int i = 0; i < perRootInfoRenderers.size(); i++) {
                    runTabsRenderer.add("run " + (i + 1), perRootInfoRenderers.get(i));
                }
                directlyBelowRootRenderer = runTabsRenderer;
            }
            String rootState = "successGroup";
            for (PerRootInfo info : infos) {
                if (info.getFailedLeafCount() > 0) {
                    // Failures are the most serious state
                    rootState = "failureGroup";
                    break;
                }
                if (info.getSkippedLeafCount() == info.getTotalLeafCount()) {
                    // If everything is skipped, show that
                    rootState = "skippedGroup";
                    break;
                }
            }

            rootTabsRenderer.add(rootDisplayNames.get(rootIndex), rootState, new ReportRenderer<TestTreeModel, SimpleHtmlWriter>() {
                @Override
                public void render(TestTreeModel model, SimpleHtmlWriter output) throws IOException {
                    String displayName = SerializableTestResult.getCombinedDisplayName(infos.get(0).getResults());
                    output.startElement("h1").characters(displayName).endElement();
                    directlyBelowRootRenderer.render(model, output);
                }
            });
        }
        return rootTabsRenderer;
    }
}
