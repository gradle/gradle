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

import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes

class BTreeCompactionTest extends Specification {
    private static final long MB = 1024 * 1024

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def "compacts a file whose free space is more than half"() {
        given:
        def file = tmpDir.file("cache.bin")
        def model = fill(file, (short) 512, 512, 20000, 0.7)
        long before = file.length()

        when:
        def cache = open(file, (short) 512, 512)
        cache.compact()

        then:
        hasContent(cache, model)

        when:
        cache.close()

        then:
        file.length() < (before * 6).intdiv(10)
        !copyOf(file).exists()
        isValidForReference(file, (short) 512, 512, model)
    }

    def "does nothing when little is free"() {
        given:
        def file = tmpDir.file("cache.bin")
        fill(file, (short) 512, 512, 20000, 0.3)
        byte[] before = Files.readAllBytes(file.toPath())
        def keyBefore = fileKey(file)

        when:
        def cache = open(file, (short) 512, 512)
        cache.compact()
        cache.close()
        boolean isUnchanged = Arrays.equals(Files.readAllBytes(file.toPath()), before)

        then:
        isUnchanged
        fileKey(file) == keyBefore
    }

    def "compaction needs one megabyte and more than half free"() {
        expect:
        BTreeCompactor.isWorthCompacting(freeBytes, fileEnd) == isWorth

        where:
        freeBytes | fileEnd     | isWorth
        MB - 1    | MB          | false
        MB        | 2 * MB      | false
        MB        | 2 * MB - 1  | true
        10 * MB   | 10 * MB     | true
    }

    def "copies small node trees and large values"() {
        given:
        def file = tmpDir.file("cache.bin")
        def random = new Random(3)
        Map<String, byte[]> model = new HashMap<>()
        def cache = open(file, (short) 4, 3)
        for (int i = 0; i < 600; i++) {
            byte[] value = new byte[i % 50 == 0 ? 3 * 1024 * 1024 + random.nextInt(1000) : random.nextInt(300)]
            random.nextBytes(value)
            cache.put("key" + i, value)
            model.put("key" + i, value)
        }
        for (int i = 0; i < 600; i += 3) {
            cache.remove("key" + i)
            model.remove("key" + i)
        }

        when:
        cache.compactUnconditionally()

        then:
        hasContent(cache, model)

        when:
        cache.verify()
        cache.close()
        def result = FreeListFileChecker.checkBTree(file, 3)

        then:
        isValidForReference(file, (short) 4, 3, model)
        result.ok()
        // A compacted file has no free blocks
        result.freeEntries == 0
    }

    def "compacts an empty cache"() {
        given:
        def file = tmpDir.file("cache.bin")
        def cache = open(file, (short) 512, 512)

        when:
        cache.compactUnconditionally()

        then:
        cache.get("key") == null

        when:
        cache.put("key", new byte[3])
        cache.close()

        then:
        isValidForReference(file, (short) 512, 512, ["key": new byte[3]])
    }

    def "open deletes the copy left by a killed compaction"() {
        given:
        def file = tmpDir.file("cache.bin")
        def model = fill(file, (short) 512, 512, 100, 0)
        def copy = copyOf(file)
        Files.write(copy.toPath(), new byte[1234])

        when:
        def cache = open(file, (short) 512, 512)

        then:
        !copy.exists()
        hasContent(cache, model)

        cleanup:
        cache?.close()
    }

    def "read-only file is not compacted"() {
        given:
        def file = tmpDir.file("cache.bin")
        fill(file, (short) 512, 512, 20000, 0.7)
        byte[] before = Files.readAllBytes(file.toPath())
        assert file.setWritable(false)

        when:
        def cache = open(file, (short) 512, 512)
        cache.compact()
        cache.close()
        boolean isUnchanged = Arrays.equals(Files.readAllBytes(file.toPath()), before)

        then:
        file.setWritable(true)
        isUnchanged

        cleanup:
        file.setWritable(true)
    }

