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

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.gradle.cache.internal.btree.BTreeBlockImage.NO_BLOCK;

/**
 * Checks the invariants of {@link BTreeIndex} on the file, and that no two blocks reachable from the header overlap.
 */
final class BTreeVerifier {
    private final BTreeIndexNodeStore nodes;
    private final BTreeDataBlocks<?> dataBlocks;
    private final BTreeEntryExpiry expiry;
    private final short maxEntries;
    private final int minEntries;
    // Position and size of every block found
    private final List<long[]> blocks = new ArrayList<>();

    BTreeVerifier(BTreeIndexNodeStore nodes, BTreeDataBlocks<?> dataBlocks, BTreeEntryExpiry expiry, BTreeIndex tree) {
        this.nodes = nodes;
        this.dataBlocks = dataBlocks;
        this.expiry = expiry;
        this.maxEntries = tree.maxEntries();
        this.minEntries = tree.minEntries();
    }

    void verify() throws Exception {
        BTreeHeaderBlock header = nodes.readHeader();
        blocks.add(new long[]{header.pos, header.blockSize});
        verifyTree(nodes.load(header.rootPos()), 0, Long.MAX_VALUE);
        blocks.sort(Comparator.comparingLong(block -> block[0]));
        for (int i = 0; i < blocks.size() - 1; i++) {
            long[] block = blocks.get(i);
            long[] next = blocks.get(i + 1);
            if (block[0] + block[1] > next[0]) {
                throw new IOException(String.format("Block %d of size %d overlaps with block %d", block[0], block[1], next[0]));
            }
        }
    }

    private void verifyTree(BTreeIndexNode node, int level, long maxValue) throws Exception {
        if (level > BTreeIndexPath.MAX_DEPTH) {
            throw nodes.corrupted(node.pos);
        }
        blocks.add(new long[]{node.pos, node.blockSize});
        if (level > 0 && node.count < minEntries) {
            throw new IOException(String.format("Too few entries found in %s %d", BTreeIndexNode.NAME, node.pos));
        }
        if (node.count > maxEntries) {
            throw new IOException(String.format("Too many entries found in %s %d", BTreeIndexNode.NAME, node.pos));
        }
        boolean isLeaf = node.isLeaf();
        if (isLeaf ^ node.tail() == NO_BLOCK) {
            throw new IOException(String.format("Mismatched leaf/tail-node in %s %d", BTreeIndexNode.NAME, node.pos));
        }
        long min = Long.MIN_VALUE;
        for (int i = 0; i < node.count; i++) {
            long child = node.child(i);
            long hash = node.hash(i);
            if (isLeaf ^ child == NO_BLOCK) {
                throw new IOException(String.format("Mismatched leaf/non-leaf entry in %s %d", BTreeIndexNode.NAME, node.pos));
            }
            if (hash >= maxValue || hash <= min) {
                throw new IOException(String.format("Out-of-order key in %s %d", BTreeIndexNode.NAME, node.pos));
            }
            min = hash;
            if (child != NO_BLOCK) {
                verifyTree(nodes.load(child), level + 1, hash);
            }
            long dataPos = expiry.position(node.data(i));
            blocks.add(new long[]{dataPos, dataBlocks.blockSize(dataPos)});
        }
        if (node.tail() != NO_BLOCK) {
            verifyTree(nodes.load(node.tail()), level + 1, maxValue);
        }
        // Walking the tree loads every node; the nodes on the walk's stack stay reachable without the cache
        nodes.trim();
    }
}
