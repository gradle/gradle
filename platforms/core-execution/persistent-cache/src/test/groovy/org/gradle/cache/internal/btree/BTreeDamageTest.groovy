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

import org.gradle.cache.internal.btree.TestBTreeResiliencyHelper.FileLayout
import org.gradle.cache.internal.btree.TestBTreeResiliencyHelper.HangGuard
import org.gradle.cache.internal.btree.TestBTreeResiliencyHelper.Workload
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.test.fixtures.lifecycle.Rule
import spock.lang.Shared
import spock.lang.Specification

import static org.gradle.cache.internal.btree.BTreePersistentIndexedCache.NODE_CACHE_BYTES

/**
 * Damages a valid cache file and uses it. Every operation must end, with a value, null or an exception caused by an I/O problem,
 * and the cache must work at the end. A small node cache evicts nodes while the damaged file is used.
 */
class BTreeDamageTest extends Specification {
    private static final long TWO_SMALL_NODES = 1000
    private static final long TWO_LARGE_NODES = 30_000
    private static final List<Workload> CACHES = [
        smallNodes(0), smallNodes(TWO_SMALL_NODES), smallNodes(NODE_CACHE_BYTES),
        largeNodes(TWO_LARGE_NODES), largeNodes(NODE_CACHE_BYTES)
    ]

    @Shared
    private final Map<Integer, byte[]> validFiles = [:]

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def "cache works after the #pointer is set to #target (#cache)"() {
        given:
        def file = validFile(cache)
        def layout = new FileLayout(file, cache.maxFreeListEntries)
        write(file, pointerPosition(layout)) { it.writeLong(newValue(layout)) }

        expect:
        assertWorks(file, cache)

        where:
        pointer                                   | pointerPosition
        "root position in the header"             | { it.rootPosition() }
        "first child of the root"                 | { it.firstChild(it.root) }
        "last child of the root"                  | { it.tail(it.root) }
        "first child of a leaf"                   | { it.firstChild(it.leaf) }
        "last child of a leaf"                    | { it.tail(it.leaf) }
        "data position in the root"               | { it.firstData(it.root) }
        "data position in a leaf"                 | { it.firstData(it.leaf) }
        "next block of the first free list block" | { it.nextFreeListBlock(it.firstFreeListBlock) }
        "next block of the last free list block"  | { it.nextFreeListBlock(it.lastFreeListBlock) }
        "position of a free block"                | { it.firstFreePosition(it.firstFreeListBlock) }
        combined:
        target                       | newValue
        "the root"                   | { it.root }
        "a leaf"                     | { it.leaf }
        "a data block"               | { it.dataBlock(it.leaf) }
        "the header"                 | { it.header }
        "the first free list block"  | { it.firstFreeListBlock }
        "the last free list block"   | { it.lastFreeListBlock }
        "no block"                   | { -1L }
        "a negative position"        | { -7L }
        "the last bytes of the file" | { it.fileLength - 3 }
        "past the end of the file"   | { it.fileLength + 100 }
        "a huge position"            | { Long.MAX_VALUE }
        combined:
        cache << CACHES
    }

    def "cache works after the #field is set to #value (#cache)"() {
        given:
        def file = validFile(cache)
        def layout = new FileLayout(file, cache.maxFreeListEntries)
        write(file, fieldPosition(layout)) { it.writeInt(value) }

        expect:
        assertWorks(file, cache)

        where:
        field                                       | fieldPosition
        "entry count of the root"                   | { it.indexCount(it.root) }
        "entry count of a leaf"                     | { it.indexCount(it.leaf) }
        "payload size of the root"                  | { it.payloadSize(it.root) }
        "maximum entries in the header"             | { it.maxIndexEntries() }
        "payload size of the header"                | { it.payloadSize(it.header) }
        "payload size of a data block"              | { it.payloadSize(it.dataBlock(it.root)) }
        "capacity of a data block"                  | { it.dataCapacity(it.dataBlock(it.root)) }
        "value length in a data block"              | { it.dataLength(it.dataBlock(it.root)) }
        "payload size of the free list"             | { it.payloadSize(it.firstFreeListBlock) }
        "entry count of the free list"              | { it.freeListCount(it.firstFreeListBlock) }
        "largest size in the next free list blocks" | { it.largestInNext(it.firstFreeListBlock) }
        "size of a free block"                      | { it.firstFreeSize(it.firstFreeListBlock) }
        combined:
        value << [-1, 0, 1, 3, 5, 513, 514, 1 << 20, Integer.MAX_VALUE]
        combined:
        cache << CACHES
    }

    def "cache works after the type of #block is overwritten (#cache)"() {
        given:
        def file = validFile(cache)
        def layout = new FileLayout(file, cache.maxFreeListEntries)
        write(file, blockPosition(layout)) { it.write(0x11) }

        expect:
        assertWorks(file, cache)

        where:
        block                       | blockPosition
        "the header"                | { it.header }
        "the root"                  | { it.root }
        "a leaf"                    | { it.leaf }
        "a data block"              | { it.dataBlock(it.root) }
        "the first free list block" | { it.firstFreeListBlock }
        "the last free list block"  | { it.lastFreeListBlock }
        combined:
        cache << CACHES
    }

