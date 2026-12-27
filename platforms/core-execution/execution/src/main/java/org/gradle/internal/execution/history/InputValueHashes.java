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

package org.gradle.internal.execution.history;

import org.gradle.internal.hash.HashCode;
import org.gradle.internal.hash.Hashing;
import org.gradle.internal.snapshot.ValueSnapshot;
import org.gradle.internal.snapshot.impl.BooleanValueSnapshot;
import org.gradle.internal.snapshot.impl.NullValueSnapshot;

/**
 * Null, true and false are more than a third of all input values,
 * so their hashes are computed once and one instance is shared.
 */
public final class InputValueHashes {
    private static final HashCode NULL_HASH = Hashing.hashHashable(NullValueSnapshot.INSTANCE);
    private static final HashCode TRUE_HASH = Hashing.hashHashable(BooleanValueSnapshot.TRUE);
    private static final HashCode FALSE_HASH = Hashing.hashHashable(BooleanValueSnapshot.FALSE);

    private InputValueHashes() {
    }

    public static HashCode hash(ValueSnapshot snapshot) {
        if (snapshot == NullValueSnapshot.INSTANCE) {
            return NULL_HASH;
        }
        if (BooleanValueSnapshot.TRUE.equals(snapshot)) {
            return TRUE_HASH;
        }
        if (BooleanValueSnapshot.FALSE.equals(snapshot)) {
            return FALSE_HASH;
        }
        return Hashing.hashHashable(snapshot);
    }

    public static HashCode intern(HashCode hash) {
        if (hash.equals(NULL_HASH)) {
            return NULL_HASH;
        }
        if (hash.equals(TRUE_HASH)) {
            return TRUE_HASH;
        }
        if (hash.equals(FALSE_HASH)) {
            return FALSE_HASH;
        }
        return hash;
    }
}
