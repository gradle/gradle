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

package org.gradle.internal.isolate.actions.services

import org.gradle.api.internal.provider.AbstractMinimalProvider
import org.gradle.api.internal.provider.DefaultValueSourceProviderFactory.ValueSourceProvider
import org.gradle.api.internal.provider.ProviderInternal
import org.gradle.api.internal.provider.ValueSupplier
import org.gradle.api.internal.provider.ValueSupplier.ExecutionTimeValue
import org.gradle.api.internal.provider.ValueSupplier.ValueConsumer
import org.gradle.api.internal.provider.ValueSupplier.ValueProducer
import org.gradle.api.internal.tasks.TaskDependencyResolveContext
import org.gradle.internal.extensions.stdlib.uncheckedCast
import org.gradle.internal.serialize.graph.Codec
import org.gradle.internal.serialize.graph.ReadContext
import org.gradle.internal.serialize.graph.WriteContext
import org.gradle.internal.serialize.graph.decodePreservingIdentity
import org.gradle.internal.serialize.graph.encodePreservingIdentityOf


/**
 * Keeps a value source provider by reference in the serialized action
 * [environment][org.gradle.internal.isolate.graph.SerializedIsolatedActionGraph.environment],
 * so its value is obtained at most once for all projects.
 *
 * Each deserialized copy of the action gets a provider of its own, which hands out
 * its own copy of the obtained value. Projects configured in parallel never share a
 * mutable result.
 */
internal
class IsolatedValueSourceProviderCodec(
    private val isolation: IsolatedActionCodecsFactory
) : Codec<ProviderInternal<*>> {

    override suspend fun WriteContext.encode(value: ProviderInternal<*>) {
        encodePreservingIdentityOf(value) {
            writeSharedObject(value) {
                error("Value source providers are written to the isolated action environment")
            }
        }
    }

    override suspend fun ReadContext.decode(): ProviderInternal<*> =
        decodePreservingIdentity { id ->
            val shared = readSharedObject<ValueSourceProvider<Any, *>> {
                error("Value source providers are read from the isolated action environment")
            }
            IsolatedValueSourceProvider(shared, isolation).also {
                isolate.identities.putInstance(id, it)
            }
        }
}


/**
 * A project's view of a value source provider shared by all projects.
 *
 * The value is obtained by the shared provider, then isolated once for this project.
 *
 * When the value is not obtained yet, the configuration cache stores this provider
 * as it is. The shared provider is stored once for all projects, and the isolation
 * service is looked up again on load, so each project still gets its own copy.
 */
private
class IsolatedValueSourceProvider<T : Any>(
    private val shared: ValueSourceProvider<T, *>,
    private val isolationCodecsFactory: IsolatedActionCodecsFactory
) : AbstractMinimalProvider<T>() {

    @Transient
    private
    var isolatedValue: T? = null

    private
    fun isolateValue(): T = synchronized(this) {
        isolatedValue ?: isolateIfMutable(shared.get()).also { isolatedValue = it }
    }

    private
    fun isolateIfMutable(value: T): T =
        if (isImmutable(value)) value
        else isolationCodecsFactory.isolate(value).uncheckedCast()

    private
    fun isImmutable(value: Any): Boolean = when (value) {
        is String, is Boolean, is Char, is Byte, is Short, is Int, is Long, is Float, is Double -> true
        else -> false
    }

    override fun getType(): Class<T>? = shared.type

    override fun calculateOwnValue(consumer: ValueConsumer): ValueSupplier.Value<out T> {
        val value = shared.calculateValue(consumer)
        if (value.isMissing) {
            return value
        }
        return ValueSupplier.Value.of(isolateValue())
    }

    override fun calculateExecutionTimeValue(): ExecutionTimeValue<out T> =
        if (shared.hasBeenObtained()) {
            ExecutionTimeValue.ofNullable(calculateOwnValue(ValueConsumer.IgnoreUnsafeRead).orNull())
        } else {
            // Keep the value source, so its value is obtained at execution time and is not a configuration input
            ExecutionTimeValue.changingValue(this)
        }

    override fun getProducer(): ValueProducer = shared.producer

    override fun visitDependencies(context: TaskDependencyResolveContext) = Unit

    override fun isImmutable(): Boolean = true

    override fun toStringNoReentrance(): String = shared.toString()
}
