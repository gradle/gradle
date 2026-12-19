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

import static org.gradle.cache.internal.btree.BTreeBlockImage.NO_BLOCK;

/**
 * The B-tree over 64 bit key hashes. A node holds entries sorted by hash, and one more child than entries:
 * <pre>
 *            [ entry 0 | entry 1 | entry 2 ]  tail
 *             /          /          /          \
 *        child 0     child 1     child 2     child 3 = tail
 *     (below hash 0) (hash 0..1)  (hash 1..2)  (above hash 2)
 * </pre>
 * Entry i is (hash, data, child i). A leaf has no children: every child and the tail are {@link BTreeBlockImage#NO_BLOCK}.
 * Invariants, checked by {@link BTreeVerifier}: hashes strictly increase in order; all leaves are at the same depth;
 * a node other than the root holds max / 2 to max entries.
 * <p>
 * Insert: a node with max + 1 entries splits. Its middle entry moves up into the parent, between the two halves;
 * a split root gets a new root above it.
 * Remove: an entry of an inner node is replaced by the highest entry below it, so entries only ever leave leaves.
 * A node left with less than max / 2 entries merges with a sibling and the parent entry between them.
 * If the merged node is overfull, it splits again, which moves entries between the two siblings; otherwise the parent lost an entry and may merge in turn.
 * A root left without entries is replaced by its only child.
 * Blocks come from {@link BTreeIndexNodeStore}; this class only decides which nodes change and how.
 */
final class BTreeIndex {
    private final BTreeIndexNodeStore nodes;
    private final short maxEntries;
    private final int minEntries;
    private final long positionMask;
    private final BTreeIndexPath path;

    /**
     * {@code hasStamps}: whether entry data holds a stamp next to the position, see {@link BTreeIndexNode}.
     */
    BTreeIndex(BTreeIndexNodeStore nodes, short maxEntries, boolean hasStamps) {
        this.nodes = nodes;
        this.maxEntries = maxEntries;
        this.minEntries = maxEntries / 2;
        this.positionMask = hasStamps ? BTreeIndexNode.STAMPED_POSITION_MASK : -1L;
        this.path = new BTreeIndexPath(positionMask);
    }

    long dataPos(long data) {
        return data & positionMask;
    }

    short maxEntries() {
        return maxEntries;
    }

    int minEntries() {
        return minEntries;
    }

    BTreeIndexNode root() throws IOException {
        return nodes.load(nodes.rootPos());
    }

    /**
     * Descends from the root to the node that holds the hash, or to the leaf that would hold it.
     */
    BTreeIndexPath find(long hash) throws IOException {
        BTreeIndexNode node = root();
        path.start(node);
        while (true) {
            path.setSearchResult(node.search(hash));
            if (path.isFound()) {
                return path;
            }
            int childIndex = path.insertionPoint();
            long child = node.childAt(childIndex);
            if (child == NO_BLOCK) {
                return path;
            }
            node = nodes.load(child);
            push(node, childIndex);
        }
    }

    /**
     * Sets the data of the entry the path found, or inserts the entry where the path ended. Stamp 0 stores a plain position.
     */
    void put(BTreeIndexPath path, long hash, long dataPos, int stamp) throws IOException {
        long data = BTreeIndexNode.data(dataPos, stamp);
        BTreeIndexNode node = path.node();
        if (path.isFound()) {
            node.setData(path.index(), data);
        } else {
            if (node.tail() != NO_BLOCK) {
                throw nodes.corrupted(node.pos);
            }
            node.insert(path.insertionPoint(), hash, data, NO_BLOCK);
        }
        nodes.changed(node);
        maybeSplit(path, path.depth());
    }

    /**
     * Removes the entry the path found.
     */
    void remove(BTreeIndexPath path) throws IOException {
        BTreeIndexNode node = path.node();
        int index = path.index();
        long leftSubtree = node.child(index);
        node.remove(index);
        nodes.changed(node);
        if (leftSubtree == NO_BLOCK) {
            maybeMerge(path, path.depth());
        } else {
            replaceWithPredecessor(path, node, index, leftSubtree);
        }
    }

