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

import groovy.transform.CompileDynamic
import groovy.transform.CompileStatic
import org.gradle.cache.internal.btree.BTreeCrashTest.Kind
import org.gradle.cache.internal.btree.BTreeCrashTest.Op
import org.gradle.cache.internal.btree.BTreeCrashTest.Workload
import org.gradle.internal.serialize.BaseSerializerFactory
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.jspecify.annotations.Nullable
import org.gradle.test.fixtures.lifecycle.Rule
import spock.lang.Specification

import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The process keeps running after a write fails, for example on a full disk, and goes on using the cache.
 * The sweeps fail each write call, or each file growth, of a workload in turn, then keep using the cache, reopen it and classify the result.
 * A failure between the writes of two existing index nodes leaves a torn index in the file, as a kill does; those outcomes are counted apart.
 */
class BTreeWriteFailureTest extends Specification {
    private static final String NO_SPACE = "No space left on device"

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def "a value that fails to move keeps its block"() {
        given:
        def cache = new BTreePersistentIndexedCache<String, byte[]>(tmpDir.file("cache.bin"), BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.BYTE_ARRAY_SERIALIZER, (short) 512, 512)
        cache.put("a", filled(100, 1))

        when: "the value outgrows its block and the write of the new block fails"
        cache.file().beforeWrite = { long pos, int length ->
            throw new IOException(NO_SPACE)
        } as BTreeFile.WriteObserver
        cache.put("a", filled(400, 1))

        then:
        thrown(UncheckedIOException)

        when: "the disk has space again and other entries are written"
        cache.file().beforeWrite = null
        // Lists the free blocks queued by the failed put
        cache.put("b", filled(50, 2))
        // Fits the block of "a"
        cache.put("c", filled(100, 3))

        then: "the entry still has its old value"
        cache.get("c") == filled(100, 3)
        cache.get("a") == filled(100, 1)

        cleanup:
        cache?.close()
    }

    def "a root split that fails part-way keeps the entries of the tree"() {
        given:
        def cacheFile = tmpDir.file("cache.bin")
        def open = { new BTreePersistentIndexedCache<String, byte[]>(cacheFile, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.BYTE_ARRAY_SERIALIZER, (short) 4, 512) }
        def cache = open()
        def keys = ["k1", "k2", "k3", "k4"]
        keys.take(3).each { cache.put(it, filled(10, 1)) }
        int dataBlockSize = 0
        cache.file().beforeWrite = { long pos, int length ->
            if (dataBlockSize == 0) {
                dataBlockSize = length
            }
        } as BTreeFile.WriteObserver
        // The root is a leaf with 4 entries, the most it can hold
        cache.put("k4", filled(10, 1))
        cache.file().beforeWrite = null

        when: "the file cannot grow while the 5th entry splits the root, after the new root is placed but before the upper half"
        def file = cache.file()
        def failing = new FailingFile(cacheFile)
        RandomAccessFile original = file.@file
        file.@file = failing
        original.close()
        file.@currentFileSize = file.@nextBlock + dataBlockSize + BTreeIndexNode.usedSize(4)
        failing.isFull = true
        cache.put("k5", filled(10, 1))

        then:
        thrown(UncheckedIOException)

        when: "the disk has space again"
        failing.isFull = false
        def inMemory = keys.collect { cache.get(it) != null }
        cache.put("other", filled(10, 2))
        cache.close()
        cache = open()
        def afterReopen = keys.collect { cache.get(it) != null }

        then: "the entries written before the failure are still there, also after a restart"
        [inMemory, afterReopen, cache.rebuilds] == [[true] * 4, [true] * 4, 0]

        cleanup:
        cache?.close()
    }

