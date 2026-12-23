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

import gradlebuild.nullaway.NullawayStatusReportTask
import gradlebuild.nullaway.nullawayStatusDataVariant

// Aggregates the NullAway status data that gradlebuild.code-quality produces in every Java library project of the build.

val nullawayStatusData = configurations.dependencyScope("nullawayStatusData") {
    description = "Projects to aggregate the NullAway status data from"
}

dependencies {
    // Not every project produces the data (e.g. platform and distribution projects), so depend on all of them and
    // resolve leniently. The report task verifies that every project referenced by the data has contributed too.
    subprojects.forEach {
        nullawayStatusData(project(it.path))
    }
}

val nullawayStatusDataFiles = configurations.resolvable("nullawayStatusDataPath") {
    extendsFrom(nullawayStatusData.get())
    attributes { nullawayStatusDataVariant(objects) }
}.map {
    it.incoming.artifactView { lenient(true) }.files
}

tasks.register<NullawayStatusReportTask>("nullawayStatus") {
    group = LifecycleBasePlugin.BUILD_GROUP
    description = "Reports the status of NullAway adoption across all projects, or of a single one with --project. The full report is written in CSV format."
    projectData.from(nullawayStatusDataFiles)
    csvReportFile = layout.buildDirectory.file("reports/nullaway/nullaway-status.csv")
}
