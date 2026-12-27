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

package org.gradle.internal.serialize;

import org.jspecify.annotations.NullMarked;

import java.io.File;
import java.nio.file.Path;

/**
 * Serializes files relative to a base directory, so that they can be deserialized relative to a different base
 * directory.
 * <p>
 * Only files inside the base directory are relocated. Other files, including relative ones, are kept as they are.
 */
@NullMarked
public final class RelocatableFileSerializer implements Serializer<File> {
    private final Path baseDir;

    /**
     * Creates a serializer for files relative to the given base directory.
     *
     * @param baseDir the absolute directory that files are serialized and deserialized relative to
     */
    public RelocatableFileSerializer(Path baseDir) {
        if (!baseDir.isAbsolute()) {
            throw new IllegalArgumentException("Base directory must be absolute, but was: " + baseDir);
        }
        this.baseDir = baseDir.normalize();
    }

    @Override
    public void write(Encoder encoder, File file) throws Exception {
        // Normalize, so that a path like base/../other is not treated as in the base directory
        Path path = file.toPath().normalize();
        boolean relativize = path.startsWith(baseDir);
        String adjustedPath = relativize ? baseDir.relativize(path).toString() : file.getPath();
        // Use / so files serialized on one OS can be deserialized on another, e.g. from the build cache
        String serializedPath = adjustedPath.replace(File.separatorChar, '/');

        encoder.writeBoolean(relativize);
        encoder.writeString(serializedPath);
    }

    @Override
    public File read(Decoder decoder) throws Exception {
        boolean relativized = decoder.readBoolean();
        String serializedPath = decoder.readString();

        String adjustedPath = serializedPath.replace('/', File.separatorChar);
        return relativized ? baseDir.resolve(adjustedPath).toFile() : new File(adjustedPath);
    }
}
