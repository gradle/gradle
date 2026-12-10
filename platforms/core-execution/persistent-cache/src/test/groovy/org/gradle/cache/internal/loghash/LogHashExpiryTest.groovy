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

import org.gradle.cache.internal.loghash.TestLogHashFileSystem.Fault
import org.gradle.cache.internal.loghash.TestLogHashFileSystem.Kind
import org.gradle.internal.serialize.BaseSerializerFactory
import org.gradle.internal.serialize.kryo.KryoBackedEncoder
import spock.lang.Specification

import java.nio.ByteBuffer
import java.util.function.IntSupplier
import java.util.zip.CRC32

import static org.gradle.cache.internal.loghash.EntryLog.ENTRY_HEADER_SIZE
import static org.gradle.cache.internal.loghash.FileHeader.HDR_CACHE_DAY
import static org.gradle.cache.internal.loghash.FileHeader.HDR_CALENDAR_DAY
import static org.gradle.cache.internal.loghash.FileHeader.HDR_DEAD_BYTES
import static org.gradle.cache.internal.loghash.FileHeader.HDR_ENTRY_COUNT
import static org.gradle.cache.internal.loghash.FileHeader.HDR_FLAGS
import static org.gradle.cache.internal.loghash.FileHeader.HDR_LAST_SWEEP_DAY
import static org.gradle.cache.internal.loghash.FileHeader.HDR_OCCUPIED_SLOTS
import static org.gradle.cache.internal.loghash.FileHeader.HDR_STATE_CRC
import static org.gradle.cache.internal.loghash.FileHeader.HEADER_SIZE
import static org.gradle.cache.internal.loghash.FileHeader.STATE_BLOCK_SIZE
import static org.gradle.cache.internal.loghash.HashIndex.BUCKET_SIZE
import static org.gradle.cache.internal.loghash.HashIndex.MIN_BUCKET_COUNT
import static org.gradle.cache.internal.loghash.HashIndex.dataStartFor
import static org.gradle.cache.internal.loghash.LogHashTestSupport.CACHE_FILE
import static org.gradle.cache.internal.loghash.LogHashTestSupport.TEMP_FILE
import static org.gradle.cache.internal.loghash.LogHashTestSupport.header
import static org.gradle.cache.internal.loghash.LogHashTestSupport.isClean
import static org.gradle.cache.internal.loghash.LogHashTestSupport.keyHash
import static org.gradle.cache.internal.loghash.LogHashTestSupport.open
import static org.gradle.cache.internal.loghash.LogHashTestSupport.stamps
import static org.gradle.cache.internal.loghash.LogHashTestSupport.value

/**
 * Expiry of unused entries. Each session opens a new instance, as one hold of the cache's file lock does.
 * With 8 expiry days the touch interval is 2, so with one session per day a sweep runs on every even cache day.
 */
class LogHashExpiryTest extends Specification {
    private static final int EXPIRY_DAYS = 8
    private static final int TOUCH_INTERVAL = 2
    private static final int FIRST_DAY = 20_000
    private static final long DATA_START = dataStartFor(MIN_BUCKET_COUNT)

    final TestLogHashFileSystem fileSystem = new TestLogHashFileSystem()
    int today = FIRST_DAY

    private LogHashPersistentIndexedCache<String, String> openCache(int expiryDays = EXPIRY_DAYS) {
        open(fileSystem, expiryDays, { today } as IntSupplier)
    }

    private void session(int expiryDays = EXPIRY_DAYS, Closure<?> action) {
        def cache = openCache(expiryDays)
        try {
            action(cache)
        } finally {
            cache.close()
        }
    }

    /** One session on the next calendar day. */
    private void nextDay(Closure<?> action = { it.get("never-written") }) {
        today++
        session(action)
    }

    /** Reads read-only, so nothing is written. */
    private String peek(String key) {
        boolean added = fileSystem.readOnlyPaths.add(CACHE_FILE.path)
        def cache = open(fileSystem)
        try {
            cache.get(key)
        } finally {
            cache.close()
            if (added) {
                fileSystem.readOnlyPaths.remove(CACHE_FILE.path)
            }
        }
    }

