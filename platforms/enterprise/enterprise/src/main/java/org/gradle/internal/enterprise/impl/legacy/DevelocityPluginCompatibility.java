/*
 * Copyright 2025 the original author or authors.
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

package org.gradle.internal.enterprise.impl.legacy;

import com.google.common.annotations.VisibleForTesting;
import org.gradle.util.internal.VersionNumber;

/**
 * Information about the earliest supported Develocity plugin version.
 * <p>
 * Develocity plugin has followed and taken over the versioning of the Gradle Enterprise plugin.
 * <ul>
 * <li> Develocity plugin is published from 3.17 and later
 * <li> Gradle Enterprise plugin (legacy) has been published for all supported versions until 4.0 (not including).
 * </ul>
 */
public class DevelocityPluginCompatibility {

    /**
     * Gradle 10 removes the implicit lookup of properties and methods in parent projects.
     * Develocity plugin 4.0 is the first version that registers its project extension on every project.
     * With earlier versions, {@code develocity { ... }} in a subproject needs that lookup.
     */
    @VisibleForTesting
    public static final String MINIMUM_SUPPORTED_PLUGIN_VERSION = "4.0";
    @VisibleForTesting
    public static final VersionNumber MINIMUM_SUPPORTED_PLUGIN_VERSION_NUMBER = VersionNumber.parse(MINIMUM_SUPPORTED_PLUGIN_VERSION);

    public static boolean isUnsupportedPluginVersion(VersionNumber pluginBaseVersion) {
        return MINIMUM_SUPPORTED_PLUGIN_VERSION_NUMBER.compareTo(pluginBaseVersion) > 0;
    }

    public static String getUnsupportedPluginMessage(String pluginVersion) {
        return String.format(
            "Develocity plugin %s has been disabled as it is incompatible with this version of Gradle. Upgrade to Develocity plugin %s or newer to restore functionality.",
            pluginVersion,
            MINIMUM_SUPPORTED_PLUGIN_VERSION
        );
    }
}
