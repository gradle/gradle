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
import org.gradle.cache.internal.btree.TestBTreeResiliencyHelper.FaultPoint.Kind
import org.gradle.cache.internal.btree.TestBTreeResiliencyHelper.Workload.Operation
import org.gradle.internal.serialize.BaseSerializerFactory
import org.gradle.internal.serialize.Decoder
import org.gradle.internal.serialize.Encoder
import org.gradle.internal.serialize.Serializer
import org.jspecify.annotations.Nullable

import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Shared by the tests that kill, fail or damage a cache and check what is left.
 */
final class TestBTreeResiliencyHelper {
    private TestBTreeResiliencyHelper() {
    }

    /**
     * A cache file with entries and operations to run on it, both generated from a seed.
     */
    @CompileStatic
    static final class Workload {
        static final List<Workload> SMALL_AND_PRODUCTION_NODES = [
            new Workload(seed: 0, maxIndexEntries: 4, maxFreeListEntries: 3, entries: 120, operations: 120),
            new Workload(seed: 1, maxIndexEntries: 6, maxFreeListEntries: 4, entries: 120, operations: 120),
            new Workload(seed: 2, maxIndexEntries: 8, maxFreeListEntries: 5, entries: 120, operations: 120),
            new Workload(seed: 3, maxIndexEntries: 4, maxFreeListEntries: 3, entries: 120, operations: 120, nodeCacheBytes: 0),
            new Workload(seed: 100, maxIndexEntries: 512, maxFreeListEntries: 512, entries: 700, operations: 300)
        ]

        long seed
        int maxIndexEntries
        int maxFreeListEntries
        int entries
        int operations
        int maxValueSize = 300
        boolean isEmptyingTree
        long nodeCacheBytes = BTreePersistentIndexedCache.NODE_CACHE_BYTES

        BTreePersistentIndexedCache<String, byte[]> open(File file) {
            return new BTreePersistentIndexedCache<String, byte[]>(file, BaseSerializerFactory.STRING_SERIALIZER, BOUNDED_BYTES,
                (short) maxIndexEntries, maxFreeListEntries, nodeCacheBytes)
        }

        /**
         * Fills a new file and removes a third of the entries again, so that the free list has blocks to offer. Returns the entries left.
         */
        Map<String, byte[]> createFile(File file) {
            Random random = new Random(seed)
            Map<String, byte[]> values = new TreeMap<>()
            def cache = open(file)
            for (int i = 0; i < entries; i++) {
                byte[] value = randomValue(random, maxValueSize)
                cache.put("key" + i, value)
                values.put("key" + i, value)
            }
            for (int i = 0; i < entries; i++) {
                if (random.nextInt(3) == 0) {
                    cache.remove("key" + i)
                    values.remove("key" + i)
                }
            }
            cache.close()
            return values
        }

        /**
         * The first half mostly adds entries and the second half mostly removes them, so the tree both splits and merges nodes.
         * Values are up to twice as large as the ones in the file, so not all of them fit the free blocks.
         */
        List<Operation> operationsOn(Collection<String> existingKeys, long operationsSeed) {
            Random random = new Random(operationsSeed)
            if (isEmptyingTree) {
                return removeAllAndRefill(existingKeys, random)
            }
            List<String> keys = new ArrayList<>(existingKeys)
            List<Operation> result = new ArrayList<>()
            for (int i = 0; i < operations; i++) {
                int addShare = i < operations / 2 ? 6 : 1
                int choice = random.nextInt(10)
                if (choice < addShare || keys.isEmpty()) {
                    String key = "new" + operationsSeed + "-" + i
                    keys.add(key)
                    result.add(new Operation(key, randomValue(random, 2 * maxValueSize)))
                } else if (choice < addShare + 3) {
                    result.add(new Operation(keys.get(random.nextInt(keys.size())), randomValue(random, 2 * maxValueSize)))
                } else {
                    result.add(new Operation(keys.remove(random.nextInt(keys.size())), null))
                }
            }
            return result
        }

        private List<Operation> removeAllAndRefill(Collection<String> existingKeys, Random random) {
            List<Operation> result = existingKeys.collect { String key -> new Operation(key, null) }
            for (int i = 0; i < entries; i++) {
                result.add(new Operation("refill" + i, randomValue(random, maxValueSize)))
            }
            return result
        }

