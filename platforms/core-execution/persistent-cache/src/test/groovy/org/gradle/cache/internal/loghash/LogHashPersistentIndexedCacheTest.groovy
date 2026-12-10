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

package org.gradle.cache.internal.loghash

import groovy.transform.CompileStatic
import org.gradle.cache.internal.btree.BTreePersistentIndexedCache
import org.gradle.internal.serialize.Decoder
import org.gradle.internal.serialize.DefaultSerializer
import org.gradle.internal.serialize.Encoder
import org.gradle.internal.serialize.Serializer
import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.junit.Assume
import org.junit.Rule
import spock.lang.Specification

import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.function.Supplier
import java.util.zip.CRC32

import static org.gradle.cache.internal.loghash.EntryLog.COMPACTION_MIN_DEAD_BYTES
import static org.gradle.cache.internal.loghash.EntryLog.ENTRY_HEADER_SIZE
import static org.gradle.cache.internal.loghash.FileHeader.FLAG_DIRTY
import static org.gradle.cache.internal.loghash.FileHeader.HDR_BUCKET_COUNT
import static org.gradle.cache.internal.loghash.FileHeader.HDR_CALENDAR_DAY
import static org.gradle.cache.internal.loghash.FileHeader.HDR_DEAD_BYTES
import static org.gradle.cache.internal.loghash.FileHeader.HDR_ENTRY_COUNT
import static org.gradle.cache.internal.loghash.FileHeader.HDR_FLAGS
import static org.gradle.cache.internal.loghash.FileHeader.HDR_OCCUPIED_SLOTS
import static org.gradle.cache.internal.loghash.FileHeader.HDR_STATE_CRC
import static org.gradle.cache.internal.loghash.FileHeader.HEADER_SIZE
import static org.gradle.cache.internal.loghash.HashIndex.BUCKET_SIZE
import static org.gradle.cache.internal.loghash.HashIndex.MIN_BUCKET_COUNT
import static org.gradle.cache.internal.loghash.HashIndex.dataStartFor
import static org.gradle.cache.internal.loghash.LogHashTestSupport.value
import static org.gradle.cache.internal.loghash.ValueCodec.MAX_RETAINED_BUFFER
import static org.gradle.internal.serialize.BaseSerializerFactory.BYTE_ARRAY_SERIALIZER
import static org.gradle.internal.serialize.BaseSerializerFactory.INTEGER_SERIALIZER
import static org.gradle.internal.serialize.BaseSerializerFactory.STRING_SERIALIZER

