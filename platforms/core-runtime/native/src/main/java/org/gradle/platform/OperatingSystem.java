/*
 * Copyright 2022 the original author or authors.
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

package org.gradle.platform;

import org.gradle.api.Incubating;

/**
 * Constants for various operating systems Gradle runs on.
 *
 * @since 7.6
 */
@Incubating
public enum OperatingSystem {
    /**
     * The Linux operating system.
     *
     * @since 7.6
     */
    LINUX,
    /**
     * A Unix operating system not covered by another constant.
     *
     * @since 7.6
     */
    UNIX,
    /**
     * The Windows operating system.
     *
     * @since 7.6
     */
    WINDOWS,
    /**
     * The macOS operating system.
     *
     * @since 7.6
     */
    MAC_OS,
    /**
     * The Solaris operating system.
     *
     * @since 7.6
     */
    SOLARIS,
    /**
     * The FreeBSD operating system.
     *
     * @since 7.6
     */
    FREE_BSD
}
