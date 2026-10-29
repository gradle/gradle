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

package org.gradle.internal.snapshot.impl;

import com.google.common.collect.ImmutableSortedMap;
import org.gradle.internal.hash.HashCode;
import org.gradle.internal.hash.Hasher;
import org.gradle.internal.hash.Hashing;
import org.gradle.internal.snapshot.ValueSnapshot;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import static com.google.common.collect.ImmutableSortedMap.copyOfSorted;
import static com.google.common.collect.Maps.transformValues;

/**
 * Hashes value snapshots so that two snapshots have the same hash exactly when they are equal.
 *
 * <p>{@link ValueSnapshot#appendToHasher(Hasher)} feeds the build cache key and may conflate snapshots that
 * {@code equals()} tells apart, for example a short and an int of the same value. This hasher includes the
 * snapshot type at every level, canonicalizes NaNs and ignores the iteration order of sets. The execution
 * history uses it to keep only the hash of each input value.</p>
 */
public final class ValueSnapshotHasher {
    private ValueSnapshotHasher() {
    }

    public static HashCode hash(ValueSnapshot snapshot) {
        Hasher hasher = Hashing.newHasher();
        appendToHasher(hasher, snapshot);
        return hasher.hash();
    }

    public static ImmutableSortedMap<String, HashCode> hashAll(ImmutableSortedMap<String, ValueSnapshot> snapshots) {
        return copyOfSorted(transformValues(snapshots, ValueSnapshotHasher::hash));
    }

    public static void appendToHasher(Hasher hasher, ValueSnapshot snapshot) {
        hasher.putString(snapshot.getClass().getName());
        if (snapshot instanceof StringValueSnapshot) {
            hasher.putString(((StringValueSnapshot) snapshot).getValue());
        } else if (snapshot instanceof FileValueSnapshot) {
            hasher.putString(((FileValueSnapshot) snapshot).getValue());
        } else if (snapshot instanceof EnumValueSnapshot) {
            EnumValueSnapshot enumSnapshot = (EnumValueSnapshot) snapshot;
            hasher.putString(enumSnapshot.getClassName());
            hasher.putString(enumSnapshot.getName());
        } else if (snapshot instanceof ImmutableManagedValueSnapshot) {
            ImmutableManagedValueSnapshot managedSnapshot = (ImmutableManagedValueSnapshot) snapshot;
            hasher.putString(managedSnapshot.getClassName());
            String value = managedSnapshot.getValue();
            if (value != null) {
                hasher.putString(value);
            } else {
                hasher.putNull();
            }
        } else if (snapshot instanceof ManagedValueSnapshot) {
            ManagedValueSnapshot managedSnapshot = (ManagedValueSnapshot) snapshot;
            hasher.putString(managedSnapshot.getClassName());
            appendToHasher(hasher, managedSnapshot.getState());
        } else if (snapshot instanceof ListValueSnapshot) {
            appendElements(hasher, ((ListValueSnapshot) snapshot).getElements());
        } else if (snapshot instanceof ArrayValueSnapshot) {
            appendElements(hasher, ((ArrayValueSnapshot) snapshot).getElements());
        } else if (snapshot instanceof SetValueSnapshot) {
            appendUnorderedElements(hasher, ((SetValueSnapshot) snapshot).getElements());
        } else if (snapshot instanceof MapValueSnapshot) {
            List<MapEntrySnapshot<ValueSnapshot>> entries = ((MapValueSnapshot) snapshot).getEntries();
            hasher.putInt(entries.size());
            for (MapEntrySnapshot<ValueSnapshot> entry : entries) {
                appendToHasher(hasher, entry.getKey());
                appendToHasher(hasher, entry.getValue());
            }
        } else if (snapshot instanceof ArrayOfPrimitiveValueSnapshot) {
            ((ArrayOfPrimitiveValueSnapshot) snapshot).appendCanonicalContentToHasher(hasher);
        } else if (snapshot instanceof JavaSerializedValueSnapshot) {
            JavaSerializedValueSnapshot serializedSnapshot = (JavaSerializedValueSnapshot) snapshot;
            HashCode implementationHash = serializedSnapshot.getImplementationHash();
            if (implementationHash == null) {
                hasher.putNull();
            } else {
                hasher.putHash(implementationHash);
            }
            hasher.putBytes(serializedSnapshot.getValue());
        } else if (snapshot instanceof GradleSerializedValueSnapshot) {
            GradleSerializedValueSnapshot serializedSnapshot = (GradleSerializedValueSnapshot) snapshot;
            HashCode implementationHash = serializedSnapshot.getImplementationHash();
            if (implementationHash == null) {
                hasher.putNull();
            } else {
                hasher.putHash(implementationHash);
            }
            hasher.putBytes(serializedSnapshot.getValue());
        } else if (snapshot instanceof AbstractScalarValueSnapshot || snapshot instanceof NullValueSnapshot || snapshot instanceof ImplementationSnapshot) {
            // Content hash of these types is already as fine-grained as equals() once the type is known
            snapshot.appendToHasher(hasher);
        } else {
            throw new IllegalArgumentException("Don't know how to hash a value snapshot of type " + snapshot.getClass().getName());
        }
    }

    private static void appendElements(Hasher hasher, Collection<ValueSnapshot> elements) {
        hasher.putInt(elements.size());
        for (ValueSnapshot element : elements) {
            appendToHasher(hasher, element);
        }
    }

    /**
     * Set equality ignores the iteration order, so the element hashes are sorted before they are combined.
     */
    private static void appendUnorderedElements(Hasher hasher, Collection<ValueSnapshot> elements) {
        hasher.putInt(elements.size());
        List<HashCode> elementHashes = new ArrayList<>(elements.size());
        for (ValueSnapshot element : elements) {
            elementHashes.add(hash(element));
        }
        Collections.sort(elementHashes);
        for (HashCode elementHash : elementHashes) {
            hasher.putHash(elementHash);
        }
    }
}
