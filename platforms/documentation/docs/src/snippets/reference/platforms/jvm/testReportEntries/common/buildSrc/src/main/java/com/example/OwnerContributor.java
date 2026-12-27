package com.example;

import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.testing.TestReportEntryContext;
import org.gradle.api.tasks.testing.TestReportEntryContribution;
import org.gradle.api.tasks.testing.TestReportEntryContributor;
import org.gradle.api.tasks.testing.TestReportEntryContributorParameters;

/**
 * Adds an entry with the owner of each test to the HTML test report.
 */
public abstract class OwnerContributor implements TestReportEntryContributor<OwnerContributor.Parameters> {

    public interface Parameters extends TestReportEntryContributorParameters {
        @Input
        Property<String> getTeam();
    }

    @Override
    public TestReportEntryContribution contributionFor(TestReportEntryContext context) {
        if (context.getTestDescriptor().isComposite()) {
            return TestReportEntryContribution.empty();
        }
        String team = getParameters().getTeam().get();
        return TestReportEntryContribution.html(html ->
            html.append("<p>Owned by <strong>")
                .append(escapeHtml(team))
                .append("</strong></p>")
        );
    }

    private static String escapeHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
