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

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reads a btree block file byte by byte, independent of the production block classes.
 *
 * Block layout (BTreeBlockImage): type byte, int payloadSize, payload, int bytesWritten.
 * The slot extent is 9 + payloadSize. FreeListBlock payload: long nextBlock, int largestInNextBlock,
 * int count, count * (long pos, int size).
 */
final class TestFreeListFileChecker {
    static final byte FREE_LIST_TYPE = 0x44;
    static final byte HEADER_TYPE = 0x55;
    static final byte INDEX_TYPE = 0x77;
    static final byte DATA_TYPE = 0x33;
    static final int BLOCK_OVERHEAD = 9;

    static final class Interval {
        final long start;
        final long end;
        final String what;

        Interval(long start, long end, String what) {
            this.start = start;
            this.end = end;
            this.what = what;
        }

        @Override
        public String toString() {
            return what + "[" + start + ".." + end + ")";
        }
    }

    static final class Result {
        final List<String> problems = new ArrayList<>();
        final List<Long> chain = new ArrayList<>();
        final List<Long> indexBlocks = new ArrayList<>();
        long header;
        int freeEntries;
        long leakedBytes;
        long fileLength;

        boolean ok() {
            return problems.isEmpty();
        }

        List<String> freeListProblems() {
            return problems.stream()
                .filter(problem -> !problem.startsWith("BAD_TREE") && !problem.startsWith("OVERLAP_OTHER"))
                .collect(Collectors.toList());
        }

        String category() {
            if (problems.isEmpty()) {
                return "OK";
            }
            String first = problems.get(0);
            int colon = first.indexOf(':');
            return colon < 0 ? first : first.substring(0, colon);
        }

        @Override
        public String toString() {
            return "chain=" + chain + " freeEntries=" + freeEntries + " leaked=" + leakedBytes + " fileLength=" + fileLength
                + (problems.isEmpty() ? "" : " problems=" + problems);
        }
    }

    private TestFreeListFileChecker() {
    }

    static Result check(File file, int maxBlockEntries, List<Interval> live) {
        ByteBuffer buf = read(file);
        Result result = new Result();
        result.fileLength = buf.limit();
        List<Interval> intervals = new ArrayList<>(live);
        walkFreeList(buf, maxBlockEntries, result, intervals);
        checkOverlaps(intervals, result);
        return result;
    }

    static Result checkBTree(File file, int maxBlockEntries) {
        ByteBuffer buf = read(file);
        Result result = new Result();
        result.fileLength = buf.limit();
        List<Interval> intervals = new ArrayList<>();
        walkBTree(buf, result, intervals);
        walkFreeList(buf, maxBlockEntries, result, intervals);
        checkOverlaps(intervals, result);
        return result;
    }

