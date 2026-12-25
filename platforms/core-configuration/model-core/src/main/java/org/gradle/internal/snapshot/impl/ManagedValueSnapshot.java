/*
 * Copyright 2017 the original author or authors.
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

import org.gradle.internal.hash.Hasher;
import org.gradle.internal.snapshot.ValueSnapshot;
import org.gradle.internal.snapshot.ValueSnapshotter;
import org.jspecify.annotations.Nullable;

import java.util.List;

public class ManagedValueSnapshot extends AbstractManagedValueSnapshot<ValueSnapshot> implements ValueSnapshot {
    private final String className;
    private final List<String> typeArgumentNames;

    public ManagedValueSnapshot(String className, List<String> typeArgumentNames, ValueSnapshot state) {
        super(state);
        this.className = className;
        this.typeArgumentNames = typeArgumentNames;
    }

    public ManagedValueSnapshot(Class<?> type, Class<?>[] typeArguments, ValueSnapshot state) {
        this(type.getName(), namesOf(typeArguments), state);
    }

    public String getClassName() {
        return className;
    }

    @Override
    public List<String> getTypeArgumentNames() {
        return typeArgumentNames;
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (!super.equals(obj)) {
            return false;
        }
        ManagedValueSnapshot other = (ManagedValueSnapshot) obj;
        return className.equals(other.className);
    }

    @Override
    public int hashCode() {
        return super.hashCode() ^ className.hashCode();
    }

    @Override
    public ValueSnapshot snapshot(Object value, ValueSnapshotter snapshotter) {
        ValueSnapshot snapshot = snapshotter.snapshot(value);
        if (snapshot.equals(this)) {
            return this;
        }
        return snapshot;
    }

    @Override
    public String toString() {
        return "(" + className + (typeArgumentNames.isEmpty() ? "" : "<" + String.join(", ", typeArgumentNames) + ">") + ") " + state;
    }

    @Override
    public void appendToHasher(Hasher hasher) {
        appendToHasher(hasher, className);
    }
}