        private static byte[] randomValue(Random random, int maxSize) {
            byte[] value = new byte[random.nextInt(maxSize + 1)]
            random.nextBytes(value)
            return value
        }

        @Override
        String toString() {
            return "seed " + seed + ", " + maxIndexEntries + " entries per node" + (nodeCacheBytes == BTreePersistentIndexedCache.NODE_CACHE_BYTES ? "" : ", " + nodeCacheBytes + " bytes of cached nodes")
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

        /**
         * Puts the value, or removes the key if there is no value.
         */
        static final class Operation {
            final String key
            @Nullable
            final byte[] value

            Operation(String key, @Nullable byte[] value) {
                this.key = key
                this.value = value
            }

            void applyTo(BTreePersistentIndexedCache<String, byte[]> cache) {
                if (value == null) {
                    cache.remove(key)
                } else {
                    cache.put(key, value)
                }
            }

            @Override
            String toString() {
                return value == null ? "remove " + key : "put " + key + " (" + value.length + " bytes)"
            }
        }
    }

    /**
     * Runs a workload once per fault point, each time on a fresh copy of the same file.
     */
    @CompileStatic
    static final class FaultSweep {
        private final File file
        private final Workload workload
        private final Map<String, byte[]> entries
        private final byte[] fileContent
        private final List<Operation> operations
        private final FaultPoint.Recorder recorder = new FaultPoint.Recorder()
        boolean hasSplits
        boolean hasMerges

        FaultSweep(File file, Workload workload) {
            this.file = file
            this.workload = workload
            this.entries = workload.createFile(file)
            this.fileContent = Files.readAllBytes(file.toPath())
            this.operations = workload.operationsOn(entries.keySet(), workload.seed)
            recordFaultPoints()
        }

        private void recordFaultPoints() {
            def cache = workload.open(file)
            cache.file().growthChunkSize = 1
            cache.file().beforeWrite = recorder
            cache.file().beforeGrowth = recorder
            int nodes = countIndexNodes()
            for (def operation : operations) {
                recorder.operationStarts()
                operation.applyTo(cache)
                int nodesBefore = nodes
                nodes = countIndexNodes()
                hasSplits |= nodes > nodesBefore
                hasMerges |= nodes < nodesBefore
            }
            cache.close()
        }

        private int countIndexNodes() {
            return TestFreeListFileChecker.checkBTree(file, workload.maxFreeListEntries).indexBlocks.size()
        }

        void atEachWrite(Closure<?> check) {
            atEach(recorder.writes, check)
        }

        void atEachFileGrowth(Closure<?> check) {
            atEach(recorder.growths, check)
        }

        private void atEach(List<FaultPoint> faultPoints, Closure<?> check) {
            assert !faultPoints.isEmpty()
            for (def faultPoint : faultPoints) {
                Files.write(file.toPath(), fileContent)
                def replay = new Replay(file, workload, entries, operations, faultPoint)
                try {
                    HangGuard.failIfHanging { check.call(replay) }
                } catch (Throwable e) {
                    throw new AssertionError("Fault at " + faultPoint + " during " + replay.interrupted + ": " + e, e)
                } finally {
                    replay.abandonCache()
                }
            }
        }

        @Override
        String toString() {
            return workload.toString()
        }
    }

    /**
     * A write or a growth of the file at which a fault can be injected, counted from the start of the workload.
     */
    @CompileStatic
    static final class FaultPoint {
        enum Kind { NEW_INDEX_NODE, EXISTING_INDEX_NODE, HEADER, FREE_LIST_BLOCK, DATA_BLOCK, FILE_GROWTH }

        final int index
        final Kind kind
        /**
         * A split or a merge changes several existing index nodes, and the format has no way to change them at once.
         * A fault after the first of them is written, and before the others and the header are, can lose entries.
         */
        final boolean isInTornIndexWindow

        FaultPoint(int index, Kind kind, boolean isInTornIndexWindow) {
            this.index = index
            this.kind = kind
            this.isInTornIndexWindow = isInTornIndexWindow
        }

        @Override
        String toString() {
            return kind.toString() + " #" + index + (isInTornIndexWindow ? " in the torn-index window" : "")
        }

        /**
         * Collects the fault points while a workload runs without a fault.
         */
        static final class Recorder implements BTreeFile.WriteObserver, BTreeFile.GrowthObserver {
            final List<FaultPoint> writes = new ArrayList<>()
            final List<FaultPoint> growths = new ArrayList<>()
            private boolean hasWrittenExistingNode

