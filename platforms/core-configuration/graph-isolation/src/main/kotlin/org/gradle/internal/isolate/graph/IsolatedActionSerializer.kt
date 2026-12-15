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

package org.gradle.internal.isolate.graph

import org.gradle.api.IsolatedAction
import org.gradle.internal.cc.base.exceptions.ConfigurationCacheError
import org.gradle.internal.cc.base.logger
import org.gradle.internal.cc.base.problems.AbstractProblemsListener
import org.gradle.internal.configuration.problems.PropertyProblem
import org.gradle.internal.configuration.problems.PropertyTrace
import org.gradle.internal.configuration.problems.StructuredMessage
import org.gradle.internal.configuration.problems.StructuredMessageBuilder
import org.gradle.internal.extensions.stdlib.invert
import org.gradle.internal.extensions.stdlib.maybeUnwrapInvocationTargetException
import org.gradle.internal.extensions.stdlib.uncheckedCast
import org.gradle.internal.extensions.stdlib.useToRun
import org.gradle.internal.serialize.graph.BeanStateReaderLookup
import org.gradle.internal.serialize.graph.BeanStateWriterLookup
import org.gradle.internal.serialize.graph.ClassDecoder
import org.gradle.internal.serialize.graph.ClassEncoder
import org.gradle.internal.serialize.graph.CloseableWriteContext
import org.gradle.internal.serialize.graph.Codec
import org.gradle.internal.serialize.graph.DefaultReadContext
import org.gradle.internal.serialize.graph.DefaultWriteContext
import org.gradle.internal.serialize.graph.IsolateOwner
import org.gradle.internal.serialize.graph.ReadContext
import org.gradle.internal.serialize.graph.SharedObjectDecoder
import org.gradle.internal.serialize.graph.SharedObjectEncoder
import org.gradle.internal.serialize.graph.SpecialDecoders
import org.gradle.internal.serialize.graph.SpecialEncoders
import org.gradle.internal.serialize.graph.WriteContext
import org.gradle.internal.serialize.graph.readNonNull
import org.gradle.internal.serialize.graph.runReadOperation
import org.gradle.internal.serialize.graph.runWriteOperation
import org.gradle.internal.serialize.graph.withIsolate
import org.gradle.internal.serialize.kryo.KryoBackedDecoder
import org.gradle.internal.serialize.kryo.KryoBackedEncoder
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.IdentityHashMap


/**
 * Serialized state of an object graph containing one or more [IsolatedAction]s.
 *
 * @param G type of the root object stored in [graph]
 */
class SerializedIsolatedActionGraph<G>(
    /**
     * The serialized graph.
     */
    val graph: ByteArray,

    /**
     * External references that are not serialized directly as part of the [graph].
     * These might include references to classes, value sources and build services.
     *
     * Maps the integer written to the serialized [graph] to the external reference.
     * See [EnvironmentEncoder] and [EnvironmentDecoder] for details.
     */
    val environment: Map<Int, Any>,
)


interface IsolationCodecsProvider {
    fun isolationCodecs(): Codec<Any?>
}


class IsolatedActionSerializer(
    private val owner: IsolateOwner,
    private val beanStateWriterLookup: BeanStateWriterLookup,
    private val isolatedActionCodecs: IsolationCodecsProvider
) {
    fun <G : Any> serialize(action: G): SerializedIsolatedActionGraph<G> {
        val outputStream = ByteArrayOutputStream()
        val environmentEncoder = EnvironmentEncoder()
        serializeTo(outputStream, environmentEncoder, action)
        return SerializedIsolatedActionGraph(
            outputStream.toByteArray(),
            environmentEncoder.getResultingEnvironment()
        )
    }

    private
    fun serializeTo(
        outputStream: ByteArrayOutputStream,
        environmentEncoder: EnvironmentEncoder,
        action: Any
    ) {
        writeContextFor(outputStream, environmentEncoder).useToRun {
            runWriteOperation {
                withIsolate(owner) {
                    write(action)
                }
            }
        }
    }

    private
    fun writeContextFor(
        outputStream: OutputStream,
        environmentEncoder: EnvironmentEncoder,
    ): CloseableWriteContext = DefaultWriteContext(
        codec = isolatedActionCodecs.isolationCodecs(),
        encoder = KryoBackedEncoder(outputStream),
        beanStateWriterLookup = beanStateWriterLookup,
        isIntegrityCheckEnabled = false,
        logger = logger,
        tracer = null,
        problemsListener = ThrowingProblemsListener,
        classEncoder = environmentEncoder,
        specialEncoders = SpecialEncoders(sharedObjectEncoder = environmentEncoder)
    )
}