    def "small nodes survive a failed #fault at every call (#workload)"() {
        when:
        def tally = new FailEveryCall(tmpDir.file("failure.bin"), workload, fault).run()
        println("small nodes, failed " + fault + ": " + tally)

        then:
        tally.calls > 0
        tally.hasSplitsAndMerges
        tally.outcomes.keySet() == [Outcome.INTACT] as Set
        tally.count(Outcome.HANG, Outcome.ERROR) == 0

        where:
        // Odd sizes are left out: a merge into exactly the maximum leaves the parent below the minimum, which verify() rejects
        [workload, fault] << [
            (0..<4).collect { int seed -> new Workload(seed, (short) ([4, 6, 8, 4][seed]), 3 + seed % 3, 120, 120, 300) },
            Fault.values()
        ].combinations()
    }

    def "production nodes survive a failed #fault at every call (#workload)"() {
        when:
        def tally = new FailEveryCall(tmpDir.file("failure.bin"), workload, fault).run()
        println("production nodes, failed " + fault + ": " + tally)

        then:
        tally.calls > 0
        tally.hasSplitsAndMerges
        tally.outcomes.keySet() == [Outcome.INTACT] as Set
        tally.count(Outcome.HANG, Outcome.ERROR) == 0

        where:
        workload                                           | fault
        new Workload(100, (short) 512, 512, 700, 400, 300) | Fault.WRITE
        new Workload(100, (short) 512, 512, 700, 400, 300) | Fault.SET_LENGTH
    }

    enum Fault { WRITE, SET_LENGTH, WRITE_OUT_OF_MEMORY }

    enum Outcome { INTACT, ENTRIES_LOST, WRONG_VALUE, VERIFY_FAILED, DISK_DAMAGE, REBUILT, NOT_FAILED, HANG, ERROR }

    /**
     * Outcomes of failures outside the torn-index window, and apart from them the outcomes inside it.
     */
    @CompileStatic
    static final class Tally {
        final Map<Outcome, Integer> outcomes = new TreeMap<>()
        final Map<Outcome, Integer> tornOutcomes = new TreeMap<>()
        final List<String> examples = new ArrayList<>()
        int calls
        boolean hasSplitsAndMerges

        void add(Outcome outcome, boolean isTorn, String detail) {
            (isTorn ? tornOutcomes : outcomes).merge(outcome, 1, Integer::sum)
            if (outcome != Outcome.INTACT && (!isTorn || outcome == Outcome.HANG || outcome == Outcome.ERROR) && examples.size() < 5) {
                examples.add(outcome.toString() + " " + detail)
            }
        }

        int count(Outcome... kinds) {
            return kinds.sum { Outcome kind -> outcomes.getOrDefault(kind, 0) + tornOutcomes.getOrDefault(kind, 0) } as int
        }

        @Override
        String toString() {
            return "calls=" + calls + " outcomes=" + outcomes + " tornIndexOutcomes=" + tornOutcomes + (examples.isEmpty() ? "" : " examples=" + examples)
        }
    }

    @CompileStatic
    private static final class Failure extends RuntimeException {
        final Outcome outcome

        Failure(Outcome outcome, String message) {
            super(message)
            this.outcome = outcome
        }
    }

    /**
     * Counts the calls of the workload, then for each call replays the workload on the base file with that call failing once.
     */
    @CompileStatic
    private static final class FailEveryCall {
        private final File file
        private final Workload workload
        private final Fault fault

        FailEveryCall(File file, Workload workload, Fault fault) {
            this.file = file
            this.workload = workload
            this.fault = fault
        }

