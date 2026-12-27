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
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.ProviderFactory;
import org.jspecify.annotations.NullMarked;

import javax.inject.Inject;

/**
 * Contributes the content of a custom entry of the HTML test report, when the entry is registered with a
 * {@link CustomHtmlReportEntries} instance.
 * <p>
 * Implementations should be abstract, as Gradle instantiates them.
 * <p>
 * {@link #contributionFor(TestReportEntryContext)} may be called concurrently from multiple threads, on the same or
 * different instances. The parameters are shared between instances and must not be modified.
 * <p>
 * Implementations can inject services such as {@link ObjectFactory} and {@link ProviderFactory} using {@link Inject}.
 *
 * @param <P> the parameters of the contributor
 * @since 9.10.0
 */
@Incubating
@NullMarked
public interface TestReportEntryContributor<P extends TestReportEntryContributorParameters> {
    /**
     * The parameters of the contributor, as configured when its entry was registered.
     *
     * @return the parameters
     * @since 9.10.0
     */
    @Inject
    P getParameters();

    /**
     * Returns the contribution of the entry for a run of a test. A test may have more than one run in a report, for
     * example when it is retried or when a suite runs in multiple test workers.
     *
     * @param context the run of the test to contribute an entry for
     * @return the contribution, or {@link TestReportEntryContribution#empty()} to not show an entry for this run
     * @since 9.10.0
     */
    TestReportEntryContribution contributionFor(TestReportEntryContext context);
}
