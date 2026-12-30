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

package org.gradle.internal.state;

import org.jspecify.annotations.Nullable;

public interface ManagedFactory {
    /**
     * Creates an instance of a managed object from the given type arguments and state, if possible.
     *
     * @see Managed#typeArguments()
     */
    @Nullable
    <T> T fromState(Class<T> type, Class<?>[] typeArguments, Object state);

    /**
     * Returns an id for this factory that can be used to retrieve it from a {@link ManagedFactoryRegistry}.
     */
    int getId();
}