    static ByteBuffer read(File file) {
        try {
            return ByteBuffer.wrap(Files.readAllBytes(file.toPath()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void walkFreeList(ByteBuffer buf, int maxBlockEntries, Result result, List<Interval> intervals) {
        int len = buf.limit();
        Set<Long> visited = new LinkedHashSet<>();
        long pos = 0;
        while (pos != -1) {
            if (!visited.add(pos)) {
                result.problems.add("CYCLE: nextBlock of " + result.chain.get(result.chain.size() - 1) + " points back to " + pos + ", chain " + result.chain);
                return;
            }
            if (pos < 0 || pos + BLOCK_OVERHEAD + 16 > len) {
                result.problems.add("BAD_NEXT: free-list pointer " + pos + " outside file of length " + len + ", chain " + result.chain);
                return;
            }
            byte type = buf.get((int) pos);
            if (type != FREE_LIST_TYPE) {
                result.problems.add("BAD_NEXT: free-list pointer " + pos + " points at block type 0x" + Integer.toHexString(type & 0xff) + ", chain " + result.chain);
                return;
            }
            result.chain.add(pos);
            int payloadSize = buf.getInt((int) pos + 1);
            long next = buf.getLong((int) pos + 5);
            int count = buf.getInt((int) pos + 17);
            if (count < 0 || count > maxBlockEntries || pos + BLOCK_OVERHEAD + payloadSize > len || 16 + 12L * count > payloadSize) {
                result.problems.add("BAD_BLOCK: free-list block " + pos + " has count " + count + " payloadSize " + payloadSize);
                return;
            }
            int tail = buf.getInt((int) pos + 5 + 16 + 12 * count);
            if (tail != 5 + 16 + 12 * count) {
                result.problems.add("BAD_BLOCK: free-list block " + pos + " has tail " + tail);
                return;
            }
            intervals.add(new Interval(pos, pos + BLOCK_OVERHEAD + payloadSize, "freeListBlock@" + pos));
            for (int i = 0; i < count; i++) {
                int at = (int) pos + 21 + 12 * i;
                long entryPos = buf.getLong(at);
                int entrySize = buf.getInt(at + 8);
                result.freeEntries++;
                if (entryPos < 0 || entrySize <= 0 || entryPos + entrySize > len) {
                    result.problems.add("BAD_ENTRY: free entry " + entryPos + "+" + entrySize + " in block " + pos + " outside file of length " + len);
                } else {
                    intervals.add(new Interval(entryPos, entryPos + entrySize, "free(in " + pos + ")"));
                }
            }
            pos = next;
        }
    }

    private static void walkBTree(ByteBuffer buf, Result result, List<Interval> intervals) {
        int len = buf.limit();
        if (len < BLOCK_OVERHEAD) {
            result.problems.add("BAD_FILE: file too short");
            return;
        }
        long headerPos = BLOCK_OVERHEAD + buf.getInt(1);
        Long headerSize = blockSize(buf, headerPos, HEADER_TYPE, "header", result);
        if (headerSize == null) {
            return;
        }
        result.header = headerPos;
        intervals.add(new Interval(headerPos, headerPos + headerSize, "header@" + headerPos));
        walkIndex(buf, buf.getLong((int) headerPos + 5), new HashSet<>(), result, intervals);
    }

    private static void walkIndex(ByteBuffer buf, long pos, Set<Long> visited, Result result, List<Interval> intervals) {
        if (!visited.add(pos)) {
            result.problems.add("BAD_TREE: index block " + pos + " reached twice");
            return;
        }
        Long size = blockSize(buf, pos, INDEX_TYPE, "index", result);
        if (size == null) {
            return;
        }
        result.indexBlocks.add(pos);
        intervals.add(new Interval(pos, pos + size, "index@" + pos));
        int count = buf.getInt((int) pos + 5);
        for (int i = 0; i < count; i++) {
            int at = (int) pos + 9 + 24 * i;
            long data = buf.getLong(at + 8);
            long child = buf.getLong(at + 16);
            Long dataSize = blockSize(buf, data, DATA_TYPE, "data", result);
            if (dataSize != null) {
                intervals.add(new Interval(data, data + dataSize, "data@" + data));
            }
            if (child != -1) {
                walkIndex(buf, child, visited, result, intervals);
            }
        }
        long tail = buf.getLong((int) pos + 9 + 24 * count);
        if (tail != -1) {
            walkIndex(buf, tail, visited, result, intervals);
        }
    }

    private static Long blockSize(ByteBuffer buf, long pos, byte expectedType, String what, Result result) {
        if (pos < 0 || pos + BLOCK_OVERHEAD > buf.limit()) {
            result.problems.add("BAD_TREE: " + what + " pointer " + pos + " outside file");
            return null;
        }
        byte type = buf.get((int) pos);
        if (type != expectedType) {
            result.problems.add("BAD_TREE: " + what + " pointer " + pos + " has type 0x" + Integer.toHexString(type & 0xff));
            return null;
        }
        long size = BLOCK_OVERHEAD + (long) buf.getInt((int) pos + 1);
        if (pos + size > buf.limit()) {
            result.problems.add("BAD_TREE: " + what + " block " + pos + " extends past end of file");
            return null;
        }
        return size;
    }

    private static void checkOverlaps(List<Interval> intervals, Result result) {
        intervals.sort(Comparator.comparingLong((Interval i) -> i.start).thenComparingLong(i -> i.end));
        Interval furthest = null;
        long covered = 0;
        long coveredUntil = 0;
        int reported = 0;
        for (Interval interval : intervals) {
            if (furthest != null && interval.start < furthest.end && reported < 10) {
                boolean bothFree = isFree(interval) && isFree(furthest);
                boolean anyFreeListBlock = interval.what.startsWith("freeListBlock") || furthest.what.startsWith("freeListBlock");
                String kind = bothFree ? "OVERLAP_FREE" : anyFreeListBlock ? "OVERLAP_FREELIST_BLOCK" : isFree(interval) || isFree(furthest) ? "OVERLAP_LIVE" : "OVERLAP_OTHER";
                result.problems.add(kind + ": " + furthest + " overlaps " + interval);
                reported++;
            }
            if (furthest == null || interval.end > furthest.end) {
                furthest = interval;
            }
            long start = Math.max(interval.start, coveredUntil);
            if (interval.end > start) {
                covered += interval.end - start;
                coveredUntil = interval.end;
            }
        }
        result.leakedBytes = result.fileLength - covered;
    }

    private static boolean isFree(Interval interval) {
        return interval.what.startsWith("free(");
    }
}
