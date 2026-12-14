/*
 * Copyright 2019 the original author or authors.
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

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.logging.Logging
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.process.ExecOperations
import org.slf4j.LoggerFactory
import javax.inject.Inject


private
val logger = LoggerFactory.getLogger("daemonTracker")


abstract class DaemonTracker : BuildService<DaemonTracker.Params>, AutoCloseable {
    interface Params : BuildServiceParameters {
        val rootProjectDir: DirectoryProperty
    }

    @get:Inject
    abstract val execOperations: ExecOperations

    private
    val leakedProcesses = LeakedProcesses()

    private
    val logger = Logging.getLogger(DaemonTracker::class.java)

    override fun close() {
        logger.lifecycle("Cleaning up daemons...")
        cleanUpDaemons()
    }

    fun runningJavaProcesses(): Set<String> {
        val pids = mutableSetOf<String>()
        forEachJavaProcess { pid, _ -> pids += pid }
        return pids
    }

    /**
     * Remembers the Java processes that the tests of the given task left behind, to stop them when the build finishes.
     */
    fun addProcessesLeftBy(taskPath: String, processesBeforeTask: Set<String>) {
        leakedProcesses.add(taskPath, processesBeforeTask, runningJavaProcesses())
    }

    private
    fun cleanUpDaemons() {
        leakedProcesses.among(runningJavaProcesses()).forEach { (pid, taskPaths) ->
            logger.warn("A process was created in ${taskPaths.joinToString()} but wasn't shutdown properly. Killing PID $pid")
            KillLeakingJavaProcesses.pkill(pid)
        }
    }

    private
    fun forEachJavaProcess(action: (pid: String, line: String) -> Unit) {
        KillLeakingJavaProcesses.forEachLeakingJavaProcess(parameters.rootProjectDir.asFile.get(), action)
    }
}
