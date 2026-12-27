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

import spock.lang.Specification

class LeakedProcessesTest extends Specification {

    def leakedProcesses = new LeakedProcesses()

    def "process that appeared while a task ran is leaked by the task"() {
        when:
        leakedProcesses.add(":a:test", ["1"] as Set, ["1", "2"] as Set)

        then:
        leakedProcesses.among(["1", "2"] as Set) == ["2": [":a:test"]]
    }

    def "process that is gone when the build finishes is not reported"() {
        when:
        leakedProcesses.add(":a:test", [] as Set, ["1", "2"] as Set)

        then:
        leakedProcesses.among(["2", "3"] as Set) == ["2": [":a:test"]]
    }

    def "task that left no process is not reported"() {
        when:
        leakedProcesses.add(":a:test", ["1"] as Set, ["1"] as Set)

        then:
        leakedProcesses.among(["1"] as Set) == [:]
    }

    def "process is leaked by the task that started it when another task started and finished meanwhile"() {
        when: ":a:test starts process 1, then :b:test starts and finishes, then :a:test finishes"
        leakedProcesses.add(":b:test", ["1"] as Set, ["1"] as Set)
        leakedProcesses.add(":a:test", [] as Set, ["1"] as Set)

        then:
        leakedProcesses.among(["1"] as Set) == ["1": [":a:test"]]
    }

    def "process is leaked by the task that started it when another task started meanwhile and finished later"() {
        when: ":a:test starts process 1, then :b:test starts, then :a:test finishes, then :b:test finishes"
        leakedProcesses.add(":a:test", [] as Set, ["1"] as Set)
        leakedProcesses.add(":b:test", ["1"] as Set, ["1"] as Set)

        then:
        leakedProcesses.among(["1"] as Set) == ["1": [":a:test"]]
    }

    def "process that appeared while two tasks ran is leaked by both"() {
        when: ":a:test and :b:test start, then process 1 starts, then both tasks finish"
        leakedProcesses.add(":b:test", [] as Set, ["1"] as Set)
        leakedProcesses.add(":a:test", [] as Set, ["1"] as Set)

        then:
        leakedProcesses.among(["1"] as Set) == ["1": [":a:test", ":b:test"]]
    }
}
