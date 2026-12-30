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

package gradlebuild.testcleanup

import org.gradle.api.Task
import org.gradle.api.provider.Property
import org.gradle.api.services.ServiceReference
import org.gradle.api.tasks.TaskLifecycleListener
import org.gradle.api.tasks.TaskState
import java.io.File


/**
 * Tells the [TestFilesCleanupService] which reports a finished task has.
 * The service archives them at the end of the build.
 */
abstract class TaskReportsCollector<T : Task> : TaskLifecycleListener<T> {

    @get:ServiceReference("testFilesCleanupBuildService")
    abstract val testFilesCleanupService: Property<TestFilesCleanupService>

    abstract fun reportsOf(task: T): List<File>

    override fun afterExecution(task: T, state: TaskState) {
        testFilesCleanupService.get().addReportsOfFinishedTask(task, state, reportsOf(task))
    }
}
