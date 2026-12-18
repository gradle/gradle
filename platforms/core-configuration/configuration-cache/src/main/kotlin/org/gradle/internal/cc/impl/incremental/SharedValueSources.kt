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

import org.gradle.api.internal.provider.ValueSourceProviderFactory
import org.gradle.api.provider.ValueSource
import org.gradle.initialization.ClassLoaderRegistry
import org.gradle.internal.Describables
import org.gradle.internal.cc.impl.initialization.ConfigurationCacheStartParameter
import org.gradle.internal.extensions.stdlib.uncheckedCast
import org.gradle.internal.isolation.Isolatable
import org.gradle.internal.model.CalculatedValue
import org.gradle.internal.model.CalculatedValueFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Supplier


/**
 * Obtains each user value source once per build for its type and parameters, so all projects that read it,
 * and the fingerprint check, see the same value. Only with incremental configuration.
 */
internal
class SharedValueSources(
    startParameter: ConfigurationCacheStartParameter,
    private val calculatedValueFactory: CalculatedValueFactory,
    classLoaderRegistry: ClassLoaderRegistry
) : ValueSourceProviderFactory.SharedValues {

    private
    val isEnabled = startParameter.isIncrementalConfiguration

    // Gradle's own sources are fingerprinted by their own kinds (files, system properties, environment) or are cheap pure functions
    private
    val gradleClassLoaders = setOf(classLoaderRegistry.runtimeClassLoader, classLoaderRegistry.pluginsClassLoader)

    private
    val values = ConcurrentHashMap<Pair<Class<*>, Isolatable<*>>, CalculatedValue<Any?>>()

    override fun <T : Any> obtain(source: ValueSource<T, *>, sourceType: Class<*>, isolatedParameters: Supplier<out Isolatable<*>>): T? {
        if (!isEnabled || sourceType.classLoader in gradleClassLoaders) {
            return source.obtain()
        }
        // Keyed by the parameters and not their hash: the hash of isolated values is weaker than their equality
        val value = values.computeIfAbsent(sourceType to isolatedParameters.get()) {
            calculatedValueFactory.create(Describables.of("shared value of", sourceType)) { source.obtain() }
        }
        value.finalizeIfNotAlready()
        return value.value.get()?.uncheckedCast()
    }
}
