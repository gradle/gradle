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

import java.util.Arrays;

/**
 * The result of {@link BTreeIndex#find}: the nodes from the root (level 0) down to the node the search ended at,
 * the child index each node has in its parent, and where the hash is or would be in the last node.
 * One instance is reused by every search, so a path is valid until the next search.
 */
final class BTreeIndexPath {
    // Deeper than any valid tree: with at least two children per node, 64 levels hold 2^63 entries
    static final int MAX_DEPTH = 64;

    private final BTreeIndexNode[] nodes = new BTreeIndexNode[MAX_DEPTH + 1];
    private final int[] indexInParent = new int[MAX_DEPTH + 1];
    private final long positionMask;
    private int depth;
    // As Arrays.binarySearch returns it: the index of the hash, or -(insertion point) - 1
    private int searchResult;

    BTreeIndexPath(long positionMask) {
        this.positionMask = positionMask;
    }

    void start(BTreeIndexNode root) {
        depth = 0;
        nodes[0] = root;
        indexInParent[0] = 0;
    }

    boolean isFull() {
        return depth == MAX_DEPTH;
    }

    void push(BTreeIndexNode node, int indexInParent) {
        depth++;
        nodes[depth] = node;
        this.indexInParent[depth] = indexInParent;
    }

    void replace(int level, BTreeIndexNode node, int indexInParent) {
        nodes[level] = node;
        this.indexInParent[level] = indexInParent;
    }

    void setSearchResult(int searchResult) {
        this.searchResult = searchResult;
    }

    boolean isFound() {
        return searchResult >= 0;
    }

    /**
     * The index of the hash in the last node, if found.
     */
    int index() {
        return searchResult;
    }

    /**
     * The index the hash would be inserted at in the last node, if not found.
     */
    int insertionPoint() {
        return -searchResult - 1;
    }

    /**
     * The data block position of the entry found.
     */
    long dataPos() {
        return node().data(searchResult) & positionMask;
    }

    /**
     * The stamp of the entry found, 0 if it has none.
     */
    int stamp() {
        return BTreeIndexNode.stamp(node().data(searchResult));
    }

    /**
     * The node the search ended at.
     */
    BTreeIndexNode node() {
        return nodes[depth];
    }

    int depth() {
        return depth;
    }

    BTreeIndexNode nodeAt(int level) {
        return nodes[level];
    }

    int indexInParent(int level) {
        return indexInParent[level];
    }

    void clear() {
        Arrays.fill(nodes, null);
    }
}