    private static int encodedLength(String value) {
        def bytes = new ByteArrayOutputStream()
        def encoder = new KryoBackedEncoder(bytes)
        BaseSerializerFactory.STRING_SERIALIZER.write(encoder, value)
        encoder.flush()
        bytes.size()
    }

    private int cacheDay() {
        header(fileSystem).getInt(HDR_CACHE_DAY)
    }

    private int calendarDay() {
        header(fileSystem).getInt(HDR_CALENDAR_DAY)
    }

    private int lastSweepDay() {
        header(fileSystem).getInt(HDR_LAST_SWEEP_DAY)
    }

    private int stampOf(String key) {
        stamps(fileSystem).get(keyHash(key))
    }

    private long bucketPosition(String key) {
        def file = ByteBuffer.wrap(fileSystem.content(CACHE_FILE))
        long hash = keyHash(key)
        for (long position = HEADER_SIZE; position < DATA_START; position += BUCKET_SIZE) {
            if (file.getLong((int) position) == hash) {
                return position
            }
        }
        throw new AssertionError("no bucket for " + key)
    }

    private List<TestLogHashFileSystem.Event> writesDuring(Closure<?> action) {
        fileSystem.recording = true
        fileSystem.events.clear()
        try {
            action()
        } finally {
            fileSystem.recording = false
        }
        fileSystem.events.findAll { fileSystem.isMutating(it) }
    }

    private void withFault(Fault fault, Closure<?> action) {
        fileSystem.fault = fault
        try {
            action()
        } finally {
            fileSystem.fault = null
        }
    }

    def "the cache day advances once per new calendar day"() {
        when:
        session { it.put("a", "1") }

        then:
        cacheDay() == 0
        calendarDay() == FIRST_DAY
        lastSweepDay() == 0

        when:
        session { it.get("a") }

        then: "the same calendar day"
        cacheDay() == 0

        when:
        today = FIRST_DAY + 1
        session { it.get("a") }
        session { it.get("a") }

        then:
        cacheDay() == 1
        calendarDay() == FIRST_DAY + 1

        when: "a break of many calendar days"
        today = FIRST_DAY + 40
        session { it.get("a") }

        then:
        cacheDay() == 2
        calendarDay() == FIRST_DAY + 40

        when: "the calendar goes back"
        today = FIRST_DAY + 10
        session { it.put("a", "2") }

        then:
        cacheDay() == 2
        calendarDay() == FIRST_DAY + 40

        when:
        today = FIRST_DAY + 41
        session { it.get("a") }

        then:
        cacheDay() == 3
        peek("a") == "2"
    }

    def "the cache day advances on an open for a read"() {
        given:
        session { it.put("a", "1") }

        when:
        today++
        def cache = openCache()
        cache.get("a")

        then:
        cacheDay() == 1

        cleanup:
        cache?.close()
    }

    def "a long break costs one cache day"() {
        given:
        session { it.put("a", "1") }
        today += EXPIRY_DAYS
        session { it.put("b", "1") }

        when:
        today += 60
        session { it.get("b") }

        then:
        cacheDay() == 2
        peek("a") == "1"
    }

    def "a cache without expiry does not read the calendar and does not write for expiry"() {
        given: "a file with a stale stamp"
        session { it.put("a", "1") }
        (1..4).each { nextDay() }
        def headerBefore = header(fileSystem).array()

        when:
        today++
        def writes = writesDuring {
            3.times {
                def cache = open(fileSystem)
                assert cache.get("a") == "1"
                cache.close()
            }
        }

        then:
        writes == []
        header(fileSystem).array() == headerBefore

        when: "a new file"
        fileSystem.files.clear()
        def cache = open(fileSystem)
        cache.put("a", "1")
        cache.close()

        then:
        calendarDay() == 0
        cacheDay() == 0
        lastSweepDay() == 0
    }

    def "an entry that is read or overwritten lives on, an unused entry expires"() {
        given:
        session {
            it.put("read", "r")
            it.put("overwritten", "o0")
            it.put("unused", "u")
        }
        int presentUntil = 0

        when:
        for (int day = 1; day <= 12; day++) {
            nextDay {
                assert it.get("read") == "r"
                it.put("overwritten", "o" + day % 10)
            }
            if (peek("unused") != null) {
                presentUntil = day
            }
        }

        then: "stamp 0 is expired by the sweep on cache day 10"
        presentUntil == 9
        peek("read") == "r"
        peek("overwritten") == "o2"
        lastSweepDay() == 12
    }

