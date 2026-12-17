/*
 * Copyright 2020 the original author or authors.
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

package org.gradle.internal.cc.impl.serialization.codecs

import org.gradle.api.internal.StartParameterInternal
import org.gradle.internal.buildtree.BuildModelParameters
import org.gradle.internal.cc.base.exceptions.ConfigurationCacheError
import org.gradle.internal.cc.base.problems.AbstractProblemsListener
import org.gradle.internal.cc.base.serialize.IsolateOwners
import org.gradle.internal.cc.impl.incremental.EncodedBuildServices
import org.gradle.internal.cc.impl.serialize.ConfigurationCacheCodecs
import org.gradle.internal.cc.impl.serialize.DefaultClassDecoder
import org.gradle.internal.cc.impl.serialize.DefaultClassEncoder
import org.gradle.internal.cc.impl.serialize.DefaultConfigurationCacheCodecs
import org.gradle.internal.configuration.problems.ProblemsListener
import org.gradle.internal.configuration.problems.PropertyProblem
import org.gradle.internal.configuration.problems.PropertyTrace
import org.gradle.internal.configuration.problems.StructuredMessage
import org.gradle.internal.configuration.problems.StructuredMessageBuilder
import org.gradle.internal.extensions.stdlib.uncheckedCast
import org.gradle.internal.extensions.stdlib.useToRun
import org.gradle.internal.io.NullOutputStream
import org.gradle.internal.reflection.access.ObjectOpener
import org.gradle.internal.serialize.FlushableEncoder
import org.gradle.internal.serialize.beans.services.DefaultBeanStateWriterLookup
import org.gradle.internal.serialize.beans.services.test.beanStateReaderLookupForTesting
import org.gradle.internal.serialize.codecs.core.jos.JavaObjectSerializationCodec
import org.gradle.internal.serialize.graph.Codec
import org.gradle.internal.serialize.graph.DefaultReadContext
import org.gradle.internal.serialize.graph.DefaultWriteContext
import org.gradle.internal.serialize.graph.IsolateOwner
import org.gradle.internal.serialize.graph.MutableIsolateContext
import org.gradle.internal.serialize.graph.runReadOperation
import org.gradle.internal.serialize.graph.runWriteOperation
import org.gradle.internal.serialize.graph.withIsolate
import org.gradle.internal.serialize.kryo.KryoBackedDecoder
import org.gradle.internal.serialize.kryo.KryoBackedEncoder
import org.hamcrest.CoreMatchers.instanceOf
import org.hamcrest.MatcherAssert.assertThat
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream


abstract class AbstractUserTypeCodecTest {

    protected
    fun serializationProblemsOf(bean: Any, codec: Codec<Any?> = userTypesCodec()): List<PropertyProblem> =
        mutableListOf<PropertyProblem>().also { problems ->
            writeTo(
                NullOutputStream.INSTANCE,
                bean,
                codec,
                object : AbstractProblemsListener() {
                    override fun onProblem(problem: PropertyProblem) {
                        problems += problem
                    }

                    override fun onError(trace: PropertyTrace, name: String, error: Exception, message: StructuredMessageBuilder) {
                        onProblem(PropertyProblem(trace, name, StructuredMessage.build(message), error))
                    }

                    override fun onExecutionTimeProblem(problem: PropertyProblem) {
                        onProblem(problem)
                    }
                }
            )
        }

    protected
    fun <T : Any> configurationCacheRoundtripOf(
        graph: T,
        codec: Codec<Any?> = userTypesCodec(),
        integrityCheck: Boolean = false,
        readIsolateOwner: IsolateOwner = IsolateOwners.OwnerGradle(mock())
    ): T =
        writeToByteArray(graph, codec, integrityCheck)
            .let { readFromByteArray(it, codec, integrityCheck, readIsolateOwner)!! }
            .uncheckedCast()

    internal
    inline fun <reified T> assertInstanceOf(any: Any): T {
        assertThat(any, instanceOf(T::class.java))
        return any.uncheckedCast()
    }

    internal
    fun writeToByteArray(graph: Any, codec: Codec<Any?>, integrityCheck: Boolean = false): ByteArray {
        val outputStream = ByteArrayOutputStream()
        writeTo(
            outputStream, graph, codec,
            loggingProblemsListener(),
            integrityCheck
        )
        return outputStream.toByteArray()
    }

    private
    fun writeTo(
        outputStream: OutputStream,
        graph: Any,
        codec: Codec<Any?>,
        problemsListener: ProblemsListener = mock(),
        integrityCheck: Boolean = false
    ) {
        writeContextFor(KryoBackedEncoder(outputStream), codec, problemsListener, integrityCheck).useToRun {
            withIsolateMock(codec) {
                runWriteOperation {
                    write(graph)
                }
            }
        }
    }

    internal
    fun readFromByteArray(
        bytes: ByteArray,
        codec: Codec<Any?>,
        integrityCheck: Boolean = false,
        isolateOwner: IsolateOwner = IsolateOwners.OwnerGradle(mock())
    ) =
        readFrom(ByteArrayInputStream(bytes), codec, loggingProblemsListener(), integrityCheck, isolateOwner)

    private
    fun readFrom(
        inputStream: ByteArrayInputStream,
        codec: Codec<Any?>,
        problemsListener: ProblemsListener,
        integrityCheck: Boolean,
        isolateOwner: IsolateOwner
    ) =
        readContextFor(inputStream, codec, problemsListener, integrityCheck).run {
            withIsolate(isolateOwner, codec) {
                runReadOperation {
                    read()
                }
            }
        }

    private
    inline fun <R> MutableIsolateContext.withIsolateMock(codec: Codec<Any?>, block: () -> R): R =
        withIsolate(IsolateOwners.OwnerGradle(mock()), codec) {
            block()
        }

    private
    fun writeContextFor(
        encoder: FlushableEncoder,
        codec: Codec<Any?>,
        problemHandler: ProblemsListener,
        integrityCheck: Boolean = false
    ) =
        DefaultWriteContext(
            codec = codec,
            encoder = encoder,
            classEncoder = DefaultClassEncoder(mock()),
            beanStateWriterLookup = DefaultBeanStateWriterLookup(ObjectOpener.agentless()),
            isIntegrityCheckEnabled = integrityCheck,
            logger = mock(),
            tracer = null,
            problemsListener = problemHandler
        )

    private
    fun readContextFor(
        inputStream: ByteArrayInputStream,
        codec: Codec<Any?>,
        problemsListener: ProblemsListener,
        integrityCheck: Boolean = false
    ) =
        DefaultReadContext(
            codec = codec,
            decoder = KryoBackedDecoder(inputStream),
            beanStateReaderLookup = beanStateReaderLookupForTesting(),
            isIntegrityCheckEnabled = integrityCheck,
            logger = mock(),
            problemsListener = problemsListener,
            classDecoder = DefaultClassDecoder(mock(), mock(), mock())
        )

    private fun loggingProblemsListener() = object : AbstractProblemsListener() {
        override fun onProblem(problem: PropertyProblem) {
            println(problem)
        }

        override fun onError(trace: PropertyTrace, name: String, error: Exception, message: StructuredMessageBuilder) {
            throw ConfigurationCacheError(StructuredMessage.build(message).render(), error)
        }

        override fun onExecutionTimeProblem(problem: PropertyProblem) {
            onProblem(problem)
        }
    }

    private
    fun userTypesCodec() = codecs().userTypesCodec()

    internal
    fun codecs(): ConfigurationCacheCodecs = DefaultConfigurationCacheCodecs(
        modelParameters(),
        directoryFileTreeFactory = mock(),
        fileCollectionFactory = mock(),
        artifactSetConverter = mock(),
        fileLookup = mock(),
        propertyFactory = mock(),
        filePropertyFactory = mock(),
        fileResolver = mock(),
        instantiator = mock(),
        instantiatorFactory = mock(),
        fileSystemOperations = mock(),
        inputFingerprinter = mock(),
        buildOperationRunner = mock(),
        buildOperationExecutor = mock(),
        classLoaderHierarchyHasher = mock(),
        isolatableFactory = mock(),
        managedFactoryRegistry = mock(),
        parameterScheme = mock(),
        actionScheme = mock(),
        attributesFactory = mock(),
        attributeDesugaring = mock(),
        attributeSchemaFactory = mock(),
        calculatedValueContainerFactory = mock(),
        patternSetFactory = mock(),
        fileOperations = mock(),
        fileFactory = mock(),
        buildStateRegistry = mock(),
        documentationRegistry = mock(),
        javaObjectSerializationCodec = JavaObjectSerializationCodec(ObjectOpener.agentless()),
        transformStepNodeFactory = mock(),
        problems = mock(),
        taskDependencyFactory = mock(),
        moduleIdentifierFactory = mock(),
        objectOpener = ObjectOpener.agentless(),
        startParameter = StartParameterInternal(),
        encodedBuildServices = EncodedBuildServices()
    )

    private
    fun modelParameters(): BuildModelParameters = mock {
        on { isConfigurationCacheParallelStore } doReturn false
        on { isConfigurationCacheParallelLoad } doReturn false
    }
}
