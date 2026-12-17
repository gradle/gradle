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

package org.gradle.internal.cc.impl.incremental

import org.gradle.api.internal.GradleInternal
import org.gradle.api.services.BuildService
import org.gradle.api.services.internal.BuildServiceDetails
import org.gradle.api.services.internal.BuildServiceProvider
import org.gradle.api.services.internal.BuildServiceRegistryInternal
import org.gradle.internal.extensions.core.serviceOf
import org.gradle.util.Path


/**
 * The shared build services that the root build registers now.
 */
internal
class BuildServiceRecords(private val rootGradle: GradleInternal) {

    /**
     * The [BuildServiceTable] decides the parameters of a service, but a node file of a reused project may still hold an instance of
     * the stored implementation type, so a changed type needs a full run.
     */
    fun check(current: Map<String, String>, stored: Map<String, String>): String? =
        current.entries.firstOrNull { (name, type) -> stored[name].let { it != null && it != type } }?.let {
            "build service '${it.key}' is registered with another implementation type"
        }

    /** The implementation type of each registration, by name. */
    fun current(): Map<String, String> =
        registered().mapValuesTo(sortedMapOf()) { it.value.implementationType.name }

    /**
     * The [stored] table of the root build, with the services that the new nodes encode, and with the registration of now for every name registered now.
     * Under parallel configuration the first registration of a name is a race, so a full run could also give this registration.
     */
    fun updatedRootTable(stored: List<BuildServiceDetails<*, *>>, encodedNow: List<BuildServiceDetails<*, *>>): List<BuildServiceDetails<*, *>> {
        val registeredNow = registered()
        val services = LinkedHashMap<String, BuildServiceDetails<*, *>>()
        stored.forEach { services[it.name] = it }
        encodedNow.filter { it.buildIdentity.buildPath == Path.ROOT }.forEach { services[it.name] = it }
        services.keys.forEach { name -> registeredNow[name]?.let { services[name] = it } }
        return services.values.toList()
    }

    private
    fun registered(): Map<String, BuildServiceDetails<*, *>> =
        rootGradle.serviceOf<BuildServiceRegistryInternal>().findRegistrations(BuildService::class.java, "")
            .associate { it.name to (it.service as BuildServiceProvider<*, *>).serviceDetails }
}
