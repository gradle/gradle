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

package org.gradle.internal.isolate.actions.services

import org.gradle.api.file.FileCollection
import org.gradle.api.internal.file.FileFactory
import org.gradle.api.internal.file.FilePropertyFactory
import org.gradle.api.internal.provider.DefaultValueSourceProviderFactory.ValueSourceProvider
import org.gradle.api.internal.provider.PropertyFactory
import org.gradle.api.services.internal.BuildServiceProvider
import org.gradle.internal.cc.base.serialize.HostServiceProvider
import org.gradle.internal.cc.base.serialize.IsolateOwners
import org.gradle.internal.isolate.graph.IsolatedActionDeserializer
import org.gradle.internal.isolate.graph.IsolatedActionSerializer
import org.gradle.internal.isolate.graph.IsolationCodecsProvider
import org.gradle.internal.reflection.access.ObjectOpener
import org.gradle.internal.serialize.codecs.core.DirectoryCodec
import org.gradle.internal.serialize.codecs.core.DirectoryPropertyCodec
import org.gradle.internal.serialize.codecs.core.FixedValueReplacingProviderCodec
import org.gradle.internal.serialize.codecs.core.ListPropertyCodec
import org.gradle.internal.serialize.codecs.core.LoggerCodec
import org.gradle.internal.serialize.codecs.core.MapPropertyCodec
import org.gradle.internal.serialize.codecs.core.PropertyCodec
import org.gradle.internal.serialize.codecs.core.ProviderCodec
import org.gradle.internal.serialize.codecs.core.RegularFileCodec
import org.gradle.internal.serialize.codecs.core.RegularFilePropertyCodec
import org.gradle.internal.serialize.codecs.core.SetPropertyCodec
import org.gradle.internal.serialize.codecs.core.baseTypes
import org.gradle.internal.serialize.codecs.core.groovyCodecs
import org.gradle.internal.serialize.codecs.core.jos.ExternalizableCodec
import org.gradle.internal.serialize.codecs.core.jos.JavaObjectSerializationCodec
import org.gradle.internal.serialize.codecs.core.unsupportedTypes
import org.gradle.internal.serialize.codecs.stdlib.ProxyCodec
import org.gradle.internal.serialize.graph.Codec
import org.gradle.internal.serialize.graph.codecs.BeanCodec
import org.gradle.internal.serialize.graph.codecs.BindingsBlueprint
import org.gradle.internal.serialize.graph.codecs.BindingsBuilder
import org.gradle.internal.serialize.graph.codecs.ServicesCodec
import org.gradle.internal.serialize.graph.serviceOf
import org.gradle.internal.serialize.graph.unsupported
import org.gradle.internal.service.ServiceRegistry
import org.gradle.internal.service.scopes.Scope
import org.gradle.internal.service.scopes.ServiceScope

@ServiceScope(Scope.BuildTree::class)
internal
class IsolatedActionCodecsFactory(

    private
    val javaObjectSerializationCodec: JavaObjectSerializationCodec,

    private
    val propertyFactory: PropertyFactory,

    private
    val filePropertyFactory: FilePropertyFactory,

    private
    val fileFactory: FileFactory,

    private
    val objectOpener: ObjectOpener,

    private
    val services: ServiceRegistry

) : IsolationCodecsProvider {

    override fun isolationCodecs(): Codec<Any?> = isolationCodecs

    /**
     * Copies [value] through a serialization round trip, so the copy shares no mutable state with [value].
     */
    fun isolate(value: Any): Any {
        val owner = IsolateOwners.OwnerHost(object : HostServiceProvider {
            override fun <T : Any> service(serviceType: Class<T>): T = services.get(serviceType)
        })
        val serialized = IsolatedActionSerializer(owner, owner.serviceOf(), this).serialize(value)
        return IsolatedActionDeserializer(owner, owner.serviceOf(), this).deserialize(serialized)
    }

    private val isolationCodecs by lazy {
        // Isolation Codecs don't depend on a particular project or have internal encoding/decoding state, so they can be shared.
        BindingsBlueprint.of {
            unsupportedTypes()
            providerTypes()
            unsupported<FileCollection>()
            baseTypes(objectOpener)
            supportedPropertyTypes()
            groovyCodecs()
            bind(ExternalizableCodec)

            bind(RegularFileCodec(fileFactory))
            bind(DirectoryCodec(fileFactory))

            bind(LoggerCodec)
            bind(ProxyCodec)

            bind(ServicesCodec)

            bind(javaObjectSerializationCodec)
            bind(BeanCodec)
        }.build()
    }

    private
    fun BindingsBuilder.supportedPropertyTypes() {
        val valueReplacingProviderCodec = fixedValueReplacingProviderCodec()
        bind(RegularFilePropertyCodec(filePropertyFactory, valueReplacingProviderCodec))
        bind(DirectoryPropertyCodec(filePropertyFactory, valueReplacingProviderCodec))
        bind(SetPropertyCodec(propertyFactory, valueReplacingProviderCodec))
        bind(MapPropertyCodec(propertyFactory, valueReplacingProviderCodec))
        bind(ListPropertyCodec(propertyFactory, valueReplacingProviderCodec))
        bind(PropertyCodec(propertyFactory, valueReplacingProviderCodec))
        bind(ProviderCodec(valueReplacingProviderCodec))
    }

    private
    fun fixedValueReplacingProviderCodec() =
        FixedValueReplacingProviderCodec(
            BindingsBlueprint.of {
                providerTypes()
                bind(BeanCodec)
            }.build()
        )

    private
    fun BindingsBuilder.providerTypes() {
        bind(ValueSourceProvider::class, IsolatedValueSourceProviderCodec(this@IsolatedActionCodecsFactory))
        // Build services are unsupported, to keep actions free of shared mutable state.
        bind(unsupported<BuildServiceProvider<*, *>>())
    }
}
