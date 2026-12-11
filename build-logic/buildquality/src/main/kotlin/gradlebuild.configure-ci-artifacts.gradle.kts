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
import gradlebuild.basics.BuildEnvironment
import gradlebuild.docs.FindBrokenInternalLinks
import gradlebuild.integrationtests.tasks.DistributionTest
import gradlebuild.performance.tasks.PerformanceTest
import gradlebuild.testcleanup.TaskReportsCollector
import me.champeau.gradle.japicmp.JapicmpTask

abstract class ValidatePluginsReportsCollector : TaskReportsCollector<ValidatePlugins>() {
    override fun reportsOf(task: ValidatePlugins): List<File> = listOf(task.outputFile.get().asFile)
}

abstract class FindBrokenInternalLinksReportsCollector : TaskReportsCollector<FindBrokenInternalLinks>() {
    override fun reportsOf(task: FindBrokenInternalLinks): List<File> = listOf(task.reportFile.get().asFile)
}

abstract class DistributionTestReportsCollector : TaskReportsCollector<DistributionTest>() {
    override fun reportsOf(task: DistributionTest): List<File> = with(task.gradleInstallationForTest) {
        listOf(
            gradleUserHomeDir.dir("test-kit-daemon"),
            gradleUserHomeDir.dir("kotlin-compiler-daemon"),
            daemonRegistry,
        ).map { it.get().asFile }
    }
}

abstract class JapicmpReportsCollector : TaskReportsCollector<JapicmpTask>() {
    override fun reportsOf(task: JapicmpTask): List<File> = listOf(task.richReport.flatMap { it.destinationDir.file(it.reportName) }.get().asFile)
}

abstract class PerformanceTestReportsCollector : TaskReportsCollector<PerformanceTest>() {
    override fun reportsOf(task: PerformanceTest): List<File> = listOf(task.reportDir.parentFile)
}

if (BuildEnvironment.isCiServer && project.name != "gradle-kotlin-dsl-accessors") {
    tasks.withType<ValidatePlugins>().addLifecycleListener(ValidatePluginsReportsCollector::class.java)
    tasks.withType<FindBrokenInternalLinks>().addLifecycleListener(FindBrokenInternalLinksReportsCollector::class.java)
    tasks.withType<DistributionTest>().addLifecycleListener(DistributionTestReportsCollector::class.java)
    tasks.withType<JapicmpTask>().addLifecycleListener(JapicmpReportsCollector::class.java)
    tasks.withType<PerformanceTest>().addLifecycleListener(PerformanceTestReportsCollector::class.java)
}