    def "damaged file is left as it was"() {
        given:
        def file = tmpDir.file("cache.bin")
        fill(file, (short) 4, 3, 2000, 0.7)
        new RandomAccessFile(file, "rw").withCloseable { raf ->
            raf.seek(firstDataBlock(raf))
            raf.write(0)
        }
        byte[] bytes = Files.readAllBytes(file.toPath())

        when:
        def cache = open(file, (short) 4, 3)
        try {
            cache.compactUnconditionally()
        } catch (Exception ignored) {
            // Expected for most damage; compact() swallows it
        }
        cache.close()
        byte[] after = Files.readAllBytes(file.toPath())
        // Closing may trim growth padding, nothing else
        boolean isOnlyTrimmed = Arrays.equals(after, Arrays.copyOf(bytes, after.length))

        then:
        !copyOf(file).exists()
        isOnlyTrimmed
    }

    /**
     * Each snapshot is the files as a process killed at that point would leave them: before a write of the copy, or before the move.
     */
    def "kill during compaction leaves the old or the new file (max #maxChildren children)"() {
        given:
        def file = tmpDir.file("kill.bin")
        def model = fill(file, maxChildren, maxFree, keys, 0.5)
        def snapshot = tmpDir.file("snapshot.bin")
        int states = 0
        def check = {
            states++
            copyIfExists(file, snapshot)
            copyIfExists(copyOf(file), copyOf(snapshot))
            def reopened = open(snapshot, maxChildren, maxFree)
            assert !copyOf(snapshot).exists()
            assert hasContent(reopened, model)
            reopened.verify()
            assert reopened.rebuilds == 0
            reopened.close()
        }
        def cache = open(file, maxChildren, maxFree)
        cache.compactor().beforeCopyWrite = { long pos, int length -> check() } as BTreeFile.WriteObserver
        cache.compactor().beforeMove = check as Runnable

        when:
        cache.compactUnconditionally()
        cache.close()

        then:
        states > 10
        isValidForReference(file, maxChildren, maxFree, model)

        where:
        maxChildren | maxFree | keys
        (short) 4   | 3       | 300
        (short) 512 | 512     | 1500
    }

    private static void copyIfExists(File from, File to) {
        if (from.exists()) {
            Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } else {
            Files.deleteIfExists(to.toPath())
        }
    }

    private static Map<String, byte[]> fill(File file, short maxChildren, int maxFree, int keys, double removedFraction) {
        def random = new Random(keys)
        Map<String, byte[]> model = new HashMap<>()
        def cache = open(file, maxChildren, maxFree)
        for (int i = 0; i < keys; i++) {
            byte[] value = new byte[100 + random.nextInt(200)]
            random.nextBytes(value)
            cache.put("key" + i, value)
            model.put("key" + i, value)
        }
        for (int i = 0; i < keys; i++) {
            if (random.nextDouble() < removedFraction) {
                cache.remove("key" + i)
                model.remove("key" + i)
            }
        }
        cache.close()
        return model
    }

    private static boolean hasContent(BTreePersistentIndexedCache<String, byte[]> cache, Map<String, byte[]> model) {
        model.each { key, value ->
            assert Arrays.equals(cache.get(key), value): key
        }
        return true
    }

    private static boolean isValidForReference(File file, short maxChildren, int maxFree, Map<String, byte[]> model) {
        def reference = new org.gradle.cache.internal.btree.reference.BTreePersistentIndexedCache<String, byte[]>(
            file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.BYTE_ARRAY_SERIALIZER, maxChildren, maxFree)
        try {
            reference.verify()
            model.each { key, value ->
                assert Arrays.equals(reference.get(key), value): key
            }
        } finally {
            reference.close()
        }
        return true
    }

    private static BTreePersistentIndexedCache<String, byte[]> open(File file, short maxChildren, int maxFree) {
        return new BTreePersistentIndexedCache<>(file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.BYTE_ARRAY_SERIALIZER, maxChildren, maxFree)
    }

    private static File copyOf(File file) {
        return new File(file.path + ".new")
    }

    private static Object fileKey(File file) {
        return Files.readAttributes(file.toPath(), BasicFileAttributes).fileKey()
    }

    // Header follows the root free-list block; it holds the root index block position, whose first entry is (hash, data, child)
    private static long firstDataBlock(RandomAccessFile raf) {
        raf.seek(1)
        long headerPos = 9 + raf.readInt()
        raf.seek(headerPos + 5)
        long rootIndexPos = raf.readLong()
        raf.seek(rootIndexPos + 9 + 8)
        return raf.readLong()
    }
}