    def "the guarantee holds at its boundary"() {
        given:
        session { it.get("never-written") }
        nextDay { it.put("late", "1") }
        nextDay {
            // Its stamp is touchInterval - 1 days old, so it is not touched.
            assert it.get("late") == "1"
            it.put("exact", "1")
        }

        expect:
        stampOf("late") == 1
        stampOf("exact") == 2

        when:
        def lastDayPresent = [:]
        for (int day = 3; day <= 12; day++) {
            nextDay()
            ["late", "exact"].each {
                if (peek(it) != null) {
                    lastDayPresent[it] = day
                }
            }
        }

        then: "late was used on cache day 2; it lives expiryDays - touchInterval + 1 days after that use"
        lastDayPresent["late"] == 2 + EXPIRY_DAYS - TOUCH_INTERVAL + 1

        and: "a stamp exactly expiryDays old survives a sweep"
        lastDayPresent["exact"] == 11
    }

    def "an entry used within the last expiryDays - touchInterval cache days is never expired, expiry #expiryDays"() {
        given:
        int touchInterval = Math.max(1, expiryDays.intdiv(4))
        def random = new Random(expiryDays)
        Map<String, Integer> lastUse = [:]
        int days = 3 * expiryDays + 20
        int checkedPresent = 0
        int checkedExpired = 0

        when:
        for (int day = 0; day < days; day++) {
            today = FIRST_DAY + day
            session(expiryDays) { cache ->
                for (int i = 0; i < 10; i++) {
                    // In the second half only a third of the keys is used, so the others expire.
                    String key = "key-" + random.nextInt(day < days.intdiv(2) ? 30 : 10)
                    if (random.nextInt(4) == 0) {
                        cache.put(key, value(key, day, random.nextInt(40)))
                        lastUse[key] = day
                    } else if (cache.get(key) != null) {
                        lastUse[key] = day
                    }
                }
            }
            lastUse.each { String key, int used ->
                boolean present = peek(key) != null
                if (day - used <= expiryDays - touchInterval) {
                    assert present: "$key used on cache day $used is missing on cache day $day"
                    checkedPresent++
                }
                if (day - used >= expiryDays + touchInterval) {
                    assert !present: "$key used on cache day $used is still present on cache day $day"
                    checkedExpired++
                }
            }
        }

        then:
        checkedPresent > 50
        checkedExpired > 10

        where:
        expiryDays << [1, 2, 5, 8, 30]
    }

    def "a get with a fresh stamp writes nothing and a stale stamp costs one two-byte write per touch interval"() {
        given:
        session { it.put("a", value("a", 0, 20)) }

        expect:
        for (int day = 1; day <= 6; day++) {
            today++
            def cache = openCache()
            cache.get("never-written")
            def writes = writesDuring {
                3.times { assert cache.get("a") == value("a", 0, 20) }
            }
            if (day % TOUCH_INTERVAL == 0) {
                assert writes.size() == 1
                assert writes[0].kind == Kind.WRITE
                assert writes[0].data.length == 2
                assert writes[0].position == bucketPosition("a") + 8
                assert stampOf("a") == day
            } else {
                assert writes == []
            }
            cache.close()
        }
    }

    def "an in-place put touches the stamp with one extra two-byte write"() {
        given:
        session { it.put("a", value("a", 0, 20)) }
        (1..TOUCH_INTERVAL).each { nextDay() }
        def cache = openCache()
        cache.get("never-written")

        when:
        def writes = writesDuring { cache.put("a", value("a", 1, 20)) }

        then:
        writes.findAll { it.data.length == 2 }.size() == 1
        writes.find { it.data.length == 2 }.position == bucketPosition("a") + 8

        when:
        writes = writesDuring { cache.put("a", value("a", 2, 20)) }

        then:
        writes.every { it.data.length != 2 }

        cleanup:
        cache?.close()
    }

    def "a put of a new key stamps its bucket"() {
        given:
        session { it.get("never-written") }
        (1..3).each { nextDay() }

        when:
        session { it.put("a", "1") }

        then:
        stampOf("a") == 3
    }

