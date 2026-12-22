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
import java.util.List;
import java.util.function.Consumer;

/**
 * The blocks of one kind that changed in memory and are yet to be written, in the order they were first changed.
 * New blocks can be written ahead of the others, so that no block in the file points at one that is not written yet.
 */
final class BTreeDirtyBlocks<B extends BTreeBlockImage> {
    private final BTreeFile file;
    private final String blockName;
    private final List<B> blocks = new ArrayList<>();

    BTreeDirtyBlocks(BTreeFile file, String blockName) {
        this.file = file;
        this.blockName = blockName;
    }

    void add(B block) {
        if (!block.isDirty()) {
            block.markDirty();
            blocks.add(block);
        }
    }

    void writeNew() throws IOException {
        write(true);
    }

    void writeRemaining() throws IOException {
        write(false);
    }

    private void write(boolean onlyNew) throws IOException {
        for (int i = 0; i < blocks.size(); i++) {
            B block = blocks.get(i);
            if (block.isToBeWritten() && (!onlyNew || block.isNew())) {
                block.write(file, blockName);
            }
        }
    }

    /**
     * Visits every block added since the last {@link #clear()}, written or not.
     */
    void forEach(Consumer<? super B> action) {
        blocks.forEach(action);
    }

    void clear() {
        blocks.clear();
    }
}

