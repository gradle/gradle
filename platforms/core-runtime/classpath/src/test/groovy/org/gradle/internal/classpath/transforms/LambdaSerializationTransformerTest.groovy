/*
 * Copyright 2023 the original author or authors.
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

package org.gradle.internal.classpath.transforms

import org.gradle.internal.classpath.ClassWithActionAndSerializableLambda
import org.gradle.internal.classpath.ClassWithActionLambda
import org.gradle.internal.classpath.ClassWithCapturelessLambda
import org.gradle.internal.classpath.ClassWithMethodReferences
import org.gradle.internal.classpath.ClassWithObjectCapturingLambda
import org.gradle.internal.classpath.ClassWithSerializableLambda
import org.gradle.model.internal.asm.AsmConstants
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Type
import org.objectweb.asm.commons.CodeSizeEvaluator
import spock.lang.Specification

class LambdaSerializationTransformerTest extends Specification {
    def "restores unbound references to the same Object method through different interfaces"() {
        given:
        def refs = instrumentedMethodReferences()

        expect:
        roundTrip(refs.LIST_HASH).apply([]) == 1
        roundTrip(refs.SET_HASH).apply(Collections.emptySet()) == 0
    }

    def "restores bound references with the same signature and different captured receivers"() {
        given:
        def refs = instrumentedMethodReferences()

        expect:
        roundTrip(refs.BOUND_LIST_HASH).get() == 1
        roundTrip(refs.BOUND_SET_HASH).get() == 0
    }

    def "restores references to redeclared and inherited Object methods"() {
        given:
        def refs = instrumentedMethodReferences()

        expect:
        roundTrip(refs.STRING).apply("value") == "value"
        roundTrip(refs.LIST_STRING).apply([]) == "[]"
        roundTrip(refs.LIST_EQUALS).test([], [])
    }

    def "restores a reference to an ordinary interface method"() {
        expect:
        roundTrip(instrumentedMethodReferences().LIST_SIZE).apply(["a"]) == 1
    }

    def "distinguishes references to the same generic method by instantiated method type"() {
        given:
        def refs = instrumentedMethodReferences()

        expect:
        roundTrip(refs.REQUIRE_STRING).apply("value") == "value"
        roundTrip(refs.REQUIRE_INTEGER).apply(42) == 42
    }

    private Class<?> instrumentedMethodReferences() {
        def writer = new ClassWriter(ClassWriter.COMPUTE_MAXS)
        acceptClass(ClassWithMethodReferences, new LambdaSerializationTransformer(writer))
        return new GroovyClassLoader(getClass().classLoader).defineClass(ClassWithMethodReferences.name, writer.toByteArray())
    }

    private static Object roundTrip(Object reference) {
        def bytes = new ByteArrayOutputStream()
        bytes.withObjectOutputStream { it.writeObject(reference) }
        return new ByteArrayInputStream(bytes.toByteArray()).withObjectInputStream(reference.class.classLoader) { it.readObject() }
    }

    def "transformer estimates deserialization code size of #cl correctly"() {
        when:
        def classWriter = new ClassWriter(ClassWriter.COMPUTE_MAXS)

        LambdaSerializationTransformer transformer = acceptClass(cl, new LambdaSerializationTransformer(classWriter))

        def estimatedLambdaSize = lambdaArgs == null ? 0 : transformer.getEstimatedSingleLambdaHandlingCodeLength(lambdaArgs as Type[])
        def estimatedDeserializationMethodSize = (
            transformer.estimatedDeserializationPrologueLength
                + transformer.estimatedEpilogueLength
                + estimatedLambdaSize
        )

        then:
        // ASM has no API to figure out the exact method size, so we have to rely on estimations.
        estimatedDeserializationMethodSize == getMaxEvaluatedDeserializationMethodSize(classWriter.toByteArray())

        where:
        // null means no new branch, while [] represents one captureless lambda.
        // Classes with serializable lambdas fall back to javac's $deserializeLambda$ in the epilogue.
        cl                                   | lambdaArgs
        ClassWithActionLambda                | [Type.getType(int.class)]
        ClassWithActionAndSerializableLambda | [Type.getType(int.class)]
        ClassWithCapturelessLambda           | []
        ClassWithObjectCapturingLambda       | [Type.getType(String)]
        ClassWithSerializableLambda          | null
    }

    int getMaxEvaluatedDeserializationMethodSize(byte[] classData) {
        int maxMethodSize = 0;
        def deserializeLambdaSizeEvaluator = new ClassVisitor(AsmConstants.ASM_LEVEL) {
            @Override
            MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                if ('$deserializeLambda$' == name) {
                    return new CodeSizeEvaluator(super.visitMethod(access, name, descriptor, signature, exceptions)) {
                        @Override
                        void visitEnd() {
                            maxMethodSize = getMaxSize()
                            super.visitEnd()
                        }
                    }
                }
                return super.visitMethod(access, name, descriptor, signature, exceptions)
            }
        }

        acceptClass(classData, deserializeLambdaSizeEvaluator)

        return maxMethodSize
    }

    <T extends ClassVisitor> T acceptClass(Class cl, T visitor) {
        def fileName = cl.name.replace('.', '/') + ".class"
        byte[] classData = cl.classLoader.getResource(fileName).bytes
        acceptClass(classData, visitor)
        return visitor
    }

    <T extends ClassVisitor> T acceptClass(byte[] classData, T visitor) {
        new ClassReader(classData).accept(visitor, 0)
        return visitor
    }
}