class LogHashPersistentIndexedCacheTest extends Specification {
    private static final long DATA_START = dataStartFor(MIN_BUCKET_COUNT)
    private static final int GROWTH_THRESHOLD = (MIN_BUCKET_COUNT * 3).intdiv(4)

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())
    final TestFile cacheFile = tmpDir.file("cache.bin")
    LogHashPersistentIndexedCache<String, Integer> cache

    private void createCache() {
        cache = new LogHashPersistentIndexedCache<>(cacheFile, STRING_SERIALIZER, INTEGER_SERIALIZER)
    }

    private LogHashPersistentIndexedCache<String, String> stringCache() {
        new LogHashPersistentIndexedCache<>(cacheFile, STRING_SERIALIZER, STRING_SERIALIZER)
    }

    private static String key(int i) {
        "key_" + i
    }

    private List<Integer> values(IntRange keys) {
        keys.collect { cache.get(key(it)) }
    }

    private ByteBuffer header(File file = cacheFile) {
        def bytes = new byte[HEADER_SIZE]
        new RandomAccessFile(file, "r").withCloseable { it.readFully(bytes) }
        ByteBuffer.wrap(bytes)
    }

    private static boolean stateCrcValid(ByteBuffer header) {
        def crc = new CRC32()
        crc.update(header.array(), HDR_FLAGS, HDR_STATE_CRC - HDR_FLAGS)
        (int) crc.value == header.getInt(HDR_STATE_CRC)
    }

    def "get returns null when the entry does not exist"() {
        given:
        createCache()

        expect:
        cache.get("unknown") == null

        cleanup:
        cache.close()
    }

    def "persists added entries across reopen"() {
        given:
        createCache()

        when:
        cache.put("key_1", 1)
        cache.put("key_2", 2)
        cache.put("key_3", 3)

        then:
        values(1..3) == [1, 2, 3]

        when:
        cache.close()
        createCache()

        then:
        values(1..3) == [1, 2, 3]

        cleanup:
        cache.close()
    }

    def "can be used again after close"() {
        given:
        createCache()
        cache.put("key_1", 1)
        cache.close()

        expect:
        cache.get("key_1") == 1

        when:
        cache.put("key_2", 2)
        cache.close()
        createCache()

        then:
        cache.get("key_2") == 2

        cleanup:
        cache.close()
    }

    def "persists replaced entries"() {
        given:
        createCache()

        when:
        cache.put("key_1", 1)
        cache.put("key_2", 2)
        cache.put("key_1", 10)
        cache.put("key_2", 20)

        then:
        values(1..2) == [10, 20]

        when:
        cache.close()
        createCache()

        then:
        values(1..2) == [10, 20]

        cleanup:
        cache.close()
    }

    def "persists removal of entries"() {
        given:
        createCache()

        when:
        cache.put("key_1", 1)
        cache.put("key_2", 2)
        cache.put("key_3", 3)
        cache.remove("key_2")
        cache.remove("never added")

        then:
        values(1..3) == [1, null, 3]

        when:
        cache.close()
        createCache()

        then:
        values(1..3) == [1, null, 3]

        cleanup:
        cache.close()
    }

    def "reuses the tombstone of the same key"() {
        given:
        createCache()

        when:
        cache.put("key", 1)
        cache.remove("key")
        cache.put("key", 2)
        cache.close()

        then:
        def state = header()
        state.getInt(HDR_ENTRY_COUNT) == 1
        state.getInt(HDR_OCCUPIED_SLOTS) == 1

        when:
        createCache()

        then:
        cache.get("key") == 2

        cleanup:
        cache.close()
    }

    def "handles adds and removes"() {
        given:
        createCache()

        when:
        (0..<100).each { cache.put(key(it), it) }

        then:
        values(0..<100) == (0..<100).toList()

        when:
        def readAfterRemove = (0..<100).collect {
            cache.remove(key(it))
            cache.get(key(it))
        }

        then:
        readAfterRemove == [null] * 100

        when:
        cache.close()
        createCache()

        then:
        values(0..<100) == [null] * 100

        cleanup:
        cache.close()
    }

    def "can use a file as key"() {
        given:
        def fileCache = new LogHashPersistentIndexedCache<File, Integer>(cacheFile, new DefaultSerializer<File>(), INTEGER_SERIALIZER)

        when:
        fileCache.put(new File("file"), 1)
        fileCache.put(new File("dir/file"), 2)
        fileCache.put(new File("File"), 3)

        then:
        fileCache.get(new File("file")) == 1
        fileCache.get(new File("dir/file")) == 2
        fileCache.get(new File("File")) == 3

        cleanup:
        fileCache.close()
    }

    def "in-place update does not grow the file"() {
        given:
        createCache()
        (0..<100).each { cache.put(key(it), it) }
        def sizeAfterInsert = cacheFile.length()

        when:
        (1..5).each { round ->
            (0..<100).each { cache.put(key(it), round * 1000 + it) }
        }

        then:
        cacheFile.length() == sizeAfterInsert

        when:
        cache.close()
        createCache()

        then:
        values(0..<100) == (0..<100).collect { 5000 + it }

        cleanup:
        cache.close()
    }

    def "outgrown update is appended with slack"() {
        given:
        def strings = stringCache()
        strings.put("k", "a" * 1000)
        def sizeAfterFirst = cacheFile.length()
        def bigger = "b" * 2000

        when:
        strings.put("k", bigger)
        def appended = cacheFile.length() - sizeAfterFirst

        then:
        strings.get("k") == bigger

        when:
        strings.close()
        // STRING_SERIALIZER writes a 2-byte length in front of 2000 ASCII chars
        int valueLen = 2002

        then:
        appended == ENTRY_HEADER_SIZE + valueLen + valueLen.intdiv(8)
        header().getLong(HDR_DEAD_BYTES) == ENTRY_HEADER_SIZE + 1002

        when:
        strings = stringCache()
        def size = cacheFile.length()
        def evenBigger = "c" * 2200
        strings.put("k", evenBigger)

        then: "grows into the slack without appending"
        cacheFile.length() == size
        strings.get("k") == evenBigger

        cleanup:
        strings.close()
    }

    def "shrinking update stays in place and can grow back"() {
        given:
        def strings = stringCache()
        def big = "x" * (16 * 1024)
        strings.put("k", big)
        def sizeAfterBig = cacheFile.length()

        when:
        strings.put("k", "tiny")

        then:
        strings.get("k") == "tiny"

        when:
        strings.put("k", big)

        then:
        cacheFile.length() == sizeAfterBig
        strings.get("k") == big

        when:
        strings.close()
        strings = stringCache()

        then:
        strings.get("k") == big

        cleanup:
        strings.close()
    }

    def "large values round trip without retaining large buffers"() {
        given:
        def bytes = new LogHashPersistentIndexedCache<String, byte[]>(cacheFile, STRING_SERIALIZER, BYTE_ARRAY_SERIALIZER)
        def large = new byte[3 * 1024 * 1024 + 17]
        new Random(1).nextBytes(large)
        byte[] small = [1, 2, 3]

        when:
        bytes.put("large", large)
        bytes.put("small", small)

        then:
        bytes.retainedBufferSize() <= MAX_RETAINED_BUFFER
        Arrays.equals(bytes.get("large"), large)
        bytes.retainedBufferSize() <= MAX_RETAINED_BUFFER

        when:
        def larger = Arrays.copyOf(large, large.length + 1024 * 1024)
        bytes.put("large", larger)

        then:
        Arrays.equals(bytes.get("large"), larger)

        when:
        bytes.close()
        bytes = new LogHashPersistentIndexedCache<String, byte[]>(cacheFile, STRING_SERIALIZER, BYTE_ARRAY_SERIALIZER)

        then:
        Arrays.equals(bytes.get("large"), larger)
        bytes.retainedBufferSize() <= MAX_RETAINED_BUFFER
        Arrays.equals(bytes.get("small"), small)

        when:
        bytes.compactUnconditionally()

        then:
        Arrays.equals(bytes.get("large"), larger)
        bytes.retainedBufferSize() <= MAX_RETAINED_BUFFER

        cleanup:
        bytes.close()
    }

    def "grows the index by rewriting the file"() {
        given:
        createCache()
        def count = GROWTH_THRESHOLD + 100

        when:
        (0..<count).each { cache.put(key(it), it) }

        then:
        values(0..<count) == (0..<count).toList()
        cache.get("missing") == null

        when:
        cache.close()

        then:
        def state = header()
        state.getInt(HDR_BUCKET_COUNT) == 2 * MIN_BUCKET_COUNT
        state.getInt(HDR_ENTRY_COUNT) == count
        !new File(cacheFile.path + ".new").exists()

        when:
        createCache()

        then:
        values(0..<count) == (0..<count).toList()

        cleanup:
        cache.close()
    }

    def "removed entries are dropped by a rewrite"() {
        given:
        createCache()
        def count = GROWTH_THRESHOLD - 10

        when:
        (0..<count).each { cache.put(key(it), it) }
        (0..<count).step(2) { cache.remove(key(it)) }
        (count..<count + 50).each { cache.put(key(it), it) }

        then:
        values(0..<count + 50) == (0..<count + 50).collect { it < count && it % 2 == 0 ? null : it }

        cleanup:
        cache.close()
    }

    def "header is dirty while modified and clean after close"() {
        given:
        createCache()
        cache.put("a", 1)

        when:
        cache.close()

        then:
        def state = header()
        state.getInt(HDR_FLAGS) == 0
        stateCrcValid(state)

        when:
        createCache()

        then:
        cache.get("a") == 1
        header().getInt(HDR_FLAGS) == 0

        when:
        cache.put("b", 2)

        then:
        def dirtyState = header()
        dirtyState.getInt(HDR_FLAGS) == FLAG_DIRTY
        stateCrcValid(dirtyState)

        when:
        cache.close()

        then:
        header().getInt(HDR_FLAGS) == 0
    }

    def "counters survive reopen"() {
        given:
        def strings = stringCache()

        when:
        (0..<10).each { strings.put("k" + it, "v") }
        strings.put("k0", "x" * 100)
        strings.remove("k1")
        strings.close()

        then:
        def state = header()
        state.getInt(HDR_ENTRY_COUNT) == 9
        state.getInt(HDR_OCCUPIED_SLOTS) == 10
        // "v" serializes to 2 bytes; k0's entry went dead when it was outgrown, k1's when it was removed
        state.getLong(HDR_DEAD_BYTES) == 2L * (ENTRY_HEADER_SIZE + 2)
    }

    def "recounts when the previous writer did not close"() {
        given:
        createCache()
        def firstBatch = GROWTH_THRESHOLD - 20
        (0..<firstBatch).each { cache.put(key(it), it) }
        // A copy taken while the cache is open has the dirty flag and stale counters
        def copy = tmpDir.file("copy.bin")
        Files.copy(cacheFile.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING)
        def staleTemp = tmpDir.file("copy.bin.new")
        staleTemp.write("leftover of an interrupted rewrite")
        cache.close()

        when:
        cache = new LogHashPersistentIndexedCache<>(copy, STRING_SERIALIZER, INTEGER_SERIALIZER)
        (firstBatch..<2 * firstBatch).each { cache.put(key(it), it) }

        then:
        !staleTemp.exists()
        values(0..<2 * firstBatch) == (0..<2 * firstBatch).toList()

        cleanup:
        cache.close()
    }

    def "stores recounted counters when the previous writer did not close"() {
        given:
        def strings = stringCache()
        (0..<10).each { strings.put("k" + it, "v") }
        strings.remove("k1")
        // A copy taken while the cache is open has the dirty flag and stale counters
        def copy = tmpDir.file("copy.bin")
        Files.copy(cacheFile.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING)
        strings.close()

        when:
        def reopened = new LogHashPersistentIndexedCache<>(copy, STRING_SERIALIZER, STRING_SERIALIZER)

        then:
        reopened.get("k0") == "v"

        when:
        reopened.close()

        then:
        def state = header(copy)
        state.getInt(HDR_FLAGS) == 0
        state.getInt(HDR_ENTRY_COUNT) == 9
        state.getInt(HDR_OCCUPIED_SLOTS) == 10
    }

    def "close does not compact"() {
        given:
        def strings = createDeadSpace()
        def size = cacheFile.length()

        when:
        strings.close()

        then:
        cacheFile.length() == size
    }

    def "compaction is not due for little dead space"() {
        given:
        def strings = stringCache()

        when:
        (0..<100).each {
            strings.put("k" + it, "x" * 100)
            strings.put("k" + it, "x" * 1000)
        }

        then:
        !strings.isCompactionDue()

        cleanup:
        strings.close()
    }

    def "compaction is not due when most of the log is live"() {
        given:
        def strings = stringCache()
        def large = "x" * (1024 * 1024)

        when:
        (0..<4).each { strings.put("live" + it, large) }
        strings.put("dead", large)
        strings.remove("dead")
        strings.put("dead2", large)
        strings.remove("dead2")

        then:
        !strings.isCompactionDue()

        cleanup:
        strings.close()
    }

    def "compaction drops dead space and keeps values"() {
        given:
        def strings = createDeadSpace()
        def sizeBefore = cacheFile.length()

        expect:
        strings.isCompactionDue()

        when:
        strings.compact()

        then:
        cacheFile.length() < sizeBefore.intdiv(2)
        !strings.isCompactionDue()
        header().getLong(HDR_DEAD_BYTES) == 0
        deadSpaceValuesOf(strings) == expectedDeadSpaceValues()

        when:
        strings.put("k0", "after compaction")

        then:
        strings.get("k0") == "after compaction"

        when:
        strings.close()
        strings = stringCache()

        then:
        strings.get("k0") == "after compaction"
        (1..<8).collect { strings.get("k" + it) } == (1..<8).collect { deadSpaceValue(it) }

        cleanup:
        strings.close()
    }

    def "compact does not rewrite when not due"() {
        given:
        def strings = stringCache()
        (0..<100).each { strings.put("k" + it, "x" * 100) }
        strings.close()
        def fileBefore = fileKey()

        when:
        strings = stringCache()
        strings.compact()
        strings.close()

        then: "the file was not replaced"
        fileKey() == fileBefore
    }

    def "compact does nothing when another instance compacted meanwhile"() {
        given:
        def strings = createDeadSpace()

        expect:
        strings.isCompactionDue()

        when:
        strings.close()
        def other = stringCache()
        other.compact()
        other.close()
        def compacted = fileKey()
        strings = stringCache()
        strings.compact()
        strings.close()

        then: "the file was not replaced"
        fileKey() == compacted

        when:
        strings = stringCache()

        then:
        deadSpaceValuesOf(strings) == expectedDeadSpaceValues()

        cleanup:
        strings.close()
    }

    def "compact does not create a missing file"() {
        given:
        def fileSystem = new TestLogHashFileSystem()
        fileSystem.recording = true
        def strings = LogHashTestSupport.open(fileSystem)

        when:
        strings.compact()
        strings.close()

        then:
        fileSystem.events == []
        !fileSystem.exists(LogHashTestSupport.CACHE_FILE)
    }

    def "compact by an instance that has not opened the file writes nothing when not due"() {
        given:
        def fileSystem = new TestLogHashFileSystem()
        def strings = LogHashTestSupport.open(fileSystem)
        (0..<100).each { strings.put("k" + it, "x" * 100) }
        (0..<50).each { strings.remove("k" + it) }
        strings.close()
        def before = fileSystem.content(LogHashTestSupport.CACHE_FILE)
        fileSystem.recording = true
        strings = LogHashTestSupport.open(fileSystem)

        when:
        strings.compact()
        strings.close()

        then:
        fileSystem.events.findAll { fileSystem.isMutating(it) } == []
        fileSystem.content(LogHashTestSupport.CACHE_FILE) == before
    }

    def "compact by an instance that has not opened the file compacts it when due"() {
        given:
        def fileSystem = new TestLogHashFileSystem()
        def strings = LogHashTestSupport.open(fileSystem)
        (0..<10).each { strings.put("dead" + it, "d" * (300 * 1024)) }
        (0..<10).each { strings.remove("dead" + it) }
        strings.put("live", "value")
        strings.close()
        def sizeBefore = fileSystem.content(LogHashTestSupport.CACHE_FILE).length
        assert sizeBefore > 2 * COMPACTION_MIN_DEAD_BYTES
        strings = LogHashTestSupport.open(fileSystem)

        when:
        strings.compact()

        then:
        fileSystem.content(LogHashTestSupport.CACHE_FILE).length < sizeBefore.intdiv(2)
        !strings.isCompactionDue()
        strings.get("live") == "value"

        when:
        strings.close()
        strings = LogHashTestSupport.open(fileSystem)

        then:
        strings.get("live") == "value"
        (0..<10).every { strings.get("dead" + it) == null }

        cleanup:
        strings.close()
    }

    /** Identifies the file itself (not its content), so a rewrite that moves a new file into place is visible. */
    private Object fileKey() {
        def key = Files.readAttributes(cacheFile.toPath(), BasicFileAttributes).fileKey()
        Assume.assumeNotNull(key)
        key
    }

    private LogHashPersistentIndexedCache<String, String> createDeadSpace() {
        def strings = stringCache()
        (0..<10).each { strings.put("dead" + it, "d" * (300 * 1024)) }
        (0..<8).each {
            strings.put("k" + it, "x" * (100 * 1024))
            strings.put("k" + it, deadSpaceValue(it))
        }
        (0..<10).each { strings.remove("dead" + it) }
        assert cacheFile.length() > 2 * COMPACTION_MIN_DEAD_BYTES
        strings
    }

    private static String deadSpaceValue(int i) {
        "x" * (100 * 1024 + 1000) + i
    }

    private static List<String> deadSpaceValuesOf(LogHashPersistentIndexedCache<String, String> strings) {
        (0..<8).collect { strings.get("k" + it) }
    }

    private static List<String> expectedDeadSpaceValues() {
        (0..<8).collect { deadSpaceValue(it) }
    }

    def "a cache with expiry uses the current UTC day"() {
        given:
        int before = LocalDate.now(ZoneOffset.UTC).toEpochDay()
        def strings = new LogHashPersistentIndexedCache<String, String>(cacheFile, STRING_SERIALIZER, STRING_SERIALIZER, 30)

        when:
        strings.put("a", "1")
        strings.close()

        then:
        header().getInt(HDR_CALENDAR_DAY) in [before, (int) LocalDate.now(ZoneOffset.UTC).toEpochDay()]
    }

    def "replaces a cache file written by the BTree implementation"() {
        given:
        def btree = new BTreePersistentIndexedCache<String, Integer>(cacheFile, STRING_SERIALIZER, INTEGER_SERIALIZER)
        btree.put("key_1", 1)
        btree.close()

        expect:
        cacheFile.length() > 0

        when:
        createCache()

        then:
        cache.get("key_1") == null

        when:
        cache.put("key_1", 2)
        cache.close()
        createCache()

        then:
        cache.get("key_1") == 2

        cleanup:
        cache.close()
    }

    def "replaces a file with garbage content"() {
        given:
        cacheFile.write("some junk that is not a cache file")

        when:
        createCache()

        then:
        cache.get("key_1") == null

        when:
        cache.put("key_1", 99)
        cache.close()
        createCache()

        then:
        cache.get("key_1") == 99

        cleanup:
        cache.close()
    }

    def "initializes a zero length file"() {
        given:
        assert cacheFile.createNewFile()

        when:
        createCache()

        then:
        cache.get("key_1") == null

        when:
        cache.put("key_1", 1)
        cache.close()

        then:
        cacheFile.length() == DATA_START + ENTRY_HEADER_SIZE + 4
    }

    def "starts fresh when truncated inside the index"() {
        given:
        createCache()
        cache.put("key_1", 1)
        cache.close()
        new RandomAccessFile(cacheFile, "rw").withCloseable { it.setLength(DATA_START - 1) }

        when:
        createCache()

        then:
        cache.get("key_1") == null

        when:
        cache.put("key_2", 2)
        cache.close()
        createCache()

        then:
        cache.get("key_2") == 2

        cleanup:
        cache.close()
    }

    def "entries cut off by truncation read as missing"() {
        given:
        createCache()
        cache.put("key_1", 1)
        cache.put("key_2", 2)
        cache.close()
        new RandomAccessFile(cacheFile, "rw").withCloseable { it.setLength(cacheFile.length() - 1) }

        when:
        createCache()

        then:
        cache.get("key_1") == 1
        cache.get("key_2") == null

        when:
        cache.put("key_2", 22)

        then:
        cache.get("key_2") == 22

        cleanup:
        cache.close()
    }

    def "a corrupt entry reads as missing and is repaired by put"() {
        given:
        createCache()
        cache.put("key_1", 11)
        cache.put("key_2", 22)
        cache.close()
        new RandomAccessFile(cacheFile, "rw").withCloseable {
            it.seek(DATA_START + ENTRY_HEADER_SIZE)
            it.write(0x7F)
        }

        when:
        createCache()

        then:
        cache.get("key_1") == null
        cache.get("key_2") == 22

        when:
        cache.put("key_1", 99)

        then:
        cache.get("key_1") == 99

        when:
        cache.close()
        createCache()

        then:
        cache.get("key_1") == 99

        cleanup:
        cache.close()
    }

    def "rebuilds the index when no bucket is free"() {
        given:
        createCache()
        cache.put("key_1", 1)
        cache.close()
        // Fill every empty bucket with a foreign hash: no probe can end at an empty bucket any more.
        new RandomAccessFile(cacheFile, "rw").withCloseable { file ->
            def index = ByteBuffer.allocate(MIN_BUCKET_COUNT * BUCKET_SIZE)
            file.seek(HEADER_SIZE)
            file.readFully(index.array())
            for (int i = 0; i < MIN_BUCKET_COUNT; i++) {
                if (index.getLong(i * BUCKET_SIZE) == 0) {
                    index.putLong(i * BUCKET_SIZE, 0x1000L + i)
                    index.putLong(i * BUCKET_SIZE + 8, 7)
                }
            }
            file.seek(HEADER_SIZE)
            file.write(index.array())
        }

        when:
        createCache()

        then:
        cache.get("key_1") == 1
        cache.get("key_2") == null

        when:
        cache.put("key_2", 2)

        then:
        cache.get("key_1") == 1
        cache.get("key_2") == 2

        when:
        cache.close()

        then:
        header().getInt(HDR_OCCUPIED_SLOTS) == 2
    }

    def "a failing value serializer does not affect later puts"() {
        given:
        def failing = new Serializer<String>() {
            @Override
            String read(Decoder decoder) {
                decoder.readString()
            }

            @Override
            void write(Encoder encoder, String value) {
                encoder.writeString(value)
                if (value.startsWith("fail")) {
                    throw new IllegalArgumentException("cannot serialize")
                }
            }
        }
        def strings = new LogHashPersistentIndexedCache<String, String>(cacheFile, STRING_SERIALIZER, failing)
        strings.put("a", "first")

        when:
        strings.put("b", "fail" + "x" * 2000)

        then:
        def e = thrown(UncheckedIOException)
        e.message.contains("Could not add entry 'b'")

        when:
        strings.put("c", "third")

        then:
        strings.get("a") == "first"
        strings.get("b") == null
        strings.get("c") == "third"

        cleanup:
        strings.close()
    }

    def "a read-only file is served without writing"() {
        given:
        createCache()
        cache.put("key_1", 1)
        cache.put("key_2", 2)
        cache.close()
        // A dirty header must not be cleaned up in read-only mode
        new RandomAccessFile(cacheFile, "rw").withCloseable { file ->
            def state = ByteBuffer.allocate(HDR_STATE_CRC - HDR_FLAGS)
            file.seek(HDR_FLAGS)
            file.readFully(state.array())
            state.putInt(0, FLAG_DIRTY)
            def crc = new CRC32()
            crc.update(state.array())
            file.seek(HDR_FLAGS)
            file.write(state.array())
            file.writeInt((int) crc.value)
        }
        def before = cacheFile.bytes
        def staleTemp = tmpDir.file("cache.bin.new")
        staleTemp.write("stale")
        Assume.assumeTrue(cacheFile.setWritable(false) && tmpDir.testDirectory.setWritable(false))
        Assume.assumeFalse("file system ignores permissions", cacheFile.canWrite())

        when:
        createCache()

        then:
        cache.get("key_1") == 1
        cache.get("key_2") == 2
        cache.get("key_3") == null
        !cache.isCompactionDue()

        when:
        cache.compactUnconditionally()
        cache.remove("key_3")
        cache.put("key_3", 3)

        then:
        def putFailure = thrown(UncheckedIOException)
        putFailure.message.contains("Could not add entry 'key_3'")

        when:
        cache.remove("key_1")

        then:
        def removeFailure = thrown(UncheckedIOException)
        removeFailure.message.contains("Could not remove entry 'key_1'")
        cache.get("key_1") == 1

        when:
        cache.close()

        then:
        cacheFile.bytes == before
        staleTemp.exists()

        cleanup:
        tmpDir.testDirectory.setWritable(true)
        cacheFile.setWritable(true)
    }

    def "agrees with a HashMap model over random operations, seed #seed #location"() {
        given:
        def fileSystem = new TestLogHashFileSystem()
        Supplier<LogHashPersistentIndexedCache<String, String>> factory = location == "in memory"
            ? { LogHashTestSupport.open(fileSystem) } as Supplier
            : { stringCache() } as Supplier

        when:
        def compactions = runAgainstModel(seed, operations, factory)

        then:
        compactions > 0

        where:
        seed | operations | location
        1    | 4000       | "in memory"
        2    | 4000       | "in memory"
        3    | 4000       | "in memory"
        4    | 4000       | "in memory"
        5    | 4000       | "in memory"
        6    | 4000       | "in memory"
        99   | 3000       | "on disk"
    }

    @CompileStatic
    private static int runAgainstModel(long seed, int operations, Supplier<LogHashPersistentIndexedCache<String, String>> factory) {
        def random = new Random(seed)
        Map<String, String> model = new HashMap<>()
        List<String> keys = new ArrayList<>()
        for (int i = 0; i < 4000; i++) {
            keys.add("key-" + seed + "-" + i)
        }
        def cache = factory.get()
        // Start just below the growth threshold, so the random phase grows the index.
        for (int i = 0; i < GROWTH_THRESHOLD - 50; i++) {
            String key = keys.get(i)
            String value = value(key, 0, random.nextInt(50))
            cache.put(key, value)
            model.put(key, value)
        }
        int compactions = 0
        for (int i = 0; i < operations; i++) {
            String key = keys.get(random.nextInt(keys.size()))
            int op = random.nextInt(100)
            String context = "seed " + seed + ", operation " + i + ", key " + key
            if (op < 45) {
                String value = value(key, i, randomSize(random))
                cache.put(key, value)
                model.put(key, value)
            } else if (op < 75) {
                if (cache.get(key) != model.get(key)) {
                    throw new AssertionError(context + ": expected " + model.get(key) + " but was " + cache.get(key))
                }
            } else if (op < 90) {
                cache.remove(key)
                model.remove(key)
            } else if (op < 97) {
                cache.isCompactionDue()
            } else if (op < 99) {
                cache.close()
                cache = factory.get()
                verifyAgainstModel(cache, keys, model, context)
            } else {
                cache.compactUnconditionally()
                compactions++
                verifyAgainstModel(cache, keys, model, context)
            }
        }
        verifyAgainstModel(cache, keys, model, "seed " + seed + " at the end")
        cache.close()
        cache = factory.get()
        verifyAgainstModel(cache, keys, model, "seed " + seed + " after reopen")
        cache.close()
        compactions
    }

    @CompileStatic
    private static int randomSize(Random random) {
        int bucket = random.nextInt(100)
        if (bucket < 70) {
            return random.nextInt(100)
        } else if (bucket < 95) {
            return 100 + random.nextInt(2000)
        }
        2000 + random.nextInt(70000)
    }

    @CompileStatic
    private static void verifyAgainstModel(LogHashPersistentIndexedCache<String, String> cache, List<String> keys, Map<String, String> model, String context) {
        for (String key : keys) {
            if (cache.get(key) != model.get(key)) {
                throw new AssertionError(context + ", verifying " + key + ": expected " + model.get(key) + " but was " + cache.get(key))
            }
        }
    }
}
