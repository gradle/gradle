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

import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;

import java.util.List;

/**
 * The reports that belong to the whole build tree and not to a task, such as the problems report.
 */
@ServiceScope(Scope.BuildTree.class)
public interface BuildWideReports {
    /**
     * Adds a report that was written. It replaces an earlier report with the same name.
     */
    void add(WrittenReport report);

    /**
     * Returns the reports in the order they were added.
     */
    List<WrittenReport> getReports();
}
