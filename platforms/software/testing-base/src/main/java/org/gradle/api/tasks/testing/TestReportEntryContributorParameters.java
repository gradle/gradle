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
import org.gradle.api.internal.parameters.NoneParameters;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.jspecify.annotations.NullMarked;

/**
 * Marker interface for the parameters of a {@link TestReportEntryContributor}.
 * <p>
 * Parameters are data holders, and parameter types should be interfaces that only declare getters for
 * {@link Property}-like objects. They are configured when the entry is registered, and isolated before any contributor
 * is created.
 * <p>
 * When the {@link CustomHtmlReportEntries} holding the entry is an input of a task, the parameters are inputs of that
 * task too, so their properties must be annotated like the properties of a task, for example with {@link Input}.
 *
 * @since 9.10.0
 */
@Incubating
@NullMarked
public interface TestReportEntryContributorParameters {
    /**
     * Used for contributors without parameters.
     *
     * @since 9.10.0
     */
    @Incubating
    final class None extends NoneParameters implements TestReportEntryContributorParameters {
        private None() {
        }
    }
}
