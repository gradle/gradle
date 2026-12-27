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
import org.jspecify.annotations.NullMarked;

import java.util.Collection;

/**
 * Information about the run of a test that a {@link TestReportEntryContributor} is creating a contribution for.
 * <p>
 * The context is valid until the contribution for it has been written, so an
 * {@link TestReportEntryContribution.HtmlWriter} may read from it.
 *
 * @since 9.10.0
 */
@Incubating
@NullMarked
public interface TestReportEntryContext {
    /**
     * The descriptor of the test being rendered.
     * <p>
     * The parent of the descriptor is not available.
     *
     * @return the test descriptor
     * @since 9.10.0
     */
    TestDescriptor getTestDescriptor();

    /**
     * The result type of the test being rendered, as shown in the report.
     * <p>
     * For a group of tests, this is {@code FAILURE} if the group or any test in it failed, otherwise {@code SKIPPED} if
     * any test in it was skipped, and otherwise {@code SUCCESS}.
     *
     * @return the result type
     * @since 9.10.0
     */
    TestResult.ResultType getResultType();

    /**
     * The metadata events of the test being rendered.
     *
     * @return the metadata events
     * @since 9.10.0
     */
    Collection<TestMetadataEvent> getMetadataEvents();
}
