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
import org.gradle.cache.internal.btree.BTreeDifferentialTest.Engine
import org.gradle.internal.serialize.BaseSerializerFactory
import org.gradle.internal.serialize.Decoder
import org.gradle.internal.serialize.Encoder
import org.gradle.internal.serialize.Serializer
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.jspecify.annotations.Nullable
import org.junit.Rule
import spock.lang.Specification

import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.function.IntSupplier

import static org.gradle.cache.internal.btree.BTreeDifferentialTest.rootCause
import static org.gradle.cache.internal.btree.BTreePersistentIndexedCache.NODE_CACHE_BYTES

/**
 * Damages valid cache files at random and runs operations on them. Every operation must end in time, with a value,
 * null or a rebuilt cache. An exception is accepted only if the reference implementation throws the same type on the same file.
 */
class BTreeDamageTest extends Specification {
    private static final int SCALE = Integer.getInteger("btree.damage.scale", 1)
    private static final long OP_TIMEOUT_SECONDS = 20
    private static final int EXPIRY_DAYS = 4
    private static final int FIRST_DAY = 20_000

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    private final ExecutorService executor = Executors.newCachedThreadPool { Runnable runnable ->
        def thread = new Thread(runnable)
        thread.setDaemon(true)
        thread
    }

    def cleanup() {
        executor.shutdownNow()
    }

    def "#nodes nodes survive damage"() {
        given:
        def base = tmpDir.file("base.bin")
        build(base, maxChildren, maxFree, entries, buildSeed)

        when:
        def campaign = new Campaign(tmpDir, executor, base, maxChildren, maxFree, entries, 0).run(cases * SCALE, firstSeed)

        then:
        campaign.problems.isEmpty()

        where:
        nodes        | maxChildren | maxFree | entries | buildSeed | cases | firstSeed
        "small"      | (short) 4   | 3       | 400     | 1         | 400   | 1000
        "production" | (short) 512 | 512     | 3000    | 2         | 150   | 2000
    }

    def "just compacted files with #nodes nodes survive damage"() {
        given:
        def base = tmpDir.file("compacted.bin")
        build(base, maxChildren, maxFree, entries, buildSeed)
        compact(base, maxChildren, maxFree, 0)

        when:
        def campaign = new Campaign(tmpDir, executor, base, maxChildren, maxFree, entries, 0).run(cases * SCALE, firstSeed)

        then:
        campaign.problems.isEmpty()

        where:
        nodes        | maxChildren | maxFree | entries | buildSeed | cases | firstSeed
        "small"      | (short) 4   | 3       | 400     | 3         | 200   | 3000
        "production" | (short) 512 | 512     | 3000    | 4         | 80    | 4000
    }

    def "files with expiry and #nodes nodes survive damage"() {
        given:
        def base = tmpDir.file("expiry.bin")
        buildWithExpiry(base, maxChildren, maxFree, entries, buildSeed)
        if (isCompacted) {
            compact(base, maxChildren, maxFree, EXPIRY_DAYS)
        }

        when:
        def campaign = new Campaign(tmpDir, executor, base, maxChildren, maxFree, entries, EXPIRY_DAYS).run(cases * SCALE, firstSeed)

        then:
        campaign.problems.isEmpty()

        where:
        nodes        | maxChildren | maxFree | entries | buildSeed | isCompacted | cases | firstSeed
        "small"      | (short) 4   | 3       | 400     | 5         | false       | 300   | 5000
        "production" | (short) 512 | 512     | 3000    | 6         | true        | 100   | 6000
    }

    /**
     * Rejects a damaged length instead of allocating it, so a damaged value cannot exhaust the heap of the test.
     */
    private static final Serializer<byte[]> BOUNDED_BYTES = new Serializer<byte[]>() {
        @Override
        byte[] read(Decoder decoder) throws Exception {
            int length = decoder.readSmallInt()
            if (length < 0 || length > 100_000) {
                throw new IOException("Bad value length " + length)
            }
            byte[] bytes = new byte[length]
            decoder.readBytes(bytes)
            return bytes
        }

        @Override
        void write(Encoder encoder, byte[] value) throws Exception {
            encoder.writeSmallInt(value.length)
            encoder.writeBytes(value)
        }
    }

