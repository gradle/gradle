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
import org.gradle.internal.serialize.Serializer
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.jspecify.annotations.Nullable
import org.junit.Rule
import spock.lang.Specification

import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.function.IntSupplier

import static org.gradle.cache.internal.btree.BTreePersistentIndexedCache.NODE_CACHE_BYTES

/**
 * Runs random operation sequences against the reference implementation (the code before the rewrite, kept in test sources)
 * and the production implementation, and requires the same results and byte-identical files after every operation.
 * Raise the {@code btree.differential.scale} system property for a longer campaign.
 */
class BTreeDifferentialTest extends Specification {
    private static final int SCALE = Integer.getInteger("btree.differential.scale", 1)
    private static final Serializer<String> KEYS = BaseSerializerFactory.STRING_SERIALIZER
    private static final Serializer<byte[]> VALUES = BaseSerializerFactory.BYTE_ARRAY_SERIALIZER
    private static final List<Short> SMALL_NODE_SIZES = [4, 5, 6, 7, 8, 11, 16].collect { it as short }

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def "small nodes match the reference (#config)"() {
        when:
        int compared = runDifferential(config)

        then:
        compared > config.keys + config.ops

        where:
        config << (0..<24 * SCALE).collect { int seed ->
            new Config(seed, SMALL_NODE_SIZES[seed % 7], 3 + seed % 6, 400 + 50 * (seed % 5), 2500, 1)
        }
    }

    def "production nodes match the reference (#config)"() {
        when:
        int compared = runDifferential(config)

        then:
        compared > config.keys + config.ops

        where:
        // Over 512 keys, so the root splits and the tree has two levels
        config << (100..<100 + 3 * SCALE).collect { int seed -> new Config(seed, (short) 512, 512, 2500, 5000, 0) }
    }

    def "small nodes match the reference while evicting (#config)"() {
        when:
        int compared = runDifferential(config)

        then:
        compared > config.keys + config.ops

        where:
        config << (400..<400 + 21 * SCALE).collect { int seed ->
            short maxChildren = SMALL_NODE_SIZES[seed % 7]
            int keys = 400 + 50 * (seed % 5)
            new Config(seed, maxChildren, 3 + seed % 6, keys, 2500, 1, evictingBudget(seed.intdiv(7) % 3, maxChildren, keys))
        }
    }

    def "production nodes match the reference while evicting (#config)"() {
        when:
        int compared = runDifferential(config)

        then:
        compared > config.keys + config.ops

        where:
        config << (500..<500 + 3 * SCALE).collect { int seed ->
            new Config(seed, (short) 512, 512, 2500, 5000, 0, evictingBudget(seed % 3, (short) 512, 2500))
        }
    }

    def "compacted files match the reference (#config)"() {
        when:
        int compared = runDifferential(config)

        then:
        compared > config.keys + config.ops

        where:
        config << (600..<600 + 14 * SCALE).collect { int seed ->
            new Config(seed, SMALL_NODE_SIZES[seed % 7], 3 + seed % 6, 400, 1500, seed % 2 == 0 ? 0 : 10).compactingAfterFill()
        } + (700..<700 + 2 * SCALE).collect { int seed ->
            new Config(seed, (short) 512, 512, 2500, 3000, 0).compactingAfterFill()
        }
    }

    def "large values match the reference (#config)"() {
        when:
        int compared = runDifferential(config)

        then:
        compared > config.keys + config.ops

        where:
        config << (200..<200 + 4 * SCALE).collect { int seed ->
            new Config(seed, (short) 4, 3 + seed % 3, 60, 600, 25)
        } + [new Config(300, (short) 512, 512, 80, 600, 25)]
    }

    private int runDifferential(Config config) {
        return new Differential(config, tmpDir.file("ref-" + config.seed + ".bin"), tmpDir.file("new-" + config.seed + ".bin")).run()
    }

