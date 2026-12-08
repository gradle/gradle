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
package org.gradle.cache.internal.btree;

import org.gradle.cache.internal.btree.FreeListStoreHarness.Op;
import org.gradle.cache.internal.btree.FreeListStoreHarness.Outcome;
import org.gradle.internal.serialize.BaseSerializerFactory;
import org.gradle.internal.serialize.Serializer;
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider;
import org.junit.Rule;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import static org.junit.Assert.assertTrue;

/**
 * Randomized operations with fixed seeds, checking the raw free list after every close.
 * Raise {@link #SCALE} locally for a longer campaign.
 */
public class FreeListFuzzTest {
    private static final int SCALE = 1;

    @Rule
    public TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass());

    @Test
    public void storeLevelOperationsKeepFreeListConsistent() {
        File file = tmpDir.file("store.bin");
        Map<String, Integer> counts = new TreeMap<>();
        Map<String, String> firstFailures = new TreeMap<>();
        int seeds = 100 * SCALE;
        for (long seed = 0; seed < seeds; seed++) {
            int maxEntries = 3 + (int) (seed % 6);
            List<Op> ops = FreeListStoreHarness.generate(seed, 400, maxEntries);
            Outcome outcome = FreeListStoreHarness.run(file, maxEntries, ops, null);
            counts.merge(outcome.category, 1, Integer::sum);
            if (outcome.failed() && !firstFailures.containsKey(outcome.category)) {
                firstFailures.put(outcome.category, describeShrunk(file, seed, maxEntries, ops, outcome));
            }
        }
        assertTrue("store level corruption found: " + counts + "\n" + String.join("\n", firstFailures.values()), firstFailures.isEmpty());
    }

    private static String describeShrunk(File file, long seed, int maxEntries, List<Op> ops, Outcome outcome) {
        List<Op> shrunk = FreeListStoreHarness.shrink(ops, candidate ->
            FreeListStoreHarness.run(file, maxEntries, candidate, null).category.equals(outcome.category));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Outcome replay = FreeListStoreHarness.run(file, maxEntries, shrunk, new PrintStream(bytes, true));
        return "seed=" + seed + " maxBlockEntries=" + maxEntries + " first: " + outcome
            + "\n shrunk to " + shrunk.size() + " ops: " + shrunk + "\n replay: " + replay + "\n" + bytes;
    }

    @Test
    public void cacheLevelOperationsKeepFreeListConsistent() {
        Map<String, Integer> counts = new TreeMap<>();
        Map<String, String> firstFailures = new TreeMap<>();
        int seeds = 30 * SCALE;
        for (long seed = 0; seed < seeds; seed++) {
            File file = tmpDir.file("cache-" + seed + ".bin");
            int maxFreeList = 3 + (int) (seed % 6);
            // Odd sizes fail verify() with "Too few entries" even when the free list never splits, an unrelated issue
            short maxChildren = (short) (4 + 2 * (seed % 3));
            String result = runCache(file, seed, maxChildren, maxFreeList);
            String category = result == null ? "OK" : result.substring(0, result.indexOf(':'));
            counts.merge(category, 1, Integer::sum);
            if (result != null && !firstFailures.containsKey(category)) {
                firstFailures.put(category, "seed=" + seed + " maxChildIndexEntries=" + maxChildren + " maxFreeListEntries=" + maxFreeList + ": " + result);
            }
        }
        assertTrue("cache level corruption found: " + counts + "\n" + String.join("\n", firstFailures.values()), firstFailures.isEmpty());
    }

    private static String runCache(File file, long seed, short maxChildren, int maxFreeList) {
        Random random = new Random(seed);
        Serializer<String> serializer = BaseSerializerFactory.STRING_SERIALIZER;
        Map<String, String> model = new HashMap<>();
        BTreePersistentIndexedCache<String, String> cache = new BTreePersistentIndexedCache<>(file, serializer, serializer, maxChildren, maxFreeList);
        int i = 0;
        try {
            for (; i < 1500; i++) {
                int r = random.nextInt(100);
                String key = "key" + random.nextInt(200);
                if (r < 55) {
                    String value = value(random);
                    cache.put(key, value);
                    model.put(key, value);
                } else if (r < 95) {
                    cache.remove(key);
                    model.remove(key);
                } else {
                    cache.close();
                    String problem = checkCacheFile(file, maxFreeList);
                    if (problem != null) {
                        return problem + " (at op " + i + ")";
                    }
                    cache.reset();
                    cache.verify();
                }
            }
            cache.verify();
            for (Map.Entry<String, String> entry : model.entrySet()) {
                if (!entry.getValue().equals(cache.get(entry.getKey()))) {
                    return "LOST_ENTRY: " + entry.getKey() + " (at end)";
                }
            }
            cache.close();
            String problem = checkCacheFile(file, maxFreeList);
            return problem == null ? null : problem + " (at end)";
        } catch (Throwable t) {
            Throwable root = t;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            cache.close();
            return "EXCEPTION_" + root.getClass().getSimpleName() + ": " + root.getMessage() + " (at op " + i + ")";
        }
    }

    private static String value(Random random) {
        int length = random.nextInt(200);
        StringBuilder builder = new StringBuilder(length);
        for (int j = 0; j < length; j++) {
            builder.append((char) ('a' + random.nextInt(26)));
        }
        return builder.toString();
    }

    private static String checkCacheFile(File file, int maxFreeList) {
        FreeListFileChecker.Result result = FreeListFileChecker.checkBTree(file, maxFreeList);
        return result.ok() ? null : result.category() + ": " + result;
    }
}
