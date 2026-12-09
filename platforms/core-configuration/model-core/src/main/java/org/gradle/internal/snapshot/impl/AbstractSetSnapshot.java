/*
 * Copyright 2019 the original author or authors.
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

package org.gradle.internal.snapshot.impl;

import com.google.common.collect.ImmutableSet;
import org.gradle.internal.hash.HashCode;
import org.gradle.internal.hash.Hashable;
import org.gradle.internal.hash.Hasher;
import org.gradle.internal.hash.Hashing;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

class AbstractSetSnapshot<T extends Hashable> implements Hashable {
    protected final ImmutableSet<T> elements;
    // Sorted and linked sets keep their order as part of the value.
    // Other sets, such as Set.of(), may iterate in a different order in every JVM.
    protected final boolean ordered;

    public AbstractSetSnapshot(ImmutableSet<T> elements, boolean ordered) {
        this.elements = elements;
        this.ordered = ordered;
    }

    public ImmutableSet<T> getElements() {
        return elements;
    }

    public boolean isOrdered() {
        return ordered;
    }

    @Override
    public void appendToHasher(Hasher hasher) {
        if (ordered) {
            hasher.putString("Set");
            hasher.putInt(elements.size());
            for (T element : elements) {
                element.appendToHasher(hasher);
            }
            return;
        }
        hasher.putString("UnorderedSet");
        hasher.putInt(elements.size());
        List<HashCode> elementHashes = new ArrayList<>(elements.size());
        for (T element : elements) {
            elementHashes.add(Hashing.hashHashable(element));
        }
        Collections.sort(elementHashes);
        for (HashCode elementHash : elementHashes) {
            hasher.putHash(elementHash);
        }
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (obj == this) {
            return true;
        }
        if (obj == null || obj.getClass() != getClass()) {
            return false;
        }
        AbstractSetSnapshot<?> other = (AbstractSetSnapshot<?>) obj;
        if (ordered != other.ordered) {
            return false;
        }
        return ordered
            ? elements.asList().equals(other.elements.asList())
            : elements.equals(other.elements);
    }

    @Override
    public int hashCode() {
        return elements.hashCode();
    }

    @Override
    public String toString() {
        return elements.toString();
    }
}
