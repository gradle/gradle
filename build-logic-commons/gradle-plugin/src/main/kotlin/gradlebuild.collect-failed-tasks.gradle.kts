/*
 * Copyright 2022 the original author or authors.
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
import com.gradle.develocity.agent.gradle.scan.BuildScanConfiguration
import com.gradle.develocity.agent.gradle.DevelocityConfiguration
import dev.detekt.gradle.Detekt
import org.gradle.kotlin.dsl.support.serviceOf
import org.gradle.tooling.events.FinishEvent
import org.gradle.tooling.events.OperationCompletionListener
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Reports failed compilation tasks and code quality tasks (Checkstyle/CodeNarc/detekt) of the main build as TeamCity build problems.
 * Each build problem links to the output of the failed task in the Build Scan.
 *
 * Every project registers a listener with its own tasks, which adds the failed tasks to a build service.
 * The root project reports them when the Build Scan is published.
 */
abstract class FailedTasks : BuildService<BuildServiceParameters.None>, OperationCompletionListener {
    /**
     * To be compatible with configuration cache, this field must be Serializable.
     */
    val paths: MutableList<String> = CopyOnWriteArrayList()

    /**
     * The service is registered as a build event listener only so that Gradle keeps this instance until the end of the build.
     * The Build Scan callback reads the list of the instance that exists when the root project is configured.
     * Gradle discards any other build service after storing the configuration cache entry,
     * and the tasks would then add to the list of a new instance.
     */
    override fun onFinish(event: FinishEvent) = Unit
}

abstract class FailedTaskCollector : TaskLifecycleListener<Task> {
    @get:ServiceReference("failedTasks")
    abstract val failedTasks: Property<FailedTasks>

    override fun afterExecution(task: Task, state: TaskState) {
        if (state.failure != null) {
            failedTasks.get().paths.add(task.path)
        }
    }
}

if (System.getenv("TEAMCITY_VERSION") != null && isolated.rootProject.name == "gradle") {
    val failedTasks = gradle.sharedServices.registerIfAbsent("failedTasks", FailedTasks::class) {}

    tasks.withType<AbstractCompile>().addLifecycleListener(FailedTaskCollector::class.java)
    tasks.withType<Checkstyle>().addLifecycleListener(FailedTaskCollector::class.java)
    tasks.withType<CodeNarc>().addLifecycleListener(FailedTaskCollector::class.java)
    tasks.withType<Detekt>().addLifecycleListener(FailedTaskCollector::class.java)

    if (path == ":") {
        gradle.serviceOf<BuildEventsListenerRegistry>().onTaskCompletion(failedTasks)
        val failedTaskPaths: List<String> = failedTasks.get().paths
        extensions.findByType<DevelocityConfiguration>()?.buildScan?.run {
            buildScanPublished {
                failedTaskPaths.forEach {
                    println("##teamcity[buildProblem description='${buildScanUri}/console-log?task=$it']")
                }
            }
        }
    }
}
