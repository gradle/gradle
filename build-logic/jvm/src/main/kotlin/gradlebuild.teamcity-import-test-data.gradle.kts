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
import gradlebuild.basics.BuildEnvironment.isTeamCityParallelTestsEnabled
import gradlebuild.basics.parentOrRoot
import javax.inject.Inject

/**
 * This is a workaround for https://youtrack.jetbrains.com/issue/TW-76894.
 *
 * In short, we want TeamCity to be aware of the test execution data (which tests are executed and how long they are),
 * even when the Test task is `FROM-CACHE` or `UP-TO-DATE`. This listener outputs a service message to instruct TeamCity to read JUnit test result XMLs.
 *
 * See https://www.jetbrains.com/help/teamcity/service-messages.html#Importing+XML+Reports
 */
abstract class EmitTeamCityImportDataServiceMessage : TaskLifecycleListener<Test> {

    @get:Inject
    abstract val layout: ProjectLayout

    override fun afterExecution(task: Test, state: TaskState) {
        // Up-to-date is also true for a task that is loaded from the build cache
        if (state.upToDate) {
            val repoRoot = layout.settingsDirectory.parentOrRoot().asFile
            val junitXmlDir = task.reports.junitXml.outputLocation.get().asFile.relativeTo(repoRoot)
            println("##teamcity[importData type='junit' path='$junitXmlDir/TEST-*.xml' verbose='true']")
        }
    }
}

if (isTeamCityParallelTestsEnabled) {
    tasks.withType<Test>().addLifecycleListener(EmitTeamCityImportDataServiceMessage::class.java)
}
