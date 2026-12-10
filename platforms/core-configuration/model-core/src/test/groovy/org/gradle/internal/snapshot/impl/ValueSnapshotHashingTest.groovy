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

package org.gradle.internal.snapshot.impl

import org.gradle.api.attributes.Attribute
import org.gradle.internal.hash.ClassLoaderHierarchyHasher
import org.gradle.internal.hash.HashCode
import org.gradle.internal.hash.Hashable
import org.gradle.internal.hash.Hashing
import org.gradle.internal.hash.TestHashCodes
import org.gradle.internal.state.ManagedFactoryRegistry
import org.gradle.util.TestUtil
import spock.lang.Specification

import java.nio.charset.StandardCharsets

class ValueSnapshotHashingTest extends Specification {
    def classLoaderHasher = Stub(ClassLoaderHierarchyHasher) {
        getClassLoaderHash(_) >> TestHashCodes.hashCodeFrom(123)
    }
    def snapshotter = new DefaultValueSnapshotter([], classLoaderHasher)
    def isolatableFactory = new DefaultIsolatableFactory(classLoaderHasher, Stub(ManagedFactoryRegistry))

    def "equal values have equal hashes (#value)"() {
        expect:
        snapshotter.snapshot(value) == snapshotter.snapshot(copy)
        hashOf(value) == hashOf(copy)

        where:
        value                              | copy
        "abc"                              | new String("abc")
        123                                | 123
        123 as short                       | 123 as short
        null                               | null
        [1, "a", null]                     | [1, "a", null]
        [1, "a"] as Set                    | [1, "a"] as Set
        [a: 1, b: [2]]                     | [a: 1, b: [2]]
        [1, 2] as int[]                    | [1, 2] as int[]
        [[1] as Set, "x"] as Object[]      | [[1] as Set, "x"] as Object[]
        Thread.State.RUNNABLE              | Thread.State.RUNNABLE
        new File("some/path")              | new File("some/path")
        TestHashCodes.hashCodeFrom(42)     | TestHashCodes.hashCodeFrom(42)
        Attribute.of("name", String)       | Attribute.of("name", String)
        [Float.NaN] as float[]             | [Float.intBitsToFloat(0x7fc00001)] as float[]
        [Double.NaN] as double[]           | [Double.longBitsToDouble(0x7ff8000000000001L)] as double[]
    }

    def "values with the same content but different types have different hashes (#value vs #other)"() {
        expect:
        snapshotter.snapshot(value) != snapshotter.snapshot(other)
        hashOf(value) != hashOf(other)

        where:
        value                 | other
        123                   | 123 as short
        123                   | 123L
        [123]                 | [123 as short]
        [123] as Set          | [123 as short] as Set
        [a: 123]              | [a: 123 as short]
        [[123]]               | [[123 as short]]
        "x"                   | new File("x")
        ["x"]                 | [new File("x")]
        null                  | 0
        [null]                | [0]
        [1] as int[]          | [0, 0, 0, 1] as byte[]
        [1] as Object[]       | [1]
        [1] as Set            | [1]
        false                 | 0
        "?"                   | "\uD800"
        ["?"]                 | ["\uD800"]
        new File("?")         | new File("\uD800")
        Attribute.of("?", String) | Attribute.of("\uD800", String)
        Attribute.of("a", String) | Attribute.of("a", Integer)
        [1.0f] as float[]     | [2.0f] as float[]
    }

    def "different strings have different hashes (#value vs #other)"() {
        expect:
        snapshotter.snapshot(value) != snapshotter.snapshot(other)
        hashOf(value) != hashOf(other)

        where:
        value                 | other
        "?"                   | "\uD800"
        "\uD880"              | "\u0600"
        "\uD800"              | "\uDC00"
        "\uD83D\uDE00"        | "\uD83D"
        "\uD83D\uDE00"        | "\uDE00"
        "a\uD800"             | "a?"
        "\u00E9"              | "e\u0301"
        "\uD800\uDC00"        | "\uDC00\uD800"
        "\uD880"              | utf16MarkerImitation("\uD880")
        "a\uD800"             | utf16MarkerImitation("a\uD800")
    }

    def "equal strings have equal hashes (#value)"() {
        def copy = new String(value.toCharArray())

        expect:
        !copy.is(value)
        hashOf(value) == hashOf(copy)

        where:
        value << ["abc", "\u00E9\u4E2D", "\uD83D\uDE00", "a\uD800b"]
    }

    def "string hash uses the UTF-8 bytes unless the string has an unpaired surrogate (#value)"() {
        def hasher = Hashing.newHasher()
        ValueSnapshotType.STRING.appendTo(hasher)
        hasher.putBytes(value.getBytes(StandardCharsets.UTF_8))

        expect:
        (hashOf(new StringValueSnapshot(value)) == hasher.hash()) == hashesUtf8

        where:
        value                          | hashesUtf8
        "abc"                          | true
        "\u00E9\u4E2D\uD83D\uDE00"     | true
        "a\uD800b"                     | false
    }

    def "hash of a set does not depend on its iteration order, like equality (#value vs #other)"() {
        expect:
        snapshotter.snapshot(value) == snapshotter.snapshot(other)
        hashOf(value) == hashOf(other)

        where:
        value                                       | other
        ["a", "b", "c"] as LinkedHashSet            | ["c", "b", "a"] as LinkedHashSet
        [1, "a", null] as LinkedHashSet             | [null, "a", 1] as LinkedHashSet
        [["a", "b"] as LinkedHashSet]               | [["b", "a"] as LinkedHashSet]
        [x: ["a", "b"] as LinkedHashSet]            | [x: ["b", "a"] as LinkedHashSet]
    }

