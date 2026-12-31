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

package org.gradle.internal.buildevents;

import com.google.common.collect.ImmutableList;
import org.apache.commons.lang3.StringUtils;
import org.gradle.api.problems.internal.ProblemInternal;
import org.gradle.internal.exceptions.CompilationFailedIndicator;
import org.gradle.internal.exceptions.ContextAwareException;
import org.gradle.internal.exceptions.StyledException;
import org.gradle.internal.logging.text.LinePrefixingStyledTextOutput;
import org.gradle.internal.logging.text.StreamingStyledTextOutput;
import org.gradle.internal.logging.text.StyledTextOutput;
import org.gradle.internal.problems.failure.Failure;
import org.gradle.problems.internal.rendering.ProblemWriter;
import org.gradle.util.internal.GUtil;
import org.jspecify.annotations.Nullable;

import java.io.StringWriter;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;

import static org.apache.commons.lang3.StringUtils.repeat;
import static org.gradle.internal.buildevents.BuildExceptionReporter.RESOLUTION_LINE_PREFIX;
import static org.gradle.internal.logging.text.StyledTextOutput.Style.Info;
import static org.gradle.internal.logging.text.StyledTextOutput.Style.Normal;

/**
 * Renders the "Where" and "What went wrong" text of build failures as plain text, the same as the console shows it.
 */
public class FailureTextRenderer {
    private static final String NO_ERROR_MESSAGE_INDICATOR = "(no error message)";

    /**
     * Renders one entry for each failure of the build, as the console shows them.
     */
    public List<RenderedFailure> render(Failure failure) {
        List<Failure> causes = failure.getCauses();
        if (causes.size() > 1) {
            ImmutableList.Builder<RenderedFailure> entries = ImmutableList.builderWithExpectedSize(causes.size());
            for (Failure cause : causes) {
                entries.add(renderPlainText(cause));
            }
            return entries.build();
        }
        return ImmutableList.of(renderPlainText(failure));
    }

    private static RenderedFailure renderPlainText(Failure failure) {
        StringBuilder where = new StringBuilder();
        StringBuilder what = new StringBuilder();
        renderWhereAndWhat(failure, new StreamingStyledTextOutput(where), new StreamingStyledTextOutput(what));
        return new RenderedFailure(where.length() == 0 ? null : normalized(where), normalized(what));
    }

    private static String normalized(CharSequence text) {
        return StringUtils.stripEnd(text.toString().replace("\r\n", "\n"), null);
    }

    static void renderWhereAndWhat(Failure failure, StyledTextOutput where, StyledTextOutput what) {
        if (failure.getOriginal() instanceof ContextAwareException) {
            ContextAwareExceptionHandler.visit(failure, new ExceptionFormattingVisitor(where, what));
        } else {
            renderStyledError(failure, what);
        }
    }

    private static class ExceptionFormattingVisitor extends ExceptionContextVisitor {
        private final StyledTextOutput where;
        private final StyledTextOutput what;

        private final Set<Throwable> printedNodes = new HashSet<>();
        private int depth;
        private int suppressedDuplicateBranchCount;

        private ExceptionFormattingVisitor(StyledTextOutput where, StyledTextOutput what) {
            this.where = where;
            this.what = what;
        }

        @Override
        protected void visitCause(Failure cause) {
            renderStyledError(cause, what);
        }

        @Override
        protected void visitLocation(String location) {
            where.text(location);
        }

        @Override
        public void node(Failure node) {
            if (shouldBePrinted(node)) {
                // We use the original here, since identity is not preserved when converting to a Failure.
                // And we still want to report branches even if the most deep exception is the same as the one on another branch.
                // For example, if you run into timeouts when resolving two different dependencies, we still want to report both.
                // And the dependency that is being resolved is only part of the context, not part of the root cause.
                printedNodes.add(node.getOriginal());
                if (node.getCauses().isEmpty() || isUsefulMessage(getMessage(node))) {
                    LinePrefixingStyledTextOutput output = getLinePrefixingStyledTextOutput();
                    renderStyledError(node, output);
                }
            } else {
                // Only increment the suppressed branch count for the ultimate cause of the failure, which has no cause itself
                if (node.getCauses().isEmpty()) {
                    suppressedDuplicateBranchCount++;
                }
            }
        }

