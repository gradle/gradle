/*
 * Copyright 2024 the original author or authors.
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

package org.gradle.internal.serialize.codecs.core

import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFile
import org.gradle.api.flow.FlowAction
import org.gradle.api.flow.FlowParameters
import org.gradle.api.flow.FlowProviders
import org.gradle.api.internal.file.DefaultFilePropertyFactory.DefaultDirectoryVar
import org.gradle.api.internal.file.DefaultFilePropertyFactory.DefaultRegularFileVar
import org.gradle.api.internal.file.FilePropertyFactory
import org.gradle.api.internal.file.FileResolver
import org.gradle.api.internal.provider.AbstractProperty
import org.gradle.api.internal.provider.DefaultListProperty
import org.gradle.api.internal.provider.DefaultMapProperty
import org.gradle.api.internal.provider.DefaultProperty
import org.gradle.api.internal.provider.DefaultSetProperty
import org.gradle.api.internal.provider.DefaultValueSourceProviderFactory.ValueSourceProvider
import org.gradle.api.internal.provider.MissingValuePathProvider
import org.gradle.api.internal.provider.PropertyFactory
import org.gradle.api.internal.provider.ProviderInternal
import org.gradle.api.internal.provider.ValueSourceProviderFactory
import org.gradle.api.internal.provider.ValueSupplier
import org.gradle.api.provider.Provider
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.services.internal.BuildServiceDetails
import org.gradle.api.services.internal.BuildServiceProvider
import org.gradle.api.services.internal.BuildServiceRegistryInternal
import org.gradle.internal.build.BuildIdentity
import org.gradle.internal.Describables
import org.gradle.internal.DisplayName
import org.gradle.internal.build.BuildStateRegistry
import org.gradle.internal.cc.base.serialize.IsolateOwners
import org.gradle.internal.configuration.problems.PropertyTrace
import org.gradle.internal.extensions.core.serviceOf
import org.gradle.internal.extensions.stdlib.uncheckedCast
import org.gradle.internal.file.PathToFileResolver
import org.gradle.internal.flow.services.BuildWorkResultProvider
import org.gradle.internal.flow.services.RegisteredFlowAction
import org.gradle.internal.instantiation.generator.ManagedPropertyName
import org.gradle.internal.serialize.graph.Codec
import org.gradle.internal.serialize.graph.IsolateContext
import org.gradle.internal.serialize.graph.MutableIsolateContext
import org.gradle.internal.serialize.graph.ReadContext
import org.gradle.internal.serialize.graph.WriteContext
import org.gradle.internal.serialize.graph.codecs.BeanCodec
import org.gradle.internal.serialize.graph.codecs.BindingsBlueprint
import org.gradle.internal.serialize.graph.decodeBean
import org.gradle.internal.serialize.graph.decodePreservingIdentity
import org.gradle.internal.serialize.graph.decodePreservingSharedIdentity
import org.gradle.internal.serialize.graph.encodeBean
import org.gradle.internal.serialize.graph.encodePreservingIdentityOf
import org.gradle.internal.serialize.graph.encodePreservingSharedIdentityOf
import org.gradle.internal.serialize.graph.logPropertyProblem
import org.gradle.internal.serialize.graph.readClassOf
import org.gradle.internal.serialize.graph.readList
import org.gradle.internal.serialize.graph.readNonNull
import org.gradle.internal.serialize.graph.runReadOperation
import org.gradle.internal.serialize.graph.serviceOf
import org.gradle.internal.serialize.graph.withCodec
import org.gradle.internal.serialize.graph.withDebugFrame
import org.gradle.internal.serialize.graph.withIsolate
import org.gradle.internal.serialize.graph.withPropertyTrace
import org.gradle.internal.serialize.graph.writeCollection


fun defaultCodecForProviderWithChangingValue(
    valueSourceProviderCodec: Codec<ValueSourceProvider<*, *>>,
    buildServiceProviderCodec: Codec<BuildServiceProvider<*, *>>,
    flowProvidersCodec: Codec<BuildWorkResultProvider>
) = BindingsBlueprint.of {
    bind(valueSourceProviderCodec)
    bind(buildServiceProviderCodec)
    bind(BuildServiceParameterCodec)
    bind(flowProvidersCodec)
    bind(MissingValuePathProviderCodec)
    bind(BeanCodec)
}.build()


/**
 * This is not used directly when encoding or decoding the object graph. This codec takes care of substituting a provider whose
 * value is known at configuration time with a fixed value.
 */
