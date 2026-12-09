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

import static org.gradle.cache.internal.loghash.HashIndex.MIN_BUCKET_COUNT
import static org.gradle.cache.internal.loghash.LogHashTestSupport.TEMP_FILE
import static org.gradle.cache.internal.loghash.LogHashTestSupport.isClean
import static org.gradle.cache.internal.loghash.LogHashTestSupport.open
import static org.gradle.cache.internal.loghash.LogHashTestSupport.value

/**
 * Simulates a process kill at every point of a recorded workload: every prefix of the recorded file
 * operations, and the next write torn after 1 byte, half of it and all but its last byte.
 */
class LogHashCrashTest extends Specification {
    // Just below the growth threshold, so the workload grows the index once.
    private static final int PREPOPULATED_KEYS = (MIN_BUCKET_COUNT * 3).intdiv(4) - 30

    @CompileStatic
    private static final class Operation {
        final String description
        final String key
        final int firstEvent
        final int endEvent
        final Map<String, String> modelAfter

        Operation(String description, String key, int firstEvent, int endEvent, Map<String, String> modelAfter) {
            this.description = description
            this.key = key
            this.firstEvent = firstEvent
            this.endEvent = endEvent
            this.modelAfter = modelAfter
        }
    }

    TestLogHashFileSystem initial
    Map<String, String> initialModel
    final List<Operation> operations = []
    final Set<String> allKeys = new LinkedHashSet<>()
    List<TestLogHashFileSystem.Event> events

    def "recovers from a kill at any point, seed #seed"() {
        given:
        recordWorkload(seed)

        expect:
        events.count { it.kind == TestLogHashFileSystem.Kind.MOVE } >= 2

        when:
        def checked = checkEveryCrashPoint()

        then:
        checked > events.size()

        where:
        seed << [1L, 2L, 3L]
    }

    @CompileStatic
    private int checkEveryCrashPoint() {
        int checked = 0
        for (int prefix = 0; prefix <= events.size(); prefix++) {
            checkRecovery(prefix, 0)
            checked++
            if (prefix < events.size() && events.get(prefix).kind == TestLogHashFileSystem.Kind.WRITE) {
                int length = events.get(prefix).data.length
                Set<Integer> tears = new LinkedHashSet<>([1, (int) length.intdiv(2), length - 1])
                for (int torn : tears) {
                    if (torn > 0 && torn < length) {
                        checkRecovery(prefix, torn)
                        checked++
                    }
                }
            }
        }
        checked
    }

    @CompileStatic
    private void recordWorkload(long seed) {
        def fileSystem = new TestLogHashFileSystem()
        def cache = open(fileSystem)
        def random = new Random(seed)
        Map<String, String> model = new HashMap<>()
        Map<String, Integer> versions = new HashMap<>()
        for (int i = 0; i < PREPOPULATED_KEYS; i++) {
            String key = "key-" + i
            String value = value(key, 0, 10 + random.nextInt(300))
            cache.put(key, value)
            model.put(key, value)
            versions.put(key, 0)
            allKeys.add(key)
        }
        cache.close()
        initial = fileSystem.copy()
        initialModel = new HashMap<>(model)

        List<String> plan = []
        for (int i = 0; i < 60; i++) {
            plan.add("insert")
            plan.add("in-place")
            plan.add("remove")
        }
        for (int i = 0; i < 40; i++) {
            plan.add("outgrow")
        }
        plan.add("reopen")
        plan.add("reopen")
        plan.add("reopen")
        Collections.shuffle(plan, random)
        plan.add((int) (plan.size() * 2).intdiv(3), "compact")

        fileSystem.recording = true
        int nextKey = PREPOPULATED_KEYS
        for (String step : plan) {
            int first = fileSystem.events.size()
            String key = null
            switch (step) {
                case "insert":
                    key = "key-" + nextKey++
                    allKeys.add(key)
                    versions.put(key, 0)
                    String inserted = value(key, 0, 10 + random.nextInt(300))
                    cache.put(key, inserted)
                    model.put(key, inserted)
                    break
                case "in-place":
                case "outgrow":
                    key = randomPresentKey(model, random)
                    int version = versions.get(key) + 1
                    versions.put(key, version)
                    String current = model.get(key)
                    int padding = step == "outgrow" ? current.length() + 200 + random.nextInt(500) : random.nextInt(Math.max(1, current.length() - key.length() - 12))
                    String updated = value(key, version, padding)
                    cache.put(key, updated)
                    model.put(key, updated)
                    break
                case "remove":
                    key = randomPresentKey(model, random)
                    cache.remove(key)
                    model.remove(key)
                    break
                case "reopen":
                    cache.close()
                    cache = open(fileSystem)
                    if (cache.get("key-0") != model.get("key-0")) {
                        throw new AssertionError("key-0 after reopen: expected " + model.get("key-0") + " but was " + cache.get("key-0"))
                    }
                    break
                case "compact":
                    cache.compactUnconditionally()
                    break
                default:
                    throw new IllegalStateException(step)
            }
            operations.add(new Operation(step, key, first, fileSystem.events.size(), new HashMap<>(model)))
        }
        cache.close()
        operations.add(new Operation("final close", null, operations.last().endEvent, fileSystem.events.size(), new HashMap<>(model)))
        events = fileSystem.events
    }

