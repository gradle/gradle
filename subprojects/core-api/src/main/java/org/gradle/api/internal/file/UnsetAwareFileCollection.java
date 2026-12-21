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

package org.gradle.api.internal.file;

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileCollection;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * For bridges of eager {@code FileCollection} getters that returned {@code null} while nothing was configured.
 */
@NullMarked
public interface UnsetAwareFileCollection {

    /**
     * Whether the collection has neither an explicit value nor a convention.
     */
    boolean isUnset();

    @Nullable
    static FileCollection orNullIfUnset(ConfigurableFileCollection files) {
        if (files instanceof UnsetAwareFileCollection && ((UnsetAwareFileCollection) files).isUnset()) {
            return null;
        }
        return files;
    }
}