class FixedValueReplacingProviderCodec(

    private
    val providerWithChangingValueCodec: Codec<Any?>

) {
    suspend fun WriteContext.encodeProvider(value: ProviderInternal<*>) {
        val state = value.calculateExecutionTimeValue()
        encodeValue(state)
    }

    suspend fun WriteContext.encodeValue(value: ValueSupplier.ExecutionTimeValue<*>) {
        val sideEffect = value.sideEffect
        when {
            value is ValueSupplier.NamedMissingExecutionTimeValue -> {
                writeByte(6)
                writeDisplayName(value.providerDisplayName)
                writePathToOrigin(value.providerPathToOrigin)
            }

            value.isMissing && value.pathToOrigin.isEmpty() -> {
                // Can serialize a fixed value and discard the provider
                writeByte(1)
            }

            value.isMissing -> {
                // Can serialize a fixed value and discard the provider, keeping where the missing value comes from for diagnostics at execution time
                writeByte(5)
                writePathToOrigin(value.pathToOrigin)
            }

            value.hasFixedValue() && sideEffect == null -> {
                // Can serialize a fixed value and discard the provider
                // TODO - should preserve information about the source, for diagnostics at execution time
                writeByte(2)
                write(value.fixedValue)
            }

            value.hasFixedValue() && sideEffect != null -> {
                // Can serialize a fixed value and discard the provider
                // TODO - should preserve information about the source, for diagnostics at execution time
                writeByte(3)
                write(value.fixedValue)
                write(sideEffect)
            }

            else -> {
                // Cannot write a fixed value, so write the provider itself
                writeByte(4)
                providerWithChangingValueCodec.run { encode(value.changingValue) }
            }
        }
    }

    suspend fun ReadContext.decodeProvider(): ProviderInternal<*> {
        return decodeValue().toProvider()
    }

    suspend fun ReadContext.decodeValue(): ValueSupplier.ExecutionTimeValue<*> =
        when (readByte()) {
            1.toByte() -> ValueSupplier.ExecutionTimeValue.missingWithNoOrigin<Any>()
            2.toByte() -> ValueSupplier.ExecutionTimeValue.ofNullable(read()) // nullable because serialization may replace value with null, e.g. when using provider of Task
            3.toByte() -> {
                val value = read()
                val sideEffect = readNonNull<ValueSupplier.SideEffect<in Any>>()
                // nullable because serialization may replace value with null, e.g. when using provider of Task
                ValueSupplier.ExecutionTimeValue.ofNullable(value).withSideEffect(sideEffect)
            }

            4.toByte() -> ValueSupplier.ExecutionTimeValue.changingValue<Any>(providerWithChangingValueCodec.run { decode() }!!.uncheckedCast())
            5.toByte() -> ValueSupplier.ExecutionTimeValue.missing<Any>(readPathToOrigin())
            6.toByte() -> ValueSupplier.ExecutionTimeValue.missingOfNamedProvider<Any>(readDisplayName(), readPathToOrigin())
            else -> error("Unexpected provider value")
        }
}


object MissingValuePathProviderCodec : Codec<MissingValuePathProvider<*>> {

    override suspend fun WriteContext.encode(value: MissingValuePathProvider<*>) {
        writePathToOrigin(value.path)
        write(value.provider)
    }

    override suspend fun ReadContext.decode(): MissingValuePathProvider<*> {
        val path = readPathToOrigin()
        val provider = readNonNull<ProviderInternal<Any>>()
        return MissingValuePathProvider.withPath(provider, path).uncheckedCast()
    }
}


object FlowProvidersCodec : Codec<BuildWorkResultProvider> {

    override suspend fun WriteContext.encode(value: BuildWorkResultProvider) {
        if (isolate.owner !is IsolateOwners.OwnerFlowAction) {
            logPropertyProblem("serialize", "Build work result used outside a flow action") {
                reference(BuildWorkResultProvider::class)
                text(" can only be used as input to flow actions.")
            }
        }
    }

