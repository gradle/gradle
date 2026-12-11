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

import org.gradle.internal.hash.HashCode;
import org.gradle.internal.hash.Hasher;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;

public final class SnapshotHashing {
    private static final byte UTF_16_MARKER = (byte) 0xFF;

    private SnapshotHashing() {
    }

    /**
     * Hashes the UTF-8 bytes, or the UTF-16 code units if the string has an unpaired surrogate.
     * UTF-8 maps every unpaired surrogate to {@code '?'}, so such strings cannot be told apart by their UTF-8 bytes.
     */
    public static void putString(Hasher hasher, String value) {
        // UTF-8 is injective on strings without unpaired surrogates, and the branch depends only on the string.
        // The marker frame cannot be the UTF-8 frame of another string, because 0xFF never occurs in UTF-8.
        if (!hasUnpairedSurrogate(value)) {
            hasher.putBytes(value.getBytes(StandardCharsets.UTF_8));
        } else {
            hasher.putByte(UTF_16_MARKER);
            hasher.putBytes(utf16CodeUnits(value));
        }
    }

    private static boolean hasUnpairedSurrogate(String value) {
        int length = value.length();
        for (int i = 0; i < length; i++) {
            char c = value.charAt(i);
            if (Character.isSurrogate(c)) {
                if (Character.isHighSurrogate(c) && i + 1 < length && Character.isLowSurrogate(value.charAt(i + 1))) {
                    i++;
                } else {
                    return true;
                }
            }
        }
        return false;
    }

    private static byte[] utf16CodeUnits(String value) {
        byte[] codeUnits = new byte[value.length() * 2];
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            codeUnits[2 * i] = (byte) (c >> 8);
            codeUnits[2 * i + 1] = (byte) c;
        }
        return codeUnits;
    }

    /**
     * A null marker alone is not enough: {@link Hasher#putNull()} produces the same bytes as some short values.
     */
    public static void putNullableString(Hasher hasher, @Nullable String value) {
        hasher.putBoolean(value != null);
        if (value != null) {
            putString(hasher, value);
        }
    }

    public static void putNullableHash(Hasher hasher, @Nullable HashCode value) {
        hasher.putBoolean(value != null);
        if (value != null) {
            hasher.putHash(value);
        }
    }
}
