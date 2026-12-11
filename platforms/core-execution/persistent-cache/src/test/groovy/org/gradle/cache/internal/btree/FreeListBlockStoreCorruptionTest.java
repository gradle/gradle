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

import org.gradle.cache.internal.btree.FreeListStoreHarness.Kind;
import org.gradle.cache.internal.btree.FreeListStoreHarness.Op;
import org.gradle.cache.internal.btree.FreeListStoreHarness.Outcome;
import org.gradle.internal.serialize.BaseSerializerFactory;
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider;
import org.junit.Rule;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class FreeListBlockStoreCorruptionTest {
    private static final int SMALL_FREE_LIST = 4;

    @Rule
    public TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass());

    /**
     * Splitting the root allocates the new free-list block, and that allocation empties the old next block.
     * The old next block still has the root as prev, so the unlink rewrites the root instead of the new block,
     * and the new block keeps pointing at the freed slot. A later split places a new free-list block at that slot.
     */
    @Test
    public void freeListStaysAcyclicWhenSplitAllocationEmptiesNextBlock() {
        List<Op> ops = ops(
            write(37), write(62), remove(0), remove(0), write(70), remove(0), write(78), write(102), write(73), write(89),
            remove(0), remove(0), write(21), remove(0), remove(0)
        );

        assertConsistentAfterClose(3, ops);
    }

    /**
     * A split leaves the next block with a stale prev. The stale prev is later removed, then the next block empties
     * and is unlinked through the removed block: that block is attached again at a new slot while the real
     * predecessor keeps pointing at the freed slot. A later split places a new free-list block at that slot.
     */
    @Test
    public void freeListStaysAcyclicWhenBlockIsUnlinkedThroughRemovedPredecessor() {
        List<Op> ops = ops(
            write(63), write(102), write(6), write(21), write(46), write(25), write(69), remove(2), write(22), write(68),
            write(3), remove(0), remove(0), write(60), remove(7), remove(3), remove(0), write(31), write(31), remove(3),
            remove(5), remove(0), remove(2), remove(0), remove(0), write(28), write(5), write(42), write(19)
        );

        assertConsistentAfterClose(3, ops);
    }

    @Test
    public void putRecoversFromRootPointingAtItself() throws IOException {
        File file = tmpDir.file("cache.bin");
        writeEntries(file, 100);
        patchFreeListBlock(file, 0, 0);
        assertEquals("CYCLE", FreeListFileChecker.checkBTree(file, 512).category());

        BTreePersistentIndexedCache<String, Long> cache = newCache(file);
        cache.put("new", 42L);

        assertCacheWorks(file, cache);
    }

    @Test
    public void putRecoversFromCycleBetweenNonRootBlocks() throws IOException {
        File file = tmpDir.file("cache.bin");
        BTreePersistentIndexedCache<String, Long> cache = newSmallCache(file);
        for (int i = 0; i < 40; i++) {
            cache.put("key" + i, (long) i);
        }
        for (int i = 0; i < 40; i++) {
            if (i % 4 != 0) {
                cache.remove("key" + i);
            }
        }
        cache.close();
        List<Long> chain = FreeListFileChecker.checkBTree(file, SMALL_FREE_LIST).chain;
        assertTrue("chain " + chain, chain.size() >= 3);

        // A large largestInNextBlock makes every allocation walk on from the last block
        patchFreeListBlock(file, chain.get(chain.size() - 1), chain.get(1), Integer.MAX_VALUE);
        assertEquals("CYCLE", FreeListFileChecker.checkBTree(file, SMALL_FREE_LIST).category());

        cache = newSmallCache(file);
        cache.put("new", 42L);

        assertSmallCacheWorks(file, cache);
    }

    @Test
    public void removeRecoversFromCyclicFreeList() throws IOException {
        File file = tmpDir.file("cache.bin");
        writeEntries(file, 100);
        // A large largestInNextBlock makes every freed block walk on to the next block
        patchFreeListBlock(file, 0, 0, Integer.MAX_VALUE);
        assertEquals("CYCLE", FreeListFileChecker.checkBTree(file, 512).category());

        BTreePersistentIndexedCache<String, Long> cache = newCache(file);
        cache.remove("key5");

        cache.put("new", 42L);
        assertCacheWorks(file, cache);
    }

    @Test
    public void putRebuildsWhenFreeListPointsAtDataBlock() throws IOException {
        File file = tmpDir.file("cache.bin");
        writeEntries(file, 100);
        patchFreeListBlock(file, 0, firstDataBlock(file));
        assertEquals("BAD_NEXT", FreeListFileChecker.checkBTree(file, 512).category());

        BTreePersistentIndexedCache<String, Long> cache = newCache(file);
        cache.put("new", 42L);

        assertCacheWorks(file, cache);
    }

    @Test
    public void putRebuildsWhenFreeListPointsIntoZeroPadding() throws IOException {
        File file = tmpDir.file("cache.bin");
        writeEntries(file, 100);
        long length = file.length();
        try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
            raf.setLength(length + FileBackedBlockStore.FILE_GROWTH_CHUNK_SIZE);
        }
        patchFreeListBlock(file, 0, length + 100);
        assertEquals("BAD_NEXT", FreeListFileChecker.checkBTree(file, 512).category());

        BTreePersistentIndexedCache<String, Long> cache = newCache(file);
        cache.put("new", 42L);

        assertCacheWorks(file, cache);
    }

    @Test
    public void longHealthyChainWorksAfterReopen() {
        File file = tmpDir.file("cache.bin");
        Random random = new Random(1);
        Map<String, String> model = new HashMap<>();
        BTreePersistentIndexedCache<String, String> cache = newSmallStringCache(file);
        for (int i = 0; i < 3000; i++) {
            put(cache, model, "key" + i, random);
        }
        for (int i = 0; i < 3000; i++) {
            if (i % 3 != 0) {
                cache.remove("key" + i);
                model.remove("key" + i);
            }
        }
        cache.close();
        FreeListFileChecker.Result before = FreeListFileChecker.checkBTree(file, SMALL_FREE_LIST);
        assertTrue(before.toString(), before.ok());
        // Longer than the 100 blocks CachingBlockStore keeps, so some blocks are read again from the file
        assertTrue("chain length " + before.chain.size(), before.chain.size() > 150);

        cache = newSmallStringCache(file);
        for (int i = 0; i < 2000; i++) {
            if (i % 2 == 0) {
                put(cache, model, "new" + i, random);
            } else {
                String key = "key" + (3 * random.nextInt(1000));
                cache.remove(key);
                model.remove(key);
            }
            if (i % 200 == 0) {
                cache.reset();
            }
        }

        cache.verify();
        for (Map.Entry<String, String> entry : model.entrySet()) {
            assertEquals(entry.getKey(), entry.getValue(), cache.get(entry.getKey()));
        }
        cache.close();
        FreeListFileChecker.Result after = FreeListFileChecker.checkBTree(file, SMALL_FREE_LIST);
        assertTrue(after.toString(), after.ok());
    }

    private static void put(BTreePersistentIndexedCache<String, String> cache, Map<String, String> model, String key, Random random) {
        char[] chars = new char[random.nextInt(100)];
        Arrays.fill(chars, 'x');
        String value = new String(chars);
        cache.put(key, value);
        model.put(key, value);
    }

    private static void writeEntries(File file, int count) {
        BTreePersistentIndexedCache<String, Long> cache = newCache(file);
        for (int i = 0; i < count; i++) {
            cache.put("key" + i, (long) i);
        }
        cache.close();
        assertTrue(FreeListFileChecker.checkBTree(file, 512).ok());
    }

    private static void assertCacheWorks(File file, BTreePersistentIndexedCache<String, Long> cache) {
        assertEquals(Long.valueOf(42L), cache.get("new"));
        cache.put("another", 43L);
        cache.verify();
        cache.close();

        cache = newCache(file);
        assertEquals(Long.valueOf(42L), cache.get("new"));
        assertEquals(Long.valueOf(43L), cache.get("another"));
        cache.verify();
        cache.close();
        FreeListFileChecker.Result result = FreeListFileChecker.checkBTree(file, 512);
        assertTrue(result.toString(), result.ok());
    }

    private static void assertSmallCacheWorks(File file, BTreePersistentIndexedCache<String, Long> cache) {
        assertEquals(Long.valueOf(42L), cache.get("new"));
        cache.put("another", 43L);
        cache.verify();
        cache.close();

        cache = newSmallCache(file);
        assertEquals(Long.valueOf(42L), cache.get("new"));
        assertEquals(Long.valueOf(43L), cache.get("another"));
        cache.verify();
        cache.close();
        FreeListFileChecker.Result result = FreeListFileChecker.checkBTree(file, SMALL_FREE_LIST);
        assertTrue(result.toString(), result.ok());
    }

    // FreeListBlock payload starts after the type byte and the payload size: long nextBlock, int largestInNextBlock
    private static void patchFreeListBlock(File file, long blockPos, long nextBlock) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
            raf.seek(blockPos + 5);
            raf.writeLong(nextBlock);
        }
    }

    private static void patchFreeListBlock(File file, long blockPos, long nextBlock, int largestInNextBlock) throws IOException {
        patchFreeListBlock(file, blockPos, nextBlock);
        try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
            raf.seek(blockPos + 13);
            raf.writeInt(largestInNextBlock);
        }
    }

    // Header follows the root free-list block; it holds the root index block position, whose first entry is (hash, data, child)
    private static long firstDataBlock(File file) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            raf.seek(1);
            long headerPos = 9 + raf.readInt();
            raf.seek(headerPos + 5);
            long rootIndexPos = raf.readLong();
            raf.seek(rootIndexPos + 9 + 8);
            return raf.readLong();
        }
    }

    private static BTreePersistentIndexedCache<String, Long> newCache(File file) {
        return new BTreePersistentIndexedCache<>(file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.LONG_SERIALIZER);
    }

    private static BTreePersistentIndexedCache<String, Long> newSmallCache(File file) {
        return new BTreePersistentIndexedCache<>(file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.LONG_SERIALIZER, (short) 4, SMALL_FREE_LIST);
    }

    private static BTreePersistentIndexedCache<String, String> newSmallStringCache(File file) {
        return new BTreePersistentIndexedCache<>(file, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.STRING_SERIALIZER, (short) 4, SMALL_FREE_LIST);
    }

    private void assertConsistentAfterClose(int maxBlockEntries, List<Op> ops) {
        File file = tmpDir.file("store.bin");
        Outcome outcome = FreeListStoreHarness.run(file, maxBlockEntries, ops, null);
        assertEquals(outcome.toString(), "OK", outcome.category);
    }

    private static List<Op> ops(Op... ops) {
        return new ArrayList<>(Arrays.asList(ops));
    }

    private static Op write(int size) {
        return new Op(Kind.WRITE, size);
    }

    private static Op remove(int liveIndex) {
        return new Op(Kind.REMOVE, liveIndex);
    }
}
