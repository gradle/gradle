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

package org.gradle.process.internal.health.memory

import net.rubygrapefruit.platform.memory.MemoryInfo
import net.rubygrapefruit.platform.memory.OsxMemoryInfo
import net.rubygrapefruit.platform.memory.OsxMemoryPressure
import spock.lang.Issue
import spock.lang.Specification

@Issue("https://github.com/gradle/gradle/issues/39426")
class NativeOsMemoryInfoTest extends Specification {

    private static final long PAGE_SIZE = 16 * 1024

    def "reports #expectedFree free bytes when macOS memory pressure is #pressure"() {
        def info = Stub(OsxMemoryInfo) {
            getTotalPhysicalMemory() >> MemoryAmount.ofGigaBytes(32).bytes
            getAvailablePhysicalMemory() >> MemoryAmount.ofGigaBytes(6).bytes
            getFreePagesCount() >> 1000
            getPageSize() >> PAGE_SIZE
            getMemoryPressure() >> pressure
        }

        when:
        def snapshot = NativeOsMemoryInfo.snapshotFromMemoryInfo(info)

        then:
        snapshot.physicalMemory.total == MemoryAmount.ofGigaBytes(32).bytes
        snapshot.physicalMemory.free == expectedFree
        snapshot.virtualMemory instanceof OsMemoryStatusAspect.Unavailable

        where:
        pressure                   | expectedFree
        OsxMemoryPressure.NORMAL   | MemoryAmount.ofGigaBytes(6).bytes
        OsxMemoryPressure.UNKNOWN  | MemoryAmount.ofGigaBytes(6).bytes
        OsxMemoryPressure.WARNING  | 1000 * PAGE_SIZE
        OsxMemoryPressure.CRITICAL | 1000 * PAGE_SIZE
    }

    def "reports available memory for non-macOS memory info"() {
        def info = Stub(MemoryInfo) {
            getTotalPhysicalMemory() >> MemoryAmount.ofGigaBytes(32).bytes
            getAvailablePhysicalMemory() >> MemoryAmount.ofGigaBytes(6).bytes
        }

        when:
        def snapshot = NativeOsMemoryInfo.snapshotFromMemoryInfo(info)

        then:
        snapshot.physicalMemory.total == MemoryAmount.ofGigaBytes(32).bytes
        snapshot.physicalMemory.free == MemoryAmount.ofGigaBytes(6).bytes
    }
}