    def "cache works after the file is cut #place (#cache)"() {
        given:
        def file = validFile(cache)
        def layout = new FileLayout(file, cache.maxFreeListEntries)
        new RandomAccessFile(file, "rw").withCloseable { it.setLength(newLength(layout)) }

        expect:
        assertWorks(file, cache)

        where:
        place                     | newLength
        "to nothing"              | { 0 }
        "inside the first block"  | { 3 }
        "inside the header"       | { it.header + 7 }
        "inside the root"         | { it.root + 7 }
        "in the middle"           | { it.fileLength.intdiv(2) }
        "one byte before the end" | { it.fileLength - 1 }
        combined:
        cache << CACHES
    }

    def "cache works after random damage (#cache)"() {
        given:
        def valid = validFile(cache).bytes

        expect:
        for (int seed = 0; seed < 80; seed++) {
            def file = tmpDir.file("cache.bin")
            file.bytes = valid
            def random = new Random(seed)
            def damage = damageAtRandom(file, random)
            try {
                assertWorks(file, cache)
            } catch (Throwable e) {
                throw new AssertionError("Seed $seed, $damage: $e", e)
            }
        }

        where:
        cache << CACHES
    }

    private static String damageAtRandom(File file, Random random) {
        new RandomAccessFile(file, "rw").withCloseable { raf ->
            int length = (int) raf.length()
            // Most fields that hold a count, a size or a position are near the start
            int position = random.nextInt(random.nextBoolean() ? length : Math.min(length, 20_000))
            raf.seek(position)
            switch (random.nextInt(5)) {
                case 0:
                    int old = raf.read()
                    raf.seek(position)
                    raf.write(old ^ (1 << random.nextInt(8)))
                    return "flipped bit at $position"
                case 1:
                    byte[] bytes = new byte[1 + random.nextInt(64)]
                    random.nextBytes(bytes)
                    raf.write(bytes)
                    return "random bytes at $position"
                case 2:
                    raf.write([0xff] * (1 + random.nextInt(16)) as byte[])
                    return "0xff bytes at $position"
                case 3:
                    raf.write(new byte[1 + random.nextInt(64)])
                    return "zeros at $position"
                default:
                    raf.setLength(position)
                    return "truncated to $position"
            }
        }
    }

    /**
     * Uses every key once, so one operation meets the damage. Which one it is differs from case to case.
     */
    private static void assertWorks(File file, Workload workload) {
        def random = new Random(Arrays.hashCode(file.bytes))
        HangGuard.failIfHanging {
            def cache = workload.open(file)
            allowing([IOException, EOFException, CorruptedCacheException]) { cache.verify() }
            for (int i = 0; i < workload.entries; i++) {
                allowing([IOException, EOFException]) {
                    switch (random.nextInt(20)) {
                        case 0..5:
                            cache.get("key" + i)
                            break
                        case 6..11:
                            cache.put("key" + i, new byte[random.nextInt(3000)])
                            break
                        case 12..17:
                            cache.remove("key" + i)
                            break
                        case 18:
                            cache.close()
                            cache = workload.open(file)
                            break
                        default:
                            cache.reset()
                    }
                }
            }
            cache.put("fresh", [1, 2, 3] as byte[])
            assert cache.get("fresh") == [1, 2, 3] as byte[]
            cache.close()
        }
    }

    private static void allowing(List<Class<?>> rootCauses, Closure<?> operation) {
        try {
            operation.call()
        } catch (Throwable e) {
            def rootCause = e
            // The decoder reports the end of its input as an EOFException with a cause of its own
            while (rootCause.cause != null && !(rootCause instanceof EOFException)) {
                rootCause = rootCause.cause
            }
            if (!(rootCause.class in rootCauses)) {
                throw e
            }
        }
    }

    private static void write(File file, long position, Closure<?> write) {
        new RandomAccessFile(file, "rw").withCloseable {
            it.seek(position)
            write(it)
        }
    }

    private File validFile(Workload workload) {
        def file = tmpDir.file("cache.bin")
        file.bytes = validFiles.computeIfAbsent(workload.maxIndexEntries) {
            workload.createFile(file)
            file.bytes
        }
        return file
    }

    private static Workload smallNodes(long nodeCacheBytes) {
        return new Workload(seed: 1, maxIndexEntries: 4, maxFreeListEntries: 3, entries: 150, maxValueSize: 3000, nodeCacheBytes: nodeCacheBytes)
    }

    private static Workload largeNodes(long nodeCacheBytes) {
        return new Workload(seed: 2, maxIndexEntries: 512, maxFreeListEntries: 100, entries: 1100, nodeCacheBytes: nodeCacheBytes)
    }
}
