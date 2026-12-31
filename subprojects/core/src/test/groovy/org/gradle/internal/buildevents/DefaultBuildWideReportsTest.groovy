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
package org.gradle.internal.buildevents

import spock.lang.Specification

class DefaultBuildWideReportsTest extends Specification {
    def reports = new DefaultBuildWideReports()

    def "has no reports at first"() {
        expect:
        reports.reports.empty
    }

    def "returns the reports in the order they were added"() {
        when:
        reports.add(report("Problems"))
        reports.add(report("Configuration Cache"))

        then:
        reports.reports*.name == ["Problems", "Configuration Cache"]
    }

    def "replaces a report with the same name"() {
        given:
        def first = report("Problems")
        def second = report("Problems")

        when:
        reports.add(first)
        reports.add(report("Configuration Cache"))
        reports.add(second)

        then:
        reports.reports*.name == ["Problems", "Configuration Cache"]
        reports.reports[0].is(second)
    }

    private static WrittenReport report(String name) {
        new WrittenReport(name, null, false, true, [html: new File("report.html")])
    }
}