    @CompileStatic
    private static String randomPresentKey(Map<String, String> model, Random random) {
        List<String> present = new ArrayList<>(model.keySet())
        Collections.sort(present)
        present.get(random.nextInt(present.size()))
    }

    @CompileStatic
    private void checkRecovery(int prefix, int tornBytes) {
        Operation inFlight = null
        Map<String, String> model = initialModel
        for (Operation operation : operations) {
            if (operation.endEvent <= prefix) {
                model = operation.modelAfter
                continue
            }
            if (operation.firstEvent < prefix || (tornBytes > 0 && operation.firstEvent == prefix)) {
                inFlight = operation
            }
            break
        }
        String inFlightKey = inFlight?.key
        String context = "crash after " + prefix + " of " + events.size() + " events" +
            (tornBytes > 0 ? " with " + tornBytes + " bytes of " + events.get(prefix) : "") +
            (inFlight != null ? " during " + inFlight.description + " of " + inFlight.key : "")

        def fileSystem = initial.replay(events, prefix, tornBytes)
        Map<String, String> expected = new HashMap<>(model)
        try {
            def cache = open(fileSystem)
            for (String key : allKeys) {
                String actual = cache.get(key)
                if (key == inFlightKey) {
                    String previous = model.get(key)
                    String next = inFlight.modelAfter.get(key)
                    if (!(actual == null || actual == previous || actual == next)) {
                        throw new AssertionError(context + ": " + key + " read " + actual)
                    }
                    if (actual == null) {
                        expected.remove(key)
                    } else {
                        expected.put(key, actual)
                    }
                } else {
                    if (actual != model.get(key)) {
                        throw new AssertionError(context + ": " + key + ": expected " + model.get(key) + " but was " + actual)
                    }
                }
            }
            if (fileSystem.exists(TEMP_FILE)) {
                throw new AssertionError(context + ": stale temp file")
            }

            List<String> keys = new ArrayList<>(allKeys)
            String extra = "extra-" + prefix
            String updated = keys.get(prefix % keys.size())
            String grown = keys.get((prefix * 7 + 3) % keys.size())
            String removed = keys.get((prefix * 13 + 5) % keys.size())
            put(cache, expected, extra, value(extra, 1, 50))
            put(cache, expected, updated, value(updated, 1000, 5))
            put(cache, expected, grown, value(grown, 1001, 900))
            cache.remove(removed)
            expected.remove(removed)
            for (String key : [extra, updated, grown, removed]) {
                if (cache.get(key) != expected.get(key)) {
                    throw new AssertionError(context + ": after recovery, " + key + ": expected " + expected.get(key) + " but was " + cache.get(key))
                }
            }
            cache.close()
            if (!isClean(fileSystem)) {
                throw new AssertionError(context + ": header is clean after close")
            }

            cache = open(fileSystem)
            for (String key : allKeys) {
                if (cache.get(key) != expected.get(key)) {
                    throw new AssertionError(context + ": after reopen, " + key + ": expected " + expected.get(key) + " but was " + cache.get(key))
                }
            }
            if (cache.get(extra) != expected.get(extra)) {
                throw new AssertionError(context + ": expected " + expected.get(extra) + " but was " + cache.get(extra))
            }
            cache.close()
        } catch (RuntimeException e) {
            throw new AssertionError(context, e)
        }
    }

    @CompileStatic
    private static void put(LogHashPersistentIndexedCache<String, String> cache, Map<String, String> model, String key, String value) {
        cache.put(key, value)
        model.put(key, value)
    }
}
