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

package xdl.gradleplugin.internal

/**
 * The declaration of a plugin in the `gradlePlugin` extension, read from its descriptor ([PluginRegistrationsSource]).
 */
data class PluginRegistration(
    val pluginId: String,
    /**
     * The `implementationClass` of the descriptor, or the carrier when it declares none ([CarrierNaming]), so that a
     * consuming build that applies the plugin applies the carrier. A declared class applies the carrier, as
     * `PluginDescriptor.implementationClass` in `settings-bootstrap.xdls` states.
     */
    val implementationClass: String,
    val displayName: String?,
    val description: String?,
    val tags: List<String>,
)
