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
import org.gradle.internal.serialize.BaseSerializerFactory
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.junit.Rule
import spock.lang.Specification

import java.nio.file.Files
import java.util.function.IntSupplier

import static org.gradle.cache.internal.btree.BTreePersistentIndexedCache.NODE_CACHE_BYTES

/**
 * Random sessions over a controllable calendar, checked against a model of last uses: an entry used within the last
 * expiryDays - touchInterval cache days is present with its value, one unused for expiryDays + touchInterval days is gone,
 * and no value is ever wrong.
 */
class BTreeExpiryModelTest extends Specification {
    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    // Even sizes only: with an odd maximum, a merge can leave the parent with too few entries, in all versions
    def "small nodes match the model of last uses (seed #seed)"() {
        when:
        def checked = Sessions.run(tmpDir.file("model.bin"), seed, (short) (4 + 2 * (seed % 3)), 3 + seed % 3, seed % 2 == 0 ? 2048 : NODE_CACHE_BYTES, 1 + seed % 9, 150, 40)

        then:
        checked.present > 100
        checked.gone > 10

        where:
        seed << (0..<12)
    }

    def "production nodes match the model of last uses (seed #seed)"() {
        when:
        def checked = Sessions.run(tmpDir.file("model.bin"), seed, (short) 512, 512, seed == 101 ? 64 * 1024 : NODE_CACHE_BYTES, seed == 102 ? 30 : 6, 3000, 600)

        then:
        checked.present > 100
        checked.gone > 10

        where:
        seed << (100..<103)
    }

    static class Checked {
        int present
        int gone
    }

    /**
     * Asserts the model after every get and every session, and counts the entries checked to be present or gone.
     * Outside the specification, as Spock rewrites the assertions of a specification, which static compilation rejects.
     */
    @CompileStatic
    private static class Sessions {
        static Checked run(File file, long seed, short maxChildren, int maxFree, long nodeCacheBytes, int expiryDays, int keyCount, int opsPerSession) {
            Files.deleteIfExists(file.toPath())
            Random random = new Random(seed)
            int touchInterval = Math.max(1, (int) expiryDays.intdiv(4))
            int[] calendar = [20_000] as int[]
            int modelCalendar = Integer.MIN_VALUE
            int cacheDay = 0
            Map<String, byte[]> values = new HashMap<>()
            Map<String, Integer> lastUse = new HashMap<>()
            int sessions = 4 * expiryDays + 30
            Checked checked = new Checked()
            String context = "seed " + seed + ", expiry " + expiryDays

            for (int session = 0; session < sessions; session++) {
                int step = random.nextInt(10)
                if (step < 6) {
                    calendar[0]++
                } else if (step == 6) {
                    calendar[0] += 2 + random.nextInt(40)
                } else if (step == 7) {
                    calendar[0] -= 1 + random.nextInt(5)
                }
                if (calendar[0] > modelCalendar) {
                    cacheDay = modelCalendar == Integer.MIN_VALUE ? 1 : cacheDay + 1
                    modelCalendar = calendar[0]
                }
                int today = cacheDay
                // Only a third of the keys is used in the later sessions, so the others expire
                int activeKeys = session < (int) sessions.intdiv(2) ? keyCount : (int) keyCount.intdiv(3)

                def cache = new BTreePersistentIndexedCache<String, byte[]>(file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.BYTE_ARRAY_SERIALIZER,
                    maxChildren, maxFree, nodeCacheBytes, expiryDays, { -> calendar[0] } as IntSupplier)
                try {
                    assert cache.expiryClock().cacheDay() == cacheDay: context
                    for (int op = 0; op < opsPerSession; op++) {
                        String key = "key-" + random.nextInt(activeKeys)
                        int kind = random.nextInt(10)
                        if (kind < 3) {
                            byte[] value = new byte[random.nextInt(10) == 0 ? 2000 + random.nextInt(20_000) : random.nextInt(200)]
                            random.nextBytes(value)
                            cache.put(key, value)
                            values.put(key, value)
                            lastUse.put(key, today)
                        } else if (kind == 3) {
                            cache.remove(key)
                            values.remove(key)
                            lastUse.remove(key)
                        } else {
                            byte[] actual = cache.get(key)
                            byte[] expected = values.get(key)
                            if (actual == null) {
                                if (expected != null) {
                                    int age = today - lastUse.get(key)
                                    assert age > expiryDays - touchInterval: context + ": " + key + " used on day " + lastUse.get(key) + " is missing on day " + today
                                    values.remove(key)
                                    lastUse.remove(key)
                                }
                            } else {
                                assert expected != null: context + ": " + key + " is present but was removed or expired"
                                assert Arrays.equals(expected, actual): context + ": " + key
                                lastUse.put(key, today)
                            }
                        }
                    }
                    cache.expireAndCompact()
                    cache.verify()
                } finally {
                    cache.close()
                }
                assert cache.rebuilds == 0: context

                // Read-only, so the check neither touches nor sweeps
                assert file.setWritable(false)
                def check = new BTreePersistentIndexedCache<String, byte[]>(file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.BYTE_ARRAY_SERIALIZER,
                    maxChildren, maxFree, nodeCacheBytes, expiryDays, { -> Integer.MIN_VALUE } as IntSupplier)
                try {
                    List<String> gone = new ArrayList<>()
                    for (Map.Entry<String, byte[]> entry : values.entrySet()) {
                        int age = today - lastUse.get(entry.key)
                        byte[] actual = check.get(entry.key)
                        if (actual == null) {
                            assert age > expiryDays - touchInterval: context + ": " + entry.key + " used on day " + lastUse.get(entry.key) + " is missing on day " + today
                            gone.add(entry.key)
                            checked.gone++
                        } else {
                            assert Arrays.equals(entry.value, actual): context + ": " + entry.key
                            assert age < expiryDays + touchInterval: context + ": " + entry.key + " used on day " + lastUse.get(entry.key) + " is present on day " + today
                            if (age <= expiryDays - touchInterval) {
                                checked.present++
                            }
                        }
                    }
                    for (String key : gone) {
                        values.remove(key)
                        lastUse.remove(key)
                    }
                    check.verify()
                } finally {
                    check.close()
                    assert file.setWritable(true)
                }
            }
            return checked
        }
    }
}