    // The root causes the reference throws in the campaigns without expiry
    private static final Set<String> EXPECTED_WITHOUT_REFERENCE = ["IOException", "EOFException"] as Set

    private static void compact(File file, short maxChildren, int maxFree, int expiryDays) {
        def cache = new BTreePersistentIndexedCache<String, byte[]>(file, BaseSerializerFactory.STRING_SERIALIZER, BOUNDED_BYTES,
            maxChildren, maxFree, NODE_CACHE_BYTES, expiryDays, { -> FIRST_DAY + 2 * EXPIRY_DAYS - 1 } as IntSupplier)
        cache.compactUnconditionally()
        cache.close()
    }

    /**
     * Entries used on different days, so stamps differ, some are due for a touch and some are expired at the first open of a campaign.
     */
    private static void buildWithExpiry(File file, short maxChildren, int maxFree, int entries, long seed) {
        def random = new Random(seed)
        int day = FIRST_DAY
        for (int session = 0; session < 2 * EXPIRY_DAYS; session++) {
            def engine = BTreeDifferentialTest.candidate(file, maxChildren, maxFree, BOUNDED_BYTES, NODE_CACHE_BYTES, EXPIRY_DAYS, { -> day } as IntSupplier)
            for (int i = session; i < entries; i += 2 * EXPIRY_DAYS) {
                engine.put("key" + i, new byte[random.nextInt(random.nextInt(10) == 0 ? 5000 : 200)])
            }
            for (int i = session; i < entries; i += 6 * EXPIRY_DAYS) {
                engine.remove("key" + i)
            }
            engine.close()
            day++
        }
    }

    private static void build(File file, short maxChildren, int maxFree, int entries, long seed) {
        def random = new Random(seed)
        def engine = BTreeDifferentialTest.candidate(file, maxChildren, maxFree, BOUNDED_BYTES)
        for (int i = 0; i < entries; i++) {
            engine.put("key" + i, new byte[random.nextInt(random.nextInt(10) == 0 ? 5000 : 200)])
        }
        for (int i = 0; i < entries; i += 3) {
            engine.remove("key" + i)
        }
        for (int i = 1; i < entries; i += 7) {
            engine.put("key" + i, new byte[random.nextInt(400)])
        }
        engine.close()
    }

    /**
     * Damages copies of the base file and runs the same operations on each, collecting a problem for every case that hangs,
     * overflows the stack or the heap, or throws what the reference does not.
     * With expiry, each open is on the next calendar day, and there is no reference to compare with: it cannot read such files.
     */
    @CompileStatic
    private static final class Campaign {
        private final TestNameTestDirectoryProvider tmpDir
        private final ExecutorService executor
        private final File base
        private final short maxChildren
        private final int maxFree
        private final int entries
        private final int expiryDays
        final Map<String, Integer> outcomes = new TreeMap<>()
        final List<String> problems = new ArrayList<>()

        Campaign(TestNameTestDirectoryProvider tmpDir, ExecutorService executor, File base, short maxChildren, int maxFree, int entries, int expiryDays) {
            this.tmpDir = tmpDir
            this.executor = executor
            this.base = base
            this.maxChildren = maxChildren
            this.maxFree = maxFree
            this.entries = entries
            this.expiryDays = expiryDays
        }

        Campaign run(int cases, long firstSeed) {
            for (long seed = firstSeed; seed < firstSeed + cases; seed++) {
                runCase(seed)
            }
            println(base.name + " damage outcomes: " + outcomes)
            return this
        }

