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
package org.gradle.internal.resolve.caching

import org.gradle.api.attributes.Attribute
import org.gradle.api.internal.attributes.AttributesFactory
import org.gradle.api.internal.attributes.ImmutableAttributes
import org.gradle.internal.serialize.SerializerSpec
import org.gradle.test.fixtures.ExpectDeprecation
import org.gradle.util.AttributeTestUtil
import org.gradle.util.TestUtil

import java.util.concurrent.atomic.AtomicInteger

/**
 * Tests {@link DesugaringAttributeContainerSerializer} with {@code Number} subtypes other
 * than {@code Integer}. These are deprecated as attribute value types, and will be forbidden
 * in Gradle 10.
 */
class CustomNumberDesugaringSerializerTest extends SerializerSpec {
    private AttributesFactory attributesFactory = AttributeTestUtil.attributesFactory()
    private DesugaringAttributeContainerSerializer serializer = new DesugaringAttributeContainerSerializer(attributesFactory, TestUtil.objectInstantiator())

    @ExpectDeprecation("Using a Number type other than Integer as an attribute value type has been deprecated.")
    def "round-trips a custom Number reconstructed via a static valueOf(String) factory"() {
        given:
        def attribute = Attribute.of("test", WithValueOf)
        def container = attributesFactory.concat(ImmutableAttributes.EMPTY, attribute, new WithValueOf(7))

        when:
        ImmutableAttributes result = serialize(container, serializer) as ImmutableAttributes

        then:
        def resultAttribute = result.keySet().first()
        resultAttribute.type == WithValueOf
        def value = result.getAttribute(resultAttribute)
        value.class == WithValueOf
        value == new WithValueOf(7)
    }

    @ExpectDeprecation("Using a Number type other than Integer as an attribute value type has been deprecated.")
    def "round-trips a custom Number reconstructed via a (String) constructor"() {
        given:
        def attribute = Attribute.of("test", WithStringCtor)
        def container = attributesFactory.concat(ImmutableAttributes.EMPTY, attribute, new WithStringCtor("7"))

        when:
        ImmutableAttributes result = serialize(container, serializer) as ImmutableAttributes

        then:
        def resultAttribute = result.keySet().first()
        resultAttribute.type == WithStringCtor
        def value = result.getAttribute(resultAttribute)
        value.class == WithStringCtor
        value == new WithStringCtor("7")
    }

    @ExpectDeprecation("Using a Number type other than Integer as an attribute value type has been deprecated.")
    def "reads back a custom Number that has neither valueOf(String) nor a (String) constructor as a String"() {
        given:
        def attribute = Attribute.of("test", WithNeither)
        def container = attributesFactory.concat(ImmutableAttributes.EMPTY, attribute, new WithNeither(7))

        when:
        ImmutableAttributes result = serialize(container, serializer) as ImmutableAttributes

        then:
        result.keySet()*.type == [String]
        result.getAttribute(Attribute.of("test", String)) == "7"
    }

    @ExpectDeprecation("Using a Number type other than Integer as an attribute value type has been deprecated.")
    def "reads back a custom Number type not visible to the serializer's classloader as a String"() {
        given: "a Number subtype defined in a child classloader the serializer's classloader cannot see"
        def childLoader = new GroovyClassLoader(DesugaringAttributeContainerSerializer.classLoader)
        Class<?> hidden = childLoader.parseClass('''
            class HiddenNumber extends Number {
                final int v
                HiddenNumber(int v) { this.v = v }
                static HiddenNumber valueOf(String s) { new HiddenNumber(Integer.parseInt(s)) }
                int intValue() { v }
                long longValue() { (long) v }
                float floatValue() { (float) v }
                double doubleValue() { (double) v }
                String toString() { String.valueOf(v) }
                boolean equals(Object o) { o.getClass() == getClass() && o.v == v }
                int hashCode() { v }
            }
        ''')
        def value = hidden.getConstructor(int.class).newInstance(7)
        def attribute = Attribute.of("test", hidden)
        def container = attributesFactory.concat(ImmutableAttributes.EMPTY, attribute, value)

        when:
        ImmutableAttributes result = serialize(container, serializer) as ImmutableAttributes

        then:
        result.keySet()*.type == [String]
        result.getAttribute(Attribute.of("test", String)) == "7"
    }

    @ExpectDeprecation("Using a Number type other than Integer as an attribute value type has been deprecated.")
    def "round-trips a negative custom Number value"() {
        given:
        def attribute = Attribute.of("test", WithValueOf)
        def container = attributesFactory.concat(ImmutableAttributes.EMPTY, attribute, new WithValueOf(-42))

        when:
        ImmutableAttributes result = serialize(container, serializer) as ImmutableAttributes

        then:
        result.getAttribute(result.keySet().first()) == new WithValueOf(-42)
    }