    /**
     * Fills the gap of a removed inner entry with the highest entry of its left subtree, which is the last entry of a leaf.
     */
    private void replaceWithPredecessor(BTreeIndexPath path, BTreeIndexNode node, int index, long leftSubtree) throws IOException {
        BTreeIndexNode leaf = nodes.load(leftSubtree);
        push(leaf, index);
        while (leaf.tail() != NO_BLOCK) {
            int tailIndex = leaf.count;
            leaf = nodes.load(leaf.tail());
            push(leaf, tailIndex);
        }
        if (leaf.count == 0) {
            throw nodes.corrupted(leaf.pos);
        }
        int last = leaf.count - 1;
        long highestHash = leaf.hash(last);
        long highestData = leaf.data(last);
        leaf.remove(last);
        node.insert(index, highestHash, highestData, leftSubtree);
        nodes.changed(leaf);
        maybeMerge(path, path.depth());
    }

    private void maybeSplit(BTreeIndexPath path, int level) throws IOException {
        BTreeIndexNode node = path.nodeAt(level);
        if (node.count <= maxEntries) {
            return;
        }
        int middle = node.count / 2;
        long middleHash = node.hash(middle);
        long middleData = node.data(middle);
        long middleChild = node.child(middle);
        node.remove(middle);
        BTreeIndexNode parent = level == 0 ? growNewRoot() : path.nodeAt(level - 1);
        BTreeIndexNode upperHalf = splitOffUpperHalf(node, middle, middleChild);
        insertSeparatorIntoParent(parent, path.indexInParent(level), middleHash, middleData, node, upperHalf);
        if (level > 0) {
            maybeSplit(path, level - 1);
        }
    }

    private BTreeIndexNode growNewRoot() throws IOException {
        BTreeIndexNode root = nodes.allocate();
        nodes.setRootPos(root.pos);
        return root;
    }

    /**
     * Moves the entries from {@code middle} on into a new node, and keeps the lower ones, whose tail becomes the middle entry's child.
     */
    private BTreeIndexNode splitOffUpperHalf(BTreeIndexNode node, int middle, long middleChild) throws IOException {
        BTreeIndexNode upperHalf = nodes.allocate();
        upperHalf.appendAll(node, middle, node.count);
        node.truncate(middle);
        upperHalf.setTail(node.tail());
        node.setTail(middleChild);
        return upperHalf;
    }

    /**
     * The parent's child that pointed at the split node now points at the upper half,
     * and the separator inserted in front of it points at the lower half.
     */
    private void insertSeparatorIntoParent(BTreeIndexNode parent, int index, long hash, long data, BTreeIndexNode lowerHalf, BTreeIndexNode upperHalf) throws IOException {
        if (index > parent.count) {
            throw nodes.corrupted(parent.pos);
        }
        parent.setChildAt(index, upperHalf.pos);
        parent.insert(index, hash, data, lowerHalf.pos);
        nodes.changed(parent);
    }

    private void maybeMerge(BTreeIndexPath path, int level) throws IOException {
        BTreeIndexNode node = path.nodeAt(level);
        if (level == 0) {
            if (node.count == 0 && node.tail() != NO_BLOCK) {
                replaceRootWithOnlyChild(node);
            }
            return;
        }
        if (node.count >= minEntries) {
            return;
        }
        boolean wasSiblingAboveMinimum = path.indexInParent(level) > 0 ? mergeWithLeftSibling(path, level) : mergeWithRightSibling(path, level);
        if (wasSiblingAboveMinimum) {
            redistribute(path, level);
        } else {
            maybeMerge(path, level - 1);
        }
    }

    private void replaceRootWithOnlyChild(BTreeIndexNode root) throws IOException {
        nodes.setRootPos(root.tail());
        nodes.discard(root);
    }

    /**
     * Merges the node into its left sibling, which takes its place in the path. Returns whether the sibling had more than the minimum.
     */
    private boolean mergeWithLeftSibling(BTreeIndexPath path, int level) throws IOException {
        BTreeIndexNode parent = path.nodeAt(level - 1);
        int leftIndex = path.indexInParent(level) - 1;
        if (leftIndex >= parent.count) {
            throw nodes.corrupted(parent.pos);
        }
        BTreeIndexNode left = loadSibling(path, level, parent.child(leftIndex));
        boolean wasAboveMinimum = left.count > minEntries;
        mergeSiblings(parent, left, leftIndex, path.nodeAt(level));
        path.replace(level, left, leftIndex);
        return wasAboveMinimum;
    }

