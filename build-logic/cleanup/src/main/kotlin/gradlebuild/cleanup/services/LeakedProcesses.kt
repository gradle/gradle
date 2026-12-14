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

package gradlebuild.cleanup.services

import java.util.concurrent.ConcurrentHashMap


/**
 * The processes that appeared while tasks ran.
 *
 * A process that appeared while several tasks ran in parallel is recorded for each of them,
 * as there is no way to tell which task started it.
 */
class LeakedProcesses {
    private
    val processesByTask = ConcurrentHashMap<String, Set<String>>()

    fun add(taskPath: String, processesBeforeTask: Set<String>, processesAfterTask: Set<String>) {
        processesByTask[taskPath] = processesAfterTask - processesBeforeTask
    }

    /**
     * Returns those of the given processes that appeared while a task ran, each with the paths of these tasks.
     */
    fun among(runningProcesses: Set<String>): Map<String, List<String>> =
        runningProcesses.associateWith { pid ->
            processesByTask.filterValues { pid in it }.keys.sorted()
        }.filterValues { it.isNotEmpty() }
}
