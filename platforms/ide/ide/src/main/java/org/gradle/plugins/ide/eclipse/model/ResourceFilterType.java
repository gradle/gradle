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
 * Specifies whether an Eclipse {@link ResourceFilter} is including or excluding resources.
 *
 * @since 3.5
 */
public enum ResourceFilterType {
    /**
     * Only the resources matched by the filter are included.
     *
     * @since 3.5
     */
    INCLUDE_ONLY,
    /**
     * The resources matched by the filter are excluded.
     *
     * @since 3.5
     */
    EXCLUDE_ALL;
}
