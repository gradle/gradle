/*
 * Copyright 2022 the original author or authors.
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

package org.gradle.api.internal.file.collections;

import org.gradle.api.internal.file.FileCollectionInternal;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;

/**
 * Receives events of file collections being observed.
 * These events are not sent through {@code ListenerManager}.
 */
@ServiceScope(Scope.BuildTree.class)
public interface FileCollectionObservationListener {
    /**
     * Called when the contents of the given file collection have been observed.
     */
    void fileCollectionObserved(FileCollectionInternal fileCollection);

    /**
     * Called when only the files of the given file collection have been observed, and not its directories.
     * The observer cannot tell a missing or empty directory from a directory that has no files in the collection.
     */
    default void filesOfFileCollectionObserved(FileCollectionInternal fileCollection) {
        fileCollectionObserved(fileCollection);
    }
}
