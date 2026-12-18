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

package org.gradle.api.tasks.diagnostics;

import org.gradle.api.Incubating;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link TaskReportTask}.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface TaskReportTaskParameters extends ConventionReportTaskParameters {

    /**
     * Whether to show tasks without a group and additional detail.
     *
     * <p>The command-line option {@code --all} sets this property.</p>
     *
     * @see TaskReportTask#isDetail()
     * @see TaskReportTask#setShowDetail(boolean)
     * @since 10.0.0
     */
    Property<Boolean> getShowDetail();

    /**
     * The task group to display.
     *
     * <p>The command-line option {@code --group} sets this property.</p>
     *
     * @see TaskReportTask#getDisplayGroup()
     * @since 10.0.0
     */
    Property<String> getDisplayGroup();

    /**
     * The task groups to display.
     *
     * <p>Each command-line option {@code --groups} adds to this property.</p>
     *
     * @see TaskReportTask#getDisplayGroups()
     * @since 10.0.0
     */
    ListProperty<String> getDisplayGroups();

    /**
     * Whether to show the task types next to their names.
     *
     * <p>The same object as {@link TaskReportTask#getShowTypes()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getShowTypes();

    /**
     * Whether to show where tasks were registered next to their names.
     *
     * <p>The same object as {@link TaskReportTask#getShowProvenance()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getShowProvenance();
}
