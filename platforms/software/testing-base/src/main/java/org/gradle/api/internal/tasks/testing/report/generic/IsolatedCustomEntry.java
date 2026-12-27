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

package org.gradle.api.internal.tasks.testing.report.generic;

import com.google.common.collect.ImmutableList;
import org.gradle.api.tasks.testing.TestReportEntryContext;
import org.gradle.api.tasks.testing.TestReportEntryContribution;
import org.gradle.api.tasks.testing.TestReportEntryContributor;
import org.gradle.internal.exceptions.SolutionProvider;
import org.gradle.internal.html.SimpleHtmlWriter;
import org.gradle.internal.instantiation.InstanceFactory;
import org.gradle.reporting.ReportRenderer;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * A custom entry of an HTML test report, with the parameters of its contributor isolated.
 * <p>
 * A new contributor is created for each call to {@link #rendererFor(TestReportEntryContext)}. All failures from the
 * contributor are reported with the entry name and contributor type.
 */
@NullMarked
public final class IsolatedCustomEntry {
    private final String entryName;
    private final String contributorClassName;
    private final InstanceFactory<? extends TestReportEntryContributor<?>> contributorFactory;

    public IsolatedCustomEntry(
        String entryName,
        String contributorClassName,
        InstanceFactory<? extends TestReportEntryContributor<?>> contributorFactory
    ) {
        this.entryName = entryName;
        this.contributorClassName = contributorClassName;
        this.contributorFactory = contributorFactory;
    }

    /**
     * Returns the renderer of this entry for a run of a test, or {@code null} if the entry should not be shown.
     */
    @Nullable
    public Renderer rendererFor(TestReportEntryContext context) {
        TestReportEntryContribution contribution;
        try {
            TestReportEntryContributor<?> contributor = contributorFactory.newInstance();
            contribution = contributor.contributionFor(context);
        } catch (Exception e) {
            throw createReportingFailure(e, ImmutableList.of());
        }
        if (contribution instanceof EmptyTestReportEntryContribution) {
            return null;
        }
        if (contribution instanceof HtmlTestReportEntryContribution) {
            return new Renderer((HtmlTestReportEntryContribution) contribution);
        }
        throw createReportingFailure(
            new IllegalStateException(String.format(
                "Unsupported contribution: %s. Contributions must be created with the static factory methods of %s.",
                contribution,
                TestReportEntryContribution.class.getName()
            )),
            ImmutableList.of("Create the contribution with TestReportEntryContribution.html(...) or TestReportEntryContribution.empty().")
        );
    }

    private CustomEntryRenderException createReportingFailure(Exception cause, List<String> solutions) {
        return new CustomEntryRenderException(
            String.format("Could not render custom test report entry '%s' with %s.", entryName, contributorClassName),
            cause,
            solutions
        );
    }

    /**
     * Renders the entry for a run of a test. Writes the entry's shadow host and root template with the contributor's
     * HTML, checking that the HTML stays contained in it. Failures are rethrown with the entry name and contributor class.
     */
    public final class Renderer extends ReportRenderer<TestTreeModel, SimpleHtmlWriter> {
        private final HtmlTestReportEntryContribution content;

        private Renderer(HtmlTestReportEntryContribution content) {
            this.content = content;
        }

        public String getName() {
            return entryName;
        }

        @Override
        public void render(TestTreeModel model, SimpleHtmlWriter htmlWriter) {
            try {
                htmlWriter.startElement("div").attribute("class", "custom-entry");
                htmlWriter.startElement("template").attribute("shadowrootmode", "open");
                htmlWriter.writeRawMarkup(htmlOut -> {
                    try (ContainmentCheckingAppendable checkedOut = new ContainmentCheckingAppendable(htmlOut)) {
                        content.getWriter().writeHtml(checkedOut);
                    }
                });
                htmlWriter.endElement(); // template
                htmlWriter.endElement(); // div
            } catch (Exception e) {
                List<String> solutions = e instanceof SolutionProvider
                    ? ((SolutionProvider) e).getSolutions()
                    : ImmutableList.of();
                throw createReportingFailure(e, solutions);
            }
        }
    }
}
