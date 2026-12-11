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

import org.gradle.internal.serialize.BaseSerializerFactory
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.junit.Rule
import spock.lang.Specification

/**
 * The shape of gradle-private#5619: the shared file access journal (File to Long, write-mostly) with a damaged free list of
 * several blocks. Every later write failed with a StackOverflowError, in every Gradle version.
 */
class JournalFreeListDamageTest extends Specification {
    private static final int KEYS = 6000

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def "puts heal a free list #damage"() {
        given:
        def file = journalWithLongFreeList()
        def chain = FreeListFileChecker.checkBTree(file, 512).chain
        // A large largestInNextBlock makes every allocation walk on from the last block
        patchFreeListBlock(file, chain.last(), nextBlock(file, chain), Integer.MAX_VALUE)

        expect:
        FreeListFileChecker.checkBTree(file, 512).category() == category

        when:
        def journal = journal(file)
        journal.put(newPath(0), 0L)

        then: "the first put rebuilds the cache"
        journal.rebuilds == 1

        when:
        for (int i = 1; i < 2000; i++) {
            journal.put(newPath(i), (long) i)
        }

        then:
        for (int i = 0; i < 2000; i++) {
            assert journal.get(newPath(i)) == (long) i
        }
        // Entries from before the rebuild are gone
        journal.get(path(0)) == null
        journal.rebuilds == 1

        when:
        journal.verify()
        journal.close()
        def result = FreeListFileChecker.checkBTree(file, 512)

        then:
        result.ok()

        when:
        def reference = new org.gradle.cache.internal.btree.reference.BTreePersistentIndexedCache<File, Long>(file, BaseSerializerFactory.FILE_SERIALIZER, BaseSerializerFactory.LONG_SERIALIZER)
        reference.verify()

        then:
        for (int i = 0; i < 2000; i++) {
            assert reference.get(newPath(i)) == (long) i
        }

        cleanup:
        reference?.close()

        where:
        damage                     | category   | nextBlock
        "with a cycle"             | "CYCLE"    | { File damaged, List<Long> blocks -> blocks[1] }
        "pointing at a data block" | "BAD_NEXT" | { File damaged, List<Long> blocks -> firstDataBlock(damaged) }
        "pointing beyond the file" | "BAD_NEXT" | { File damaged, List<Long> blocks -> damaged.length() + 4096 }
    }

    private File journalWithLongFreeList() {
        def file = tmpDir.file("file-access.bin")
        def journal = journal(file)
        for (int i = 0; i < KEYS; i++) {
            journal.put(path(i), (long) i)
        }
        for (int i = 0; i < KEYS; i++) {
            if (i % 3 != 0) {
                journal.remove(path(i))
            }
        }
        journal.close()
        def result = FreeListFileChecker.checkBTree(file, 512)
        assert result.ok() && result.chain.size() >= 4
        return file
    }

    private static BTreePersistentIndexedCache<File, Long> journal(File file) {
        return new BTreePersistentIndexedCache<>(file, BaseSerializerFactory.FILE_SERIALIZER, BaseSerializerFactory.LONG_SERIALIZER)
    }

    private static File path(int i) {
        return new File("/home/user/.gradle/caches/modules-2/files-2.1/group" + i % 97 + "/artifact" + i + ".jar")
    }

    private static File newPath(int i) {
        return new File("/home/user/.gradle/caches/transforms-4/" + i + "/transformed/output.jar")
    }

    // FreeListBlock payload starts after the type byte and the payload size: long nextBlock, int largestInNextBlock
    private static void patchFreeListBlock(File file, long blockPos, long nextBlock, int largestInNextBlock) {
        new RandomAccessFile(file, "rw").withCloseable { raf ->
            raf.seek(blockPos + 5)
            raf.writeLong(nextBlock)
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
}
