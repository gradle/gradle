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

import org.gradle.cache.internal.btree.TestFreeListStoreHarness.Kind
import org.gradle.cache.internal.btree.TestFreeListStoreHarness.Op
import org.gradle.internal.serialize.BaseSerializerFactory
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.test.fixtures.lifecycle.Rule
import spock.lang.Specification

class FreeListBlockStoreCorruptionTest extends Specification {
    private static final int SMALL_FREE_LIST = 4

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    /**
     * When a split allocation empties the next block: splitting the root allocates the new free-list block, and that allocation
     * empties the old next block. The old next block still has the root as prev, so the unlink rewrites the root instead of the
     * new block, and the new block keeps pointing at the freed slot. A later split places a new free-list block at that slot.
     * <p>
     * When a block is unlinked through a removed predecessor: a split leaves the next block with a stale prev. The stale prev is
     * later removed, then the next block empties and is unlinked through the removed block: that block is attached again at a
     * new slot while the real predecessor keeps pointing at the freed slot. A later split places a new free-list block at that slot.
     */
    def "free list stays acyclic when #scenario"() {
        when:
        def outcome = TestFreeListStoreHarness.run(tmpDir.file("store.bin"), 3, ops, null)

        then:
        outcome.category == "OK"

        where:
        scenario << ["a split allocation empties the next block", "a block is unlinked through a removed predecessor"]
        ops << [
            [
                write(37), write(62), remove(0), remove(0), write(70), remove(0), write(78), write(102), write(73), write(89),
                remove(0), remove(0), write(21), remove(0), remove(0)
            ],
            [
                write(63), write(102), write(6), write(21), write(46), write(25), write(69), remove(2), write(22), write(68),
                write(3), remove(0), remove(0), write(60), remove(7), remove(3), remove(0), write(31), write(31), remove(3),
                remove(5), remove(0), remove(2), remove(0), remove(0), write(28), write(5), write(42), write(19)
            ]
        ]
    }

    def "put recovers from a root pointing at itself"() {
        given:
        def file = tmpDir.file("cache.bin")
        writeEntries(file, 100)
        patchFreeListBlock(file, 0, 0)

        expect:
        TestFreeListFileChecker.checkBTree(file, 512).category() == "CYCLE"

        when:
        def cache = failOnOutOfMemory {
            def opened = newCache(file)
            opened.put("new", 42L)
            opened
        }

        then:
        cacheWorks(file, cache)
    }

    def "put recovers from a cycle between non-root blocks"() {
        given:
        def file = tmpDir.file("cache.bin")
        def cache = newSmallCache(file)
        for (int i = 0; i < 40; i++) {
            cache.put("key" + i, (long) i)
        }
        for (int i = 0; i < 40; i++) {
            if (i % 4 != 0) {
                cache.remove("key" + i)
            }
        }
        cache.close()
        def chain = TestFreeListFileChecker.checkBTree(file, SMALL_FREE_LIST).chain

        expect:
        chain.size() >= 3

        when:
        // A large largestInNextBlock makes every allocation walk on from the last block
        patchFreeListBlock(file, chain.last(), chain[1], Integer.MAX_VALUE)

        then:
        TestFreeListFileChecker.checkBTree(file, SMALL_FREE_LIST).category() == "CYCLE"

        when:
        cache = failOnOutOfMemory {
            def opened = newSmallCache(file)
            opened.put("new", 42L)
            opened
        }

        then:
        smallCacheWorks(file, cache)
    }

    def "remove recovers from a cyclic free list"() {
        given:
        def file = tmpDir.file("cache.bin")
        writeEntries(file, 100)
        // A large largestInNextBlock makes every freed block walk on to the next block
        patchFreeListBlock(file, 0, 0, Integer.MAX_VALUE)

        expect:
        TestFreeListFileChecker.checkBTree(file, 512).category() == "CYCLE"

        when:
        def cache = failOnOutOfMemory {
            def opened = newCache(file)
            opened.remove("key5")
            opened.put("new", 42L)
            opened
        }

        then:
        cacheWorks(file, cache)
    }

    def "put rebuilds when the free list points at a data block"() {
        given:
        def file = tmpDir.file("cache.bin")
        writeEntries(file, 100)
        patchFreeListBlock(file, 0, firstDataBlock(file))

        expect:
        TestFreeListFileChecker.checkBTree(file, 512).category() == "BAD_NEXT"

        when:
        def cache = newCache(file)
        cache.put("new", 42L)

        then:
        cacheWorks(file, cache)
    }

    def "put rebuilds when the free list points into zero padding"() {
        given:
        def file = tmpDir.file("cache.bin")
        writeEntries(file, 100)
        long length = file.length()
        new RandomAccessFile(file, "rw").withCloseable { raf ->
            raf.setLength(length + BTreeFile.FILE_GROWTH_CHUNK_SIZE)
        }
        patchFreeListBlock(file, 0, length + 100)

        expect:
        TestFreeListFileChecker.checkBTree(file, 512).category() == "BAD_NEXT"

        when:
        def cache = newCache(file)
        cache.put("new", 42L)

        then:
        cacheWorks(file, cache)
    }