        private void runCase(long seed) {
            File damaged = tmpDir.file("damaged-" + seed + ".bin")
            Files.copy(base.toPath(), damaged.toPath(), StandardCopyOption.REPLACE_EXISTING)
            Random random = new Random(seed)
            String damage = damage(damaged, random)
            List<Op> ops = ops(random)
            File copy = tmpDir.file("reference-" + seed + ".bin")
            Files.copy(damaged.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING)

            int budgetKind = (int) (seed % 4)
            long nodeCacheBytes = budgetKind == 3 ? NODE_CACHE_BYTES : BTreeDifferentialTest.evictingBudget(budgetKind, maxChildren, entries)
            int[] day = [FIRST_DAY + 2 * EXPIRY_DAYS] as int[]
            Run candidate = runOps(ops) {
                expiryDays == 0
                    ? BTreeDifferentialTest.candidate(damaged, maxChildren, maxFree, BOUNDED_BYTES, nodeCacheBytes)
                    : BTreeDifferentialTest.candidate(damaged, maxChildren, maxFree, BOUNDED_BYTES, nodeCacheBytes, expiryDays, { -> day[0]++ } as IntSupplier)
            }
            String context = "seed=" + seed + " nodeCacheBytes=" + nodeCacheBytes + " damage=" + damage
            String problem = null
            for (Throwable failure : candidate.failures) {
                Throwable root = rootCause(failure)
                if (root instanceof StackOverflowError || root instanceof OutOfMemoryError || root instanceof TimeoutException) {
                    problem = context + ": " + root
                }
            }
            // verify() exists to report damage, and it checks more fields than the reference implementation does
            candidate.failures.removeIf { Throwable failure -> candidate.verifyFailures.contains(failure) && rootCause(failure) instanceof CorruptedCacheException }
            if (problem == null && expiryDays > 0) {
                for (Throwable failure : candidate.failures) {
                    Throwable root = rootCause(failure)
                    if (!EXPECTED_WITHOUT_REFERENCE.contains(root.class.simpleName)) {
                        problem = context + ": unexpected " + root
                    }
                }
            } else if (problem == null && !candidate.failures.isEmpty()) {
                Run reference = runOps(ops) { BTreeDifferentialTest.reference(copy, maxChildren, maxFree, BOUNDED_BYTES) }
                Set<String> referenceTypes = new LinkedHashSet<>()
                for (Throwable failure : reference.failures) {
                    referenceTypes.add(rootCause(failure).class.simpleName)
                }
                for (Throwable failure : candidate.failures) {
                    if (!referenceTypes.contains(rootCause(failure).class.simpleName)) {
                        problem = context + ": the reference never throws " + rootCause(failure) + ", it throws " + referenceTypes
                    }
                }
            }
            if (problem != null) {
                problems.add(problem)
                count("problem")
            }
            count(candidate.failures.isEmpty() ? "no exception" : expiryDays == 0 ? "exception also thrown by reference" : "exception of an expected type")
            for (Throwable failure : candidate.failures) {
                Throwable root = rootCause(failure)
                String message = String.valueOf(root.message)
                count("thrown: " + root.class.simpleName + " " + message.substring(0, Math.min(16, message.length())))
            }
            if (!candidate.isUsableAtEnd) {
                println(context + " closed at end, root causes " + candidate.failures.collect { Throwable f -> String.valueOf(rootCause(f)) }.unique())
            }
            count(candidate.isUsableAtEnd ? "usable at end" : "closed at end")
            Files.delete(damaged.toPath())
            Files.delete(copy.toPath())
        }

        private void count(String outcome) {
            outcomes.merge(outcome, 1, Integer::sum)
        }

