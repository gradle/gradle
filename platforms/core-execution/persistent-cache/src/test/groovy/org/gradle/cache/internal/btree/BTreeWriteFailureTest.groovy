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
 * A write fails, for example on a full disk, and the process keeps running and goes on using the cache.
 */
class BTreeWriteFailureTest extends Specification {
    private static final String NO_SPACE = "No space left on device"

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def "a value that fails to move keeps its block"() {
        given:
        def cache = open(512)
        cache.put("a", filled(100, 1))

        when: "the value outgrows its block and the write of the new block fails"
        cache.file().beforeWrite = { long pos, int length, byte blockType, boolean isWholeBlock ->
            throw new IOException(NO_SPACE)
        } as BTreeFile.WriteObserver
        cache.put("a", filled(400, 1))

        then:
        thrown(UncheckedIOException)

        when: "the disk has space again and other entries are written"
        cache.file().beforeWrite = null
        // Lists the free blocks queued by the failed put
        cache.put("b", filled(50, 2))
        // Fits the block of "a"
        cache.put("c", filled(100, 3))

        then: "the entry still has its old value"
        cache.get("c") == filled(100, 3)
        cache.get("a") == filled(100, 1)

        cleanup:
        cache?.close()
    }

    def "a root split that fails part-way keeps the entries of the tree"() {
        given: "a root that is a leaf with 4 entries, the most it can hold"
        def cache = open(4)
        def keys = ["k1", "k2", "k3", "k4"]
        keys.each { cache.put(it, filled(10, 1)) }
        cache.close()

        when: "the 5th entry splits the root, and there is space for its value and the new root, but not for the upper half"
        cache = open(4)
        cache.file().growthChunkSize = 1
        int growths = 0
        cache.file().beforeGrowth = { long newFileSize ->
            if (++growths == 3) {
                throw new IOException(NO_SPACE)
            }
        } as BTreeFile.GrowthObserver
        cache.put("k5", filled(10, 1))

        then:
        thrown(UncheckedIOException)

        when: "the disk has space again"
        cache.file().beforeGrowth = null
        def inMemory = keys.collect { cache.get(it) != null }
        cache.put("other", filled(10, 2))
        cache.close()
        cache = open(4)
        def afterReopen = keys.collect { cache.get(it) != null }

        then: "the entries written before the failure are still there, also after a restart"
        [inMemory, afterReopen, cache.rebuilds] == [[true] * 4, [true] * 4, 0]

        cleanup:
        cache?.close()
    }

    def "a failure of each write keeps the entries outside the torn-index window (#failure.class.simpleName, #workload)"() {
        given:
        def sweep = new FaultSweep(tmpDir.file("cache.bin"), workload)

        expect:
        sweep.hasSplits
        sweep.hasMerges

        and:
        sweep.atEachWrite { Replay replay ->
            replay.failOnce(failure)
            replay.assertFreeListIsIntact()
            if (replay.faultPoint.isInTornIndexWindow) {
                replay.assertEntriesAreIntactOrMissing()
            } else {
                replay.assertEntriesAreIntact()
            }
        }

        where:
        workload << Workload.SMALL_AND_PRODUCTION_NODES
        combined:
        failure << [new IOException(NO_SPACE), new OutOfMemoryError("Simulated")]
    }

    def "a failure of each file growth keeps the entries (#workload)"() {
        given:
        def sweep = new FaultSweep(tmpDir.file("cache.bin"), workload)

        expect:
        sweep.hasSplits
        sweep.hasMerges

        and:
        sweep.atEachFileGrowth { Replay replay ->
            replay.failOnce(new IOException(NO_SPACE))
            replay.assertFreeListIsIntact()
            replay.assertEntriesAreIntact()
        }

        where:
        workload << Workload.SMALL_AND_PRODUCTION_NODES
    }

    private BTreePersistentIndexedCache<String, byte[]> open(int maxIndexEntries) {
        return new BTreePersistentIndexedCache<String, byte[]>(tmpDir.file("cache.bin"), BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.BYTE_ARRAY_SERIALIZER, (short) maxIndexEntries, 512)
    }

    private static byte[] filled(int length, int value) {
        byte[] bytes = new byte[length]
        Arrays.fill(bytes, (byte) value)
        return bytes
    }
}
