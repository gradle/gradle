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
import org.jspecify.annotations.Nullable
import org.gradle.test.fixtures.lifecycle.Rule
import spock.lang.Specification

import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Kills a workload after each write call in turn, as a killed process would stop, then reopens the file and classifies the result.
 * Raise the {@code btree.crash.scale} system property for more seeds.
 * A kill can leave a torn index, but never a block that the free list lists while something else uses it.
 */
class BTreeCrashTest extends Specification {
    private static final int SCALE = Integer.getInteger("btree.crash.scale", 1)
    private static final List<String> FREE_LIST_DAMAGE = ["OVERLAP_LIVE", "OVERLAP_FREE", "OVERLAP_FREELIST_BLOCK", "CYCLE", "BAD_NEXT", "BAD_BLOCK", "BAD_ENTRY"]

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def "small nodes survive a kill at every write (#workload)"() {
        when:
        def tally = new KillAtEveryWrite(tmpDir.file("crash.bin"), workload).run()
        println("small nodes: " + tally)

        then:
        tally.count(Outcome.HANG) == 0
        tally.count(Outcome.ERROR) == 0
        tally.cutPoints > 0
        FREE_LIST_DAMAGE.every { tally.onDisk.getOrDefault(it, 0) == 0 }
        // Torn index writes, at most 23 % with the default seeds
        tally.count(Outcome.UNDETECTED) * 4 <= tally.cutPoints

        where:
        workload << (0..<4 * SCALE).collect { int seed -> new Workload(seed, (short) ([4, 5, 8, 4][seed % 4]), 3 + seed % 3, 120, 60, 300) }
    }

    def "production nodes survive a kill at every write (#workload)"() {
        when:
        def tally = new KillAtEveryWrite(tmpDir.file("crash.bin"), workload).run()
        println("production nodes: " + tally)

        then:
        tally.count(Outcome.HANG) == 0
        tally.count(Outcome.ERROR) == 0
        tally.cutPoints > 0
        FREE_LIST_DAMAGE.every { tally.onDisk.getOrDefault(it, 0) == 0 }
        // Torn index writes, 2 of 190 with the default seed
        tally.count(Outcome.UNDETECTED) * 50 <= tally.cutPoints

        where:
        workload << (100..<100 + SCALE).collect { int seed -> new Workload(seed, (short) 512, 512, 1500, 80, 3000) }
    }

    def "a value moved into a free block is never both in use and listed free (kill before write #cut)"() {
        given:
        def file = tmpDir.file("moved.bin")
        def cache = open(file, PRODUCTION)
        cache.put("a", new byte[100])
        long freePos = firstWritePosition(cache) { cache.put("b", new byte[500]) }
        cache.remove("b")
        cache.close()

        when:
        cache = open(file, PRODUCTION)
        int[] remaining = [cut] as int[]
        long[] movedTo = [-1L] as long[]
        cache.file().beforeWrite = { long pos, int length ->
            if (movedTo[0] < 0) {
                movedTo[0] = pos
            }
            if (remaining[0]-- == 0) {
                throw new SimulatedCrash()
            }
        } as BTreeFile.WriteObserver
        boolean isKilled = false
        try {
            cache.put("a", new byte[400])
        } catch (SimulatedCrash ignored) {
            isKilled = true
        }
        abandon(cache)
        def disk = FreeListFileChecker.checkBTree(file, PRODUCTION.maxFree)
        def reopened = open(file, PRODUCTION)
        byte[] value = reopened.get("a")
        reopened.verify()
        reopened.close()

        then:
        movedTo[0] == freePos
        isKilled == cut < 4
        disk.ok()
        value.length == valueLength
        reopened.rebuilds == 0

        where:
        cut | valueLength
        0   | 100 // before the data block
        1   | 100 // before the free list stops listing the reused block
        2   | 100 // before the index
        3   | 400 // before the free list lists the old block
        4   | 400 // not killed
    }

    private static final Workload PRODUCTION = new Workload(0, (short) 512, 512, 0, 0, 0)

    private static long firstWritePosition(BTreePersistentIndexedCache<?, ?> cache, Runnable operation) {
        long[] first = [-1L] as long[]
        cache.file().beforeWrite = { long pos, int length ->
            if (first[0] < 0) {
                first[0] = pos
            }
        } as BTreeFile.WriteObserver
        operation.run()
        cache.file().beforeWrite = null
        return first[0]
    }

