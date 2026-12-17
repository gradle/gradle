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

package org.gradle.api.internal.collections;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Decides which elements a typed lookup of a collection finds, and in which form it returns them.
 */
@NullMarked
public interface ElementTypeAdapter {

    ElementTypeAdapter IDENTITY = new ElementTypeAdapter() {
        @Override
        public boolean isCompatible(Class<?> requestedType, Class<?> elementType) {
            return requestedType.isAssignableFrom(elementType);
        }

        @Override
        public <T> @Nullable T adapt(Class<T> requestedType, @Nullable Object element) {
            return requestedType.isInstance(element) ? requestedType.cast(element) : null;
        }
    };

    /**
     * Whether {@link #adapt} finds an element of the given type, without creating the element.
     */
    boolean isCompatible(Class<?> requestedType, Class<?> elementType);

    <T> @Nullable T adapt(Class<T> requestedType, @Nullable Object element);
}
