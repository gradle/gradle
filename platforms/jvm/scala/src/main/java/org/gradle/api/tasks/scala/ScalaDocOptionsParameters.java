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

package org.gradle.api.tasks.scala;

import org.gradle.api.Incubating;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of {@link ScalaDocOptions}.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface ScalaDocOptionsParameters {

    /**
     * Whether to generate deprecation information.
     *
     * @see ScalaDocOptions#isDeprecation()
     * @since 10.0.0
     */
    Property<Boolean> getDeprecation();

    /**
     * Whether to generate unchecked information.
     *
     * @see ScalaDocOptions#isUnchecked()
     * @since 10.0.0
     */
    Property<Boolean> getUnchecked();

    /**
     * The text to appear in the window title.
     *
     * @see ScalaDocOptions#getWindowTitle()
     * @since 10.0.0
     */
    Property<String> getWindowTitle();

    /**
     * The HTML text to appear in the main frame title.
     *
     * @see ScalaDocOptions#getDocTitle()
     * @since 10.0.0
     */
    Property<String> getDocTitle();

    /**
     * The HTML text to appear in the header for each page.
     *
     * @see ScalaDocOptions#getHeader()
     * @since 10.0.0
     */
    Property<String> getHeader();

    /**
     * The HTML text to appear in the footer for each page.
     *
     * @see ScalaDocOptions#getFooter()
     * @since 10.0.0
     */
    Property<String> getFooter();

    /**
     * The HTML text to appear in the top text for each page.
     *
     * @see ScalaDocOptions#getTop()
     * @since 10.0.0
     */
    Property<String> getTop();

    /**
     * The HTML text to appear in the bottom text for each page.
     *
     * @see ScalaDocOptions#getBottom()
     * @since 10.0.0
     */
    Property<String> getBottom();

    /**
     * Additional parameters passed to the compiler.
     *
     * @see ScalaDocOptions#getAdditionalParameters()
     * @since 10.0.0
     */
    ListProperty<String> getAdditionalParameters();
}
