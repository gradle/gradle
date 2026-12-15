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

import org.gradle.internal.hash.Hasher;
import org.gradle.internal.isolation.Isolatable;
import org.gradle.internal.snapshot.ValueSnapshot;
import org.jspecify.annotations.Nullable;

/**
 * A type that Gradle records in the unpacked state of a managed value, such as the value type of a property.
 * <p>
 * Plain {@link Class} values are not isolatable, so the state holds this instead. It is immutable and is its own isolated form,
 * so the state reads the same whether or not it went through isolation.
 * In another process, the type is loaded again by name, so it must be visible to the classloader that restores the state.
 */
public final class IsolatableType implements Isolatable<IsolatableType> {
    private final Class<?> type;

    public IsolatableType(Class<?> type) {
        this.type = type;
    }

    public Class<?> getType() {
        return type;
    }

    @Override
    public ValueSnapshot asSnapshot() {
        return new StringValueSnapshot(type.getName());
    }

    @Override
    public void appendToHasher(Hasher hasher) {
        asSnapshot().appendToHasher(hasher);
    }

    @Override
    public IsolatableType isolate() {
        return this;
    }

    @Nullable
    @Override
    public <S> S coerce(Class<S> targetType) {
        if (targetType.isInstance(this)) {
            return targetType.cast(this);
        }
        return null;
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (obj == this) {
            return true;
        }
        if (!(obj instanceof IsolatableType)) {
            return false;
        }
        return type.equals(((IsolatableType) obj).type);
    }

    @Override
    public int hashCode() {
        return type.hashCode();
    }
}