    override suspend fun ReadContext.decode(): BuildWorkResultProvider {
        val flowProviders = isolate.owner.serviceOf<FlowProviders>()
        return flowProviders.buildWorkResult.uncheckedCast()
    }
}


object RegisteredFlowActionCodec : Codec<RegisteredFlowAction> {

    override suspend fun WriteContext.encode(value: RegisteredFlowAction) {
        val owner = verifiedIsolateOwner()
        val flowActionClass = value.type
        withDebugFrame({ flowActionClass.name }) {
            writeClass(flowActionClass)
            withFlowActionIsolate(flowActionClass, owner) {
                write(value.parameters)
            }
        }
    }

    override suspend fun ReadContext.decode(): RegisteredFlowAction {
        val flowActionClass = readClassOf<FlowAction<FlowParameters>>()
        withFlowActionIsolate(flowActionClass, verifiedIsolateOwner()) {
            return RegisteredFlowAction(flowActionClass, readNonNull())
        }
    }

    private
    inline fun <T : MutableIsolateContext, R> T.withFlowActionIsolate(flowActionClass: Class<*>, owner: IsolateOwners.OwnerFlowScope, block: T.() -> R): R {
        withIsolate(IsolateOwners.OwnerFlowAction(owner)) {
            withPropertyTrace(PropertyTrace.BuildLogicClass(flowActionClass.name)) {
                return block()
            }
        }
    }

    private
    fun IsolateContext.verifiedIsolateOwner(): IsolateOwners.OwnerFlowScope {
        val owner = isolate.owner
        require(owner is IsolateOwners.OwnerFlowScope) {
            "Flow actions must belong to a Flow scope!"
        }
        return owner
    }
}


/**
 * Handles Provider instances seen in the object graph, and delegates to another codec that handles the value.
 */
class ProviderCodec(
    private val providerCodec: FixedValueReplacingProviderCodec
) : Codec<ProviderInternal<*>> {

    override suspend fun WriteContext.encode(value: ProviderInternal<*>) {
        // TODO - should write the provider value type
        providerCodec.run { encodeProvider(value) }
    }

    override suspend fun ReadContext.decode() =
        providerCodec.run { decodeProvider() }
}


class BuildServiceProviderCodec(
    private val buildStateRegistry: BuildStateRegistry
) : Codec<BuildServiceProvider<*, *>> {

    override suspend fun WriteContext.encode(value: BuildServiceProvider<*, *>) =
        encodePreservingSharedIdentityOf(value) {
            val serviceDetails: BuildServiceDetails<*, *> = value.serviceDetails
            write(serviceDetails.buildIdentity)
            writeString(serviceDetails.name)
            writeClass(serviceDetails.implementationType)
            writeBoolean(serviceDetails.isResolved)
            if (serviceDetails.isResolved) {
                write(serviceDetails.parameters)
                writeInt(serviceDetails.maxUsages)
            }
        }

    override suspend fun ReadContext.decode(): BuildServiceProvider<*, *> =
        decodePreservingSharedIdentity<BuildServiceProvider<*, *>> {
            val buildIdentity = readNonNull<BuildIdentity>()
            val name = readString()
            val implementationType = readClassOf<BuildService<*>>()
            val isResolved = readBoolean()
            if (isResolved) {
                val parameters = readNonNull<BuildServiceParameters>()
                val maxUsages = readInt()
                buildServiceRegistryOf(buildIdentity).registerIfAbsent(name, implementationType, parameters, maxUsages)
            } else {
                buildServiceRegistryOf(buildIdentity).consume(name, implementationType)
            }
        }

    private
    fun buildServiceRegistryOf(buildIdentity: BuildIdentity) =
        buildStateRegistry.getBuild(buildIdentity.buildPath).mutableModel.serviceOf<BuildServiceRegistryInternal>()
}


object BuildServiceParameterCodec : Codec<BuildServiceParameters> {
    override suspend fun WriteContext.encode(value: BuildServiceParameters) =
        writeSharedObject(value) {
            encodeBean(value)
        }

