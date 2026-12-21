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

package org.gradle.api.tasks.bundling;

import org.gradle.api.Incubating;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link Zip} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface ZipParameters extends AbstractArchiveTaskParameters {

    /**
     * The compression of the entries of the archive.
     *
     * @see Zip#getEntryCompression()
     * @since 10.0.0
     */
    Property<ZipEntryCompression> getEntryCompression();

    /**
     * Whether the archive can use the Zip64 format extension.
     *
     * @see Zip#isZip64()
     * @since 10.0.0
     */
    Property<Boolean> getZip64();

    /**
     * The character set used to encode the metadata of the archive, like file names.
     * Not set means the platform's default character set.
     *
     * <p>Unlike {@link Zip#setMetadataCharset(String)}, setting this property does not check that the character set exists.</p>
     *
     * @see Zip#getMetadataCharset()
     * @since 10.0.0
     */
    Property<String> getMetadataCharset();
}
