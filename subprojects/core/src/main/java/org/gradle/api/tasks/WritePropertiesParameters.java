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

package org.gradle.api.tasks;

import org.gradle.api.Incubating;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link WriteProperties} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface WritePropertiesParameters extends TaskParameters {

    /**
     * The properties to write to the properties file.
     *
     * <p>{@link WriteProperties#property(String, Object)}, {@link WriteProperties#properties(java.util.Map)}
     * and {@link WriteProperties#setProperties(java.util.Map)} change this map. A deferred value given to them becomes a provider entry.</p>
     *
     * @see WriteProperties#getProperties()
     * @since 10.0.0
     */
    MapProperty<String, String> getProperties();

    /**
     * The line separator to use when writing the properties file.
     *
     * @see WriteProperties#getLineSeparator()
     * @since 10.0.0
     */
    Property<String> getLineSeparator();

    /**
     * The optional comment to add at the beginning of the properties file.
     *
     * @see WriteProperties#getComment()
     * @since 10.0.0
     */
    Property<String> getComment();

    /**
     * The encoding used to write the properties file.
     *
     * @see WriteProperties#getEncoding()
     * @since 10.0.0
     */
    Property<String> getEncoding();

    /**
     * The output properties file.
     *
     * @see WriteProperties#getDestinationFile()
     * @since 10.0.0
     */
    RegularFileProperty getDestinationFile();
}