    /**
     * Budget 0 evicts every clean node after each operation; the others keep about 2 nodes or about a quarter of the tree.
     */
    static long evictingBudget(int kind, short maxChildren, int keys) {
        long nodeBytes = BTreeIndexNode.imageSizeForLoad(maxChildren) + 96
        long nodesInTree = Math.max(1, keys.intdiv(Math.max(1, (maxChildren * 2).intdiv(3))))
        switch (kind) {
            case 0:
                return 0
            case 1:
                return 2 * nodeBytes
            default:
                return Math.max(1, nodesInTree.intdiv(4)) * nodeBytes
        }
    }

    @CompileStatic
    static final class Config {
        final long seed
        final short maxChildren
        final int maxFree
        final int keys
        final int ops
        final int largeValuePercent
        final long nodeCacheBytes
        boolean compactAfterFill

        Config(long seed, short maxChildren, int maxFree, int keys, int ops, int largeValuePercent, long nodeCacheBytes = NODE_CACHE_BYTES) {
            this.seed = seed
            this.maxChildren = maxChildren
            this.maxFree = maxFree
            this.keys = keys
            this.ops = ops
            this.largeValuePercent = largeValuePercent
            this.nodeCacheBytes = nodeCacheBytes
        }

        Config compactingAfterFill() {
            compactAfterFill = true
            return this
        }

        @Override
        String toString() {
            return "seed=" + seed + " maxChildIndexEntries=" + maxChildren + " maxFreeListEntries=" + maxFree + " keys=" + keys + " ops=" + ops + " large%=" + largeValuePercent + " nodeCacheBytes=" + nodeCacheBytes +
                (compactAfterFill ? " compacted" : "")
        }
    }

    /**
     * Applies each operation to both implementations, asserts the same outcome and byte-identical files, and returns the number of file comparisons.
     * Outside the specification, as Spock rewrites the assertions of a specification, which static compilation rejects.
     */
    @CompileStatic
    private static final class Differential {
        private final Config config
        private final List<String> trace = new ArrayList<>()
        private File referenceFile
        private File candidateFile
        private Engine reference
        private Engine candidate
        private int compared

        Differential(Config config, File referenceFile, File candidateFile) {
            this.config = config
            this.referenceFile = referenceFile
            this.candidateFile = candidateFile
            openBoth()
        }

        private void openBoth() {
            reference = BTreeDifferentialTest.reference(referenceFile, config.maxChildren, config.maxFree)
            candidate = BTreeDifferentialTest.candidate(candidateFile, config.maxChildren, config.maxFree, VALUES, config.nodeCacheBytes)
        }

        int run() {
            Random random = new Random(config.seed)
            Map<String, byte[]> model = new HashMap<>()
            try {
                for (int i = 0; i < config.keys; i++) {
                    String key = "key" + random.nextInt(config.keys * 2)
                    byte[] value = value(random, config)
                    step("put " + key + " " + value.length) { Engine e -> e.put(key, value) }
                    model.put(key, value)
                }
                if (config.compactAfterFill) {
                    for (String key : new ArrayList<>(model.keySet())) {
                        if (random.nextBoolean()) {
                            step("remove " + key) { Engine e -> e.remove(key) }
                            model.remove(key)
                        }
                    }
                    trace.add("compact")
                    compactCandidateForBoth()
                    compareFiles()
                    step("verify") { Engine e -> e.verify() }
                }
                for (int i = 0; i < config.ops; i++) {
                    int r = random.nextInt(1000)
                    String key = "key" + random.nextInt(config.keys * 2)
                    if (r < 250) {
                        byte[] value = value(random, config)
                        step("put " + key + " " + value.length) { Engine e -> e.put(key, value) }
                        model.put(key, value)
                    } else if (r < 450) {
                        byte[] old = model.get(key)
                        int length = old == null ? 10 : resized(random, old.length)
                        byte[] value = bytes(random, length)
                        step("overwrite " + key + " " + length) { Engine e -> e.put(key, value) }
                        model.put(key, value)
                    } else if (r < 600) {
                        step("remove " + key) { Engine e -> e.remove(key) }
                        model.remove(key)
                    } else if (r < 985) {
                        byte[] expected = model.get(key)
                        step("get " + key) { Engine e ->
                            byte[] actual = e.get(key)
                            assert Arrays.equals(expected, actual): trace.toString()
                            return actual
                        }
                    } else if (r < 990) {
                        trace.add("reopen (swapped)")
                        reopenSwapped()
                        compareFiles()
                    } else if (r < 994) {
                        step("reset") { Engine e -> e.reset() }
                    } else if (r < 997) {
                        step("verify") { Engine e -> e.verify() }
                    } else if (r < 998) {
                        step("clear") { Engine e -> e.clear() }
                        model.clear()
                    } else {
                        step("close") { Engine e -> e.close() }
                        reopenSwapped()
                        compareFiles()
                    }
                }
                for (Map.Entry<String, byte[]> entry : model.entrySet()) {
                    step("final get " + entry.key) { Engine e ->
                        byte[] actual = e.get(entry.key)
                        assert Arrays.equals(entry.value, actual): config.toString() + " " + entry.key
                        return actual
                    }
                }
            } finally {
                closeBoth()
            }
            compareFiles()
            return compared
        }

