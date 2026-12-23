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

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.Objects;

/**
 * Rejects HTML that would break out of the {@code <template>} element custom entries are written into. This doesn't
 * catch everything, but this is intended to only be an accident-prevention mechanism, not a security mechanism.
 * <ul>
 *     <li>
 *         {@code <template>} start and end tags are rejected, as a {@code </template>} end tag would end the element
 *         early. Any {@code <template} or {@code </template} followed by whitespace, {@code /} or {@code >} is
 *         rejected, case-insensitively.
 *     </li>
 *     <li>
 *         Unclosed comments are rejected by {@link #close()}, as they would hide the {@code </template>} end tag.
 *         Comments start with {@code <!--} and end with {@code -->} or {@code --!>} after it. {@code <!-->} and
 *         {@code <!--->} are also closed comments, but {@code <!--!>} and {@code <!---!>} aren't.
 *     </li>
 * </ul>
 * <p>
 * This doesn't parse the HTML, so these are also detected in places where they don't have an effect, like attribute
 * values or {@code <script>} text. This is stricter than necessary, but much simpler.
 */
@NullMarked
final class ContainmentCheckingAppendable implements Appendable, AutoCloseable {
    private static final String TEMPLATE_START_TAG = "<template";
    private static final String TEMPLATE_END_TAG = "</template";
    /**
     * A comment starts when a {@code -} follows this.
     */
    private static final String COMMENT_START_PREFIX = "<!-";
    /**
     * How much of the start of an unclosed comment is shown in the failure.
     */
    private static final int MAX_COMMENT_START_LENGTH = 32;

    private final Appendable delegate;
    // Use the longest text we check for as the capacity.
    private final RecentChars tail = new RecentChars(TEMPLATE_END_TAG.length());
    /**
     * The start of the current comment, or {@code null} if not in a comment.
     */
    @Nullable
    private StringBuilder commentStart;
    /**
     * Whether the current comment is longer than {@link #commentStart}, which keeps at most
     * {@link #MAX_COMMENT_START_LENGTH} characters. If so, the failure shows the start followed by {@code ...}.
     */
    private boolean commentStartTruncated;
    /**
     * The number of characters after the {@code <!--} of the current comment, up to 3.
     */
    private int charsInComment;

    ContainmentCheckingAppendable(Appendable delegate) {
        this.delegate = delegate;
    }

    @Override
    public Appendable append(@Nullable CharSequence csq) throws IOException {
        String text = csq == null ? "null" : csq.toString();
        return appendString(text, 0, text.length());
    }

    @Override
    public Appendable append(@Nullable CharSequence csq, int start, int end) throws IOException {
        if (csq == null) {
            return appendString("null", start, end);
        }
        if (csq instanceof String) {
            return appendString((String) csq, start, end);
        }
        // Convert once, as charAt can be slow on some sequences, like Groovy's GString
        String text = csq.subSequence(start, end).toString();
        return appendString(text, 0, text.length());
    }

    private Appendable appendString(String text, int start, int end) throws IOException {
        for (int i = start; i < end; i++) {
            check(text.charAt(i));
        }
        delegate.append(text, start, end);
        return this;
    }

    @Override
    public Appendable append(char c) throws IOException {
        check(c);
        delegate.append(c);
        return this;
    }

    private void check(char c) {
        // `/` ends a tag name too, as in `<template/>`, which is still a start tag, as HTML ignores the `/` there
        if (Character.isWhitespace(c) || c == '/' || c == '>') {
            if (tail.endsWithIgnoreCase(TEMPLATE_START_TAG)) {
                throw TestReportEntryContainmentException.templateTag(tail.last(TEMPLATE_START_TAG.length()));
            }
            if (tail.endsWithIgnoreCase(TEMPLATE_END_TAG)) {
                throw TestReportEntryContainmentException.templateTag(tail.last(TEMPLATE_END_TAG.length()));
            }
        }

        if (commentStart != null) {
            if (c == '>' && endsComment()) {
                commentStart = null;
            } else {
                addToComment(c);
            }
        } else if (c == '-' && tail.endsWith(COMMENT_START_PREFIX)) {
            commentStart = new StringBuilder(MAX_COMMENT_START_LENGTH).append(tail.last(COMMENT_START_PREFIX.length())).append(c);
            commentStartTruncated = false;
            charsInComment = 0;
        }

        tail.add(c);
    }

    /**
     * Checks if a {@code >} ends the current comment. Only the dashes after {@code <!--} count, except that
     * {@code <!-->} and {@code <!--->} end it right away, like browsers do.
     */
    private boolean endsComment() {
        switch (charsInComment) {
            case 0:
                return true;
            case 1:
                return tail.endsWith("-");
            case 2:
                return tail.endsWith("--");
            default:
                return tail.endsWith("--") || tail.endsWith("--!");
        }
    }

    private void addToComment(char c) {
        // Only the last 3 characters matter for the end of a comment
        if (charsInComment < 3) {
            charsInComment++;
        }
        StringBuilder start = Objects.requireNonNull(commentStart);
        if (start.length() < MAX_COMMENT_START_LENGTH) {
            start.append(c);
        } else {
            commentStartTruncated = true;
        }
    }

    @Override
    public void close() {
        if (commentStart != null) {
            throw TestReportEntryContainmentException.unclosedComment(commentStart + (commentStartTruncated ? "..." : ""));
        }
    }
}
