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

package org.gradle.xdl.provider

import org.gradle.api.xdl.BindReaction
import org.gradle.api.xdl.BindReactions
import org.gradle.api.xdl.PluginDefaults

/**
 * The check of a declarative settings plugin, a plugin whose class carries `@BindReaction`, `@BindReactions` or
 * `@PluginDefaults`. These annotations declare the plugin's reactions and defaults, which take effect only for an
 * applied plugin. [XdlApply] reads them from the plugins that it applies for the `plugins` block, and not from a plugin
 * applied later. A plugin with only schemas is not declarative, since the schemas of a build come from its classpath,
 * and not from the plugins it applies.
 */
internal object DeclarativePlugins {

    /**
     * The qualified names of the annotation types of a declarative plugin.
     *
     * Deliberate: [isDeclarative] compares names, not classes. The check then does not depend on the classloader that
     * resolved an annotation type.
     */
    private val ANNOTATIONS = setOf(
        BindReaction::class.qualifiedName,
        BindReactions::class.qualifiedName,
        PluginDefaults::class.qualifiedName,
    )

    /**
     * Whether the plugin class [type] is declarative. [type] is the class that the plugin's author wrote, which
     * [org.gradle.api.internal.GeneratedSubclasses.unpackType] gives for a class that Gradle generates.
     *
     * A [type] whose classloader cannot resolve the annotation types is not declarative, since the JVM omits such an
     * annotation. In a routed build ([XdlScriptPluginFactory]), Gradle's core classloader holds the annotation types,
     * and the read resolves.
     */
    fun isDeclarative(type: Class<*>): Boolean =
        runCatching { type.annotations.any { it.annotationClass.qualifiedName in ANNOTATIONS } }
            .getOrDefault(false)
}
