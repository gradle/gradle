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

package org.gradle.api.tasks.testing;

import org.gradle.api.Incubating;
import org.gradle.api.internal.tasks.testing.report.generic.EmptyTestReportEntryContribution;
import org.gradle.api.internal.tasks.testing.report.generic.HtmlTestReportEntryContribution;
import org.gradle.internal.HasInternalProtocol;
import org.jspecify.annotations.NullMarked;

import java.io.IOException;

/**
 * The contribution of a {@link TestReportEntryContributor} to a custom entry in the HTML test report.
 * <p>
 * <b>Note:</b> This interface is not intended for implementation by build script or plugin authors. Instances are
 * created with the static factory methods of this interface.
 * <p>
 * More kinds of contributions may be added in the future.
 *
 * @since 9.10.0
 */
@Incubating
@NullMarked
@HasInternalProtocol
public interface TestReportEntryContribution {

    /**
     * An empty contribution, which prevents the entry from being added to the report for the test.
     *
     * @return the contribution
     * @since 9.10.0
     */
    static TestReportEntryContribution empty() {
        return EmptyTestReportEntryContribution.INSTANCE;
    }

    /**
     * A contribution written as raw HTML.
     * <p>
     * The HTML is written directly into the report, with some restrictions to try and keep it contained within the
     * entry's area. The HTML must not contain {@code <template>} tags or end inside a comment. It is otherwise not
     * validated or sanitized, so this is not a security boundary. For example, {@code <script>} can still affect the
     * rest of the page. It is recommended to respect the boundary, as it's not guaranteed that the structure of the
     * page is stable.
     *
     * @param writer writes the HTML of the entry when the report page is written
     * @return the contribution
     * @since 9.10.0
     */
    static TestReportEntryContribution html(HtmlWriter writer) {
        return new HtmlTestReportEntryContribution(writer);
    }

    /**
     * Writes the HTML of a custom entry.
     *
     * @since 9.10.0
     */
    @Incubating
    @FunctionalInterface
    interface HtmlWriter {
        /**
         * Writes the HTML of the entry.
         *
         * @param htmlOut where to write the HTML for the entry
         * @throws IOException if writing to {@code htmlOut} fails
         * @since 9.10.0
         */
        void writeHtml(Appendable htmlOut) throws IOException;
    }
}