            void operationStarts() {
                hasWrittenExistingNode = false
            }

            @Override
            void beforeWrite(long pos, int length, byte blockType, boolean isWholeBlock) {
                Kind kind = kindOf(blockType, isWholeBlock)
                boolean isTreeChange = kind == Kind.EXISTING_INDEX_NODE || kind == Kind.HEADER
                writes.add(new FaultPoint(writes.size(), kind, hasWrittenExistingNode && isTreeChange))
                hasWrittenExistingNode |= kind == Kind.EXISTING_INDEX_NODE
            }

            @Override
            void beforeGrowth(long newFileSize) {
                growths.add(new FaultPoint(growths.size(), Kind.FILE_GROWTH, false))
            }

            private static Kind kindOf(byte blockType, boolean isWholeBlock) {
                switch (blockType) {
                    case TestFreeListFileChecker.INDEX_TYPE:
                        return isWholeBlock ? Kind.NEW_INDEX_NODE : Kind.EXISTING_INDEX_NODE
                    case TestFreeListFileChecker.HEADER_TYPE:
                        return Kind.HEADER
                    case TestFreeListFileChecker.FREE_LIST_TYPE:
                        return Kind.FREE_LIST_BLOCK
                    default:
                        return Kind.DATA_BLOCK
                }
            }
        }
    }

    /**
     * One run of a workload that is interrupted at a fault point, and the checks of what is left.
     */
    @CompileStatic
    static final class Replay {
        private final File file
        private final Workload workload
        // A removed key has no value
        private final Map<String, byte[]> entries
        private final List<Operation> operations
        final FaultPoint faultPoint
        private BTreePersistentIndexedCache<String, byte[]> cache
        @Nullable Operation interrupted

        Replay(File file, Workload workload, Map<String, byte[]> entries, List<Operation> operations, FaultPoint faultPoint) {
            this.file = file
            this.workload = workload
            this.entries = new TreeMap<>(entries)
            this.operations = operations
            this.faultPoint = faultPoint
            this.cache = workload.open(file)
        }

        /**
         * Stops as a killed process does: nothing more is written, and the file is not trimmed.
         */
        void killProcess() {
            runUntil(new SimulatedKill())
            abandonCache()
        }

        void failOnce(Throwable failure) {
            runUntil(failure)
            cache.file().beforeWrite = null
            cache.file().beforeGrowth = null
        }

        private void runUntil(Throwable fault) {
            def injector = new FaultInjector(faultPoint.index, fault)
            if (faultPoint.kind == Kind.FILE_GROWTH) {
                cache.file().growthChunkSize = 1
                cache.file().beforeGrowth = injector
            } else {
                cache.file().beforeWrite = injector
            }
            for (def operation : operations) {
                try {
                    operation.applyTo(cache)
                } catch (Throwable e) {
                    if (!injector.hasFired) {
                        throw e
                    }
                    interrupted = operation
                    return
                }
                assert !injector.hasFired: "the failure was not reported"
                entries.put(operation.key, operation.value)
            }
            throw new AssertionError((Object) "the workload did not reach the fault point")
        }

        void reopenCache() {
            cache = workload.open(file)
        }

        void abandonCache() {
            cache.file().beforeWrite = null
            cache.file().beforeGrowth = null
            cache.file().abandon()
        }

        void assertFreeListIsIntact() {
            assert TestFreeListFileChecker.checkBTree(file, workload.maxFreeListEntries).freeListProblems().isEmpty()
        }

        /**
         * Every entry has its value, also after more operations and after opening the file once more.
         */
        void assertEntriesAreIntact() {
            byte[] actual = cache.get(interrupted.key)
            assert Arrays.equals(actual, entries.get(interrupted.key)) || Arrays.equals(actual, interrupted.value): "neither the old nor the new value of " + interrupted.key
            entries.put(interrupted.key, actual)

            assertCacheHasEntries()
            moreOperations().each { Operation operation ->
                operation.applyTo(cache)
                entries.put(operation.key, operation.value)
            }
            assertCacheHasEntries()
            cache.close()
            assert TestFreeListFileChecker.checkBTree(file, workload.maxFreeListEntries).ok()

            reopenCache()
            assertCacheHasEntries()
            cache.close()
        }