    override suspend fun ReadContext.decode(): BuildServiceParameters =
        readSharedObject {
            decodeBean()
        }.uncheckedCast()
}

/**
 * @param newUserTypeCodecs Creates an independent set of user-type codecs to decode ValueSource params
 * in a nested decoding session.
 * Decoding the parameters must not end up suspending, because it is triggered from synchronous Java code.
 */
class ValueSourceProviderCodec(
    private val newUserTypeCodecs: () -> Codec<Any?>
) : Codec<ValueSourceProvider<*, *>> {

    override suspend fun WriteContext.encode(value: ValueSourceProvider<*, *>) {
        writeSharedObject(value) {
            if (!value.hasBeenObtained()) {
                // source has **NOT** been used as build logic input:
                // serialize the source
                writeBoolean(true)
                encodeValueSource(value)
            } else {
                // source has been used as build logic input:
                // serialize the value directly as it will be part of the
                // cached state fingerprint.
                // Currently not necessary due to the unpacking that happens
                // to the TypeSanitizingProvider put around the ValueSourceProvider.
                error("build logic input")
            }
        }
    }

    override suspend fun ReadContext.decode(): ValueSourceProvider<*, *> =
        readSharedObject {
            when (readBoolean()) {
                true -> decodeValueSource()
                false -> error("Unexpected boolean value (false) while decoding")
            }
        }

    private
    suspend fun WriteContext.encodeValueSource(value: ValueSourceProvider<*, *>) {
        // TODO:configuration-cache `encodePreservingSharedIdentityOf` should be unnecessary for shared objects
        encodePreservingSharedIdentityOf(value) {
            value.run {
                writeClass(valueSourceType)
                writeClass(parametersType as Class<*>)
                write(parameters)
            }
        }
    }

    private
    suspend fun ReadContext.decodeValueSource(): ValueSourceProvider<*, *> =
        // TODO:configuration-cache `decodePreservingSharedIdentity` should be unnecessary for shared objects
        decodePreservingIdentity(sharedIdentities) { id ->
            val valueSourceType = readClass()
            val parametersType = readClass()

            val readContext = this
            val valueSourceProviderFactory = isolate.owner.serviceOf<ValueSourceProviderFactory>()
            val provider = valueSourceProviderFactory.instantiateValueSourceProviderForDeserialization<Any, ValueSourceParameters>(
                valueSourceType.uncheckedCast(),
                parametersType.uncheckedCast()
            ) { providerInstance ->
                readContext.runReadOperation {
                    sharedIdentities.putInstance(id, providerInstance)
                    // The shared codec set wraps BeanCodec in a stateful `reentrant` codec that suspends
                    // on a nested decode while an outer decode is still in progress, e.g. when this value
                    // source's parameters reference another value source.
                    // Decoding through a fresh codec set gives the `reentrant` wrapper clean state
                    // so it can unfold its trampoline to completion within the nested coroutine.
                    withCodec(newUserTypeCodecs()) {
                        read()!!.uncheckedCast()
                    }
                }
            }
            provider.uncheckedCast()
        }
}


private
fun WriteContext.writeDeclaredDisplayName(property: AbstractProperty<*, *>) {
    val displayName = property.declaredDisplayName
    writeBoolean(displayName != null)
    if (displayName != null) {
        writeDisplayName(displayName)
    }
}


private
fun ReadContext.readDeclaredDisplayName(property: AbstractProperty<*, *>) {
    if (readBoolean()) {
        property.attachOwner(null, readDisplayName())
    }
}


private
fun WriteContext.writePathToOrigin(pathToOrigin: List<DisplayName>) =
    writeCollection(pathToOrigin) { writeDisplayName(it) }


private
fun ReadContext.readPathToOrigin(): List<DisplayName> =
    readList { readDisplayName() }


// The owner and the path of a managed property are written apart, as each is shared by many properties, unlike the full name
private
fun WriteContext.writeDisplayName(displayName: DisplayName) {
    if (displayName is ManagedPropertyName) {
        writeBoolean(true)
        writeNullableString(displayName.ownerDisplayName)
        writeString(displayName.path)
    } else {
        writeBoolean(false)
        writeString(displayName.displayName)
    }
}


