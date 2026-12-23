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

package org.gradle.internal.file.impl

import org.gradle.internal.file.FileAccessTracker
import org.gradle.internal.time.Clock
import spock.lang.Specification

class ThrottlingFileAccessTrackerTest extends Specification {

    List<File> marks = []
    long now = 0
    def tracker = new ThrottlingFileAccessTracker({ File file -> marks.add(file) } as FileAccessTracker, 100, { now } as Clock)

    def "marks each file once within the interval"() {
        when:
        tracker.markAccessed(new File("a"))
        tracker.markAccessed(new File("a"))
        tracker.markAccessed(new File("b"))
        now = 99
        tracker.markAccessed(new File("a"))

        then:
        marks == [new File("a"), new File("b")]
    }

    def "marks again once the interval has elapsed"() {
        when:
        tracker.markAccessed(new File("a"))
        now = 100
        tracker.markAccessed(new File("a"))
        now = 150
        tracker.markAccessed(new File("a"))

        then:
        marks == [new File("a"), new File("a")]
    }
}