    enum Outcome { INTACT, REBUILT, UNDETECTED, HANG, ERROR }

    @CompileStatic
    static final class SimulatedCrash extends Error {
        SimulatedCrash() {
            super("simulated crash", null, false, false)
        }
    }

    @CompileStatic
    static final class Workload {
        final long seed
        final short maxChildren
        final int maxFree
        final int keys
        final int ops
        final int maxValueSize

        Workload(long seed, short maxChildren, int maxFree, int keys, int ops, int maxValueSize) {
            this.seed = seed
            this.maxChildren = maxChildren
            this.maxFree = maxFree
            this.keys = keys
            this.ops = ops
            this.maxValueSize = maxValueSize
        }

        @Override
        String toString() {
            return "seed=" + seed + " maxChildIndexEntries=" + maxChildren + " maxFreeListEntries=" + maxFree + " keys=" + keys + " ops=" + ops
        }
    }

    @CompileStatic
    static final class Tally {
        final Map<Outcome, Integer> outcomes = new TreeMap<>()
        final Map<String, Integer> onDisk = new TreeMap<>()
        final List<String> examples = new ArrayList<>()
        final Map<String, Integer> problems = new TreeMap<>()
        final List<String> cycles = new ArrayList<>()
        int cutPoints

        void add(Outcome outcome, String diskCategory, String detail) {
            cutPoints++
            outcomes.merge(outcome, 1, Integer::sum)
            onDisk.merge(diskCategory, 1, Integer::sum)
            if ((outcome == Outcome.UNDETECTED || outcome == Outcome.HANG || outcome == Outcome.ERROR) && examples.size() < 5) {
                examples.add(detail)
            }
            if (outcome == Outcome.UNDETECTED) {
                String inFlight = detail.replaceAll(".*inFlight=(\\w+).*", '$1')
                String problem = detail.replaceAll(".*disk=[A-Z_]+: ", "").replaceAll(":.*", "").replaceAll("[0-9]+", "N")
                problems.merge(inFlight + " | " + problem.substring(0, Math.min(60, problem.length())), 1, Integer::sum)
            }
            if (diskCategory == "CYCLE") {
                cycles.add(detail.replaceAll(" disk=.*", ""))
            }
        }

        int count(Outcome outcome) {
            return outcomes.getOrDefault(outcome, 0)
        }

        @Override
        String toString() {
            return "cutPoints=" + cutPoints + " outcomes=" + outcomes + " onDisk=" + onDisk + " problems=" + problems + " cycles=" + cycles + (examples.isEmpty() ? "" : " examples=" + examples)
        }
    }

    /**
     * Counts the writes of the workload, then for each cut point replays it on the base file until that write and classifies what a reopen finds.
     */
    @CompileStatic
    private static final class KillAtEveryWrite {
        private final File file
        private final Workload workload

        KillAtEveryWrite(File file, Workload workload) {
            this.file = file
            this.workload = workload
        }

        Tally run() {
            assert !file.exists() || file.delete()
            Random random = new Random(workload.seed)
            Map<String, byte[]> baseModel = new HashMap<>()
            def setup = open(file, workload)
            for (int i = 0; i < workload.keys; i++) {
                put(setup, baseModel, "key" + i, value(random, workload))
            }
            for (int i = 0; i < workload.keys; i++) {
                if (random.nextInt(3) == 0) {
                    setup.remove("key" + i)
                    baseModel.remove("key" + i)
                }
            }
            setup.close()
            byte[] base = readAll(file)
            List<Op> ops = generate(random, workload, baseModel.keySet())

            int[] writes = [0] as int[]
            restore(file, base)
            def counting = open(file, workload)
            counting.file().beforeWrite = { long pos, int length -> writes[0]++ } as BTreeFile.WriteObserver
            Map<String, byte[]> model = new HashMap<>(baseModel)
            for (Op op : ops) {
                op.apply(counting, model)
            }
            counting.file().beforeWrite = null
            counting.close()

            Tally tally = new Tally()
            for (int cut = 0; cut < writes[0]; cut++) {
                restore(file, base)
                model = new HashMap<>(baseModel)
                def cache = open(file, workload)
                int[] remaining = [cut] as int[]
                cache.file().beforeWrite = { long pos, int length ->
                    if (remaining[0]-- == 0) {
                        throw new SimulatedCrash()
                    }
                } as BTreeFile.WriteObserver
                Op inFlight = null
                try {
                    for (Op op : ops) {
                        inFlight = op
                        op.apply(cache, model)
                    }
                    inFlight = null
                } catch (SimulatedCrash ignored) {
                    // The process is gone: nothing more is written
                }
                abandon(cache)
                String diskCategory = FreeListFileChecker.checkBTree(file, workload.maxFree).category()
                classify(tally, model, inFlight, cut, diskCategory)
            }
            return tally
        }