private
fun ReadContext.readDisplayName(): DisplayName =
    if (readBoolean()) {
        val ownerDisplayName = readNullableString()
        val path = readString()
        object : ManagedPropertyName() {
            override fun getOwnerDisplayName() = ownerDisplayName
            override fun getPath() = path
        }
    } else {
        Describables.of(readString())
    }


/**
 * Base class for codecs that handle any type of [org.gradle.api.provider.Property] that extends [AbstractProperty].
 * <p>
 * Responsible for encoding the property "metadata" fields (like `isDisallowChanges`), but delegates
 * the actual value decoding and instantiation to concrete subclasses.
 */
abstract class AbstractPropertyCodec<P : AbstractProperty<*, *>>(
    protected val providerCodec: FixedValueReplacingProviderCodec
) : Codec<P> {

    override suspend fun WriteContext.encode(value: P) {
        writeBoolean(value.isDisallowChanges)
        encodeThis(value)
    }

    override suspend fun ReadContext.decode(): P {
        val isDisallowChanges = readBoolean()
        return decodeThis().apply {
            if (isDisallowChanges) {
                disallowChanges()
            }
        }
    }

    /**
     * Encodes the property, according the specifics of its type, excluding "metadata" fields (like `isDisallowChanges`).
     *
     * @param value the property value to encode
     */
    abstract suspend fun WriteContext.encodeThis(value: P)

    /**
     * Decodes a property, according the specifics of its type, excluding "metadata" fields (like `isDisallowChanges`).
     *
     * @return the deserialized property
     */
    abstract suspend fun ReadContext.decodeThis(): P
}


class PropertyCodec(
    private val propertyFactory: PropertyFactory,
    providerCodec: FixedValueReplacingProviderCodec
) : AbstractPropertyCodec<DefaultProperty<*>>(providerCodec) {

    override suspend fun WriteContext.encodeThis(value: DefaultProperty<*>) {
        encodePreservingIdentityOf(value) {
            writeClass(value.type)
            writeDeclaredDisplayName(value)
            providerCodec.run { encodeProvider(value.provider) }
        }
    }

    override suspend fun ReadContext.decodeThis(): DefaultProperty<*> {
        return decodePreservingIdentity { id ->
            val type: Class<Any> = readClass().uncheckedCast()
            val property = propertyFactory.property(type)
            isolate.identities.putInstance(id, property)
            readDeclaredDisplayName(property)

            val provider = providerCodec.run { decodeProvider() }
            property.provider(provider)
            property
        }
    }
}


class DirectoryPropertyCodec(
    private val filePropertyFactory: FilePropertyFactory,
    private val providerCodec: FixedValueReplacingProviderCodec
) : Codec<DefaultDirectoryVar> {

    override suspend fun WriteContext.encode(value: DefaultDirectoryVar) {
        encodePreservingIdentityOf(value) {
            writeBoolean(value.isDisallowChanges)
            write(value.fileResolver)
            write(value.fileCollectionResolver)
            writeDeclaredDisplayName(value)
            providerCodec.run { encodeProvider(value.provider) }
        }
    }

    override suspend fun ReadContext.decode(): DefaultDirectoryVar {
        return decodePreservingIdentity { id ->
            val isDisallowChanges = readBoolean()
            val fileResolver = readNonNull<FileResolver>()
            val fileCollectionResolver = readNonNull<PathToFileResolver>()
            val newPropFactory = filePropertyFactory.withResolvers(fileResolver, fileCollectionResolver)
            val property = newPropFactory.newDirectoryProperty() as DefaultDirectoryVar
            isolate.identities.putInstance(id, property)
            readDeclaredDisplayName(property)
            val provider: Provider<Directory> = providerCodec.run { decodeProvider() }.uncheckedCast()
            property.value(provider)
            if (isDisallowChanges) property.disallowChanges()
            property
        }
    }
}


