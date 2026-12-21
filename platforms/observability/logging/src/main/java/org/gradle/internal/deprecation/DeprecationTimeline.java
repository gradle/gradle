/*
 * Copyright 2020 the original author or authors.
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

package org.gradle.internal.deprecation;

import org.gradle.util.GradleVersion;
import org.jspecify.annotations.Nullable;

class DeprecationTimeline {
    private final String messagePattern;
    // Null when the feature is removed by a plugin
    private final @Nullable GradleVersion targetVersion;
    private final @Nullable String message;

    private DeprecationTimeline(String messagePattern, @Nullable GradleVersion targetVersion, @Nullable String message) {
        this.messagePattern = messagePattern;
        this.targetVersion = targetVersion;
        this.message = message;
    }

    private DeprecationTimeline(String messagePattern, GradleVersion targetVersion) {
        this(messagePattern, targetVersion, null);
    }

    static DeprecationTimeline willBeRemovedInVersion(GradleVersion version) {
        return new DeprecationTimeline("This is scheduled to be removed in Gradle %s.", version);
    }

    static DeprecationTimeline willBecomeAnErrorInVersion(GradleVersion version) {
        return new DeprecationTimeline("This will fail with an error in Gradle %s.", version);
    }

    static DeprecationTimeline behaviourWillBeRemovedInVersion(GradleVersion version) {
        return new DeprecationTimeline("This behavior is scheduled to be removed in Gradle %s.", version);
    }

    static DeprecationTimeline willChangeInVersion(GradleVersion version) {
        return new DeprecationTimeline("This will change in Gradle %s.", version);
    }

    static DeprecationTimeline startingWithVersion(GradleVersion version, String message) {
        return new DeprecationTimeline("Starting with Gradle %s, %s.", version, message);
    }

    static DeprecationTimeline willBeRemovedInPluginVersion(String plugin, String version) {
        return new DeprecationTimeline("This is scheduled to be removed in version " + version + " of " + plugin + ".", null);
    }

    /**
     * Whether the deprecated feature belongs to a plugin, and so is not affected by the Gradle version.
     */
    boolean isPluginFeature() {
        return targetVersion == null;
    }

    @Override
    public String toString() {
        if (targetVersion == null) {
            return messagePattern;
        }
        return message == null ? String.format(messagePattern, targetVersion.getMajorVersion()) : String.format(messagePattern, targetVersion.getMajorVersion(), message);
    }
}
