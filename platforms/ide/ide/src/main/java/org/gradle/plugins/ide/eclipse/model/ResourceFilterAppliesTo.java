/*
 * Copyright 2011 the original author or authors.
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
package org.gradle.plugins.ide.eclipse.model;

/**
 * Specifies the type of resource that the Eclipse {@link ResourceFilter} applies to.
 *
 * @since 3.5
 */
public enum ResourceFilterAppliesTo {
    /**
     * The filter applies to files only.
     *
     * @since 3.5
     */
    FILES,
    /**
     * The filter applies to folders only.
     *
     * @since 3.5
     */
    FOLDERS,
    /**
     * The filter applies to both files and folders.
     *
     * @since 3.5
     */
    FILES_AND_FOLDERS;
}