        /**
         * Entries can be missing, but no value is wrong and the cache can still be used.
         */
        void assertEntriesAreIntactOrMissing() {
            entries.each { String key, byte[] value ->
                byte[] actual = cache.get(key)
                boolean isIntact = Arrays.equals(actual, value) || (key == interrupted.key && Arrays.equals(actual, interrupted.value))
                assert actual == null || isIntact: "wrong value of " + key
            }
            moreOperations().each { Operation operation -> operation.applyTo(cache) }
            cache.close()
        }

        private void assertCacheHasEntries() {
            entries.each { String key, byte[] value ->
                assert Arrays.equals(cache.get(key), value): "wrong value of " + key
            }
            cache.verify()
            assert cache.rebuilds == 0
        }

        private List<Operation> moreOperations() {
            def presentKeys = entries.findAll { String key, byte[] value -> value != null }.keySet()
            return workload.operationsOn(presentKeys, workload.seed + 1000)
        }

        private static final class SimulatedKill extends Error {
        }

        private static final class FaultInjector implements BTreeFile.WriteObserver, BTreeFile.GrowthObserver {
            private final int failAt
            private final Throwable fault
            private int calls
            boolean hasFired

            FaultInjector(int failAt, Throwable fault) {
                this.failAt = failAt
                this.fault = fault
            }

            @Override
            void beforeWrite(long pos, int length, byte blockType, boolean isWholeBlock) {
                countCall()
            }

            @Override
            void beforeGrowth(long newFileSize) {
                countCall()
            }

            private void countCall() {
                if (calls++ == failAt) {
                    hasFired = true
                    throw fault
                }
            }
        }
    }

    /**
     * Runs code that may never return on a damaged file. It runs on a daemon thread, because an endless loop does not react to an interrupt.
     */
    @CompileStatic
    static final class HangGuard {
        private static final long TIMEOUT_SECONDS = 20
        private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool { Runnable runnable ->
            Thread thread = new Thread(runnable, "btree-hang-guard")
            thread.setDaemon(true)
            return thread
        }

        static void failIfHanging(Closure<?> code) {
            try {
                EXECUTOR.submit(code as Callable<Object>).get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            } catch (ExecutionException e) {
                throw e.cause
            } catch (TimeoutException ignored) {
                throw new AssertionError((Object) ("Still running after " + TIMEOUT_SECONDS + " seconds"))
            }
        }
    }

    /**
     * Where the blocks of a valid cache file and their fields are. {@link TestFreeListFileChecker} describes the format.
     */
    @CompileStatic
    static final class FileLayout {
        private final ByteBuffer content
        final long fileLength
        final long header
        final long root
        final long leaf
        final long firstFreeListBlock = 0
        final long lastFreeListBlock

        FileLayout(File file, int maxFreeListEntries) {
            def blocks = TestFreeListFileChecker.checkBTree(file, maxFreeListEntries)
            assert blocks.ok() && blocks.chain.size() > 1 && blocks.indexBlocks.size() > 1
            content = TestFreeListFileChecker.read(file)
            fileLength = blocks.fileLength
            header = blocks.header
            root = blocks.indexBlocks.first()
            leaf = blocks.indexBlocks.last()
            lastFreeListBlock = blocks.chain.last()
        }

        static long payloadSize(long block) {
            return block + 1
        }

        long rootPosition() {
            return header + 5
        }

        long maxIndexEntries() {
            return header + 13
        }

        static long indexCount(long node) {
            return node + 5
        }

        static long firstData(long node) {
            return node + 17
        }

        static long firstChild(long node) {
            return node + 25
        }

        long tail(long node) {
            return node + 9 + 24 * content.getInt((int) indexCount(node))
        }

        long dataBlock(long node) {
            return content.getLong((int) firstData(node))
        }

        static long dataCapacity(long dataBlock) {
            return dataBlock + 5
        }

        static long dataLength(long dataBlock) {
            return dataBlock + 9
        }

        static long nextFreeListBlock(long freeListBlock) {
            return freeListBlock + 5
        }

        static long largestInNext(long freeListBlock) {
            return freeListBlock + 13
        }

        static long freeListCount(long freeListBlock) {
            return freeListBlock + 17
        }

        static long firstFreePosition(long freeListBlock) {
            return freeListBlock + 21
        }

        static long firstFreeSize(long freeListBlock) {
            return freeListBlock + 29
        }
    }
}