        private void classify(Tally tally, Map<String, byte[]> model, @Nullable Op inFlight, int cut, String diskCategory) {
            String context = workload.toString() + " cut=" + cut + " inFlight=" + inFlight + " disk=" + diskCategory
            ExecutorService executor = Executors.newSingleThreadExecutor { Runnable r ->
                Thread thread = new Thread(r, "crash-check")
                thread.setDaemon(true)
                thread
            }
            try {
                Future<String> result = executor.submit({ check(model, inFlight) } as Callable<String>)
                String problem = result.get(30, TimeUnit.SECONDS)
                if (problem.startsWith("REBUILT")) {
                    tally.add(Outcome.REBUILT, diskCategory, context)
                } else if (problem.isEmpty()) {
                    tally.add(Outcome.INTACT, diskCategory, context)
                } else {
                    tally.add(Outcome.UNDETECTED, diskCategory, context + ": " + problem)
                }
            } catch (TimeoutException ignored) {
                tally.add(Outcome.HANG, diskCategory, context)
            } catch (Exception e) {
                tally.add(Outcome.ERROR, diskCategory, context + ": " + e.cause)
            } finally {
                executor.shutdownNow()
            }
        }

        /**
         * Returns "" if every acknowledged entry is intact and the cache keeps working, "REBUILT" if damage was detected and the
         * cache rebuilt, and a description otherwise.
         */
        private String check(Map<String, byte[]> acknowledged, @Nullable Op inFlight) {
            // Windows cannot delete a file that is still open
            List<BTreePersistentIndexedCache<String, byte[]>> opened = new ArrayList<>()
            try {
                return check(acknowledged, inFlight, opened)
            } finally {
                for (def cache : opened) {
                    abandon(cache)
                }
            }
        }

        private String check(Map<String, byte[]> acknowledged, @Nullable Op inFlight, List<BTreePersistentIndexedCache<String, byte[]>> opened) {
            Map<String, byte[]> model = new HashMap<>(acknowledged)
            def cache = open(file, workload)
            opened.add(cache)
            Set<String> keys = new HashSet<>(model.keySet())
            if (inFlight != null) {
                keys.add(inFlight.key)
            }
            for (String key : keys) {
                byte[] actual = cache.get(key)
                if (cache.rebuilds > 0) {
                    break
                }
                byte[] expected = model.get(key)
                if (inFlight != null && key == inFlight.key) {
                    if (!Arrays.equals(actual, expected) && !Arrays.equals(actual, inFlight.value)) {
                        return "in-flight key " + key + " has neither the old nor the new value"
                    }
                    if (actual == null) {
                        model.remove(key)
                    } else {
                        model.put(key, actual)
                    }
                } else if (!Arrays.equals(actual, expected)) {
                    return "get " + key + " returned " + describe(actual) + " instead of " + describe(expected)
                }
            }
            if (cache.rebuilds == 0) {
                try {
                    cache.verify()
                } catch (RuntimeException e) {
                    return "verify failed without a corruption signal: " + rootCause(e)
                }
            } else {
                model.clear()
            }
            Random random = new Random(workload.seed * 31 + 7)
            for (Op op : generate(random, workload, model.keySet())) {
                int before = cache.rebuilds
                byte[] actual = op.kind == Kind.GET ? cache.get(op.key) : null
                if (op.kind != Kind.GET) {
                    op.apply(cache, model)
                }
                if (cache.rebuilds != before) {
                    model.clear()
                    if (op.kind == Kind.PUT) {
                        model.put(op.key, op.value)
                    }
                } else if (op.kind == Kind.GET && !Arrays.equals(actual, model.get(op.key))) {
                    return "after reopen, get " + op.key + " returned " + describe(actual) + " instead of " + describe(model.get(op.key))
                }
            }
            int rebuildsBeforeVerify = cache.rebuilds
            try {
                cache.verify()
            } catch (RuntimeException e) {
                return "verify failed after further operations: " + rootCause(e)
            }
            boolean isRebuilt = rebuildsBeforeVerify > 0
            cache.close()
            FreeListFileChecker.Result after = FreeListFileChecker.checkBTree(file, workload.maxFree)
            if (!after.ok()) {
                return "free list damaged after further operations: " + after
            }
            cache = open(file, workload)
            opened.add(cache)
            for (Map.Entry<String, byte[]> entry : model.entrySet()) {
                if (!Arrays.equals(cache.get(entry.key), entry.value)) {
                    return "after second reopen, get " + entry.key + " is wrong"
                }
            }
            cache.close()
            return isRebuilt ? "REBUILT" : ""
        }
    }

