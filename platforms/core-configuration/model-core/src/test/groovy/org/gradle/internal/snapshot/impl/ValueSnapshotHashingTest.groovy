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

import com.google.common.collect.ImmutableSet
import org.gradle.api.attributes.Attribute
import org.gradle.internal.hash.ClassLoaderHierarchyHasher
import org.gradle.internal.hash.HashCode
import org.gradle.internal.hash.Hashable
import org.gradle.internal.hash.Hashing
import org.gradle.internal.hash.TestHashCodes
import org.gradle.internal.state.ManagedFactoryRegistry
import org.gradle.util.TestUtil
import spock.lang.Specification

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
        Attribute.of("a", String) | Attribute.of("a", Integer)
        [1.0f] as float[]     | [2.0f] as float[]
    }

    def "unordered sets are equal and hash the same regardless of iteration order (#value vs #other)"() {
        expect:
        snapshotter.snapshot(value) == snapshotter.snapshot(other)
        hashOf(value) == hashOf(other)

        where:
        value                                       | other
        ImmutableSet.of("a", "b", "c")              | ImmutableSet.of("c", "b", "a")
        new HashSet(["a", "b", "c"])                | ImmutableSet.of("c", "b", "a")
        unmodifiable([1, "a", null])                | unmodifiable([null, "a", 1])
        [ImmutableSet.of("a", "b")]                 | [ImmutableSet.of("b", "a")]
        [x: ImmutableSet.of("a", "b")]              | [x: ImmutableSet.of("b", "a")]
    }

    def "ordered sets with a different iteration order are not equal and hash differently (#value vs #other)"() {
        expect:
        snapshotter.snapshot(value) != snapshotter.snapshot(other)
        hashOf(value) != hashOf(other)

        where:
        value                                       | other
        ["a", "b", "c"] as LinkedHashSet            | ["c", "b", "a"] as LinkedHashSet
        [1, "a", null] as LinkedHashSet             | [null, "a", 1] as LinkedHashSet
        [["a", "b"] as LinkedHashSet]               | [["b", "a"] as LinkedHashSet]
        [x: ["a", "b"] as LinkedHashSet]            | [x: ["b", "a"] as LinkedHashSet]
        new TreeSet(["a", "b", "c"])                | reverseTreeSet("a", "b", "c")
    }

    def "sets of the same kind with the same iteration order are equal and hash the same (#value vs #other)"() {
        expect:
        snapshotter.snapshot(value) == snapshotter.snapshot(other)
        hashOf(value) == hashOf(other)

        where:
        value                                       | other
        ["a", "b", "c"] as LinkedHashSet            | ["a", "b", "c"] as LinkedHashSet
        new TreeSet(["a", "b", "c"])                | new TreeSet(["c", "b", "a"])
        reverseTreeSet("a", "b", "c")               | ["c", "b", "a"] as LinkedHashSet
        ImmutableSet.of("a", "b", "c")              | ImmutableSet.of("a", "b", "c")
    }

    def "an ordered and an unordered set with the same elements are not equal and hash differently (#value vs #other)"() {
        expect:
        snapshotter.snapshot(value) != snapshotter.snapshot(other)
        hashOf(value) != hashOf(other)

        where:
        value                                       | other
        ["a", "b"] as LinkedHashSet                 | ImmutableSet.of("a", "b")
        new TreeSet(["a", "b"])                     | ImmutableSet.of("a", "b")
        [] as LinkedHashSet                         | ImmutableSet.of()
        [["a"] as LinkedHashSet]                    | [ImmutableSet.of("a")]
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
        ImmutableSet.of("a", "b")                   | ImmutableSet.of("a", "c")
        ImmutableSet.of("a", "b")                   | ImmutableSet.of("a")
        ImmutableSet.of("a", "b")                   | ImmutableSet.of("a", "b", "c")
        ImmutableSet.of()                           | unmodifiable([null])
        [ImmutableSet.of("a")]                      | [ImmutableSet.of("b")]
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
        ImmutableSet.of("a", "b")                   | ["a", "b"]
        ImmutableSet.of()                           | []
        [ImmutableSet.of("a", "b")]                 | [["a", "b"]]
    }

    private static Set<Object> unmodifiable(List<?> elements) {
        Collections.unmodifiableSet(new LinkedHashSet<Object>(elements))
    }

    private static TreeSet<String> reverseTreeSet(String... elements) {
        def set = new TreeSet<String>(Comparator.reverseOrder())
        set.addAll(elements)
        set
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
        ["b", "a"] as LinkedHashSet     | IsolatedSet
        new TreeSet(["b", "a"])         | IsolatedSet
        ImmutableSet.of("b", "a")       | IsolatedSet
    }

    private static FirstBean managedBean(String prop) {
        def bean = TestUtil.instantiatorFactory().inject().newInstance(FirstBean)
        bean.prop1 = prop
        bean
    }

    private static HashCode hashOf(Hashable snapshot) {
        Hashing.hashHashable(snapshot)
    }

    private HashCode hashOf(Object value) {
        Hashing.hashHashable(snapshotter.snapshot(value))
    }
}