    @ExpectDeprecation("Using a Number type other than Integer as an attribute value type has been deprecated.")
    def "ignores a valueOf(String) whose return type is not the number type and falls back to the (String) constructor"() {
        given:
        def attribute = Attribute.of("test", ValueOfWrongReturnType)
        def container = attributesFactory.concat(ImmutableAttributes.EMPTY, attribute, new ValueOfWrongReturnType("7"))

        when:
        ImmutableAttributes result = serialize(container, serializer) as ImmutableAttributes

        then: "the wrong-typed valueOf is rejected by the isAssignableFrom guard, so the (String) constructor is used"
        def value = result.getAttribute(result.keySet().first())
        value.class == ValueOfWrongReturnType
        value == new ValueOfWrongReturnType("7")
    }

    @ExpectDeprecation("Using a Number type other than Integer as an attribute value type has been deprecated.")
    def "reads back a custom Number whose valueOf(String) throws as a String"() {
        given:
        def attribute = Attribute.of("test", ThrowingValueOf)
        def container = attributesFactory.concat(ImmutableAttributes.EMPTY, attribute, new ThrowingValueOf(7))

        when:
        ImmutableAttributes result = serialize(container, serializer) as ImmutableAttributes

        then:
        result.keySet()*.type == [String]
        result.getAttribute(Attribute.of("test", String)) == "7"
    }

    @ExpectDeprecation("Using a Number type other than Integer as an attribute value type has been deprecated.")
    def "reads back a JDK Number subtype (AtomicInteger) that lacks valueOf(String) and a (String) constructor as a String"() {
        given: "AtomicInteger is a Number subtype visible to the core classloader, but has no valueOf(String) and no (String) constructor"
        def attribute = Attribute.of("test", AtomicInteger)
        def container = attributesFactory.concat(ImmutableAttributes.EMPTY, attribute, new AtomicInteger(7))

        when:
        ImmutableAttributes result = serialize(container, serializer) as ImmutableAttributes

        then:
        result.keySet()*.type == [String]
        result.getAttribute(Attribute.of("test", String)) == "7"
    }

    static class WithValueOf extends Number implements Serializable {
        final int v
        WithValueOf(int v) { this.v = v }
        static WithValueOf valueOf(String s) { new WithValueOf(Integer.parseInt(s)) }
        int intValue() { v }
        long longValue() { (long) v }
        float floatValue() { (float) v }
        double doubleValue() { (double) v }
        String toString() { String.valueOf(v) }
        boolean equals(Object o) { o instanceof WithValueOf && ((WithValueOf) o).v == v }
        int hashCode() { v }
    }

    static class WithStringCtor extends Number implements Serializable {
        final int v
        WithStringCtor(String s) { this.v = Integer.parseInt(s) }
        int intValue() { v }
        long longValue() { (long) v }
        float floatValue() { (float) v }
        double doubleValue() { (double) v }
        String toString() { String.valueOf(v) }
        boolean equals(Object o) { o instanceof WithStringCtor && ((WithStringCtor) o).v == v }
        int hashCode() { v }
    }

    static class WithNeither extends Number implements Serializable {
        final int v
        WithNeither(int v) { this.v = v }
        int intValue() { v }
        long longValue() { (long) v }
        float floatValue() { (float) v }
        double doubleValue() { (double) v }
        String toString() { String.valueOf(v) }
        boolean equals(Object o) { o instanceof WithNeither && ((WithNeither) o).v == v }
        int hashCode() { v }
    }

    static class ValueOfWrongReturnType extends Number implements Serializable {
        final int v
        ValueOfWrongReturnType(String s) { this.v = Integer.parseInt(s) }
        // Wrong return type (not assignable to ValueOfWrongReturnType): must be rejected by parseNumber.
        static String valueOf(String s) { "ignored" }
        int intValue() { v }
        long longValue() { (long) v }
        float floatValue() { (float) v }
        double doubleValue() { (double) v }
        String toString() { String.valueOf(v) }
        boolean equals(Object o) { o instanceof ValueOfWrongReturnType && ((ValueOfWrongReturnType) o).v == v }
        int hashCode() { v }
    }

    static class ThrowingValueOf extends Number implements Serializable {
        final int v
        ThrowingValueOf(int v) { this.v = v }
        static ThrowingValueOf valueOf(String s) { throw new IllegalArgumentException("boom: " + s) }
        int intValue() { v }
        long longValue() { (long) v }
        float floatValue() { (float) v }
        double doubleValue() { (double) v }
        String toString() { String.valueOf(v) }
        boolean equals(Object o) { o instanceof ThrowingValueOf && ((ThrowingValueOf) o).v == v }
        int hashCode() { v }
    }
}
