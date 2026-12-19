/*
 * Copyright 2017 the original author or authors.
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

package org.gradle.caching.configuration;

import org.gradle.api.Incubating;
import org.gradle.api.provider.Property;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;

/**
 * Configuration object for a build cache.
 *
 * @since 3.5
 */
public interface BuildCache {

    /**
     * Returns whether the build cache is enabled.
     * @since 3.5
     */
    @ReplacesEagerProperty(originalType = boolean.class)
    Property<Boolean> getEnabled();

    /**
     * Same as {@link #getEnabled()}. Kept so that Kotlin {@code isEnabled = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    default Property<Boolean> getIsEnabled() {
        return getEnabled();
    }

    /**
     * Sets whether the build cache is enabled.
     * @since 3.5
     */
    void setEnabled(boolean enabled);

    /**
     * Returns whether a given build can store outputs in the build cache.
     * @since 3.5
     */
    @ReplacesEagerProperty(originalType = boolean.class)
    Property<Boolean> getPush();

    /**
     * Same as {@link #getPush()}. Kept so that Kotlin {@code isPush = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    default Property<Boolean> getIsPush() {
        return getPush();
    }

    /**
     * Sets whether a given build can store outputs in the build cache.
     * @since 3.5
     */
    void setPush(boolean enabled);
}