        private Run runOps(List<Op> ops, Closure<Engine> open) {
            Run run = new Run()
            Engine[] engine = new Engine[1]
            Throwable openFailure = callWithTimeout(run) {
                engine[0] = open.call()
            }
            if (openFailure != null) {
                return run
            }
            for (Op op : ops) {
                Throwable failure = callWithTimeout(run) {
                    switch (op.kind) {
                        case 0:
                        case 1:
                        case 2:
                        case 3:
                            return engine[0].get(op.key)
                        case 4:
                        case 5:
                            engine[0].put(op.key, new byte[op.length])
                            return null
                        case 6:
                        case 7:
                            engine[0].remove(op.key)
                            return null
                        case 8:
                            engine[0].close()
                            engine[0] = open.call()
                            return null
                        case 9:
                            engine[0].reset()
                            return null
                        default:
                            engine[0].verify()
                            return null
                    }
                }
                if (failure != null && op.kind == 10) {
                    run.verifyFailures.add(failure)
                }
            }
            Throwable end = callWithTimeout(run) {
                engine[0].put("fresh", [1, 2, 3] as byte[])
                byte[] value = engine[0].get("fresh")
                if (value == null || value.length != 3) {
                    throw new IllegalStateException("cache does not work after damage")
                }
            }
            run.isUsableAtEnd = end == null
            callWithTimeout(run) { engine[0].close() }
            return run
        }

        private @Nullable Throwable callWithTimeout(Run run, Closure<?> call) {
            Future<?> future = executor.submit({ call.call() } as Callable<Object>)
            try {
                future.get(OP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                return null
            } catch (ExecutionException e) {
                run.failures.add(e.cause)
                return e.cause
            } catch (TimeoutException e) {
                future.cancel(true)
                run.failures.add(e)
                return e
            }
        }

        @Override
        String toString() {
            return outcomes.toString() + "\n" + problems.subList(0, Math.min(10, problems.size())).join("\n")
        }
    }

    @CompileStatic
    private static final class Run {
        final List<Throwable> failures = new ArrayList<>()
        final List<Throwable> verifyFailures = new ArrayList<>()
        boolean isUsableAtEnd
    }

    @CompileStatic
    private static final class Op {
        final int kind
        final String key
        final int length

        Op(int kind, String key, int length) {
            this.kind = kind
            this.key = key
            this.length = length
        }
    }

    @CompileStatic
    private static List<Op> ops(Random random) {
        List<Op> ops = new ArrayList<>()
        ops.add(new Op(10, "", 0))
        for (int i = 0; i < 120; i++) {
            ops.add(new Op(random.nextInt(10), "key" + random.nextInt(4000), random.nextInt(3000)))
        }
        return ops
    }

    @CompileStatic
    private static String damage(File file, Random random) {
        def raf = new RandomAccessFile(file, "rw")
        try {
            long length = raf.length()
            int kind = random.nextInt(10)
            if (kind >= 6) {
                return structuralDamage(raf, kind, random)
            }
            if (kind == 0) {
                int count = 1 + random.nextInt(8)
                for (int i = 0; i < count; i++) {
                    long pos = (long) (random.nextDouble() * length)
                    raf.seek(pos)
                    int b = raf.read()
                    raf.seek(pos)
                    raf.write(b ^ (1 << random.nextInt(8)))
                }
                return "flip " + count + " bits"
            } else if (kind == 1) {
                long pos = (long) (random.nextDouble() * length)
                byte[] bytes = new byte[1 + random.nextInt(64)]
                random.nextBytes(bytes)
                raf.seek(pos)
                raf.write(bytes)
                return "random bytes at " + pos + " length " + bytes.length
            } else if (kind == 2) {
                long pos = (long) (random.nextDouble() * length)
                byte[] bytes = new byte[1 + random.nextInt(16)]
                Arrays.fill(bytes, random.nextBoolean() ? (byte) 0xff : (byte) 0x7f)
                raf.seek(pos)
                raf.write(bytes)
                return "large values at " + pos + " length " + bytes.length
            } else if (kind == 3) {
                long newLength = (long) (random.nextDouble() * length)
                raf.setLength(newLength)
                return "truncate to " + newLength
            } else if (kind == 4) {
                // Overwrite a field of the first blocks: counts, sizes and pointers sit near the block starts
                long pos = random.nextInt((int) Math.min(length, 20_000))
                raf.seek(pos)
                raf.writeLong(random.nextBoolean() ? random.nextLong() : (long) random.nextInt((int) length))
                return "long at " + pos
            } else {
                long pos = (long) (random.nextDouble() * length)
                raf.seek(pos)
                raf.writeInt(random.nextBoolean() ? -2 : Integer.MAX_VALUE)
                return "int at " + pos
            }
        } finally {
            raf.close()
        }
    }