    def "a close with no sweep due does no I/O"() {
        given:
        session { it.put("a", "1") }
        nextDay()
        nextDay()
        today++
        def cache = openCache()
        cache.get("a")

        expect:
        !(cacheDay() - lastSweepDay() >= TOUCH_INTERVAL)

        when:
        fileSystem.readCalls = 0
        def writes = writesDuring { cache.close() }

        then:
        writes == []
        fileSystem.readCalls == 0
    }

    def "a sweep reads the index once and writes per expired entry"() {
        given:
        session {
            (0..<20).each { i -> it.put("old-" + i, value("old-" + i, 0, 10)) }
            (0..<5).each { i -> it.put("used-" + i, value("used-" + i, 0, 10)) }
        }
        (1..EXPIRY_DAYS + 1).each { nextDay { cache -> (0..<5).each { cache.get("used-" + it) } } }
        today++
        def cache = openCache()
        cache.get("never-written")

        when:
        fileSystem.readCalls = 0
        fileSystem.readBytes = 0
        def writes = writesDuring { cache.close() }

        then:
        cacheDay() == EXPIRY_DAYS + 2
        lastSweepDay() == EXPIRY_DAYS + 2
        writes.size() == 1 + 20 + 1
        writes.first().position == HDR_FLAGS && writes.first().data.length == STATE_BLOCK_SIZE
        writes.last().position == HDR_FLAGS && writes.last().data.length == STATE_BLOCK_SIZE
        writes[1..20].every { it.data.length == BUCKET_SIZE && it.position >= HEADER_SIZE && it.position < DATA_START }
        fileSystem.readCalls == 1 + 20
        fileSystem.readBytes == MIN_BUCKET_COUNT * BUCKET_SIZE + 20 * ENTRY_HEADER_SIZE
        isClean(fileSystem)
    }

    def "a sweep that expires nothing writes the header once"() {
        given:
        session { it.put("a", "1") }
        nextDay { it.get("a") }
        today++
        def cache = openCache()
        cache.get("a")

        when:
        def writes = writesDuring { cache.close() }

        then:
        writes.size() == 1
        writes[0].position == HDR_FLAGS
        writes[0].data.length == STATE_BLOCK_SIZE
        lastSweepDay() == 2
    }

    def "after a sweep the counters are right and the values of the survivors are intact"() {
        given:
        session {
            (0..<100).each { i -> it.put("old-" + i, value("old-" + i, 0, i)) }
            (0..<10).each { i -> it.put("used-" + i, value("used-" + i, 0, 50)) }
        }
        long expectedDeadBytes = (0..<100).sum { i -> ENTRY_HEADER_SIZE + encodedLength(value("old-" + i, 0, i)) } as long

        when:
        (1..EXPIRY_DAYS + 2).each { nextDay { cache -> (0..<10).each { assert cache.get("used-" + it) == value("used-" + it, 0, 50) } } }

        then:
        def state = header(fileSystem)
        state.getInt(HDR_ENTRY_COUNT) == 10
        state.getInt(HDR_OCCUPIED_SLOTS) == 110
        state.getLong(HDR_DEAD_BYTES) == expectedDeadBytes
        isClean(fileSystem)
        (0..<100).every { peek("old-" + it) == null }
        (0..<10).every { peek("used-" + it) == value("used-" + it, 0, 50) }
    }

    def "a sweep compacts when the dead space is due"() {
        given:
        session {
            (0..<10).each { i -> it.put("big-" + i, value("big-" + i, 0, 200 * 1024)) }
            (0..<10).each { i -> it.put("used-" + i, value("used-" + i, 0, 50)) }
        }
        def sizeBefore = fileSystem.file(CACHE_FILE).length

        when:
        (1..EXPIRY_DAYS + 2).each { nextDay { cache -> (0..<10).each { cache.get("used-" + it) } } }

        then:
        fileSystem.file(CACHE_FILE).length < sizeBefore.intdiv(10)
        !fileSystem.exists(TEMP_FILE)
        def state = header(fileSystem)
        state.getInt(HDR_ENTRY_COUNT) == 10
        state.getInt(HDR_OCCUPIED_SLOTS) == 10
        state.getLong(HDR_DEAD_BYTES) == 0
        lastSweepDay() == EXPIRY_DAYS + 2
        cacheDay() == EXPIRY_DAYS + 2
        isClean(fileSystem)
        (0..<10).every { peek("big-" + it) == null }
        (0..<10).every { peek("used-" + it) == value("used-" + it, 0, 50) }
    }

