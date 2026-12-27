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

package org.gradle.work;

/**
 * The type of change for e.g. an input file.
 *
 * @since 5.4
 */
public enum ChangeType {
    /**
     * The element was added.
     *
     * @since 5.4
     */
    ADDED,
    /**
     * The element was modified.
     *
     * @since 5.4
     */
    MODIFIED,
    /**
     * The element was removed.
     *
     * @since 5.4
     */
    REMOVED
}
