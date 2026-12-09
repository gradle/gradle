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
import spock.lang.Specification

import java.nio.ByteBuffer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32

import static org.gradle.cache.internal.loghash.EntryLog.ENTRY_HEADER_SIZE
import static org.gradle.cache.internal.loghash.FileHeader.FLAG_DIRTY
import static org.gradle.cache.internal.loghash.FileHeader.HDR_FLAGS
import static org.gradle.cache.internal.loghash.FileHeader.HDR_STATE_CRC
import static org.gradle.cache.internal.loghash.FileHeader.HEADER_SIZE
import static org.gradle.cache.internal.loghash.HashIndex.MIN_BUCKET_COUNT
import static org.gradle.cache.internal.loghash.HashIndex.dataStartFor
import static org.gradle.cache.internal.loghash.LogHashTestSupport.CACHE_FILE
import static org.gradle.cache.internal.loghash.LogHashTestSupport.open
import static org.gradle.cache.internal.loghash.LogHashTestSupport.value
import static org.gradle.cache.internal.loghash.ValueCodec.MAX_RETAINED_BUFFER

/**
 * Damages a valid cache file in random ways (power loss, other writers) and checks that the cache
 * never returns a value that was not put for the key, never throws, hangs or over-allocates, and keeps
 * accepting writes.
 */
class LogHashDamageTest extends Specification {
    private static final int KEYS = 2000
    private static final int PAGE = 4096

    final Map<String, Set<String>> history = [:]
    final List<byte[]> olderVersions = []

    def "survives random damage"() {
        when:
        def base = buildCache()

        then:
        base.file(CACHE_FILE).length > 3 * 1024 * 1024

        and:
        checkRandomDamage(base, 400)
    }

    def "a garbage length does not cause a large allocation"() {
        given:
        def fileSystem = new TestLogHashFileSystem()
        def cache = open(fileSystem)
        cache.put("victim", value("victim", 0, 10))
        cache.put("other", value("other", 0, 10))
        cache.close()

        // Claim a value far larger than the test heap, so allocating it would fail the test with an OutOfMemoryError.
        // The file is made large enough (sparse) for the claim to pass the range check.
        long entry = dataStartFor(MIN_BUCKET_COUNT)
        def file = fileSystem.file(CACHE_FILE)
        int claimed = 2_000_000_000
        ByteBuffer.wrap(file.bytes).putInt((int) entry + 8, claimed).putInt((int) entry + 12, claimed)
        file.length = entry + ENTRY_HEADER_SIZE + claimed + 1

        when:
        cache = open(fileSystem)

        then:
        cache.get("victim") == null
        cache.get("other") == value("other", 0, 10)

        cleanup:
        cache.close()
    }

    def "a garbage length below the retained buffer limit fails the crc check"() {
        given:
        def fileSystem = new TestLogHashFileSystem()
        def cache = open(fileSystem)
        cache.put("victim", value("victim", 0, 10))
        cache.close()

        long entry = dataStartFor(MIN_BUCKET_COUNT)
        def file = fileSystem.file(CACHE_FILE)
        int claimed = MAX_RETAINED_BUFFER - 100
        ByteBuffer.wrap(file.bytes).putInt((int) entry + 8, claimed).putInt((int) entry + 12, claimed)
        file.length = entry + ENTRY_HEADER_SIZE + claimed

        when:
        cache = open(fileSystem)

        then:
        cache.get("victim") == null

        cleanup:
        cache.close()
    }

    @CompileStatic
    private void checkRandomDamage(TestLogHashFileSystem base, int iterations) {
        ExecutorService executor = Executors.newSingleThreadExecutor()
        try {
            for (int iteration = 0; iteration < iterations; iteration++) {
                long seed = iteration
                def damaged = base.copy()
                String damage = damage(damaged, new Random(seed))
                def check = executor.submit({ checkDamagedCache(damaged, new Random(seed), "iteration " + seed + " (" + damage + ")") } as Runnable)
                check.get(30, TimeUnit.SECONDS)
            }
        } finally {
            executor.shutdownNow()
        }
    }

    @CompileStatic
    private TestLogHashFileSystem buildCache() {
        def fileSystem = new TestLogHashFileSystem()
        def cache = open(fileSystem)
        def random = new Random(12345)
        for (int i = 0; i < KEYS; i++) {
            put(cache, "key-" + i, 0, 200 + random.nextInt(1800))
        }
        cache.close()
        olderVersions.add(fileSystem.content(CACHE_FILE))
        cache = open(fileSystem)
        for (int i = 0; i < KEYS; i += 3) {
            put(cache, "key-" + i, 1, random.nextBoolean() ? 50 : 3000)
        }
        for (int i = 1; i < KEYS; i += 7) {
            cache.remove("key-" + i)
        }
        cache.close()
        fileSystem
    }

    @CompileStatic
    private void put(LogHashPersistentIndexedCache<String, String> cache, String key, int version, int padding) {
        String value = value(key, version, padding)
        cache.put(key, value)
        history.computeIfAbsent(key) { new HashSet<String>() }.add(value)
    }