    @CompileStatic
    private static String describe(@Nullable byte[] value) {
        return value == null ? "null" : value.length + " bytes"
    }

    enum Kind { PUT, REMOVE, GET }

    @CompileStatic
    static final class Op {
        final Kind kind
        final String key
        final @Nullable byte[] value

        Op(Kind kind, String key, @Nullable byte[] value) {
            this.kind = kind
            this.key = key
            this.value = value
        }

        void apply(BTreePersistentIndexedCache<String, byte[]> cache, Map<String, byte[]> model) {
            switch (kind) {
                case Kind.PUT:
                    put(cache, model, key, value)
                    break
                case Kind.REMOVE:
                    cache.remove(key)
                    model.remove(key)
                    break
                default:
                    cache.get(key)
            }
        }

        @Override
        String toString() {
            return kind.toString() + " " + key + (value == null ? "" : " (" + value.length + " bytes)")
        }
    }

    @CompileStatic
    static List<Op> generate(Random random, Workload workload, Set<String> existingKeys) {
        List<String> live = new ArrayList<>(existingKeys)
        Collections.sort(live)
        List<Op> ops = new ArrayList<>()
        int next = 0
        for (int i = 0; i < workload.ops; i++) {
            int choice = random.nextInt(10)
            if (choice < 4 || live.isEmpty()) {
                String key = "new" + workload.seed + "-" + next++
                live.add(key)
                ops.add(new Op(Kind.PUT, key, value(random, workload)))
            } else if (choice < 7) {
                ops.add(new Op(Kind.PUT, live.get(random.nextInt(live.size())), value(random, workload)))
            } else if (choice < 9) {
                ops.add(new Op(Kind.REMOVE, live.remove(random.nextInt(live.size())), null))
            } else {
                ops.add(new Op(Kind.GET, live.get(random.nextInt(live.size())), null))
            }
        }
        return ops
    }

    @CompileStatic
    private static byte[] value(Random random, Workload workload) {
        byte[] value = new byte[random.nextInt(workload.maxValueSize + 1)]
        random.nextBytes(value)
        return value
    }

    @CompileStatic
    private static void put(BTreePersistentIndexedCache<String, byte[]> cache, Map<String, byte[]> model, String key, @Nullable byte[] value) {
        cache.put(key, value)
        model.put(key, value)
    }

    @CompileStatic
    static BTreePersistentIndexedCache<String, byte[]> open(File file, Workload workload) {
        return new BTreePersistentIndexedCache<String, byte[]>(file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.BYTE_ARRAY_SERIALIZER, workload.maxChildren, workload.maxFree)
    }

    @CompileStatic
    static void abandon(BTreePersistentIndexedCache<?, ?> cache) {
        cache.file().beforeWrite = null
        cache.file().abandon()
    }

    @CompileStatic
    static void restore(File file, byte[] bytes) {
        Files.write(file.toPath(), bytes)
    }

    @CompileStatic
    static byte[] readAll(File file) {
        return Files.readAllBytes(file.toPath())
    }

    @CompileStatic
    static Throwable rootCause(Throwable t) {
        Throwable root = t
        while (root.cause != null && root.cause != root) {
            root = root.cause
        }
        return root
    }
}
