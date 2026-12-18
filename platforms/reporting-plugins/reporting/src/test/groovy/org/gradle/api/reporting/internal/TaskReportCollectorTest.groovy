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
package org.gradle.api.reporting.internal

import org.gradle.api.internal.TaskInternal
import org.gradle.api.internal.project.ProjectIdentity
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.internal.project.taskfactory.TestTaskIdentities
import org.gradle.api.internal.tasks.TaskExecutionOutcome
import org.gradle.api.internal.tasks.TaskStateInternal
import org.gradle.api.reporting.GenerateBuildDashboard
import org.gradle.api.reporting.Report
import org.gradle.api.reporting.ReportContainer
import org.gradle.api.reporting.Reporting
import org.gradle.execution.taskgraph.TaskFinishedListener
import org.gradle.internal.event.ListenerManager
import org.gradle.util.Path
import org.gradle.util.TestUtil
import spock.lang.Specification
import spock.lang.TempDir

class TaskReportCollectorTest extends Specification {
    @TempDir
    File tmpDir
    def listenerManager = Mock(ListenerManager)
    def collector = new TaskReportCollector(listenerManager)
    TaskFinishedListener listener

    def setup() {
        listenerManager.addListener(_ as TaskFinishedListener) >> { args -> listener = args[0] as TaskFinishedListener }
    }

    def "collects nothing before it is started"() {
        expect:
        listener == null
        collector.reports.empty
    }

    def "collects the enabled reports of a task that ran"() {
        given:
        collector.start()
        def html = new File(tmpDir, "reports/html")
        def xml = new File(tmpDir, "reports/main.xml")

        when:
        listener.taskFinished(reportingTask(":app:check", executed(), [xml: xml, html: html, csv: null]))

        then:
        collector.reports.size() == 1
        def report = collector.reports[0]
        report.name == "GenerateBuildDashboard"
        report.taskPath == ":app:check"
        !report.failed
        !report.displayAtEndOfBuild
        report.formats == [html: html, xml: xml]
        report.formats.keySet().toList() == ["html", "xml"]
    }

    def "marks the report of a failed task as failed and to be displayed at the end of the build"() {
        given:
        collector.start()

        when:
        listener.taskFinished(reportingTask(":app:check", failed(), [html: new File("index.html")]))

        then:
        collector.reports.size() == 1
        collector.reports[0].failed
        collector.reports[0].displayAtEndOfBuild
    }

    def "collects the reports of a task with outcome #outcome"() {
        given:
        collector.start()

        when:
        listener.taskFinished(reportingTask(":app:check", state(outcome), [html: new File("index.html")]))

        then:
        collector.reports*.taskPath == [":app:check"]
        !collector.reports[0].failed

        where:
        outcome << [TaskExecutionOutcome.UP_TO_DATE, TaskExecutionOutcome.FROM_CACHE]
    }

    def "ignores a task with outcome #outcome, whose reports were not written by this build"() {
        given:
        collector.start()

        when:
        listener.taskFinished(reportingTask(":app:check", state(outcome), [html: new File("index.html")]))

        then:
        collector.reports.empty

        where:
        outcome << [TaskExecutionOutcome.SKIPPED, TaskExecutionOutcome.NO_SOURCE]
    }

    def "ignores a task with no enabled reports"() {
        given:
        collector.start()

        when:
        listener.taskFinished(reportingTask(":app:check", executed(), [html: null]))

        then:
        collector.reports.empty
    }

    def "ignores a task that does not implement Reporting"() {
        given:
        collector.start()
        def task = Stub(TaskInternal) {
            getTaskIdentity() >> TestTaskIdentities.create("check", GenerateBuildDashboard, project(":app"))
            getState() >> executed()
        }

        when:
        listener.taskFinished(task)

        then:
        collector.reports.empty
    }

    def "ignores a task whose reports cannot be read"() {
        given:
        collector.start()
        def task = Stub(TaskInternal, additionalInterfaces: [Reporting]) {
            getTaskIdentity() >> TestTaskIdentities.create("check", GenerateBuildDashboard, project(":app"))
            getState() >> executed()
            getReports() >> { throw new IllegalStateException("broken") }
        }

        when:
        listener.taskFinished(task)

        then:
        noExceptionThrown()
        collector.reports.empty
    }

    def "uses the path of the task in the build tree"() {
        given:
        collector.start()
        def project = Stub(ProjectInternal) {
            getProjectIdentity() >> ProjectIdentity.forSubproject(Path.path(":included"), Path.path(":lib"))
        }
        def task = Stub(TaskInternal, additionalInterfaces: [Reporting]) {
            getTaskIdentity() >> TestTaskIdentities.create("check", GenerateBuildDashboard, project)
            getState() >> executed()
            getReports() >> container([html: new File("index.html")])
        }

        when:
        listener.taskFinished(task)

        then:
        collector.reports*.taskPath == [":included:lib:check"]
    }

    private TaskInternal reportingTask(String path, TaskStateInternal state, Map<String, File> files) {
        def taskPath = Path.path(path)
        Stub(TaskInternal, additionalInterfaces: [Reporting]) {
            getTaskIdentity() >> TestTaskIdentities.create(taskPath.name, GenerateBuildDashboard, project(taskPath.parent.asString()))
            getState() >> state
            getReports() >> container(files)
        }
    }

    private ReportContainer<Report> container(Map<String, File> files) {
        List<Report> reports = files.collect { name, file -> report(name, file) }
        Stub(ReportContainer) {
            iterator() >> { reports.iterator() }
        }
    }

    private Report report(String name, File file) {
        def required = TestUtil.objectFactory().property(Boolean).value(file != null)
        def location = TestUtil.objectFactory().fileProperty()
        if (file != null) {
            location.set(file)
        }
        Stub(Report) {
            getName() >> name
            getRequired() >> required
            getOutputLocation() >> location
        }
    }

    private ProjectInternal project(String path) {
        Stub(ProjectInternal) {
            getProjectIdentity() >> ProjectIdentity.forSubproject(Path.ROOT, Path.path(path))
        }
    }

    private static TaskStateInternal executed() {
        state(TaskExecutionOutcome.EXECUTED)
    }

    private static TaskStateInternal failed() {
        def state = new TaskStateInternal()
        state.setOutcome(new RuntimeException("failure"))
        state
    }

    private static TaskStateInternal state(TaskExecutionOutcome outcome) {
        def state = new TaskStateInternal()
        state.setOutcome(outcome)
        state
    }
}