    /**
     * Merges the right sibling into the node. Returns whether the sibling had more than the minimum.
     */
    private boolean mergeWithRightSibling(BTreeIndexPath path, int level) throws IOException {
        BTreeIndexNode parent = path.nodeAt(level - 1);
        BTreeIndexNode node = path.nodeAt(level);
        int index = path.indexInParent(level);
        if (index + 1 > parent.count) {
            // A valid non-root node always has a sibling
            throw nodes.corrupted(node.pos);
        }
        BTreeIndexNode right = loadSibling(path, level, parent.childAt(index + 1));
        boolean wasAboveMinimum = right.count > minEntries;
        mergeSiblings(parent, node, index, right);
        return wasAboveMinimum;
    }

    /**
     * Splits the merged node at {@code level} again, which leaves both siblings with enough entries.
     */
    private void redistribute(BTreeIndexPath path, int level) throws IOException {
        maybeSplit(path, level);
    }

    private BTreeIndexNode loadSibling(BTreeIndexPath path, int level, long pos) throws IOException {
        BTreeIndexNode sibling = nodes.load(pos);
        for (int i = 0; i <= level; i++) {
            if (path.nodeAt(i) == sibling) {
                throw nodes.corrupted(pos);
            }
        }
        return sibling;
    }

    /**
     * Moves the parent entry {@code separator} and all entries of {@code right} into {@code left}, and discards {@code right}.
     */
    private void mergeSiblings(BTreeIndexNode parent, BTreeIndexNode left, int separator, BTreeIndexNode right) throws IOException {
        if (separator >= parent.count) {
            throw nodes.corrupted(parent.pos);
        }
        long separatorHash = parent.hash(separator);
        long separatorData = parent.data(separator);
        parent.remove(separator);
        if (right.pos == parent.tail()) {
            parent.setTail(left.pos);
        } else if (separator < parent.count) {
            parent.setChild(separator, left.pos);
        } else {
            throw nodes.corrupted(parent.pos);
        }
        left.append(separatorHash, separatorData, left.tail());
        left.appendAll(right, 0, right.count);
        left.setTail(right.tail());
        nodes.changed(parent);
        nodes.changed(left);
        nodes.discard(right);
    }

    private void push(BTreeIndexNode node, int indexInParent) {
        if (path.isFull()) {
            // Only a cycle in the tree gets this deep
            throw nodes.corrupted(node.pos);
        }
        path.push(node, indexInParent);
    }

    interface EntryVisitor {
        void visit(long hash, long data) throws IOException;
    }

    /**
     * Visits all entries in hash order, without recursion. A tree whose hashes do not strictly increase is damaged.
     */
    void forEachEntry(EntryVisitor visitor) throws IOException {
        long[] nodePos = new long[BTreeIndexPath.MAX_DEPTH + 1];
        int[] step = new int[BTreeIndexPath.MAX_DEPTH + 1];
        int top = 0;
        nodePos[0] = nodes.rootPos();
        long previousHash = 0;
        boolean first = true;
        while (top >= 0) {
            BTreeIndexNode node = nodes.load(nodePos[top]);
            // Steps 2i descend into child i, steps 2i + 1 visit entry i
            int current = step[top];
            if (current > 2 * node.count) {
                top--;
                nodes.trim();
                continue;
            }
            step[top] = current + 1;
            int i = current >> 1;
            if ((current & 1) == 0) {
                long child = node.childAt(i);
                if (child != NO_BLOCK) {
                    if (top == BTreeIndexPath.MAX_DEPTH) {
                        throw nodes.corrupted(child);
                    }
                    top++;
                    nodePos[top] = child;
                    step[top] = 0;
                }
            } else {
                long hash = node.hash(i);
                if (!first && hash <= previousHash) {
                    throw nodes.corrupted(node.pos);
                }
                first = false;
                previousHash = hash;
                visitor.visit(hash, node.data(i));
            }
        }
    }

    void trimNodeCache() {
        nodes.trim();
    }

    void clearPath() {
        path.clear();
    }
}