    /**
     * Positions of the blocks in a valid file, found by walking the free list and the tree.
     */
    @CompileStatic
    private static final class Layout {
        final List<Long> freeListBlocks = new ArrayList<>()
        final List<Long> indexBlocks = new ArrayList<>()
        final List<Long> dataBlocks = new ArrayList<>()
        long header
        long root

        static Layout of(RandomAccessFile raf) {
            Layout layout = new Layout()
            for (long pos = 0; pos != -1;) {
                layout.freeListBlocks.add(pos)
                raf.seek(pos + 5)
                pos = raf.readLong()
            }
            raf.seek(1)
            layout.header = 9 + raf.readInt()
            raf.seek(layout.header + 5)
            layout.root = raf.readLong()
            List<Long> pending = new ArrayList<>()
            pending.add(layout.root)
            while (!pending.isEmpty()) {
                long block = pending.remove(pending.size() - 1)
                layout.indexBlocks.add(block)
                raf.seek(block + 5)
                int count = raf.readInt()
                for (int i = 0; i < count; i++) {
                    raf.readLong()
                    // Files with expiry keep a stamp in the top 16 bits
                    layout.dataBlocks.add(raf.readLong() & ((1L << 48) - 1))
                    long child = raf.readLong()
                    if (child != -1) {
                        pending.add(child)
                    }
                }
                long tail = raf.readLong()
                if (tail != -1) {
                    pending.add(tail)
                }
            }
            return layout
        }
    }

    @CompileStatic
    private static long pick(List<Long> positions, Random random) {
        return positions.get(random.nextInt(positions.size()))
    }

    @CompileStatic
    private static String structuralDamage(RandomAccessFile raf, int kind, Random random) {
        Layout layout = Layout.of(raf)
        long[] targets = [layout.root, pick(layout.indexBlocks, random), pick(layout.dataBlocks, random), pick(layout.freeListBlocks, random),
                          layout.header, 0L, -1L, -7L, Long.MAX_VALUE, raf.length() - 3, raf.length() + 100] as long[]
        long target = targets[random.nextInt(targets.length)]
        if (kind == 6) {
            long block = pick(layout.indexBlocks, random)
            raf.seek(block + 5)
            int count = raf.readInt()
            int slot = random.nextInt(count + 1)
            // An entry is hash, data pointer, child pointer; the tail pointer follows the last entry
            long field = slot == count ? block + 9 + 24L * count : block + 9 + 24L * slot + 8 + 8L * random.nextInt(2)
            raf.seek(field)
            raf.writeLong(target)
            return "index pointer at " + field + " (block " + block + ") set to " + target
        } else if (kind == 7) {
            long block = pick(layout.indexBlocks, random)
            raf.seek(block + 5)
            int count = raf.readInt()
            int[] counts = [count + 1, count - 1, 0, -1, 513, 514, 5, Integer.MAX_VALUE] as int[]
            int newCount = counts[random.nextInt(counts.length)]
            raf.seek(block + 5)
            raf.writeInt(newCount)
            return "index count of " + block + " set to " + newCount
        } else if (kind == 8) {
            long block = pick(layout.freeListBlocks, random)
            int field = random.nextInt(4)
            raf.seek(block + 5 + ([0, 8, 12, 16] as int[])[field])
            if (field == 0) {
                raf.writeLong(target)
            } else if (field == 3) {
                raf.writeLong(target)
            } else {
                raf.writeInt(random.nextBoolean() ? Integer.MAX_VALUE : -5)
            }
            return "free list field " + field + " of " + block + " set (target " + target + ")"
        } else {
            long block = pick(layout.dataBlocks, random)
            int field = random.nextInt(3)
            raf.seek(block + 1 + 4L * field)
            int value = ([-1, 0, 3, Integer.MAX_VALUE, 1 << 20] as int[])[random.nextInt(5)]
            raf.writeInt(value)
            return "data block field " + field + " of " + block + " set to " + value
        }
    }
}
