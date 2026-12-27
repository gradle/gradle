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

package gradlebuild.integrationtests.ide

import org.gradle.api.GradleException
import org.gradle.api.provider.Property
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.internal.os.OperatingSystem
import org.w3c.dom.Element
import java.net.URI
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory


/**
 * Resolves the Android Studio archive link for the current OS from the Android Studio releases list.
 */
abstract class AndroidStudioDownloadLinkValueSource : ValueSource<String, AndroidStudioDownloadLinkValueSource.Parameters> {

    interface Parameters : ValueSourceParameters {
        val androidStudioUrl: Property<String>
        val androidStudioVersion: Property<String>
    }

    override fun obtain(): String {
        val version = parameters.androidStudioVersion.get()
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val document = URI(parameters.androidStudioUrl.get()).toURL().openStream().use {
            factory.newDocumentBuilder().parse(it)
        }
        val items = document.getElementsByTagName("item").let { list -> (0 until list.length).map { list.item(it) as Element } }
        val item = items.firstOrNull { it.text("version") == version || it.text("build") in setOf(version, "AI-$version") }
            ?: throw GradleException("Android Studio $version not found in ${parameters.androidStudioUrl.get()}")
        val suffix = osSuffix()
        val links = item.getElementsByTagName("link").let { list -> (0 until list.length).map { list.item(it).textContent.trim() } }
        return links.firstOrNull { link ->
            link.substringAfterLast('/').contains("-$suffix.") && !link.endsWith(".deb") && !link.endsWith(".exe")
        } ?: throw GradleException("No Android Studio $version archive for '$suffix' in ${parameters.androidStudioUrl.get()}")
    }

    private fun osSuffix(): String {
        val os = OperatingSystem.current()
        return when {
            os.isMacOsX -> if (System.getProperty("os.arch") == "aarch64") "mac_arm" else "mac"
            os.isLinux -> "linux"
            os.isWindows -> "windows"
            else -> throw GradleException("Unsupported operating system for Android Studio: $os")
        }
    }

    private fun Element.text(tag: String): String? =
        getElementsByTagName(tag).item(0)?.textContent?.trim()
}