class RegularFilePropertyCodec(
    private val filePropertyFactory: FilePropertyFactory,
    private val providerCodec: FixedValueReplacingProviderCodec
) : Codec<DefaultRegularFileVar> {

    override suspend fun WriteContext.encode(value: DefaultRegularFileVar) {
        encodePreservingIdentityOf(value) {
            writeBoolean(value.isDisallowChanges)
            write(value.fileResolver)
            writeDeclaredDisplayName(value)
            providerCodec.run { encodeProvider(value.provider) }
        }
    }

    override suspend fun ReadContext.decode(): DefaultRegularFileVar {
        return decodePreservingIdentity { id ->
            val isDisallowChanges = readBoolean()
            val fileResolver = readNonNull<FileResolver>()
            val newPropFactory = filePropertyFactory.withResolver(fileResolver)
            val property = newPropFactory.newFileProperty() as DefaultRegularFileVar
            isolate.identities.putInstance(id, property)
            readDeclaredDisplayName(property)
            val provider: Provider<RegularFile> = providerCodec.run { decodeProvider() }.uncheckedCast()
            property.value(provider)
            if (isDisallowChanges) property.disallowChanges()
            property
        }
    }
}


class ListPropertyCodec(
    private val propertyFactory: PropertyFactory,
    providerCodec: FixedValueReplacingProviderCodec
) : AbstractPropertyCodec<DefaultListProperty<*>>(providerCodec){

    override suspend fun WriteContext.encodeThis(value: DefaultListProperty<*>) {
        encodePreservingIdentityOf(value) {
            writeClass(value.elementType)
            writeDeclaredDisplayName(value)
            providerCodec.run { encodeValue(value.calculateOwnExecutionTimeValue()) }
        }
    }

    override suspend fun ReadContext.decodeThis(): DefaultListProperty<*> {
        return decodePreservingIdentity { id ->
            val type: Class<Any> = readClass().uncheckedCast()
            val property = propertyFactory.listProperty(type) as DefaultListProperty<*>
            isolate.identities.putInstance(id, property)
            readDeclaredDisplayName(property)
            val value = providerCodec.run { decodeValue() }
            property.apply {
                fromState(value.uncheckedCast())
            }
        }
    }
}


class SetPropertyCodec(
    private val propertyFactory: PropertyFactory,
    providerCodec: FixedValueReplacingProviderCodec
) : AbstractPropertyCodec<DefaultSetProperty<*>>(providerCodec) {

    override suspend fun WriteContext.encodeThis(value: DefaultSetProperty<*>) {
        encodePreservingIdentityOf(value) {
            writeClass(value.elementType)
            writeDeclaredDisplayName(value)
            providerCodec.run { encodeValue(value.calculateOwnExecutionTimeValue()) }
        }
    }

    override suspend fun ReadContext.decodeThis(): DefaultSetProperty<*> {
        return decodePreservingIdentity { id ->
            val type: Class<Any> = readClass().uncheckedCast()
            val property = propertyFactory.setProperty(type) as DefaultSetProperty<*>
            isolate.identities.putInstance(id, property)
            readDeclaredDisplayName(property)
            val value = providerCodec.run { decodeValue() }
            property.apply {
                fromState(value.uncheckedCast())
            }
        }
    }
}


class MapPropertyCodec(
    private val propertyFactory: PropertyFactory,
    providerCodec: FixedValueReplacingProviderCodec
) : AbstractPropertyCodec<DefaultMapProperty<*, *>>(providerCodec) {

    override suspend fun WriteContext.encodeThis(value: DefaultMapProperty<*, *>) {
        encodePreservingIdentityOf(value) {
            writeClass(value.keyType)
            writeClass(value.valueType)
            writeDeclaredDisplayName(value)
            providerCodec.run { encodeValue(value.calculateOwnExecutionTimeValue()) }
        }
    }

    override suspend fun ReadContext.decodeThis(): DefaultMapProperty<*, *> {
        return decodePreservingIdentity { id ->
            val keyType: Class<Any> = readClass().uncheckedCast()
            val valueType: Class<Any> = readClass().uncheckedCast()
            val property = propertyFactory.mapProperty(keyType, valueType) as DefaultMapProperty<*, *>
            isolate.identities.putInstance(id, property)
            readDeclaredDisplayName(property)
            val value = providerCodec.run { decodeValue() }
            property.apply {
                fromState(value.uncheckedCast())
            }
        }
    }
}