    def "stamps and the clock survive growth, compaction and reopen"() {
        given:
        session { it.put("day-0", "0") }
        (1..3).each { day -> nextDay { it.put("day-" + day, "" + day) } }
        def stampsBefore = stamps(fileSystem)
        def clockBefore = [calendarDay(), cacheDay(), lastSweepDay()]

        expect:
        stampsBefore.values().toSet() == [0, 1, 2, 3].toSet()

        when:
        session { cache ->
            (0..<MIN_BUCKET_COUNT).each { cache.put("new-" + it, "n") }
            cache.compactUnconditionally()
        }

        then:
        header(fileSystem).getInt(FileHeader.HDR_BUCKET_COUNT) > MIN_BUCKET_COUNT
        stamps(fileSystem).subMap(stampsBefore.keySet()) == stampsBefore
        stamps(fileSystem).size() == 4 + MIN_BUCKET_COUNT
        [calendarDay(), cacheDay(), lastSweepDay()] == clockBefore
        (0..3).every { peek("day-" + it) == "" + it }
    }

    private void prepareForRecovery() {
        session { it.put("day-0", "0") }
        (1..3).each { day -> nextDay { it.put("day-" + day, "" + day) } }
        nextDay()
        nextDay()
        assert cacheDay() == 5
        assert lastSweepDay() == 4
    }

    def "an unclean close keeps the stored clock"() {
        given:
        prepareForRecovery()
        def cache = openCache()
        cache.remove("day-0")
        def copy = fileSystem.copy()
        cache.close()

        when:
        def recovered = open(copy, EXPIRY_DAYS, { today } as IntSupplier)
        recovered.get("day-1")
        recovered.close()

        then:
        def state = LogHashTestSupport.header(copy)
        state.getInt(HDR_CACHE_DAY) == 5
        state.getInt(HDR_LAST_SWEEP_DAY) == 4
        state.getInt(HDR_ENTRY_COUNT) == 3
    }

    def "a lost clock is recovered from the newest stamp"() {
        given:
        prepareForRecovery()
        def content = fileSystem.content(CACHE_FILE)
        content[HDR_STATE_CRC] ^= 1
        fileSystem.setContent(CACHE_FILE, content)

        when:
        def writes = writesDuring { session { assert it.get("day-1") == "1" } }

        then:
        cacheDay() == 3
        lastSweepDay() == 3
        calendarDay() == today
        isClean(fileSystem)
        header(fileSystem).getInt(HDR_ENTRY_COUNT) == 4
        writes.every { it.data.length != BUCKET_SIZE }

        when:
        nextDay()

        then:
        cacheDay() == 4
    }

    def "no touch and no sweep in read-only mode"() {
        given:
        session { it.put("a", "1") }
        (1..EXPIRY_DAYS).each { nextDay { it.put("b", "1") } }
        def before = fileSystem.content(CACHE_FILE)
        fileSystem.readOnlyPaths.add(CACHE_FILE.path)
        fileSystem.readOnlyPaths.add(TEMP_FILE.path)

        when:
        today += 5
        def writes = writesDuring {
            session {
                assert it.get("a") == "1"
                assert it.get("b") == "1"
            }
        }

        then:
        writes == []
        fileSystem.content(CACHE_FILE) == before
    }

    private static Fault failWrites(int length, int bytesApplied) {
        return { Kind kind, String path, long position, int writeLength ->
            kind == Kind.WRITE && path == CACHE_FILE.path && writeLength == length ? bytesApplied : -1
        } as Fault
    }

    /** "old" is expired on the next day, "a" and "b" have stale stamps. */
    private void prepareStaleAndExpired() {
        session {
            it.put("old", "o")
            it.put("a", "a")
            it.put("b", "b")
        }
        (1..EXPIRY_DAYS - 1).each { nextDay { assert it.get("a") == "a"; assert it.get("b") == "b" } }
        nextDay()
        nextDay()
        today++
        assert cacheDay() == EXPIRY_DAYS + 1
        assert peek("old") == "o"
    }