    def "sets with different elements have different hashes (#value vs #other)"() {
        expect:
        snapshotter.snapshot(value) != snapshotter.snapshot(other)
        hashOf(value) != hashOf(other)

        where:
        value                                       | other
        ["a", "b"] as LinkedHashSet                 | ["a", "c"] as LinkedHashSet
        ["a", "b"] as LinkedHashSet                 | ["a"] as LinkedHashSet
        ["a", "b"] as LinkedHashSet                 | ["a", "b", "c"] as LinkedHashSet
        [] as LinkedHashSet                         | [null] as LinkedHashSet
        [["a"] as LinkedHashSet]                    | [["b"] as LinkedHashSet]
    }

    def "a set and a list with the same elements have different hashes (#value vs #other)"() {
        expect:
        snapshotter.snapshot(value) != snapshotter.snapshot(other)
        hashOf(value) != hashOf(other)

        where:
        value                                       | other
        ["a", "b"] as LinkedHashSet                 | ["a", "b"]
        [] as LinkedHashSet                         | []
        [["a", "b"] as LinkedHashSet]               | [["a", "b"]]
    }

    def "hash of a map depends on the order of its entries, like equality"() {
        def forward = [a: 1, b: 2]
        def backward = [b: 2, a: 1]

        expect:
        snapshotter.snapshot(forward) != snapshotter.snapshot(backward)
        hashOf(forward) != hashOf(backward)
    }

    interface FirstBean {
        String getProp1()

        void setProp1(String value)
    }

    interface SecondBean {
        String getProp1()

        void setProp1(String value)
    }

    def "managed values of different types with the same state have different hashes"() {
        def instantiator = TestUtil.instantiatorFactory().inject()
        def first = instantiator.newInstance(FirstBean)
        first.prop1 = "a"
        def sameAsFirst = instantiator.newInstance(FirstBean)
        sameAsFirst.prop1 = "a"
        def second = instantiator.newInstance(SecondBean)
        second.prop1 = "a"

        expect:
        snapshotter.snapshot(first) instanceof ManagedValueSnapshot
        snapshotter.snapshot(first) == snapshotter.snapshot(sameAsFirst)
        hashOf(first) == hashOf(sameAsFirst)
        snapshotter.snapshot(first) != snapshotter.snapshot(second)
        hashOf(first) != hashOf(second)
    }

    def "absent and present values of a snapshot have different hashes"() {
        expect:
        first != second
        hashOf(first) != hashOf(second)

        where:
        first                                                     | second
        new ImmutableManagedValueSnapshot("Type", null)           | new ImmutableManagedValueSnapshot("Type", "\u0000\u0000")
        new JavaSerializedValueSnapshot(null, [] as byte[])        | new JavaSerializedValueSnapshot(HashCode.fromBytes([0, 0, 0, 0] as byte[]), [] as byte[])
        new GradleSerializedValueSnapshot(null, [] as byte[])      | new GradleSerializedValueSnapshot(HashCode.fromBytes([0, 0, 0, 0] as byte[]), [] as byte[])
    }

    def "implementation snapshots that differ only in an unpaired surrogate have different hashes"() {
        expect:
        first != second
        hashOf(first) != hashOf(second)

        where:
        first                                    | second
        classImplementation("a\uD800")           | classImplementation("a?")
        lambda("a\uD800", "I", "C", "m", "()V")  | lambda("a?", "I", "C", "m", "()V")
        lambda("a", "I\uD800", "C", "m", "()V")  | lambda("a", "I?", "C", "m", "()V")
        lambda("a", "I", "C\uD800", "m", "()V")  | lambda("a", "I", "C?", "m", "()V")
        lambda("a", "I", "C", "m\uD800", "()V")  | lambda("a", "I", "C", "m?", "()V")
        lambda("a", "I", "C", "m", "()V\uD800")  | lambda("a", "I", "C", "m", "()V?")
    }

    static class SerializableBean implements Serializable {
        String prop
    }

    def "isolated value hashes like its snapshot (#type)"() {
        def isolated = isolatableFactory.isolate(value)

        expect:
        isolated.class == type
        hashOf(isolated) == hashOf(isolated.asSnapshot())
        hashOf(isolated) == hashOf(value)

        where:
        value                           | type
        managedBean("a")                | IsolatedManagedValue
        Thread.State.RUNNABLE           | IsolatedEnumValueSnapshot
        new SerializableBean(prop: "a") | IsolatedJavaSerializedValueSnapshot
    }

    // A string of (char) 0xFF followed by the UTF-16BE bytes of the value as chars, imitating the fallback frame
    private static String utf16MarkerImitation(String value) {
        def chars = [(char) 0xFF]
        value.chars.each { char c ->
            int codeUnit = c as int
            chars << (char) (codeUnit >> 8)
            chars << (char) (codeUnit & 0xFF)
        }
        new String(chars as char[])
    }

    private static FirstBean managedBean(String prop) {
        def bean = TestUtil.instantiatorFactory().inject().newInstance(FirstBean)
        bean.prop1 = prop
        bean
    }

    private static ClassImplementationSnapshot classImplementation(String classIdentifier) {
        new ClassImplementationSnapshot(classIdentifier, TestHashCodes.hashCodeFrom(1))
    }

    private static LambdaImplementationSnapshot lambda(String capturingClass, String functionalInterfaceClass, String implClass, String implMethodName, String implMethodSignature) {
        new LambdaImplementationSnapshot(capturingClass, TestHashCodes.hashCodeFrom(1), functionalInterfaceClass, implClass, implMethodName, implMethodSignature, 1)
    }

    private static HashCode hashOf(Hashable snapshot) {
        Hashing.hashHashable(snapshot)
    }

    private HashCode hashOf(Object value) {
        Hashing.hashHashable(snapshotter.snapshot(value))
    }
}