class IsolatedActionDeserializer(
    private val owner: IsolateOwner,
    private val beanStateReaderLookup: BeanStateReaderLookup,
    private val isolatedActionCodecs: IsolationCodecsProvider
) {
    fun <G : Any> deserialize(action: SerializedIsolatedActionGraph<G>): G =
        readContextFor(action).useToRun {
            runReadOperation {
                withIsolate(owner) {
                    readNonNull()
                }
            }
        }

    private
    fun readContextFor(
        action: SerializedIsolatedActionGraph<*>
    ): DefaultReadContext {
        val environmentDecoder = EnvironmentDecoder(action.environment)
        return DefaultReadContext(
            codec = isolatedActionCodecs.isolationCodecs(),
            decoder = KryoBackedDecoder(action.graph.inputStream()),
            beanStateReaderLookup = beanStateReaderLookup,
            isIntegrityCheckEnabled = false,
            logger = logger,
            problemsListener = ThrowingProblemsListener,
            classDecoder = environmentDecoder,
            specialDecoders = SpecialDecoders(sharedObjectDecoder = environmentDecoder)
        )
    }
}


/**
 * Writes classes and shared objects as references into the [environment][SerializedIsolatedActionGraph.environment].
 *
 * Shared objects, such as value source providers, are kept by reference rather than copied,
 * so every deserialized copy of the graph sees the same instance.
 */
private
class EnvironmentEncoder : ClassEncoder, SharedObjectEncoder {

    private
    val refs = IdentityHashMap<Any, Int>()

    override fun WriteContext.encodeClass(type: Class<*>) {
        writeReference(type)
    }

    override suspend fun <T : Any> write(writeContext: WriteContext, value: T, encode: suspend WriteContext.(T) -> Unit) {
        writeContext.writeReference(value)
    }

    private
    fun WriteContext.writeReference(value: Any) {
        writeSmallInt(refs.computeIfAbsent(value) { refs.size })
    }

    fun getResultingEnvironment(): Map<Int, Any> =
        refs.invert()

    override fun close() = Unit
}


private
class EnvironmentDecoder(
    val environment: Map<Int, Any>
) : ClassDecoder, SharedObjectDecoder {

    override fun ReadContext.decodeClass(): Class<*> =
        readReference()

    override suspend fun <T : Any> read(readContext: ReadContext, decode: suspend ReadContext.() -> T): T =
        readContext.readReference()

    private
    fun <T> ReadContext.readReference(): T =
        environment[readSmallInt()]!!.uncheckedCast()

    override fun close() = Unit
}


/**
 * TODO: report problems via the Problems API
 */
private
object ThrowingProblemsListener : AbstractProblemsListener() {
    override fun onProblem(problem: PropertyProblem) {
        // TODO: consider throwing more specific exception
        throw ConfigurationCacheError("Failed to isolate 'GradleLifecycle' action: ${problem.message}")
    }

    override fun onError(trace: PropertyTrace, name: String, error: Exception, message: StructuredMessageBuilder) {
        // TODO: consider throwing more specific exception
        throw ConfigurationCacheError(
            "Failed to isolate 'GradleLifecycle' action: $trace: ${StructuredMessage.build(message).render()}",
            error.maybeUnwrapInvocationTargetException()
        )
    }

    override fun onExecutionTimeProblem(problem: PropertyProblem) {
        onProblem(problem)
    }
}
