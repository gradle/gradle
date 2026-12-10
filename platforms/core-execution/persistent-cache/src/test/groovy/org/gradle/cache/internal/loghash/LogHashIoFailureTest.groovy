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
import org.gradle.cache.internal.loghash.TestLogHashFileSystem.Fault
import org.gradle.cache.internal.loghash.TestLogHashFileSystem.Kind
import spock.lang.Specification

import static org.gradle.cache.internal.loghash.FileHeader.HDR_BUCKET_COUNT
import static org.gradle.cache.internal.loghash.HashIndex.MIN_BUCKET_COUNT
import static org.gradle.cache.internal.loghash.HashIndex.dataStartFor
import static org.gradle.cache.internal.loghash.LogHashTestSupport.CACHE_FILE
import static org.gradle.cache.internal.loghash.LogHashTestSupport.TEMP_FILE
import static org.gradle.cache.internal.loghash.LogHashTestSupport.header
import static org.gradle.cache.internal.loghash.LogHashTestSupport.open
import static org.gradle.cache.internal.loghash.LogHashTestSupport.value

/**
 * Injects I/O errors into every kind of file operation and checks that they propagate from put and remove,
 * and that the cache stays consistent and usable afterwards.
 */
class LogHashIoFailureTest extends Specification {
    private static final String CACHE = CACHE_FILE.path
    private static final String TEMP = TEMP_FILE.path
    private static final int GROWTH_THRESHOLD = (MIN_BUCKET_COUNT * 3).intdiv(4)
    private static final long DATA_START = dataStartFor(MIN_BUCKET_COUNT)

    final TestLogHashFileSystem fileSystem = new TestLogHashFileSystem()
    final Map<String, String> model = [:]
    LogHashPersistentIndexedCache<String, String> cache

    private void populate(int keys) {
        cache = open(fileSystem)
        for (int i = 0; i < keys; i++) {
            put("key-" + i, value("key-" + i, 0, 20 + i % 50))
        }
    }

    private void put(String key, String value) {
        cache.put(key, value)
        model.put(key, value)
    }

    private long endOfFile() {
        fileSystem.file(CACHE_FILE).length
    }

    private static Fault failWrites(String path, long fromPosition, int bytesApplied) {
        return { Kind kind, String p, long position, int length ->
            kind == Kind.WRITE && p == path && position >= fromPosition ? bytesApplied : -1
        } as Fault
    }

    /** Fails writes to the header's state block and the index, but not to the entries. */
    private static Fault failIndexWrites(int bytesApplied) {
        return { Kind kind, String path, long position, int length ->
            kind == Kind.WRITE && path == CACHE && position >= 64 && position < DATA_START ? bytesApplied : -1
        } as Fault
    }

    private static Fault failOperation(Kind failing, String path) {
        return { Kind kind, String p, long position, int length -> kind == failing && p == path ? 0 : -1 } as Fault
    }

    private void withFault(Fault fault, Closure<?> action) {
        fileSystem.fault = fault
        try {
            action()
        } finally {
            fileSystem.fault = null
        }
    }

    /** Every key but {@code inFlightKey} has its model value; the in-flight key has its previous value, the new one or none. */
    private void checkConsistent(String inFlightKey, String newValue) {
        def actual = cache.get(inFlightKey)
        def previous = model.get(inFlightKey)
        assert actual == null || actual == previous || actual == newValue
        if (actual == null) {
            model.remove(inFlightKey)
        } else {
            model.put(inFlightKey, actual)
        }
        checkAll()
        put("after-failure", value("after-failure", 1, 10))
        put(inFlightKey, value(inFlightKey, 2, 10))
        checkAll()
        cache.close()
        assert !fileSystem.exists(TEMP_FILE)
        cache = open(fileSystem)
        checkAll()
        cache.close()
    }

    @CompileStatic
    private void checkAll() {
        for (int i = 0; i < 1000; i++) {
            checkValue("key-" + i, model.get("key-" + i))
        }
        for (Map.Entry<String, String> entry : model.entrySet()) {
            checkValue(entry.key, entry.value)
        }
    }

    @CompileStatic
    private void checkValue(String key, String expected) {
        String actual = cache.get(key)
        if (actual != expected) {
            throw new AssertionError(key + ": expected " + expected + " but was " + actual)
        }
    }

    def "a failed append of a new key"() {
        given:
        populate(100)
        def newValue = value("new", 1, 30)

        when:
        withFault(failWrites(CACHE, endOfFile(), 0)) { cache.put("new", newValue) }

        then:
        def e = thrown(UncheckedIOException)
        e.message.contains("Could not add entry 'new'")
        checkConsistent("new", newValue)
    }

    def "a partially applied append of a new key"() {
        given:
        populate(100)
        def newValue = value("new", 1, 30)

        when:
        withFault(failWrites(CACHE, endOfFile(), 25)) { cache.put("new", newValue) }

        then:
        def e = thrown(UncheckedIOException)
        e.message.contains("Could not add entry 'new'")
        checkConsistent("new", newValue)
    }

    def "a failed bucket write after the append"() {
        given:
        populate(100)
        def newValue = value("new", 1, 30)

        when:
        withFault(failIndexWrites(7)) { cache.put("new", newValue) }

        then:
        def e = thrown(UncheckedIOException)
        e.message.contains("Could not add entry 'new'")
        checkConsistent("new", newValue)
    }

