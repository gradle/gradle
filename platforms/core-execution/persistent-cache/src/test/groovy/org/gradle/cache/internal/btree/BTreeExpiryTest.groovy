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
import java.nio.file.attribute.BasicFileAttributes
import java.util.function.IntSupplier

import static org.gradle.cache.internal.btree.BTreePersistentIndexedCache.NODE_CACHE_BYTES

/**
 * Scenarios of {@code LogHashExpiryTest}, ported. Cache days start at 1 here, at 0 in LogHash; all distances between days are the same.
 */
class BTreeExpiryTest extends Specification {
    private static final int EXPIRY_DAYS = 8
    private static final int TOUCH_INTERVAL = 2
    private static final int FIRST_DAY = 20_000
    private static final int CLOCK_MAGIC = 0x45585059

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    File file
    int today = FIRST_DAY

    def setup() {
        file = tmpDir.file("cache.bin")
    }

    def "cache day advances once per new calendar day"() {
        when:
        session { it.put("a", "1") }

        then:
        cacheDay() == 1
        calendarDay() == FIRST_DAY
        lastSweepDay() == 1

        when:
        session { it.get("a") }

        then: "the same calendar day"
        cacheDay() == 1

        when:
        today = FIRST_DAY + 1
        session { it.get("a") }
        session { it.get("a") }

        then:
        cacheDay() == 2
        calendarDay() == FIRST_DAY + 1

        when:
        today = FIRST_DAY + 40
        session { it.get("a") }

        then: "a break of many calendar days"
        cacheDay() == 3

        when:
        today = FIRST_DAY + 10
        session { it.put("a", "2") }

        then: "the calendar goes back"
        cacheDay() == 3
        calendarDay() == FIRST_DAY + 40

        when:
        today = FIRST_DAY + 41
        session { it.get("a") }

        then:
        cacheDay() == 4
        peek("a") == "2"
    }

    def "cache day advances on an open for a read"() {
        when:
        session { it.put("a", "1") }
        today++
        session { it.get("a") }

        then:
        cacheDay() == 2
    }

    def "long break costs one cache day"() {
        when:
        session { it.put("a", "1") }
        today += EXPIRY_DAYS
        session { it.put("b", "1") }
        today += 60
        session { it.get("b") }

        then:
        cacheDay() == 3
        peek("a") == "1"
    }

    def "read or overwritten entry lives on, unused entry expires"() {
        given:
        session {
            it.put("read", "r")
            it.put("overwritten", "o0")
            it.put("unused", "u")
        }
        int presentUntil = 0

        when:
        for (int day = 1; day <= 12; day++) {
            int current = day
            nextDay {
                assert it.get("read") == "r"
                it.put("overwritten", "o" + current % 10)
            }
            if (peek("unused") != null) {
                presentUntil = day
            }
        }

        then: "stamp 1 is expired by the sweep on cache day 11"
        presentUntil == 9
        peek("read") == "r"
        peek("overwritten") == "o2"
        lastSweepDay() == 13
    }

    def "guarantee holds at its boundary"() {
        given:
        session { it.get("never-written") }
        nextDay { it.put("late", "1") }
        nextDay {
            // Its stamp is touchInterval - 1 days old, so it is not touched
            assert it.get("late") == "1"
            it.put("exact", "1")
        }

        expect:
        stampOf("late") == 2
        stampOf("exact") == 3

        when:
        Map<String, Integer> lastDayPresent = [:]
        for (int day = 3; day <= 12; day++) {
            nextDay()
            for (String key : ["late", "exact"]) {
                if (peek(key) != null) {
                    lastDayPresent[key] = day
                }
            }
        }

        then:
        // late was last touched one day before the read on day 2; it lives expiryDays - touchInterval + 1 days after that read
        lastDayPresent["late"] == 2 + EXPIRY_DAYS - TOUCH_INTERVAL + 1
        // a stamp exactly expiryDays old survives a sweep
        lastDayPresent["exact"] == 11
    }

