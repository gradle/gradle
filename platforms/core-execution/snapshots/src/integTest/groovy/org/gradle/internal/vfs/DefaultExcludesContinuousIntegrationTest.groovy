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

package org.gradle.internal.vfs

import org.gradle.integtests.fixtures.AbstractContinuousIntegrationTest

class DefaultExcludesContinuousIntegrationTest extends AbstractContinuousIntegrationTest {

    def "excludes do not carry over to the next build of a continuous build"() {
        def outputDir = file("build/output")
        file("input/first.txt").text = "first"
        file("input/second.txt").text = "second"
        def trigger = file("input/trigger.txt")
        trigger.text = "initial"
        buildFile("""
            tasks.register("copyFiles", Copy) {
                from("input")
                into("build/output")
            }
        """)
        settingsFile("""
            fileSystem.excludedPatterns.add("**/first.txt")
        """)

        when:
        succeeds("copyFiles")
        then:
        outputDir.assertHasDescendants("second.txt", "trigger.txt")

        when:
        outputDir.deleteDir()
        settingsFile.text = """
            fileSystem.excludedPatterns.add("**/second.txt")
        """
        waitBeforeModification(trigger)
        trigger.text = "changed"
        buildTriggeredAndSucceeded()
        then:
        outputDir.assertHasDescendants("first.txt", "trigger.txt")
    }

}
