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
package org.gradle.cache.internal.loghash.io;

import java.io.ByteArrayInputStream;

public class ResettableByteArrayInputStream extends ByteArrayInputStream {
    private static final byte[] NO_BYTES = new byte[0];

    public ResettableByteArrayInputStream() {
        super(NO_BYTES);
    }

    public void setData(byte[] data, int offset, int length) {
        this.buf = data;
        this.pos = offset;
        this.count = offset + length;
        this.mark = offset;
    }

    public void clear() {
        setData(NO_BYTES, 0, 0);
    }

    public int arrayLength() {
        return buf.length;
    }
}