    def "entry used within expiry days minus touch interval is never expired (expiry #expiryDays days)"() {
        given:
        int touchInterval = Math.max(1, expiryDays.intdiv(4))
        def random = new Random(expiryDays)
        Map<String, Integer> lastUse = new HashMap<>()
        int days = 3 * expiryDays + 20
        int checkedPresent = 0
        int checkedExpired = 0

        when:
        for (int day = 0; day < days; day++) {
            today = FIRST_DAY + day
            int current = day
            session(expiryDays) { cache ->
                for (int i = 0; i < 10; i++) {
                    // In the second half only a third of the keys is used, so the others expire
                    String key = "key-" + random.nextInt(current < days.intdiv(2) ? 30 : 10)
                    if (random.nextInt(4) == 0) {
                        cache.put(key, value(key, current, random.nextInt(40)))
                        lastUse.put(key, current)
                    } else if (cache.get(key) != null) {
                        lastUse.put(key, current)
                    }
                }
            }
            for (Map.Entry<String, Integer> entry : lastUse.entrySet()) {
                boolean present = peek(entry.key) != null
                int age = day - entry.value
                if (age <= expiryDays - touchInterval) {
                    assert present: entry.key + " used on day " + entry.value + " is missing on day " + day
                    checkedPresent++
                }
                if (age >= expiryDays + touchInterval) {
                    assert !present: entry.key + " used on day " + entry.value + " is present on day " + day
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

    def "get with a fresh stamp writes nothing and a stale stamp costs one two byte write"() {
        given:
        String expected = value("a", 0, 20)
        session { it.put("a", expected) }

        expect:
        for (int day = 1; day <= 6; day++) {
            today++
            def cache = openCache(EXPIRY_DAYS)
            cache.get("never-written")
            def writes = recordWrites(cache)
            for (int i = 0; i < 3; i++) {
                assert cache.get("a") == expected
            }
            cache.file().beforeWrite = null
            if (day % TOUCH_INTERVAL == 0) {
                assert writes.size() == 1
                assert writes[0][1] == 2
                assert cache.stamp("a") == day + 1
            } else {
                assert writes.size() == 0
            }
            cache.close()
        }
    }

    def "in place put touches the stamp with one extra two byte write"() {
        given:
        session { it.put("a", value("a", 0, 20)) }
        for (int i = 0; i < TOUCH_INTERVAL; i++) {
            nextDay()
        }
        def cache = openCache(EXPIRY_DAYS)
        def writes = recordWrites(cache)

        when:
        cache.put("a", value("a", 1, 20))

        then:
        writes.count { it[1] == 2 } == 1
        writes.size() == 2

        when:
        writes.clear()
        cache.put("a", value("a", 2, 20))

        then:
        writes.size() == 1
        writes[0][1] != 2

        cleanup:
        cache?.close()
    }

    def "put of a new key stamps it"() {
        given:
        session { it.get("never-written") }
        for (int i = 0; i < 3; i++) {
            nextDay()
        }

        when:
        session { it.put("a", "1") }

        then:
        stampOf("a") == 4
    }

    def "expire and compact with no sweep due does no IO"() {
        given:
        session { it.put("a", "1") }
        nextDay()
        nextDay()
        today++
        def cache = openCache(EXPIRY_DAYS)
        cache.get("a")

        expect:
        !cache.expiryClock().isSweepDue()

        when:
        def writes = recordWrites(cache)
        def btreeFile = cache.file()
        btreeFile.readCalls = 0
        cache.expireAndCompact()
        cache.close()

        then:
        writes.size() == 0
        btreeFile.readCalls == 0
    }

    def "close does not sweep when a sweep is due"() {
        given:
        prepareStaleAndExpired()
        def cache = openCache(EXPIRY_DAYS)
        cache.get("never-written")

        expect:
        cache.expiryClock().isSweepDue()

        when:
        def writes = recordWrites(cache)
        def btreeFile = cache.file()
        btreeFile.readCalls = 0
        cache.close()

        then:
        writes.size() == 0
        btreeFile.readCalls == 0
        peek("old") == "o"
        lastSweepDay() == 9
    }

    def "sweep that expires few entries removes them"() {
        given:
        session {
            for (int i = 0; i < 3; i++) {
                it.put("old-" + i, value("old-" + i, 0, 10))
            }
            for (int i = 0; i < 20; i++) {
                it.put("used-" + i, value("used-" + i, 0, 10))
            }
        }
        for (int day = 0; day < EXPIRY_DAYS + 1; day++) {
            nextDay { cache ->
                for (int i = 0; i < 20; i++) {
                    cache.get("used-" + i)
                }
            }
        }
        def keyBefore = fileKey(file)

        expect:
        peek("old-0") == value("old-0", 0, 10)

        when:
        today++
        def cache = openCache(EXPIRY_DAYS)
        cache.get("never-written")

        then:
        cache.expiryClock().isSweepDue()

        when:
        cache.expireAndCompact()
        cache.close()

        then: "removed in place"
        fileKey(file) == keyBefore
        lastSweepDay() == EXPIRY_DAYS + 3
        for (int i = 0; i < 3; i++) {
            assert peek("old-" + i) == null
        }
        hasSurvivors(20)
    }

    def "sweep that expires most entries rewrites the file"() {
        given:
        session {
            for (int i = 0; i < 100; i++) {
                it.put("old-" + i, value("old-" + i, 0, i))
            }
            for (int i = 0; i < 20; i++) {
                it.put("used-" + i, value("used-" + i, 0, 10))
            }
        }
        def keyBefore = fileKey(file)
        long sizeBefore = file.length()

        when:
        for (int day = 0; day < EXPIRY_DAYS + 2; day++) {
            nextDay { cache ->
                for (int i = 0; i < 20; i++) {
                    cache.get("used-" + i)
                }
            }
        }

        then: "rewritten"
        // Windows has no file keys
        keyBefore == null || fileKey(file) != keyBefore
        !new File(file.path + ".new").exists()
        file.length() < sizeBefore
        for (int i = 0; i < 100; i++) {
            assert peek("old-" + i) == null
        }
        hasSurvivors(20)
        lastSweepDay() == cacheDay()
    }

    def "sweep that expires nothing writes only the clock"() {
        given:
        session { it.put("a", "1") }
        nextDay { it.get("a") }
        today++
        def cache = openCache(EXPIRY_DAYS)
        cache.get("a")
        def writes = recordWrites(cache)

        when:
        cache.expireAndCompact()
        cache.close()

        then:
        writes.size() == 1
        writes[0][1] == 4 + 20 + 4
        lastSweepDay() == 3
    }

    def "sweep compacts when the free space is due"() {
        given:
        session {
            for (int i = 0; i < 10; i++) {
                it.put("big-" + i, value("big-" + i, 0, 200 * 1024))
            }
            for (int i = 0; i < 10; i++) {
                it.put("used-" + i, value("used-" + i, 0, 10))
            }
        }
        long sizeBefore = file.length()

        when:
        for (int day = 0; day < EXPIRY_DAYS + 2; day++) {
            nextDay { cache ->
                for (int i = 0; i < 10; i++) {
                    cache.get("used-" + i)
                }
            }
        }

        then:
        file.length() < sizeBefore.intdiv(10)
        !new File(file.path + ".new").exists()
        for (int i = 0; i < 10; i++) {
            assert peek("big-" + i) == null
        }
        hasSurvivors(10)
        lastSweepDay() == cacheDay()
    }

    def "stamps and clock survive compaction and reopen"() {
        given:
        session { it.put("day-0", "0") }
        for (int day = 1; day <= 3; day++) {
            String key = "day-" + day
            String value = "" + day
            nextDay { it.put(key, value) }
        }
        def stampsBefore = (0..3).collect { stampOf("day-" + it) }
        def clockBefore = [calendarDay(), cacheDay(), lastSweepDay()]

        expect:
        stampsBefore == [1, 2, 3, 4]

        when:
        session { cache ->
            for (int i = 0; i < 2000; i++) {
                cache.put("new-" + i, "n")
            }
            cache.compactUnconditionally()
        }

        then:
        for (int day = 0; day <= 3; day++) {
            assert stampOf("day-" + day) == stampsBefore[day]
            assert peek("day-" + day) == "" + day
        }
        [calendarDay(), cacheDay(), lastSweepDay()] == clockBefore
    }

    def "unclean close keeps the stored clock"() {
        given:
        prepareForRecovery()
        def cache = openCache(EXPIRY_DAYS)
        cache.remove("day-0")
        def copy = tmpDir.file("copy.bin")
        Files.copy(file.toPath(), copy.toPath())
        cache.close()

        when:
        def recovered = open(copy, EXPIRY_DAYS, (short) 512, 512)

        then:
        recovered.get("day-1") == "1"
        recovered.get("day-0") == null
        recovered.expiryClock().cacheDay() == 6
        recovered.expiryClock().lastSweepDay() == 5

        cleanup:
        recovered?.close()
    }

    def "lost clock is recovered from the newest stamp"() {
        given:
        prepareForRecovery()
        byte[] content = Files.readAllBytes(file.toPath())
        int clock = clockValueOffset(content)
        content[clock] = (byte) (content[clock] ^ 1)
        Files.write(file.toPath(), content)

        when:
        session { assert it.get("day-1") == "1" }

        then:
        cacheDay() == 4
        lastSweepDay() == 4
        calendarDay() == today
        for (int day = 0; day <= 3; day++) {
            assert peek("day-" + day) == "" + day
        }

        when:
        nextDay()

        then:
        cacheDay() == 5
    }

    def "implausible clock is recovered from the newest stamp"() {
        given:
        prepareForRecovery()
        byte[] content = Files.readAllBytes(file.toPath())
        int clock = clockValueOffset(content)
        // cache day before last sweep day
        BTreeBlockImage.putInt(content, clock + 8, 2)
        Files.write(file.toPath(), content)

        when:
        session { assert it.get("day-1") == "1" }

        then:
        cacheDay() == 4
    }

    def "no touch and no sweep in read-only mode"() {
        given:
        session { it.put("a", "1") }
        for (int day = 0; day < EXPIRY_DAYS; day++) {
            nextDay { it.put("b", "1") }
        }
        byte[] before = Files.readAllBytes(file.toPath())
        today += 5
        assert file.setWritable(false)

        when:
        def cache = openCache(EXPIRY_DAYS)
        def writes = recordWrites(cache)

        then:
        cache.get("a") == "1"
        cache.get("b") == "1"

        when:
        cache.expireAndCompact()
        cache.close()
        boolean isUnchanged = Arrays.equals(Files.readAllBytes(file.toPath()), before)

        then:
        writes.size() == 0
        file.setWritable(true)
        isUnchanged

        cleanup:
        file.setWritable(true)
    }

    def "failed touch returns the value and suspends expiry until the next open"() {
        given:
        prepareStaleAndExpired()
        int attempts = 0
        def cache = openCache(EXPIRY_DAYS)
        cache.file().beforeWrite = { long pos, int length ->
            if (length == 2) {
                attempts++
                throw new IOException("disk full")
            }
        } as BTreeFile.WriteObserver

        expect:
        cache.get("a") == "a"
        cache.get("b") == "b"
        cache.get("a") == "a"

        when:
        cache.expireAndCompact()
        cache.close()

        then:
        attempts == 1
        peek("old") == "o"
        peek("a") == "a"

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
    }

    def "failed sweep is only logged and is repeated later (write #failing fails)"() {
        given:
        prepareStaleAndExpired()
        def cache = openCache(EXPIRY_DAYS)
        assert cache.get("a") == "a"
        assert cache.get("b") == "b"
        int writes = 0
        // The k-th write of the sweep fails once; close retries the writes of the interrupted operation
        cache.file().beforeWrite = { long pos, int length ->
            if (++writes == failing) {
                throw new IOException("disk full")
            }
        } as BTreeFile.WriteObserver

        when:
        cache.expireAndCompact()
        cache.close()

        then: "the fault hit the sweep"
        writes >= failing
        peek("a") == "a"
        peek("b") == "b"

        and: "not stored by the failed sweep"
        lastSweepDay() == 9

        when:
        today++
        session { it.get("a") }

        then:
        peek("old") == null
        peek("a") == "a"
        peek("b") == "b"
        lastSweepDay() == cacheDay()

        when:
        readOnly(file) { it.verify() }

        then:
        noExceptionThrown()

        where:
        failing << [1, 2, 3]
    }

    def "failed compaction after sweep is only logged"() {
        given:
        session {
            for (int i = 0; i < 10; i++) {
                it.put("big-" + i, value("big-" + i, 0, 200 * 1024))
            }
            for (int i = 0; i < 10; i++) {
                it.put("used-" + i, value("used-" + i, 0, 10))
            }
        }
        for (int day = 0; day < EXPIRY_DAYS + 1; day++) {
            nextDay { cache ->
                for (int i = 0; i < 10; i++) {
                    cache.get("used-" + i)
                }
            }
        }
        long sizeBefore = file.length()

        when:
        today++
        def cache = openCache(EXPIRY_DAYS)
        cache.get("used-0")
        cache.compactor().beforeCopyWrite = { long pos, int length -> throw new IOException("disk full") } as BTreeFile.WriteObserver
        cache.expireAndCompact()
        cache.close()

        then:
        file.length() == sizeBefore
        !new File(file.path + ".new").exists()
        for (int i = 0; i < 10; i++) {
            assert peek("big-" + i) == null
        }
        hasSurvivors(10)
        lastSweepDay() == cacheDay()

        when:
        session {}

        then:
        file.length() < sizeBefore.intdiv(10)
    }

    def "engine without expiry discards a stamped file"() {
        given:
        session {
            for (int i = 0; i < 2000; i++) {
                it.put("key-" + i, "value-" + i)
            }
        }

        when:
        def cache = new BTreePersistentIndexedCache<String, String>(file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.STRING_SERIALIZER)

        then: "rebuilt on open"
        cache.rebuilds == 1
        for (int i = 0; i < 2000; i++) {
            assert cache.get("key-" + i) == null
        }

        when:
        cache.verify()

        then:
        noExceptionThrown()

        cleanup:
        cache?.close()
    }

    def "engine without expiry never reads wrong data from a stamped file"() {
        given:
        // A small root whose entries are all unstamped: the stamped entries below it are found on use
        today = FIRST_DAY
        def plain = open(file, 0, (short) 4, 4)
        for (int i = 0; i < 50; i++) {
            plain.put("key-" + i, "value-" + i)
        }
        plain.close()
        def stamping = open(file, EXPIRY_DAYS, (short) 4, 4)
        for (int i = 50; i < 100; i++) {
            stamping.put("key-" + i, "value-" + i)
        }
        stamping.close()

        when:
        def cache = open(file, 0, (short) 4, 4)

        then:
        for (int i = 0; i < 100; i++) {
            String value = cache.get("key-" + i)
            assert value == null || value == "value-" + i
        }
        cache.rebuilds > 0

        cleanup:
        cache?.close()
    }

    def "unstamped entries count as used when expiry is turned on"() {
        given:
        def plain = open(file, 0, (short) 512, 512)
        for (int i = 0; i < 100; i++) {
            plain.put("key-" + i, "value-" + i)
        }
        plain.close()

        when:
        session { assert it.get("key-0") == "value-0" }

        then:
        cacheDay() == 1
        stampOf("key-1") == 0

        when:
        int lastPresent = 0
        for (int day = 1; day <= 12; day++) {
            nextDay()
            if (peek("key-1") != null) {
                assert peek("key-1") == "value-1"
                lastPresent = day
            }
        }

        then:
        lastPresent == 9
    }

    def "clock entry is invisible and survives sweeps"() {
        given:
        session { it.put("a", "1") }

        when:
        for (int day = 0; day < 3 * EXPIRY_DAYS; day++) {
            nextDay()
        }

        then:
        peek("a") == null
        cacheDay() == 3 * EXPIRY_DAYS + 1
        stampOf("never-written") == -1
    }

    private BTreePersistentIndexedCache<String, String> openCache(int expiryDays) {
        return open(file, expiryDays, (short) 512, 512)
    }

    private BTreePersistentIndexedCache<String, String> open(File file, int expiryDays, short maxChildren, int maxFree) {
        return new BTreePersistentIndexedCache<>(file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.STRING_SERIALIZER,
            maxChildren, maxFree, NODE_CACHE_BYTES, expiryDays, { -> today } as IntSupplier)
    }

    private void session(Closure<?> action) {
        session(EXPIRY_DAYS, action)
    }

    /**
     * A build session that ends with the cache's regular cleanup.
     */
    private void session(int expiryDays, Closure<?> action) {
        def cache = openCache(expiryDays)
        try {
            action(cache)
            cache.expireAndCompact()
        } finally {
            cache.close()
        }
    }

    private void nextDay(Closure<?> action = { it.get("never-written") }) {
        today++
        session(action)
    }

    private <T> T readOnly(File file, Closure<T> action) {
        assert file.setWritable(false)
        def cache = open(file, EXPIRY_DAYS, (short) 512, 512)
        try {
            return action(cache)
        } finally {
            cache.close()
            assert file.setWritable(true)
        }
    }

    private String peek(String key) {
        return readOnly(file) { it.get(key) }
    }

    private int stampOf(String key) {
        return readOnly(file) { it.stamp(key) }
    }

    private int cacheDay() {
        return readOnly(file) { it.expiryClock().cacheDay() }
    }

    private int calendarDay() {
        return readOnly(file) { it.expiryClock().calendarDay() }
    }

    private int lastSweepDay() {
        return readOnly(file) { it.expiryClock().lastSweepDay() }
    }

    private boolean hasSurvivors(int count) {
        readOnly(file) { cache ->
            for (int i = 0; i < count; i++) {
                assert cache.get("used-" + i) == value("used-" + i, 0, 10)
            }
            cache.verify()
        }
        return true
    }

    private void prepareForRecovery() {
        session { it.put("day-0", "0") }
        for (int day = 1; day <= 3; day++) {
            String key = "day-" + day
            String value = "" + day
            nextDay { it.put(key, value) }
        }
        nextDay()
        nextDay()
        assert cacheDay() == 6
        assert lastSweepDay() == 5
    }

    /**
     * "old" is expired on the next day, "a" and "b" have stale stamps.
     */
    private void prepareStaleAndExpired() {
        session {
            it.put("old", "o")
            it.put("a", "a")
            it.put("b", "b")
        }
        for (int day = 0; day < EXPIRY_DAYS - 1; day++) {
            nextDay {
                assert it.get("a") == "a"
                assert it.get("b") == "b"
            }
        }
        nextDay()
        nextDay()
        today++
        assert peek("old") == "o"
    }

    private static List<long[]> recordWrites(BTreePersistentIndexedCache<String, String> cache) {
        List<long[]> writes = []
        cache.file().beforeWrite = { long pos, int length -> writes.add([pos, length] as long[]) } as BTreeFile.WriteObserver
        return writes
    }

    private static String value(String key, int day, int length) {
        def builder = new StringBuilder(key).append('@').append(day).append(':')
        def random = new Random(key.hashCode() * 31L + day)
        while (builder.length() < length) {
            builder.append((char) ((int) ('a' as char) + random.nextInt(26)))
        }
        return builder.toString()
    }

    private static int clockValueOffset(byte[] content) {
        int found = -1
        for (int i = 0; i + 4 <= content.length; i++) {
            if (BTreeBlockImage.getInt(content, i) == CLOCK_MAGIC) {
                assert found == -1
                found = i
            }
        }
        assert found > 0
        return found
    }

    private static Object fileKey(File file) {
        return Files.readAttributes(file.toPath(), BasicFileAttributes).fileKey()
    }
}
