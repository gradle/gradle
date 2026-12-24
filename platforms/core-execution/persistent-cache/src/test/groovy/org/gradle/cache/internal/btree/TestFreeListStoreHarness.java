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
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;

/**
 * Drives a BTreeFreeList with explicit operations and checks the raw file after every close.
 */
final class TestFreeListStoreHarness {

    enum Kind { WRITE, REMOVE, REOPEN }

    static final class Op {
        final Kind kind;
        final int arg;

        Op(Kind kind, int arg) {
            this.kind = kind;
            this.arg = arg;
        }

        @Override
        public String toString() {
            switch (kind) {
                case WRITE:
                    return "write(" + arg + ")";
                case REMOVE:
                    return "remove(" + arg + ")";
                default:
                    return "reopen";
            }
        }
    }

    private static final byte TEST_TYPE = 0x11;

    private static final class Live {
        final int id;
        final long pos;
        final int slotSize;
        final byte[] data;

        Live(int id, long pos, int slotSize, byte[] data) {
            this.id = id;
            this.pos = pos;
            this.slotSize = slotSize;
            this.data = data;
        }
    }

    static final class Outcome {
        final String category;
        final String detail;
        final int opIndex;

        Outcome(String category, String detail, int opIndex) {
            this.category = category;
            this.detail = detail;
            this.opIndex = opIndex;
        }

        boolean failed() {
            return !category.equals("OK");
        }

        @Override
        public String toString() {
            return category + " after op " + opIndex + ": " + detail;
        }
    }

    private final File file;
    private final int maxBlockEntries;
    private final List<Live> live = new ArrayList<>();
    private PrintStream trace;
    private int nextId;
    private BTreeFile btreeFile;
    private BTreeFreeList freeList;

    private TestFreeListStoreHarness(File file, int maxBlockEntries) {
        this.file = file;
        this.maxBlockEntries = maxBlockEntries;
    }

    static List<Op> generate(long seed, int count, int maxBlockEntries) {
        Random random = new Random(seed);
        int freeListPayload = 16 + 12 * maxBlockEntries;
        List<Op> ops = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int r = random.nextInt(100);
            if (r < 50) {
                ops.add(new Op(Kind.WRITE, random.nextInt(2 * freeListPayload)));
            } else if (r < 95) {
                ops.add(new Op(Kind.REMOVE, random.nextInt(Integer.MAX_VALUE)));
            } else {
                ops.add(new Op(Kind.REOPEN, 0));
            }
        }
        return ops;
    }

    static Outcome run(File file, int maxBlockEntries, List<Op> ops, PrintStream trace) {
        file.delete();
        TestFreeListStoreHarness harness = new TestFreeListStoreHarness(file, maxBlockEntries);
        harness.trace = trace;
        return harness.execute(ops);
    }

    private Outcome execute(List<Op> ops) {
        int i = 0;
        try {
            open();
            for (; i < ops.size(); i++) {
                Op op = ops.get(i);
                apply(op);
                if (op.kind == Kind.REOPEN) {
                    close();
                    String problem = checkAfterClose();
                    if (problem != null) {
                        return new Outcome(categoryOf(problem), problem, i);
                    }
                    open();
                }
            }
            close();
            String problem = checkAfterClose();
            if (problem != null) {
                return new Outcome(categoryOf(problem), problem, i);
            }
            return new Outcome("OK", "", i);
        } catch (Throwable t) {
            Throwable root = t;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            return new Outcome("EXCEPTION:" + root.getClass().getSimpleName(), t.getClass().getSimpleName() + ": " + root, i);
        }
    }

    private static String categoryOf(String problem) {
        int colon = problem.indexOf(':');
        return colon < 0 ? problem : problem.substring(0, colon);
    }

    private void open() throws IOException {
        btreeFile = new BTreeFile(file);
        freeList = new BTreeFreeList(btreeFile, maxBlockEntries);
        if (btreeFile.open()) {
            freeList.create();
        } else {
            freeList.open();
        }
    }

    private void close() throws IOException {
        freeList.flush();
        freeList.close();
        btreeFile.close();
    }

    private void apply(Op op) throws IOException {
        switch (op.kind) {
            case WRITE: {
                int id = nextId++;
                byte[] data = new byte[op.arg];
                for (int j = 0; j < data.length; j++) {
                    data[j] = (byte) (id * 31 + j);
                }
                // Block layout: type, payload size, int length, data, trailer
                int used = 5 + 4 + data.length + 4;
                long pos = freeList.allocate(used);
                int slotSize = freeList.allocatedSize();
                ByteBuffer block = ByteBuffer.allocate(used);
                block.put(TEST_TYPE).putInt(slotSize - 9).putInt(data.length).put(data).putInt(used - 4);
                btreeFile.writeBlock(pos, block.array(), 0, used, slotSize);
                freeList.flush();
                Live live = new Live(id, pos, slotSize, data);
                this.live.add(live);
                trace(op + " -> block#" + id + " at " + live.pos + " slot " + live.slotSize);
                break;
            }
            case REMOVE: {
                if (live.isEmpty()) {
                    trace(op + " -> no-op");
                    return;
                }
                Live block = live.remove(op.arg % live.size());
                freeList.free(block.pos, block.slotSize);
                freeList.flush();
                trace(op + " -> removed block#" + block.id + " at " + block.pos + " slot " + block.slotSize);
                break;
            }
            default:
                trace("reopen");
        }
    }

    private void trace(String message) {
        if (trace != null) {
            trace.println("  " + message);
        }
    }

    private String checkAfterClose() {
        List<TestFreeListFileChecker.Interval> intervals = new ArrayList<>();
        for (Live block : live) {
            intervals.add(new TestFreeListFileChecker.Interval(block.pos, block.pos + block.slotSize, "live#" + block.id + "@" + block.pos));
        }
        TestFreeListFileChecker.Result result = TestFreeListFileChecker.check(file, maxBlockEntries, intervals);
        trace("[check] " + result);
        if (!result.ok()) {
            return String.join("; ", result.problems);
        }
        ByteBuffer buf = TestFreeListFileChecker.read(file);
        for (Live block : live) {
            if (buf.get((int) block.pos) != 0x11 || buf.getInt((int) block.pos + 5) != block.data.length) {
                return "LIVE_CLOBBERED: block#" + block.id + " at " + block.pos + " was overwritten";
            }
            for (int j = 0; j < block.data.length; j++) {
                if (buf.get((int) block.pos + 9 + j) != block.data[j]) {
                    return "LIVE_CLOBBERED: block#" + block.id + " at " + block.pos + " content changed";
                }
            }
        }
        return null;
    }

    static List<Op> shrink(List<Op> ops, Predicate<List<Op>> fails) {
        List<Op> current = new ArrayList<>(ops);
        int chunk = Math.max(1, current.size() / 2);
        while (true) {
            boolean progress = false;
            int start = 0;
            while (start < current.size()) {
                List<Op> candidate = new ArrayList<>(current.subList(0, start));
                candidate.addAll(current.subList(Math.min(current.size(), start + chunk), current.size()));
                if (candidate.size() < current.size() && fails.test(candidate)) {
                    current = candidate;
                    progress = true;
                } else {
                    start += chunk;
                }
            }
            if (!progress) {
                if (chunk == 1) {
                    break;
                }
                chunk = Math.max(1, chunk / 2);
            }
        }
        return current;
    }
}
