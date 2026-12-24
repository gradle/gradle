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

import groovy.transform.CompileStatic
import org.gradle.cache.internal.btree.TestFreeListStoreHarness.Op
import org.gradle.cache.internal.btree.TestFreeListStoreHarness.Outcome
import org.gradle.internal.serialize.BaseSerializerFactory
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.jspecify.annotations.Nullable
import org.gradle.test.fixtures.lifecycle.Rule
import spock.lang.Specification

/**
 * Randomized operations with fixed seeds, checking the raw free list after every close.
 * Raise {@link #SCALE} locally for a longer campaign.
 */
class FreeListFuzzTest extends Specification {
    private static final int SCALE = 1

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def "store level operations keep the free list consistent"() {
        given:
        def file = tmpDir.file("store.bin")
        Map<String, Integer> counts = new TreeMap<>()
        Map<String, String> firstFailures = new TreeMap<>()

        when:
        for (long seed = 0; seed < 100 * SCALE; seed++) {
            int maxEntries = 3 + (int) (seed % 6)
            List<Op> ops = TestFreeListStoreHarness.generate(seed, 400, maxEntries)
            Outcome outcome = TestFreeListStoreHarness.run(file, maxEntries, ops, null)
            counts.merge(outcome.category, 1, Integer::sum)
            if (outcome.failed() && !firstFailures.containsKey(outcome.category)) {
                firstFailures.put(outcome.category, describeShrunk(file, seed, maxEntries, ops, outcome))
            }
        }

        then:
        firstFailures.isEmpty()
    }

    def "cache level operations keep the free list consistent"() {
        given:
        Map<String, Integer> counts = new TreeMap<>()
        Map<String, String> firstFailures = new TreeMap<>()

        when:
        for (long seed = 0; seed < 30 * SCALE; seed++) {
            def file = tmpDir.file("cache-" + seed + ".bin")
            int maxFreeList = 3 + (int) (seed % 6)
            // Odd sizes fail verify() with "Too few entries" even when the free list never splits, an unrelated issue
            short maxChildren = (short) (4 + 2 * (seed % 3))
            String result = runCache(file, seed, maxChildren, maxFreeList)
            String category = result == null ? "OK" : result.substring(0, result.indexOf(':'))
            counts.merge(category, 1, Integer::sum)
            if (result != null && !firstFailures.containsKey(category)) {
                firstFailures.put(category, "seed=" + seed + " maxChildIndexEntries=" + maxChildren + " maxFreeListEntries=" + maxFreeList + ": " + result)
            }
        }

        then:
        firstFailures.isEmpty()
    }

    private static String describeShrunk(File file, long seed, int maxEntries, List<Op> ops, Outcome outcome) {
        List<Op> shrunk = TestFreeListStoreHarness.shrink(ops) { List<Op> candidate ->
            TestFreeListStoreHarness.run(file, maxEntries, candidate, null).category == outcome.category
        }
        def bytes = new ByteArrayOutputStream()
        Outcome replay = TestFreeListStoreHarness.run(file, maxEntries, shrunk, new PrintStream(bytes, true))
        return "seed=" + seed + " maxBlockEntries=" + maxEntries + " first: " + outcome +
            "\n shrunk to " + shrunk.size() + " ops: " + shrunk + "\n replay: " + replay + "\n" + bytes
    }

    /**
     * Returns null if the cache and its free list stayed consistent, and a problem prefixed with its category otherwise.
     */
    @CompileStatic
    private static @Nullable String runCache(File file, long seed, short maxChildren, int maxFreeList) {
        def random = new Random(seed)
        def serializer = BaseSerializerFactory.STRING_SERIALIZER
        Map<String, String> model = new HashMap<>()
        def cache = new BTreePersistentIndexedCache<String, String>(file, serializer, serializer, maxChildren, maxFreeList)
        int i = 0
        try {
            for (; i < 1500; i++) {
                int r = random.nextInt(100)
                String key = "key" + random.nextInt(200)
                if (r < 55) {
                    String value = value(random)
                    cache.put(key, value)
                    model.put(key, value)
                } else if (r < 95) {
                    cache.remove(key)
                    model.remove(key)
                } else {
                    cache.close()
                    String problem = checkCacheFile(file, maxFreeList)
                    if (problem != null) {
                        return problem + " (at op " + i + ")"
                    }
                    cache.reset()
                    cache.verify()
                }
            }
            cache.verify()
            for (Map.Entry<String, String> entry : model.entrySet()) {
                if (entry.value != cache.get(entry.key)) {
                    return "LOST_ENTRY: " + entry.key + " (at end)"
                }
            }
            cache.close()
            String problem = checkCacheFile(file, maxFreeList)
            return problem == null ? null : problem + " (at end)"
        } catch (Throwable t) {
            Throwable root = t
            while (root.cause != null) {
                root = root.cause
            }
            cache.close()
            return "EXCEPTION_" + root.class.simpleName + ": " + root.message + " (at op " + i + ")"
        }
    }

    @CompileStatic
    private static String value(Random random) {
        int length = random.nextInt(200)
        def builder = new StringBuilder(length)
        for (int j = 0; j < length; j++) {
            builder.append((char) ((int) ('a' as char) + random.nextInt(26)))
        }
        return builder.toString()
    }

    @CompileStatic
    private static @Nullable String checkCacheFile(File file, int maxFreeList) {
        def result = TestFreeListFileChecker.checkBTree(file, maxFreeList)
        return result.ok() ? null : result.category() + ": " + result
    }
}