    def "long healthy chain works after reopen"() {
        given:
        def file = tmpDir.file("cache.bin")
        def random = new Random(1)
        Map<String, String> model = new HashMap<>()
        def cache = newSmallStringCache(file)
        for (int i = 0; i < 3000; i++) {
            put(cache, model, "key" + i, random)
        }
        for (int i = 0; i < 3000; i++) {
            if (i % 3 != 0) {
                cache.remove("key" + i)
                model.remove("key" + i)
            }
        }
        cache.close()
        def before = TestFreeListFileChecker.checkBTree(file, SMALL_FREE_LIST)

        expect:
        before.ok()
        // A long chain: after the reopen, the walks read most of its blocks from the file
        before.chain.size() > 150

        when:
        cache = newSmallStringCache(file)
        for (int i = 0; i < 2000; i++) {
            if (i % 2 == 0) {
                put(cache, model, "new" + i, random)
            } else {
                String key = "key" + (3 * random.nextInt(1000))
                cache.remove(key)
                model.remove(key)
            }
            if (i % 200 == 0) {
                cache.reset()
            }
        }
        cache.verify()

        then:
        model.each { key, value ->
            assert cache.get(key) == value
        }

        when:
        cache.close()
        def after = TestFreeListFileChecker.checkBTree(file, SMALL_FREE_LIST)

        then:
        after.ok()
    }

    private static void put(BTreePersistentIndexedCache<String, String> cache, Map<String, String> model, String key, Random random) {
        String value = "x" * random.nextInt(100)
        cache.put(key, value)
        model.put(key, value)
    }

    /**
     * An endless walk of a cyclic free list ends in an OutOfMemoryError, on which the test framework aborts the whole run.
     * The cache stays local to the operation, so the memory it filled is free again when the error is reported.
     */
    private static <T> T failOnOutOfMemory(Closure<T> operation) {
        try {
            return operation.call()
        } catch (OutOfMemoryError e) {
            throw new AssertionError("Ran out of memory", e)
        }
    }

    private static void writeEntries(File file, int count) {
        def cache = newCache(file)
        for (int i = 0; i < count; i++) {
            cache.put("key" + i, (long) i)
        }
        cache.close()
        assert TestFreeListFileChecker.checkBTree(file, 512).ok()
    }

    private static boolean cacheWorks(File file, BTreePersistentIndexedCache<String, Long> cache) {
        return worksAfterReopen(file, cache, 512) { newCache(file) }
    }

    private static boolean smallCacheWorks(File file, BTreePersistentIndexedCache<String, Long> cache) {
        return worksAfterReopen(file, cache, SMALL_FREE_LIST) { newSmallCache(file) }
    }

    private static boolean worksAfterReopen(File file, BTreePersistentIndexedCache<String, Long> cache, int maxFreeList, Closure<BTreePersistentIndexedCache<String, Long>> reopen) {
        assert cache.get("new") == 42L
        cache.put("another", 43L)
        cache.verify()
        cache.close()

        def reopened = reopen()
        assert reopened.get("new") == 42L
        assert reopened.get("another") == 43L
        reopened.verify()
        reopened.close()
        def result = TestFreeListFileChecker.checkBTree(file, maxFreeList)
        assert result.ok()
        return true
    }

    // FreeListBlock payload starts after the type byte and the payload size: long nextBlock, int largestInNextBlock
    private static void patchFreeListBlock(File file, long blockPos, long nextBlock) {
        new RandomAccessFile(file, "rw").withCloseable { raf ->
            raf.seek(blockPos + 5)
            raf.writeLong(nextBlock)
        }
    }

    private static void patchFreeListBlock(File file, long blockPos, long nextBlock, int largestInNextBlock) {
        patchFreeListBlock(file, blockPos, nextBlock)
        new RandomAccessFile(file, "rw").withCloseable { raf ->
            raf.seek(blockPos + 13)
            raf.writeInt(largestInNextBlock)
        }
    }

    // Header follows the root free-list block; it holds the root index block position, whose first entry is (hash, data, child)
    private static long firstDataBlock(File file) {
        new RandomAccessFile(file, "r").withCloseable { raf ->
            raf.seek(1)
            long headerPos = 9 + raf.readInt()
            raf.seek(headerPos + 5)
            long rootIndexPos = raf.readLong()
            raf.seek(rootIndexPos + 9 + 8)
            return raf.readLong()
        }
    }

    private static BTreePersistentIndexedCache<String, Long> newCache(File file) {
        return new BTreePersistentIndexedCache<>(file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.LONG_SERIALIZER)
    }

    private static BTreePersistentIndexedCache<String, Long> newSmallCache(File file) {
        return new BTreePersistentIndexedCache<>(file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.LONG_SERIALIZER, (short) 4, SMALL_FREE_LIST)
    }

    private static BTreePersistentIndexedCache<String, String> newSmallStringCache(File file) {
        return new BTreePersistentIndexedCache<>(file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.STRING_SERIALIZER, (short) 4, SMALL_FREE_LIST)
    }

    private static Op write(int size) {
        return new Op(Kind.WRITE, size)
    }

    private static Op remove(int liveIndex) {
        return new Op(Kind.REMOVE, liveIndex)
    }
}
