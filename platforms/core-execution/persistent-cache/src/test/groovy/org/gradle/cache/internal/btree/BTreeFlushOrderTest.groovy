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

package org.gradle.cache.internal.btree

import org.gradle.cache.internal.btree.TestBTreeResiliencyHelper.FaultSweep
import org.gradle.cache.internal.btree.TestBTreeResiliencyHelper.Replay
import org.gradle.cache.internal.btree.TestBTreeResiliencyHelper.Workload
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.test.fixtures.lifecycle.Rule
import spock.lang.Specification

/**
 * Every entry of a tree is removed, then new ones are added. Blocks become free and are used again, and the free list,
 * which is stored in such blocks itself, grows and shrinks.
 */
class BTreeFlushOrderTest extends Specification {
    // With all seeds but the first, some operations give the free list several new blocks at once.
    // If more than one of them came from free space, a kill could leave a block both in use and listed free.
    private static final List<Workload> EMPTIED_AND_REFILLED = [
        new Workload(seed: 1, maxIndexEntries: 4, maxFreeListEntries: 3, entries: 60, isEmptyingTree: true),
        new Workload(seed: 22, maxIndexEntries: 6, maxFreeListEntries: 3, entries: 90, isEmptyingTree: true),
        new Workload(seed: 22, maxIndexEntries: 8, maxFreeListEntries: 3, entries: 120, isEmptyingTree: true),
        new Workload(seed: 13, maxIndexEntries: 8, maxFreeListEntries: 5, entries: 60, isEmptyingTree: true)
    ]

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def "every block is in use or listed free after each operation (#workload)"() {
        given:
        def file = tmpDir.file("cache.bin")
        def entries = workload.createFile(file)
        def cache = workload.open(file)
        // The file ends with its last block, so padding does not count as lost space
        cache.file().growthChunkSize = 1

        expect:
        workload.operationsOn(entries.keySet(), workload.seed).each { operation ->
            operation.applyTo(cache)
            assertNoSpaceIsLost(file, workload)
        }

        when:
        cache.close()

        then:
        assertNoSpaceIsLost(file, workload)
        cache.rebuilds == 0

        cleanup:
        cache?.close()

        where:
        workload << EMPTIED_AND_REFILLED
    }

    def "a kill before each write keeps the free list intact (#workload)"() {
        given:
        def sweep = new FaultSweep(tmpDir.file("cache.bin"), workload)

        expect:
        sweep.atEachWrite { Replay replay ->
            replay.killProcess()
            replay.assertFreeListIsIntact()
        }

        where:
        workload << EMPTIED_AND_REFILLED
    }

    private static void assertNoSpaceIsLost(File file, Workload workload) {
        def blocks = TestFreeListFileChecker.checkBTree(file, workload.maxFreeListEntries)
        assert blocks.ok()
        assert blocks.leakedBytes == 0
    }
}
