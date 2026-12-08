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

import com.google.common.collect.ImmutableSet;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;

/**
 * Drives a FreeListBlockStore with explicit operations and checks the raw file after every close.
 */
final class FreeListStoreHarness {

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

    static final class TestPayload extends BlockPayload {
        byte[] data = new byte[0];

        TestPayload() {
        }

        TestPayload(byte[] data) {
            this.data = data;
        }

        @Override
        protected int getSize() {
            return Block.INT_SIZE + data.length;
        }

        @Override
        protected byte getType() {
            return 0x11;
        }

        @Override
        protected void read(DataInputStream inputStream) throws Exception {
            data = new byte[inputStream.readInt()];
            inputStream.readFully(data);
        }

        @Override
        protected void write(DataOutputStream outputStream) throws Exception {
            outputStream.writeInt(data.length);
            outputStream.write(data);
        }
    }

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
    private FreeListBlockStore store;

    private FreeListStoreHarness(File file, int maxBlockEntries) {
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
        FreeListStoreHarness harness = new FreeListStoreHarness(file, maxBlockEntries);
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
                    store.close();
                    String problem = checkAfterClose();
                    if (problem != null) {
                        return new Outcome(categoryOf(problem), problem, i);
                    }
                    open();
                }
            }
            store.close();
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

    private void open() {
        store = new FreeListBlockStore(new CachingBlockStore(new FileBackedBlockStore(file), ImmutableSet.of(FreeListBlockStore.FreeListBlock.class)), maxBlockEntries);
        store.open(() -> { }, type -> {
            if (type == TestPayload.class) {
                return new TestPayload();
            }
            throw new UnsupportedOperationException();
        });
    }

    private void apply(Op op) {
        switch (op.kind) {
            case WRITE: {
                int id = nextId++;
                byte[] data = new byte[op.arg];
                for (int j = 0; j < data.length; j++) {
                    data[j] = (byte) (id * 31 + j);
                }
                TestPayload payload = new TestPayload(data);
                store.write(payload);
                store.flush();
                Live block = new Live(id, payload.getPos().getPos(), payload.getBlock().getSize(), data);
                live.add(block);
                trace(op + " -> block#" + id + " at " + block.pos + " slot " + block.slotSize);
                break;
            }
            case REMOVE: {
                if (live.isEmpty()) {
                    trace(op + " -> no-op");
                    return;
                }
                Live block = live.remove(op.arg % live.size());
                TestPayload payload = store.read(BlockPointer.pos(block.pos), TestPayload.class);
                store.remove(payload);
                store.flush();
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
        List<FreeListFileChecker.Interval> intervals = new ArrayList<>();
        for (Live block : live) {
            intervals.add(new FreeListFileChecker.Interval(block.pos, block.pos + block.slotSize, "live#" + block.id + "@" + block.pos));
        }
        FreeListFileChecker.Result result = FreeListFileChecker.check(file, maxBlockEntries, intervals);
        trace("[check] " + result);
        if (!result.ok()) {
            return String.join("; ", result.problems);
        }
        ByteBuffer buf = FreeListFileChecker.read(file);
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
