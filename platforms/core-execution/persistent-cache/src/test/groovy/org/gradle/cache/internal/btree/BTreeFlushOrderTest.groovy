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

import org.gradle.cache.internal.btree.BTreeCrashTest.SimulatedCrash
import org.gradle.cache.internal.btree.BTreeCrashTest.Workload
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.junit.Rule
import spock.lang.Specification

import static org.gradle.cache.internal.btree.BTreeCrashTest.abandon
import static org.gradle.cache.internal.btree.BTreeCrashTest.open
import static org.gradle.cache.internal.btree.BTreeCrashTest.readAll
import static org.gradle.cache.internal.btree.BTreeCrashTest.restore

/**
 * Empties a tree of small nodes and fills it again, which collapses the root, empties free list blocks and makes
 * the free list grow and shrink. A kill before any write may leave a torn index node, but never a damaged free list.
 */
class BTreeFlushOrderTest extends Specification {
    private static final List<String> TORN_INDEX = ["OK", "OVERLAP_OTHER", "BAD_TREE"]

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def "no operation leaves unreferenced space (#workload)"() {
        given:
        def file = tmpDir.file("tree.bin")
        createBase(file, workload)
        long maxLeaked = 0

        when:
        def cache = open(file, workload)
        emptyAndRefill(cache, workload) {
            maxLeaked = Math.max(maxLeaked, checkUpToEnd(file, cache, workload).leakedBytes)
        }
        cache.close()
        def disk = FreeListFileChecker.checkBTree(file, workload.maxFree)
        println(workload.toString() + ": " + disk)

        then:
        cache.rebuilds == 0
        maxLeaked == 0
        disk.ok()
        disk.leakedBytes == 0

        where:
        workload << WORKLOADS
    }

    def "free list places its own blocks at known positions"() {
        given:
        def workload = WORKLOADS[1]
        def file = tmpDir.file("tree.bin")
        createBase(file, workload)

        when:
        def cache = open(file, workload)
        emptyAndRefill(cache, workload)
        cache.close()
        def disk = FreeListFileChecker.checkBTree(file, workload.maxFree)

        then:
        // A round of listing frees takes at most one new free list block from free space, the others go to the end of the file
        disk.chain == [0L, 11605L, 10087L, 12081L, 12008L, 4543L, 4455L, 3415L, 2816L, 1312L, 10173L, 11367L, 12300L, 12373L, 11036L, 12227L]
        disk.freeEntries == 28
        disk.fileLength == 18526
    }

    def "a kill while emptying and refilling never damages the free list (#workload)"() {
        given:
        def file = tmpDir.file("tree.bin")
        createBase(file, workload)
        byte[] base = readAll(file)
        int writes = countWrites(file, workload)
        Map<String, Integer> categories = new TreeMap<>()

        when:
        for (int cut = 0; cut < writes; cut++) {
            restore(file, base)
            def cache = open(file, workload)
            int[] remaining = [cut] as int[]
            cache.file().beforeWrite = { long pos, int length ->
                if (remaining[0]-- == 0) {
                    throw new SimulatedCrash()
                }
            } as BTreeFile.WriteObserver
            try {
                emptyAndRefill(cache, workload)
            } catch (SimulatedCrash ignored) {
                // The process is gone: nothing more is written
            }
            abandon(cache)
            categories.merge(FreeListFileChecker.checkBTree(file, workload.maxFree).category(), 1, Integer::sum)
        }
        println(workload.toString() + ": " + categories)

        then:
        writes > 0
        TORN_INDEX.containsAll(categories.keySet())

        where:
        workload << WORKLOADS
    }

    private static final List<Workload> WORKLOADS = [
        new Workload(1, (short) 4, 3, 60, 0, 120),
        new Workload(2, (short) 6, 4, 60, 0, 300),
        new Workload(3, (short) 4, 5, 90, 0, 60)
    ]

    private static void createBase(File file, Workload workload) {
        def cache = open(file, workload)
        Random random = new Random(workload.seed)
        for (int i = 0; i < workload.keys; i++) {
            cache.put("key" + i, new byte[random.nextInt(workload.maxValueSize + 1)])
        }
        cache.close()
    }

    private static void emptyAndRefill(BTreePersistentIndexedCache<String, byte[]> cache, Workload workload, Runnable afterEach = {}) {
        Random random = new Random(workload.seed * 31)
        for (int i = 0; i < workload.keys; i++) {
            cache.remove("key" + i)
            afterEach.run()
        }
        for (int i = 0; i < workload.keys; i++) {
            cache.put("refill" + i, new byte[random.nextInt(workload.maxValueSize + 1)])
            afterEach.run()
        }
    }

    // The file grows in chunks, so the space behind the end is not in use yet
    private FreeListFileChecker.Result checkUpToEnd(File file, BTreePersistentIndexedCache<String, byte[]> cache, Workload workload) {
        def copy = tmpDir.file("up-to-end.bin")
        copy.bytes = Arrays.copyOf(readAll(file), (int) cache.file().end())
        return FreeListFileChecker.checkBTree(copy, workload.maxFree)
    }

    private static int countWrites(File file, Workload workload) {
        byte[] base = readAll(file)
        def cache = open(file, workload)
        int[] writes = [0] as int[]
        cache.file().beforeWrite = { long pos, int length -> writes[0]++ } as BTreeFile.WriteObserver
        emptyAndRefill(cache, workload)
        abandon(cache)
        restore(file, base)
        return writes[0]
    }
}
