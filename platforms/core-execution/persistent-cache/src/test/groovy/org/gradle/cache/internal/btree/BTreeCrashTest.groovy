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
import org.gradle.internal.serialize.BaseSerializerFactory
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.test.fixtures.lifecycle.Rule
import spock.lang.Specification

/**
 * The process is killed between two writes, and the next process opens the file.
 */
class BTreeCrashTest extends Specification {
    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def "a kill before each write keeps the entries outside the torn-index window (#workload)"() {
        given:
        def sweep = new FaultSweep(tmpDir.file("cache.bin"), workload)

        expect:
        sweep.hasSplits
        sweep.hasMerges

        and:
        sweep.atEachWrite { Replay replay ->
            replay.killProcess()
            replay.assertFreeListIsIntact()
            replay.reopenCache()
            if (replay.faultPoint.isInTornIndexWindow) {
                replay.assertEntriesAreIntactOrMissing()
            } else {
                replay.assertEntriesAreIntact()
            }
        }

        where:
        workload << Workload.SMALL_AND_PRODUCTION_NODES
    }

    def "a value moved into a free block is never both in use and listed free (kill before write #cut)"() {
        given:
        def file = tmpDir.file("moved.bin")
        def cache = open(file)
        cache.put("a", new byte[100])
        long freePos = firstWritePosition(cache) { cache.put("b", new byte[500]) }
        cache.remove("b")
        cache.close()

        when:
        cache = open(file)
        int remaining = cut
        long movedTo = -1
        cache.file().beforeWrite = { long pos, int length, byte blockType, boolean isWholeBlock ->
            if (movedTo < 0) {
                movedTo = pos
            }
            if (remaining-- == 0) {
                throw new SimulatedKill()
            }
        } as BTreeFile.WriteObserver
        boolean isKilled = false
        try {
            cache.put("a", new byte[400])
        } catch (SimulatedKill ignored) {
            isKilled = true
        }
        cache.file().beforeWrite = null
        cache.file().abandon()
        def disk = TestFreeListFileChecker.checkBTree(file, 512)
        def reopened = open(file)
        byte[] value = reopened.get("a")
        reopened.verify()
        reopened.close()

        then:
        movedTo == freePos
        isKilled == cut < 4
        disk.ok()
        value.length == valueLength
        reopened.rebuilds == 0

        where:
        cut | valueLength
        0   | 100 // before the data block
        1   | 100 // before the free list stops listing the reused block
        2   | 100 // before the index
        3   | 400 // before the free list lists the old block
        4   | 400 // not killed
    }

    private static long firstWritePosition(BTreePersistentIndexedCache<?, ?> cache, Runnable operation) {
        long first = -1
        cache.file().beforeWrite = { long pos, int length, byte blockType, boolean isWholeBlock ->
            if (first < 0) {
                first = pos
            }
        } as BTreeFile.WriteObserver
        operation.run()
        cache.file().beforeWrite = null
        return first
    }

    private static BTreePersistentIndexedCache<String, byte[]> open(File file) {
        return new BTreePersistentIndexedCache<String, byte[]>(file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.BYTE_ARRAY_SERIALIZER)
    }

    private static final class SimulatedKill extends Error {
    }
}