        Tally run() {
            assert !file.exists() || file.delete()
            Random random = new Random(workload.seed)
            Map<String, byte[]> baseModel = new HashMap<>()
            def setup = BTreeCrashTest.open(file, workload)
            for (int i = 0; i < workload.keys; i++) {
                byte[] value = value(random, workload.maxValueSize)
                setup.put("key" + i, value)
                baseModel.put("key" + i, value)
            }
            for (int i = 0; i < workload.keys; i++) {
                if (random.nextInt(3) == 0) {
                    setup.remove("key" + i)
                    baseModel.remove("key" + i)
                }
            }
            setup.close()
            byte[] base = BTreeCrashTest.readAll(file)
            List<Op> ops = generate(random, baseModel.keySet())

            Tally tally = new Tally()
            BTreeCrashTest.restore(file, base)
            def counting = BTreeCrashTest.open(file, workload)
            FaultInjector injector = new FaultInjector(counting, fault, -1)
            injector.isRecordingTornWindow = true
            int nodes = nodeCount(counting)
            boolean hasSplit = false
            boolean hasMerge = false
            Map<String, byte[]> model = new HashMap<>(baseModel)
            for (Op op : ops) {
                injector.beforeOperation()
                op.apply(counting, model)
                int newNodeCount = nodeCount(counting)
                hasSplit |= newNodeCount > nodes
                hasMerge |= newNodeCount < nodes
                nodes = newNodeCount
            }
            tally.calls = injector.calls
            tally.hasSplitsAndMerges = hasSplit && hasMerge
            injector.remove()
            counting.close()

            for (int call = 0; call < tally.calls; call++) {
                BTreeCrashTest.restore(file, base)
                classify(tally, baseModel, ops, call, injector.tornWindow.get(call))
            }
            return tally
        }

        private void classify(Tally tally, Map<String, byte[]> baseModel, List<Op> ops, int call, boolean isTorn) {
            String context = workload.toString() + " failedCall=" + call
            ExecutorService executor = Executors.newSingleThreadExecutor { Runnable r ->
                Thread thread = new Thread(r, "write-failure-check")
                thread.setDaemon(true)
                thread
            }
            List<BTreePersistentIndexedCache<String, byte[]>> opened = new ArrayList<>()
            try {
                Future<Outcome> result = executor.submit({ check(baseModel, ops, call, opened) } as Callable<Outcome>)
                tally.add(result.get(30, TimeUnit.SECONDS), isTorn, context)
            } catch (TimeoutException ignored) {
                tally.add(Outcome.HANG, isTorn, context)
            } catch (Exception e) {
                Throwable cause = e.cause
                if (cause instanceof Failure) {
                    tally.add(((Failure) cause).outcome, isTorn, context + ": " + cause.message)
                } else {
                    tally.add(Outcome.ERROR, isTorn, context + ": " + cause)
                }
            } finally {
                executor.shutdownNow()
                for (def cache : opened) {
                    BTreeCrashTest.abandon(cache)
                }
            }
        }

        private Outcome check(Map<String, byte[]> baseModel, List<Op> ops, int call, List<BTreePersistentIndexedCache<String, byte[]>> opened) {
            def cache = BTreeCrashTest.open(file, workload)
            opened.add(cache)
            FaultInjector injector = new FaultInjector(cache, fault, call)
            Expectation expected = new Expectation(new HashMap<>(baseModel))
            for (Op op : ops) {
                apply(cache, op, expected, injector)
            }
            if (!injector.isFired) {
                return Outcome.NOT_FAILED
            }
            injector.remove()
            for (Op op : generate(new Random(workload.seed * 31 + 7), expected.model.keySet())) {
                apply(cache, op, expected, null)
            }
            verify(cache, "after further operations")
            cache.close()
            FreeListFileChecker.Result disk = FreeListFileChecker.checkBTree(file, workload.maxFree)
            if (!disk.ok()) {
                throw new Failure(Outcome.DISK_DAMAGE, disk.toString())
            }
            cache = BTreeCrashTest.open(file, workload)
            opened.add(cache)
            for (String key : expected.keys()) {
                expected.check(key, cache.get(key))
                if (cache.rebuilds > 0) {
                    throw new Failure(Outcome.REBUILT, "after reopen")
                }
            }
            verify(cache, "after reopen")
            cache.close()
            return expected.lost.isEmpty() ? Outcome.INTACT : Outcome.ENTRIES_LOST
        }

