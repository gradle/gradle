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
 * Every setLength is a metadata commit, which is slow on IOPS-limited cloud disks (gradle/gradle#37406, #28236).
 * The file may change its length only when growing past a chunk, on close to trim the padding, and on clear.
 * A write that ends past the end of the file changes its length as well, so the file grows before a block is written.
 */
class FileLengthChangesTest extends Specification {
    private static final long CHUNK = BTreeFile.FILE_GROWTH_CHUNK_SIZE

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def "changes length only when crossing a chunk and on close"() {
        given:
        def file = tmpDir.file("cache.bin")
        def cache = open(file)

        expect:
        file.length() == CHUNK
        cache.file().setLengthCalls == 1

        when:
        int growths = cache.file().setLengthCalls
        for (int i = 0; i < 20000; i++) {
            int key = i
            growths += growsAtMostOneChunk(cache, file) { cache.put("key" + key, new byte[key % 300]) }
        }

        then:
        growths >= 3
        growths <= file.length().intdiv(CHUNK)

        when:
        int lengthChanges = cache.file().setLengthCalls
        for (int i = 0; i < 20000; i += 7) {
            cache.put("key" + i, new byte[i % 300])
            cache.get("key" + (i + 1))
        }

        then:
        cache.file().setLengthCalls == lengthChanges

        when:
        for (int i = 0; i < 20000; i += 3) {
            int key = i
            growths += growsAtMostOneChunk(cache, file) { cache.remove("key" + key) }
            growths += growsAtMostOneChunk(cache, file) { cache.put("key" + (key + 1), new byte[400]) }
        }

        then:
        cache.file().setLengthCalls == growths
        cache.file().writesPastEnd == 0

        when:
        long padded = file.length()
        cache.close()

        then:
        cache.file().setLengthCalls == growths + 1
        file.length() < padded
    }

    def "reopened file grows in chunks and unchanged file is not trimmed"() {
        given:
        def file = tmpDir.file("cache.bin")
        def cache = open(file)
        for (int i = 0; i < 1000; i++) {
            cache.put("key" + i, new byte[100])
        }
        cache.close()

        when:
        def reopened = open(file)
        long trimmed = file.length()
        int lengthChanges = reopened.file().setLengthCalls
        for (int i = 0; i < 1000; i++) {
            reopened.get("key" + i)
        }

        then:
        reopened.file().setLengthCalls == lengthChanges

        when:
        reopened.put("new key", new byte[100])

        then:
        reopened.file().setLengthCalls == 1
        reopened.file().writesPastEnd == 0
        file.length() == (trimmed.intdiv(CHUNK) + 1) * CHUNK

        when:
        reopened.close()

        then:
        reopened.file().setLengthCalls == 2

        when:
        def unchanged = open(file)
        unchanged.get("key1")
        unchanged.close()

        then:
        unchanged.file().setLengthCalls == 0
    }

    def "compaction sizes the copy in few steps"() {
        given:
        def file = tmpDir.file("cache.bin")
        def cache = open(file)
        for (int i = 0; i < 40000; i++) {
            cache.put("key" + i, new byte[200])
        }
        for (int i = 0; i < 40000; i += 2) {
            cache.remove("key" + i)
        }
        int before = cache.file().setLengthCalls

        when:
        cache.compactUnconditionally()

        then:
        // At most the trim of the source when it is closed for the move
        cache.file().setLengthCalls <= before + 1
        file.length() > 40 * CHUNK
        // Created with one chunk, sized once for the live content, grown in steps of a quarter, trimmed on close
        cache.compactor().lastCopySetLengthCalls <= 6

        cleanup:
        cache?.close()
    }

    private static int growsAtMostOneChunk(BTreePersistentIndexedCache<?, ?> cache, File file, Runnable operation) {
        int before = cache.file().setLengthCalls
        long length = file.length()
        operation.run()
        int calls = cache.file().setLengthCalls - before
        assert calls <= 1: "more than one length change in one operation"
        assert file.length() % CHUNK == 0
        assert file.length() == (calls == 1 ? length + CHUNK : length)
        return calls
    }

    private static BTreePersistentIndexedCache<String, byte[]> open(File file) {
        return new BTreePersistentIndexedCache<>(file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.BYTE_ARRAY_SERIALIZER)
    }
}