        /**
         * Determines if the given node should be printed.
         *
         * A node should be printed iff it is not in the {@link #printedNodes} set, and it is not a
         * transitive cause of a node that is in the set.  Direct causes will be checked, as well
         * as each branch of {@link ContextAwareExceptionHandler#getReportableCauses(Failure)}s for nodes of that type.
         *
         * @param node the node to check
         * @return {@code true} if the node should be printed; {@code false} otherwise
         */
        private boolean shouldBePrinted(Failure node) {
            if (printedNodes.isEmpty()) {
                return true;
            }

            Queue<Failure> next = new ArrayDeque<>();
            next.add(node);

            while (!next.isEmpty()) {
                Failure curr = next.poll();
                if (printedNodes.contains(curr.getOriginal())) {
                    return false;
                } else {
                    if (!curr.getCauses().isEmpty()) {
                        next.add(curr.getCauses().get(0));
                    }
                    if (curr.getOriginal() instanceof ContextAwareException) {
                        next.addAll(ContextAwareExceptionHandler.getReportableCauses(curr));
                    }
                }
            }

            return true;
        }

        private static boolean isUsefulMessage(String message) {
            return StringUtils.isNotBlank(message) && !message.endsWith(NO_ERROR_MESSAGE_INDICATOR);
        }

        @Override
        public void startChildren() {
            depth++;
        }

        @Override
        public void endChildren() {
            depth--;
        }

        private LinePrefixingStyledTextOutput getLinePrefixingStyledTextOutput() {
            what.format("%n");
            StringBuilder prefix = new StringBuilder(repeat("   ", depth - 1));
            what.text(prefix);
            prefix.append("  ");
            what.style(Info).text(RESOLUTION_LINE_PREFIX).style(Normal);

            return new LinePrefixingStyledTextOutput(what, prefix, false);
        }

        @Override
        protected void endVisiting() {
            if (suppressedDuplicateBranchCount > 0) {
                LinePrefixingStyledTextOutput output = getLinePrefixingStyledTextOutput();
                boolean plural = suppressedDuplicateBranchCount > 1;
                if (plural) {
                    output.append(String.format("There are %d more failures with identical causes.", suppressedDuplicateBranchCount));
                } else {
                    output.append("There is 1 more failure with an identical cause.");
                }
            }
        }
    }

    private static void renderStyledError(Failure failure, StyledTextOutput details) {
        if (failure.getOriginal() instanceof StyledException) {
            ((StyledException) failure.getOriginal()).render(details);
        } else {
            details.text(getMessage(failure));
        }
    }

    private static boolean duplicatesAnyProblemText(String msg, Collection<ProblemInternal> problems) {
        for (ProblemInternal problem : problems) {
            if (msg.equals(problem.getContextualLabel()) || msg.equals(problem.getDetails())) {
                return true;
            }
            // ProblemBodyWriter falls back to the exception's localized message when contextualLabel is null,
            // so the same text would render twice if we don't skip msg here.
            if (problem.getContextualLabel() == null
                && problem.getException() != null
                && msg.equals(problem.getException().getLocalizedMessage())) {
                return true;
            }
        }
        return false;
    }

    private static String getMessage(Failure failure) {
        try {
            String msg = failure.getMessage();
            StringBuilder builder = new StringBuilder();
            Collection<ProblemInternal> problems = failure.getProblems();
            if (!problems.isEmpty()) {
                if (msg != null && !msg.isEmpty() && !duplicatesAnyProblemText(msg, problems)) {
                    builder.append(msg);
                    builder.append(System.lineSeparator());
                }
                StringWriter problemWriter = new StringWriter();
                // Compiler diagnostics carry the compiler's own rendering in their details, including the location.
                ProblemWriter writer = failure.getOriginal() instanceof CompilationFailedIndicator ? ProblemWriter.detailsOnly() : ProblemWriter.grouping();
                writer.write(problems, problemWriter);
                builder.append(problemWriter);

                // Workaround to keep the original behavior for Java compilation. We should render counters for all problems in the future.
                if (failure.getOriginal() instanceof CompilationFailedIndicator) {
                    String diagnosticCounts = ((CompilationFailedIndicator) failure.getOriginal()).getDiagnosticCounts();
                    if (diagnosticCounts != null) {
                        builder.append(System.lineSeparator());
                        builder.append(diagnosticCounts);
                    }
                }
            } else {
                builder.append(msg == null ? "" : msg);
            }

            String message = builder.toString();
            if (GUtil.isTrue(message)) {
                return message;
            }
            return String.format("%s %s", failure.getExceptionType().getName(), NO_ERROR_MESSAGE_INDICATOR);
        } catch (Throwable t) {
            return String.format("Unable to get message for failure of type %s due to %s", failure.getExceptionType().getSimpleName(), t.getMessage());
        }
    }

    public static final class RenderedFailure {
        private final @Nullable String where;
        private final String what;

        public RenderedFailure(@Nullable String where, String what) {
            this.where = where;
            this.what = what;
        }

        public @Nullable String getWhere() {
            return where;
        }

        public String getWhat() {
            return what;
        }
    }
}