        private static void apply(BTreePersistentIndexedCache<String, byte[]> cache, Op op, Expectation expected, @Nullable FaultInjector injector) {
            if (op.kind == Kind.GET) {
                expected.check(op.key, cache.get(op.key))
            } else {
                injector?.beforeOperation()
                boolean wasFired = injector != null && injector.isFired
                try {
                    op.apply(cache, expected.model)
                    expected.inFlight.remove(op.key)
                } catch (Throwable t) {
                    if (injector == null || wasFired || !injector.isFired) {
                        throw t
                    }
                    expected.inFlight.put(op.key, op.value)
                }
            }
            if (cache.rebuilds > 0) {
                throw new Failure(Outcome.REBUILT, "at " + op)
            }
        }

        private static void verify(BTreePersistentIndexedCache<String, byte[]> cache, String when) {
            try {
                cache.verify()
            } catch (RuntimeException e) {
                throw new Failure(Outcome.VERIFY_FAILED, when + ": " + BTreeCrashTest.rootCause(e))
            }
        }

        /**
         * Half of the operations add entries and half remove them, so the tree both splits and merges.
         * Values grow up to twice the size of the base values, so not all of them fit the free blocks.
         */
        private List<Op> generate(Random random, Set<String> existingKeys) {
            List<String> live = new ArrayList<>(existingKeys)
            Collections.sort(live)
            List<Op> ops = new ArrayList<>()
            int next = 0
            for (int i = 0; i < workload.ops; i++) {
                int newShare = i < workload.ops / 2 ? 6 : 1
                int choice = random.nextInt(10)
                if (choice < newShare || live.isEmpty()) {
                    String key = "new" + workload.seed + "-" + next++
                    live.add(key)
                    ops.add(new Op(Kind.PUT, key, value(random, 2 * workload.maxValueSize)))
                } else if (choice < newShare + 3) {
                    ops.add(new Op(Kind.PUT, live.get(random.nextInt(live.size())), value(random, 2 * workload.maxValueSize)))
                } else if (choice < 9) {
                    ops.add(new Op(Kind.REMOVE, live.remove(random.nextInt(live.size())), null))
                } else {
                    ops.add(new Op(Kind.GET, live.get(random.nextInt(live.size())), null))
                }
            }
            return ops
        }

        private byte[] value(Random random, int maxSize) {
            byte[] value = new byte[random.nextInt(maxSize + 1)]
            random.nextBytes(value)
            return value
        }
    }

    /**
     * The value of each key, and for the key of the failed operation also the value it would have had.
     */
    @CompileStatic
    private static final class Expectation {
        final Map<String, byte[]> model
        final Map<String, byte[]> inFlight = new HashMap<>()
        final Set<String> lost = new TreeSet<>()

        Expectation(Map<String, byte[]> model) {
            this.model = model
        }

        Set<String> keys() {
            Set<String> keys = new TreeSet<>(model.keySet())
            keys.addAll(inFlight.keySet())
            return keys
        }

        void check(String key, @Nullable byte[] actual) {
            byte[] value = model.get(key)
            if (Arrays.equals(actual, value)) {
                inFlight.remove(key)
                return
            }
            if (inFlight.containsKey(key) && Arrays.equals(actual, inFlight.get(key))) {
                inFlight.remove(key)
                if (actual == null) {
                    model.remove(key)
                } else {
                    model.put(key, actual)
                }
                return
            }
            if (actual == null) {
                lost.add(key)
                model.remove(key)
                inFlight.remove(key)
                return
            }
            throw new Failure(Outcome.WRONG_VALUE, "get " + key + " returned " + actual.length + " bytes instead of " + (value == null ? "null" : value.length + " bytes"))
        }
    }

    /**
     * Fails the given write or file growth once, counting from 0; -1 only counts.
     * <p>
     * The file grows in chunks, so few allocations grow it. To fail more of them, the known file size is cut back to the end of the
     * blocks before each operation and each write, which makes the next allocation at the end grow the file.
     * <p>
     * Recording finds the calls inside the torn-index window: a write of an existing index node or of the header, after another
     * existing index node of the same operation was written. Those writes go through {@link BTreeFile#write}, new blocks through {@link BTreeFile#writeBlock}.
     */
    @CompileStatic
    private static final class FaultInjector {
        private final BTreePersistentIndexedCache<?, ?> cache
        private final Fault fault
        private final int failAt
        private final FailingFile failingFile
        final BitSet tornWindow = new BitSet()
        boolean isRecordingTornWindow
        private boolean hasWrittenExistingNode
        int calls
        boolean isFired

