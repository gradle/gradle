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

import it.unimi.dsi.fastutil.longs.LongArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

/**
 * Entry expiry on top of the tree. Each entry's data holds a stamp, see {@link BTreeIndexNode},
 * and the {@link BTreeExpiryClock} is stored in the data block of an entry with a reserved hash.
 * Without expiry, nothing here writes to the file.
 */
final class BTreeEntryExpiry {
    private static final Logger LOGGER = LoggerFactory.getLogger(BTreeEntryExpiry.class);

    // A key with this hash is moved to the next one. Not Long.MIN_VALUE, which verify() of all versions rejects
    static final long CLOCK_HASH = Long.MIN_VALUE + 1;

    interface Flush {
        void run() throws IOException;
    }

    private final boolean isEnabled;
    private final BTreeExpiryClock clock;
    private final BTreeFile file;
    private final BTreeIndex tree;
    private final BTreeDataBlocks<?> dataBlocks;
    private final Flush flush;
    private final Object cache;
    // Set when a write for expiry failed: no touch and no sweep until the next open
    private boolean isSuspended;

    BTreeEntryExpiry(BTreeExpiryClock clock, BTreeFile file, BTreeIndex tree, BTreeDataBlocks<?> dataBlocks, Flush flush, Object cache) {
        this.isEnabled = clock.isEnabled();
        this.clock = clock;
        this.file = file;
        this.tree = tree;
        this.dataBlocks = dataBlocks;
        this.flush = flush;
        this.cache = cache;
    }

    BTreeExpiryClock clock() {
        return clock;
    }

    long hash(long keyHash) {
        return isEnabled && keyHash == CLOCK_HASH ? CLOCK_HASH + 1 : keyHash;
    }

    /**
     * The stamp of an entry written now, 0 without expiry.
     */
    int currentStamp() {
        return isEnabled ? clock.stamp() : 0;
    }

    /**
     * Without expiry, rejects a file written with it: its positions are above any file length, and would be found one at a time on use.
     * With expiry, loads the clock, or stores a new one in a new file.
     */
    void open(boolean isNewFile) throws IOException {
        isSuspended = false;
        if (!isEnabled) {
            if (!isNewFile) {
                rejectStampedRoot();
            }
        } else if (isNewFile) {
            clock.startFresh();
            storeClock();
        } else {
            loadClock();
        }
    }

    private void rejectStampedRoot() throws IOException {
        BTreeIndexNode root = tree.root();
        for (int i = 0; i < root.count; i++) {
            if (BTreeIndexNode.stamp(root.data(i)) != 0) {
                throw file.corrupted(BTreeIndexNode.NAME, root.pos);
            }
        }
    }

    /**
     * Records a use of the entry the path found, with one 2 byte write, when its stamp is old enough.
     */
    void touchIfDue(BTreeIndexPath path) {
        if (!isEnabled || !file.isWritable() || isSuspended || !clock.isTouchDue(path.stamp())) {
            return;
        }
        BTreeIndexNode node = path.node();
        try {
            int at = node.setStampUnchanged(path.index(), clock.stamp());
            file.write(node.pos + at, node.bytes, at, 2);
        } catch (IOException e) {
            // Without the stamp, a sweep could expire an entry that was just used
            isSuspended = true;
            LOGGER.debug("Could not record the use of an entry of {}. Not expiring entries until it is reopened.", cache, e);
        }
    }

    boolean isSweepDue() {
        return isEnabled && file.isWritable() && !isSuspended && clock.isSweepDue();
    }

    /**
     * Adds the hashes of the expired entries, marks the sweep as done, and returns the number of entries.
     */
    int collectExpired(LongArrayList expired) throws IOException {
        int[] entries = {0};
        tree.forEachEntry((hash, data) -> {
            if (hash != CLOCK_HASH) {
                entries[0]++;
                if (clock.isExpired(BTreeIndexNode.stamp(data))) {
                    expired.add(hash);
                }
            }
        });
        clock.markSwept();
        return entries[0];
    }

    static boolean isRewriteCheaperThanRemoval(int expired, int entries) {
        return expired * 2 > entries;
    }

    boolean isExpired(long hash, long data) {
        return hash != CLOCK_HASH && clock.isExpired(BTreeIndexNode.stamp(data));
    }

    void suspend() {
        isSuspended = true;
    }

    private void loadClock() throws IOException {
        BTreeIndexPath path = tree.find(CLOCK_HASH);
        boolean isRecovered = false;
        if (!path.isFound() || !readClock(path.dataPos())) {
            int[] newest = {0};
            tree.forEachEntry((hash, data) -> {
                if (hash != CLOCK_HASH) {
                    newest[0] = Math.max(newest[0], BTreeIndexNode.stamp(data));
                }
            });
            clock.recover(newest[0]);
            isRecovered = true;
        }
        tree.trimNodeCache();
        if (file.isWritable() && (clock.advance() || isRecovered)) {
            try {
                storeClock();
            } catch (IOException e) {
                isSuspended = true;
                LOGGER.debug("Could not store the expiry clock of {}. Not expiring entries until it is reopened.", cache, e);
            }
        }
    }

    /**
     * Returns false if the clock is not plausible. A damaged block is reported as corruption.
     */
    private boolean readClock(long pos) throws IOException {
        byte[] value = new byte[BTreeExpiryClock.STORED_SIZE];
        return dataBlocks.readValueOfLength(pos, value) && clock.readFrom(value, 0);
    }

    /**
     * Writes the clock into its data block, or adds the clock entry.
     */
    void storeClock() throws IOException {
        byte[] block = BTreeDataBlocks.newBlock(BTreeExpiryClock.STORED_SIZE);
        clock.writeTo(block, BTreeDataBlocks.valueOffset());
        BTreeIndexPath path = tree.find(CLOCK_HASH);
        if (path.isFound()) {
            long movedTo = dataBlocks.overwrite(path.dataPos(), block, BTreeExpiryClock.STORED_SIZE);
            if (movedTo == BTreeDataBlocks.IN_PLACE) {
                return;
            }
            tree.put(path, CLOCK_HASH, movedTo, clock.stamp());
        } else {
            tree.put(path, CLOCK_HASH, dataBlocks.writeNew(block, BTreeExpiryClock.STORED_SIZE), clock.stamp());
        }
        flush.run();
    }
}