        private void step(String op, Closure<?> action) {
            trace.add(op)
            if (trace.size() > 40) {
                trace.remove(0)
            }
            Outcome referenceOutcome = Outcome.of(reference, action)
            Outcome candidateOutcome = Outcome.of(candidate, action)
            assert referenceOutcome.isSameAs(candidateOutcome): config.toString() + ": different outcome for " + op + "\n reference: " + referenceOutcome + "\n candidate: " + candidateOutcome + "\n last ops: " + trace
            // Nodes of odd size can be left with too few entries, which verify() reports in both implementations
            assert referenceOutcome.failure == null || op == "verify": config.toString() + ": both implementations failed on a valid file at " + op + ": " + referenceOutcome + "\n last ops: " + trace
            compareFiles()
        }

        private void compareFiles() {
            compared++
            byte[] referenceBytes = readAll(referenceFile)
            byte[] candidateBytes = readAll(candidateFile)
            if (!Arrays.equals(referenceBytes, candidateBytes)) {
                int at = 0
                while (at < Math.min(referenceBytes.length, candidateBytes.length) && referenceBytes[at] == candidateBytes[at]) {
                    at++
                }
                throw new AssertionError((Object) (config.toString() + ": files differ after " + trace.get(trace.size() - 1) + ": lengths " + referenceBytes.length + " vs " + candidateBytes.length +
                    ", first difference at " + at + "\n last ops: " + trace))
            }
        }

        /**
         * Each implementation continues on the file the other one wrote.
         */
        private void reopenSwapped() {
            closeBoth()
            File file = referenceFile
            referenceFile = candidateFile
            candidateFile = file
            openBoth()
        }

        /**
         * The candidate compacts its file, and both implementations continue on copies of the compacted file.
         */
        private void compactCandidateForBoth() {
            closeBoth()
            def cache = new BTreePersistentIndexedCache<String, byte[]>(candidateFile, KEYS, VALUES, config.maxChildren, config.maxFree, config.nodeCacheBytes)
            try {
                cache.compactUnconditionally()
            } finally {
                cache.close()
            }
            Files.copy(candidateFile.toPath(), referenceFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            openBoth()
        }

        private void closeBoth() {
            reference.close()
            candidate.close()
        }

        private static byte[] value(Random random, Config config) {
            int r = random.nextInt(100)
            int length
            if (r < config.largeValuePercent) {
                length = 50_000 + random.nextInt(350_000)
            } else if (r < 40) {
                length = random.nextInt(17)
            } else if (r < 85) {
                length = 17 + random.nextInt(300)
            } else {
                length = 300 + random.nextInt(5000)
            }
            return bytes(random, length)
        }

        private static int resized(Random random, int length) {
            switch (random.nextInt(3)) {
                case 0:
                    return random.nextInt(length + 1)
                case 1:
                    return length
                default:
                    return length + 1 + random.nextInt(Math.max(1, length))
            }
        }

        private static byte[] bytes(Random random, int length) {
            byte[] bytes = new byte[length]
            random.nextBytes(bytes)
            return bytes
        }
    }

