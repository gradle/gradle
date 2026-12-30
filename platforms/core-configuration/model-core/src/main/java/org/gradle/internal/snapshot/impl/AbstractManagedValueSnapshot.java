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

import org.gradle.internal.hash.Hashable;
import org.gradle.internal.hash.Hasher;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

abstract class AbstractManagedValueSnapshot<T extends Hashable> implements Hashable {
    protected final T state;

    public AbstractManagedValueSnapshot(T state) {
        this.state = state;
    }

    static List<String> namesOf(Class<?>[] types) {
        List<String> names = new ArrayList<>(types.length);
        for (Class<?> type : types) {
            names.add(type.getName());
        }
        return names;
    }

    public abstract List<String> getTypeArgumentNames();

    public T getState() {
        return state;
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (obj == this) {
            return true;
        }
        if (obj == null || obj.getClass() != getClass()) {
            return false;
        }
        AbstractManagedValueSnapshot<?> other = (AbstractManagedValueSnapshot<?>) obj;
        return state.equals(other.state) && getTypeArgumentNames().equals(other.getTypeArgumentNames());
    }

    @Override
    public int hashCode() {
        return state.hashCode();
    }

    protected void appendToHasher(Hasher hasher, String typeName) {
        ValueSnapshotType.MANAGED.appendTo(hasher);
        hasher.putString(typeName);
        List<String> typeArgumentNames = getTypeArgumentNames();
        hasher.putInt(typeArgumentNames.size());
        for (String typeArgumentName : typeArgumentNames) {
            hasher.putString(typeArgumentName);
        }
        state.appendToHasher(hasher);
    }
}
