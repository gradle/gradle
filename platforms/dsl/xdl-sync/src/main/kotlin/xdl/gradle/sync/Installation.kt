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

package xdl.gradle.sync

import java.io.File

/**
 * The Gradle installation that holds [codeSource], the jar of this program, or null when none does. A Gradle
 * installation holds the program in its `tools/lib/`, and has a `lib/plugins/` of its own, as gradle/gradle's
 * `CurrentGradleInstallationLocator` expects of the installation of a Gradle jar.
 *
 * Deliberate: the program finds its installation from its own jar, and not from a property that its start script
 * passes. Any start script that runs the jar from `tools/lib/` then gives the program its installation.
 */
internal fun installationHolding(codeSource: File): File? {
    val lib = codeSource.parentFile ?: return null
    val tools = lib.parentFile ?: return null
    val home = tools.parentFile ?: return null
    val isInstallation = codeSource.isFile && lib.name == "lib" && tools.name == "tools" &&
        File(home, "lib/plugins").isDirectory
    return if (isInstallation) home else null
}

/**
 * The Gradle installation that holds this program, or null when it runs from elsewhere, such as the classes directory
 * of its project or the install image of its project.
 */
internal fun shippingInstallation(): File? =
    installationHolding(File(SyncReport::class.java.protectionDomain.codeSource.location.toURI()))