        FaultInjector(BTreePersistentIndexedCache<?, ?> cache, Fault fault, int failAt) {
            this.cache = cache
            this.fault = fault
            this.failAt = failAt
            if (fault == Fault.SET_LENGTH) {
                failingFile = new FailingFile(cache.file().cacheFile())
                failingFile.injector = this
                swapFile(cache.file(), failingFile)
                cache.file().beforeWrite = { long pos, int length -> cutBackFileSize(cache.file()) } as BTreeFile.WriteObserver
            } else {
                failingFile = null
                cache.file().beforeWrite = { long pos, int length -> recordWrite(); call() } as BTreeFile.WriteObserver
            }
        }

        void beforeOperation() {
            hasWrittenExistingNode = false
            if (fault == Fault.SET_LENGTH) {
                cutBackFileSize(cache.file())
            }
        }

        private void recordWrite() {
            if (!isRecordingTornWindow) {
                return
            }
            StackTraceElement[] stack = Thread.currentThread().stackTrace
            boolean isFreeListWrite = stack.any { StackTraceElement frame -> frame.className == BTreeFreeList.name }
            boolean isNodeWrite = !isFreeListWrite && stack.any { StackTraceElement frame -> frame.className == BTreeDirtyBlocks.name }
            boolean isNewBlock = stack.any { StackTraceElement frame -> frame.className == BTreeFile.name && frame.methodName == "writeBlock" }
            boolean isHeaderWrite = stack.any { StackTraceElement frame -> frame.className == BTreeHeaderBlock.name && frame.methodName == "write" }
            boolean isExistingNodeWrite = isNodeWrite && !isNewBlock
            if (hasWrittenExistingNode && (isExistingNodeWrite || isHeaderWrite)) {
                tornWindow.set(calls)
            }
            hasWrittenExistingNode |= isExistingNodeWrite
        }

        void call() throws IOException {
            if (calls++ == failAt) {
                isFired = true
                if (fault == Fault.WRITE_OUT_OF_MEMORY) {
                    throw new OutOfMemoryError("Simulated")
                }
                throw new IOException(NO_SPACE)
            }
        }

        void remove() {
            cache.file().beforeWrite = null
            if (failingFile != null) {
                failingFile.injector = null
            }
        }
    }

    @CompileStatic
    private static class FailingFile extends RandomAccessFile {
        boolean isFull
        @Nullable FaultInjector injector

        FailingFile(File file) {
            super(file, "rw")
        }

        @Override
        void setLength(long newLength) throws IOException {
            if (isFull) {
                throw new IOException(NO_SPACE)
            }
            injector?.call()
            super.setLength(newLength)
        }
    }

    @CompileDynamic
    private static void swapFile(BTreeFile file, RandomAccessFile replacement) {
        RandomAccessFile original = file.@file
        file.@file = replacement
        original.close()
    }

    @CompileDynamic
    private static void cutBackFileSize(BTreeFile file) {
        file.@currentFileSize = file.@nextBlock
    }

    @CompileDynamic
    private static int nodeCount(BTreePersistentIndexedCache<?, ?> cache) {
        return nodeCount(cache.@nodes, cache.@tree.root())
    }

    @CompileDynamic
    private static int nodeCount(BTreeIndexNodeStore nodes, BTreeIndexNode node) {
        if (node.isLeaf()) {
            return 1
        }
        int count = 1
        for (int i = 0; i <= node.count; i++) {
            count += nodeCount(nodes, nodes.load(node.childAt(i)))
        }
        return count
    }

    private static byte[] filled(int length, int value) {
        byte[] bytes = new byte[length]
        Arrays.fill(bytes, (byte) value)
        return bytes
    }
}