    def "a failed touch returns the value and suspends expiry until the next open"() {
        given:
        prepareStaleAndExpired()
        def attempts = 0
        def fault = { Kind kind, String path, long position, int length ->
            if (kind == Kind.WRITE && length == 2) {
                attempts++
                return bytesApplied
            }
            -1
        } as Fault

        when:
        withFault(fault) {
            session {
                assert it.get("a") == "a"
                assert it.get("b") == "b"
                assert it.get("a") == "a"
            }
        }

        then:
        attempts == 1
        peek("old") == "o"
        peek("a") == "a"
        peek("b") == "b"
        isClean(fileSystem)

        when:
        today++
        session {
            assert it.get("a") == "a"
            assert it.get("b") == "b"
        }

        then:
        peek("old") == null
        peek("a") == "a"
        peek("b") == "b"
        stampOf("a") == cacheDay()

        where:
        bytesApplied << [0, 1]
    }

    def "a failed sweep does not fail close and is repeated later"() {
        given:
        prepareStaleAndExpired()

        when:
        withFault(failWrites(BUCKET_SIZE, bytesApplied)) {
            session {
                assert it.get("a") == "a"
                assert it.get("b") == "b"
            }
        }

        then:
        noExceptionThrown()
        peek("old") in ["o", null]
        peek("a") == "a"
        peek("b") == "b"

        when:
        today++
        session { it.get("a") }

        then:
        peek("old") == null
        peek("a") == "a"
        peek("b") == "b"
        header(fileSystem).getInt(HDR_ENTRY_COUNT) == 2
        lastSweepDay() == cacheDay()
        isClean(fileSystem)

        where:
        bytesApplied << [0, 7, 12]
    }

    def "a failed compaction after a sweep is only logged"() {
        given:
        session {
            (0..<10).each { i -> it.put("big-" + i, value("big-" + i, 0, 200 * 1024)) }
            it.put("used", "u")
        }
        (1..EXPIRY_DAYS + 1).each { nextDay { it.get("used") } }
        def sizeBefore = fileSystem.file(CACHE_FILE).length
        def failTemp = { Kind kind, String path, long position, int length ->
            kind == Kind.WRITE && path == TEMP_FILE.path ? 0 : -1
        } as Fault

        when:
        withFault(failTemp) { nextDay { it.get("used") } }

        then:
        fileSystem.file(CACHE_FILE).length == sizeBefore
        !fileSystem.exists(TEMP_FILE)
        (0..<10).every { peek("big-" + it) == null }
        peek("used") == "u"
        isClean(fileSystem)
        lastSweepDay() == cacheDay()

        when:
        def cache = open(fileSystem)
        cache.compact()
        cache.close()

        then:
        fileSystem.file(CACHE_FILE).length < sizeBefore.intdiv(10)
    }

    def "a failed clock write leaves the cache usable without expiry until the next open"() {
        given:
        prepareStaleAndExpired()
        def failClock = { Kind kind, String path, long position, int length ->
            kind == Kind.WRITE && position == HDR_FLAGS && length == STATE_BLOCK_SIZE ? bytesApplied : -1
        } as Fault

        when:
        def writes = []
        withFault(failClock) {
            writes = writesDuring {
                session {
                    assert it.get("a") == "a"
                    assert it.get("b") == "b"
                }
            }
        }

        then:
        writes.size() == 1
        peek("old") == "o"
        peek("a") == "a"

        when:
        session { it.get("a") }

        then: "an intact clock advances, a torn one is recovered from the newest stamp"
        cacheDay() == expectedCacheDay
        (peek("old") == null) == oldExpired
        peek("a") == "a"
        peek("b") == "b"
        isClean(fileSystem)

        where:
        bytesApplied | expectedCacheDay   | oldExpired
        0            | EXPIRY_DAYS + 2    | true
        30           | EXPIRY_DAYS - 2    | false
    }

    def "rejects a file of the previous format"() {
        given:
        session { it.put("a", "1") }
        def content = fileSystem.content(CACHE_FILE)
        ByteBuffer.wrap(content).putInt(0, 0x4C474832)
        def crc = new CRC32()
        crc.update(content, 0, 8)
        ByteBuffer.wrap(content).putInt(8, (int) crc.value)
        fileSystem.setContent(CACHE_FILE, content)

        expect:
        peek("a") == null
    }
}
