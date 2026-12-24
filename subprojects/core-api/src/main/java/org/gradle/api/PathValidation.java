/*
 * Copyright 2009 the original author or authors.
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

package org.gradle.api;

/**
 * An enumeration for describing validation policies for file paths.
 * @since 0.7
 */
public enum PathValidation {
    /**
     * The path is not validated.
     *
     * @since 0.7
     */
    NONE(),
    /**
     * The path must exist.
     *
     * @since 0.7
     */
    EXISTS(),
    /**
     * The path must exist and be a file.
     *
     * @since 0.7
     */
    FILE(),
    /**
     * The path must exist and be a directory.
     *
     * @since 0.7
     */
    DIRECTORY()
}