    @CompileStatic
    private static final class Outcome {
        final @Nullable Object result
        final @Nullable Throwable failure

        private Outcome(@Nullable Object result, @Nullable Throwable failure) {
            this.result = result
            this.failure = failure
        }

        static Outcome of(Engine engine, Closure<?> action) {
            try {
                return new Outcome(action.call(engine), null)
            } catch (Throwable t) {
                return new Outcome(null, t)
            }
        }

        boolean isSameAs(Outcome other) {
            if (failure == null || other.failure == null) {
                return failure == null && other.failure == null
            }
            return rootCause(failure).class.simpleName == rootCause(other.failure).class.simpleName
        }

        @Override
        String toString() {
            if (failure == null) {
                return "ok"
            }
            return failure.toString() + " (root " + rootCause(failure) + ")"
        }
    }

    @CompileStatic
    static Throwable rootCause(Throwable t) {
        Throwable root = t
        while (root.cause != null && root.cause != root) {
            root = root.cause
        }
        return root
    }

    @CompileStatic
    static byte[] readAll(File file) {
        def raf = new RandomAccessFile(file, "r")
        try {
            byte[] bytes = new byte[(int) raf.length()]
            raf.readFully(bytes)
            return bytes
        } finally {
            raf.close()
        }
    }

    /**
     * The operations of the cache under test, for both implementations.
     */
    interface Engine {
        byte[] get(String key)

        void put(String key, byte[] value)

        void remove(String key)

        void reset()

        void clear()

        void close()

        void verify()
    }

    static Engine candidate(File file, short maxChildren, int maxFree, Serializer<byte[]> values = VALUES, long nodeCacheBytes = NODE_CACHE_BYTES) {
        return new CandidateEngine(new BTreePersistentIndexedCache<String, byte[]>(file, KEYS, values, maxChildren, maxFree, nodeCacheBytes))
    }

    static Engine candidate(File file, short maxChildren, int maxFree, Serializer<byte[]> values, long nodeCacheBytes, int expiryDays, IntSupplier today) {
        return new CandidateEngine(new BTreePersistentIndexedCache<String, byte[]>(file, KEYS, values, maxChildren, maxFree, nodeCacheBytes, expiryDays, today))
    }

    static Engine reference(File file, short maxChildren, int maxFree, Serializer<byte[]> values = VALUES) {
        return new ReferenceEngine(new org.gradle.cache.internal.btree.reference.BTreePersistentIndexedCache<String, byte[]>(file, KEYS, values, maxChildren, maxFree))
    }

    @CompileStatic
    private static final class CandidateEngine implements Engine {
        private final BTreePersistentIndexedCache<String, byte[]> cache

        CandidateEngine(BTreePersistentIndexedCache<String, byte[]> cache) {
            this.cache = cache
        }

        byte[] get(String key) {
            return cache.get(key)
        }

        void put(String key, byte[] value) {
            cache.put(key, value)
        }

        void remove(String key) {
            cache.remove(key)
        }

        void reset() {
            cache.reset()
        }

        void clear() {
            cache.clear()
        }

        void close() {
            cache.close()
        }

        void verify() {
            cache.verify()
        }
    }

    @CompileStatic
    private static final class ReferenceEngine implements Engine {
        private final org.gradle.cache.internal.btree.reference.BTreePersistentIndexedCache<String, byte[]> cache

        ReferenceEngine(org.gradle.cache.internal.btree.reference.BTreePersistentIndexedCache<String, byte[]> cache) {
            this.cache = cache
        }

        byte[] get(String key) {
            return cache.get(key)
        }

        void put(String key, byte[] value) {
            cache.put(key, value)
        }

        void remove(String key) {
            cache.remove(key)
        }

        void reset() {
            cache.reset()
        }

        void clear() {
            cache.clear()
        }

        void close() {
            cache.close()
        }

        void verify() {
            cache.verify()
        }
    }
}
