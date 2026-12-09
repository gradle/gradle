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

import spock.lang.Specification

import java.nio.ByteBuffer

import static org.gradle.cache.internal.loghash.FileHeader.FLAG_DIRTY
import static org.gradle.cache.internal.loghash.FileHeader.HDR_FLAGS
import static org.gradle.cache.internal.loghash.LogHashTestSupport.CACHE_FILE
import static org.gradle.cache.internal.loghash.LogHashTestSupport.TEMP_FILE
import static org.gradle.cache.internal.loghash.LogHashTestSupport.open
import static org.gradle.cache.internal.loghash.LogHashTestSupport.value

/**
 * A cache file that cannot be opened for writing is served read-only and never written, whatever its state.
 */
class LogHashReadOnlyTest extends Specification {
    final TestLogHashFileSystem fileSystem = new TestLogHashFileSystem()

    private void populate() {
        def cache = open(fileSystem)
        for (int i = 0; i < 100; i++) {
            cache.put("key-" + i, value("key-" + i, 0, i))
        }
        cache.close()
    }

    private LogHashPersistentIndexedCache<String, String> openReadOnly() {
        fileSystem.readOnlyPaths.add(CACHE_FILE.path)
        fileSystem.readOnlyPaths.add(TEMP_FILE.path)
        fileSystem.recording = true
        open(fileSystem)
    }

    private void exerciseWithoutWriting(LogHashPersistentIndexedCache<String, String> cache, boolean valid) {
        def before = fileSystem.content(CACHE_FILE)
        for (int i = 0; i < 100; i++) {
            assert cache.get("key-" + i) == (valid ? value("key-" + i, 0, i) : null)
        }
        assert cache.get("missing") == null
        assert !cache.isCompactionDue()
        cache.compactUnconditionally()
        cache.remove("missing")
        assertFails { cache.put("key-1", "new") }
        if (valid) {
            assertFails { cache.remove("key-1") }
        }
        cache.close()
        assert fileSystem.events.findAll { fileSystem.isMutating(it) } == []
        assert fileSystem.content(CACHE_FILE) == before
    }

    private static void assertFails(Closure<?> action) {
        try {
            action()
        } catch (UncheckedIOException ignored) {
            return
        }
        throw new AssertionError("expected an UncheckedIOException")
    }

    def "serves a clean file"() {
        given:
        populate()

        expect:
        exerciseWithoutWriting(openReadOnly(), true)
    }

    def "serves a file that was not closed without cleaning up"() {
        given:
        populate()
        def content = fileSystem.content(CACHE_FILE)
        ByteBuffer.wrap(content).putInt(HDR_FLAGS, FLAG_DIRTY)
        fileSystem.setContent(CACHE_FILE, content)
        fileSystem.setContent(TEMP_FILE, [1, 2, 3] as byte[])

        expect:
        exerciseWithoutWriting(openReadOnly(), true)
        fileSystem.exists(TEMP_FILE)
    }

    def "treats an invalid file as empty"() {
        given:
        populate()
        def content = fileSystem.content(CACHE_FILE)
        content[5] ^= 1
        fileSystem.setContent(CACHE_FILE, content)

        expect:
        exerciseWithoutWriting(openReadOnly(), false)
    }

    def "treats a garbage file as empty"() {
        given:
        fileSystem.setContent(CACHE_FILE, "not a cache".bytes)

        expect:
        exerciseWithoutWriting(openReadOnly(), false)
    }

    def "treats an empty file as empty"() {
        given:
        fileSystem.setContent(CACHE_FILE, new byte[0])

        expect:
        exerciseWithoutWriting(openReadOnly(), false)
    }

    def "treats a truncated file as empty"() {
        given:
        populate()
        fileSystem.setContent(CACHE_FILE, Arrays.copyOf(fileSystem.content(CACHE_FILE), 1000))

        expect:
        exerciseWithoutWriting(openReadOnly(), false)
    }
}