    @CompileStatic
    private String damage(TestLogHashFileSystem fileSystem, Random random) {
        def description = new StringBuilder()
        int count = 1 + random.nextInt(3)
        for (int i = 0; i < count; i++) {
            byte[] bytes = fileSystem.content(CACHE_FILE)
            int kind = random.nextInt(7)
            if (kind == 0) {
                int page = random.nextInt(Math.max(1, bytes.length.intdiv(PAGE) as int))
                Arrays.fill(bytes, page * PAGE, Math.min(bytes.length, (page + 1) * PAGE), (byte) 0)
                description.append("zeroed page ").append(page)
            } else if (kind == 1) {
                int start = random.nextInt(bytes.length)
                int length = Math.min(bytes.length - start, 1 + random.nextInt(PAGE))
                byte[] garbage = new byte[length]
                random.nextBytes(garbage)
                System.arraycopy(garbage, 0, bytes, start, length)
                description.append("garbage at ").append(start).append(" len ").append(length)
            } else if (kind == 2) {
                int flips = 1 + random.nextInt(4)
                for (int f = 0; f < flips; f++) {
                    int index = random.nextInt(HEADER_SIZE)
                    bytes[index] = (byte) (bytes[index] ^ (1 << random.nextInt(8)))
                }
                description.append("flipped header bits")
            } else if (kind == 3) {
                bytes = Arrays.copyOf(bytes, random.nextInt(bytes.length))
                description.append("truncated to ").append(bytes.length)
            } else if (kind == 4) {
                def header = ByteBuffer.wrap(bytes)
                header.putInt(HDR_FLAGS, FLAG_DIRTY)
                if (random.nextBoolean()) {
                    def crc = new CRC32()
                    crc.update(bytes, HDR_FLAGS, HDR_STATE_CRC - HDR_FLAGS)
                    header.putInt(HDR_STATE_CRC, (int) crc.getValue())
                }
                description.append("dirty flag")
            } else if (kind == 5) {
                byte[] garbage = new byte[1 + random.nextInt(64 * 1024)]
                random.nextBytes(garbage)
                byte[] extended = Arrays.copyOf(bytes, bytes.length + garbage.length)
                System.arraycopy(garbage, 0, extended, bytes.length, garbage.length)
                bytes = extended
                description.append("appended garbage")
            } else {
                byte[] old = olderVersions.get(0)
                int page = random.nextInt(Math.max(1, Math.min(bytes.length, old.length).intdiv(PAGE) as int))
                System.arraycopy(old, page * PAGE, bytes, page * PAGE, Math.min(PAGE, Math.min(bytes.length, old.length) - page * PAGE))
                description.append("old page ").append(page)
            }
            description.append("; ")
            fileSystem.setContent(CACHE_FILE, bytes)
        }
        description.toString()
    }

    @CompileStatic
    private void checkDamagedCache(TestLogHashFileSystem fileSystem, Random random, String context) {
        try {
            def cache = open(fileSystem)
            for (int i = 0; i < KEYS; i++) {
                checkOnceWritten(cache, "key-" + i, context)
            }
            if (cache.get("never-written") != null) {
                throw new AssertionError(context + ": never-written read " + cache.get("never-written"))
            }

            Map<String, String> written = new HashMap<>()
            for (int i = 0; i < 50; i++) {
                String key = "key-" + random.nextInt(KEYS + 100)
                if (random.nextInt(5) == 0) {
                    cache.remove(key)
                    written.put(key, null)
                } else {
                    String value = value(key, 100 + i, random.nextInt(4000))
                    cache.put(key, value)
                    written.put(key, value)
                }
                if (cache.get(key) != written.get(key)) {
                    throw new AssertionError(context + ": " + key + ": expected " + written.get(key) + " but was " + cache.get(key))
                }
            }
            cache.compactUnconditionally()
            for (Map.Entry<String, String> entry : written.entrySet()) {
                if (cache.get(entry.key) != entry.value) {
                    throw new AssertionError(context + ": after compaction, " + entry.key + ": expected " + entry.value + " but was " + cache.get(entry.key))
                }
            }
            cache.close()

            cache = open(fileSystem)
            for (int i = 0; i < KEYS + 100; i++) {
                String key = "key-" + i
                if (written.containsKey(key)) {
                    if (cache.get(key) != written.get(key)) {
                        throw new AssertionError(context + ": after reopen, " + key + ": expected " + written.get(key) + " but was " + cache.get(key))
                    }
                } else if (i < KEYS) {
                    checkOnceWritten(cache, key, context + " after reopen")
                }
            }
            cache.close()
        } catch (RuntimeException e) {
            throw new AssertionError(context, e)
        }
    }

    @CompileStatic
    private void checkOnceWritten(LogHashPersistentIndexedCache<String, String> cache, String key, String context) {
        String actual = cache.get(key)
        if (!(actual == null || history.get(key).contains(actual))) {
            throw new AssertionError(context + ": " + key + " read " + actual)
        }
    }
}