    def "a failed outgrowing update"() {
        given:
        populate(100)
        def newValue = value("key-5", 1, 500)

        when:
        withFault(failWrites(CACHE, endOfFile(), 3)) { cache.put("key-5", newValue) }

        then:
        def e = thrown(UncheckedIOException)
        e.message.contains("Could not add entry 'key-5'")
        checkConsistent("key-5", newValue)
    }

    def "a failed in-place update"() {
        given:
        populate(100)
        def newValue = value("key-5", 1, 1)

        when:
        withFault(failWrites(CACHE, DATA_START, 10)) { cache.put("key-5", newValue) }

        then:
        def e = thrown(UncheckedIOException)
        e.message.contains("Could not add entry 'key-5'")
        checkConsistent("key-5", newValue)
    }

    def "a failed write of the dirty flag"() {
        given:
        populate(100)
        cache.close()
        cache = open(fileSystem)
        def newValue = value("key-5", 1, 1)

        when:
        withFault(failWrites(CACHE, 0, 0)) { cache.put("key-5", newValue) }

        then:
        def e = thrown(UncheckedIOException)
        e.message.contains("Could not add entry 'key-5'")
        checkConsistent("key-5", newValue)
    }

    def "a failed remove"() {
        given:
        populate(100)

        when:
        withFault(failIndexWrites(3)) { cache.remove("key-7") }

        then:
        def e = thrown(UncheckedIOException)
        e.message.contains("Could not remove entry 'key-7'")
        checkConsistent("key-7", null)
    }

    def "a failed growth rewrite"() {
        given:
        populate(GROWTH_THRESHOLD)
        def newValue = value("new", 1, 30)

        when:
        withFault(failWrites(TEMP, 0, 100)) { cache.put("new", newValue) }

        then:
        def e = thrown(UncheckedIOException)
        e.message.contains("Could not add entry 'new'")
        !fileSystem.exists(TEMP_FILE)
        header(fileSystem).getInt(HDR_BUCKET_COUNT) == MIN_BUCKET_COUNT

        when:
        checkConsistent("new", newValue)

        then:
        header(fileSystem).getInt(HDR_BUCKET_COUNT) == 2 * MIN_BUCKET_COUNT
    }

    def "a failed force during growth"() {
        given:
        populate(GROWTH_THRESHOLD)
        def newValue = value("new", 1, 30)

        when:
        withFault(failOperation(Kind.FORCE, TEMP)) { cache.put("new", newValue) }

        then:
        def e = thrown(UncheckedIOException)
        e.message.contains("Could not add entry 'new'")
        !fileSystem.exists(TEMP_FILE)
        checkConsistent("new", newValue)
    }

    def "a failed move during growth"() {
        given:
        populate(GROWTH_THRESHOLD)
        def newValue = value("new", 1, 30)

        when:
        withFault(failOperation(Kind.MOVE, TEMP)) { cache.put("new", newValue) }

        then:
        def e = thrown(UncheckedIOException)
        e.message.contains("Could not add entry 'new'")
        !fileSystem.exists(TEMP_FILE)

        and: "the old file was reopened"
        cache.get("key-1") == model.get("key-1")
        checkConsistent("new", newValue)
    }

    def "a failed reopen after growth"() {
        given:
        populate(GROWTH_THRESHOLD)
        def newValue = value("new", 1, 30)
        def moved = false
        def failReopen = { Kind kind, String path, long position, int length ->
            if (kind == Kind.MOVE) {
                moved = true
            }
            kind == Kind.OPEN && moved && path == CACHE ? 0 : -1
        } as Fault

        when:
        withFault(failReopen) { cache.put("new", newValue) }

        then:
        def e = thrown(UncheckedIOException)
        e.message.contains("Could not add entry 'new'")
        checkConsistent("new", newValue)
    }

    def "a failed compaction leaves the cache usable"() {
        given:
        populate(200)
        for (int i = 0; i < 200; i += 2) {
            cache.remove("key-" + i)
            model.remove("key-" + i)
        }

        when:
        for (def fault : [failWrites(TEMP, 0, 5), failOperation(Kind.FORCE, TEMP), failOperation(Kind.MOVE, TEMP)]) {
            def sizeBefore = endOfFile()
            withFault(fault) { cache.compactUnconditionally() }
            assert !fileSystem.exists(TEMP_FILE)
            assert endOfFile() == sizeBefore
            checkAll()
        }
        cache.compactUnconditionally()

        then:
        endOfFile() < DATA_START + 100 * 100
        checkConsistent("key-1", null)
    }

    def "a failed close leaves the file to be recounted"() {
        given:
        populate(100)

        when:
        withFault(failWrites(CACHE, 0, 0)) { cache.close() }

        then:
        def e = thrown(UncheckedIOException)
        e.message.contains("Could not close")

        when:
        cache = open(fileSystem)

        then:
        checkAll()

        when:
        put("new", value("new", 1, 1))
        cache.close()
        cache = open(fileSystem)

        then:
        checkAll()

        cleanup:
        cache.close()
    }

    def "a failed open"() {
        given:
        populate(10)
        cache.close()

        when:
        withFault(failOperation(Kind.OPEN, CACHE)) {
            cache = open(fileSystem)
            assert cache.get("key-1") == null
            cache.put("key-1", "x")
        }

        then:
        def putFailure = thrown(UncheckedIOException)
        putFailure.message.contains("Could not add entry 'key-1'")

        when:
        withFault(failOperation(Kind.OPEN, CACHE)) { cache.remove("key-1") }

        then:
        def removeFailure = thrown(UncheckedIOException)
        removeFailure.cause.cause instanceof IOException
        !cache.isCompactionDue()
        checkConsistent("key-1", null)
    }
}
