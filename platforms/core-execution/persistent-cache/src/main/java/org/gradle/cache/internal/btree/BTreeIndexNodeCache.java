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

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.jspecify.annotations.Nullable;

/**
 * Index nodes by file position, bounded by the bytes their images take, evicting the least recently used first.
 * The bound is applied by {@link #trim()} between operations, so the nodes of a running operation stay put.
 */
final class BTreeIndexNodeCache {
    // Object headers, fields and the map slot of a node, on top of its image
    private static final int NODE_OVERHEAD = 96;

    private final Long2ObjectOpenHashMap<BTreeIndexNode> nodes = new Long2ObjectOpenHashMap<>();
    private final long maxBytes;
    private long bytes;
    private @Nullable BTreeIndexNode oldest;
    private @Nullable BTreeIndexNode newest;

    BTreeIndexNodeCache(long maxBytes) {
        this.maxBytes = maxBytes;
    }

    @Nullable
    BTreeIndexNode get(long pos) {
        BTreeIndexNode node = nodes.get(pos);
        if (node != null && node != newest) {
            unlink(node);
            link(node);
        }
        return node;
    }

    void put(BTreeIndexNode node) {
        BTreeIndexNode previous = nodes.put(node.pos, node);
        if (previous != null) {
            unlink(previous);
            bytes -= previous.cachedBytes;
        }
        node.cachedBytes = node.bytes.length + NODE_OVERHEAD;
        bytes += node.cachedBytes;
        link(node);
    }

    void remove(BTreeIndexNode node) {
        if (nodes.get(node.pos) == node) {
            nodes.remove(node.pos);
            unlink(node);
            bytes -= node.cachedBytes;
        }
    }

    void resized(BTreeIndexNode node) {
        int size = node.bytes.length + NODE_OVERHEAD;
        if (size != node.cachedBytes && nodes.get(node.pos) == node) {
            bytes += size - node.cachedBytes;
            node.cachedBytes = size;
        }
    }

    void trim() {
        BTreeIndexNode node = oldest;
        while (bytes > maxBytes && node != null) {
            BTreeIndexNode newer = node.newer;
            // A node that failed to be written stays until a later flush writes it
            if (!node.isDirty()) {
                remove(node);
            }
            node = newer;
        }
    }

    void clear() {
        nodes.clear();
        nodes.trim();
        oldest = null;
        newest = null;
        bytes = 0;
    }

    long bytes() {
        return bytes;
    }

    private void link(BTreeIndexNode node) {
        node.older = newest;
        node.newer = null;
        if (newest != null) {
            newest.newer = node;
        } else {
            oldest = node;
        }
        newest = node;
    }

    private void unlink(BTreeIndexNode node) {
        BTreeIndexNode older = node.older;
        BTreeIndexNode newer = node.newer;
        if (older != null) {
            older.newer = newer;
        } else {
            oldest = newer;
        }
        if (newer != null) {
            newer.older = older;
        } else {
            newest = older;
        }
        node.older = null;
        node.newer = null;
    }
}
