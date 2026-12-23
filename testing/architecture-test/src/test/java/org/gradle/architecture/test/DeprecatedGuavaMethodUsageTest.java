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

package org.gradle.architecture.test;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import java.util.Comparator;
import java.util.Map;
import java.util.SortedMap;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Tests that Guava methods whose Javadoc says they should be treated as deprecated are not used.
 *
 * Other overloads of the collection factory methods have legitimate uses, so only specific signatures are banned.
 *
 * Note that some similar methods, such as {@code Sets.newConcurrentHashSet()}, are not deprecated.
 */
@AnalyzeClasses(packages = "org.gradle")
public class DeprecatedGuavaMethodUsageTest {
    @ArchTest
    public static final ArchRule guava_objects_methods_are_deprecated =
        noClasses()
            .should()
            .callMethod(com.google.common.base.Objects.class, "equal", Object.class, Object.class)
            .orShould()
            .callMethod(com.google.common.base.Objects.class, "hashCode", Object[].class)
            .because("These methods are deprecated in favor of java.util.Objects, see the notes on their Javadoc");

    @ArchTest
    public static final ArchRule guava_new_list_factories_are_deprecated =
        noClasses()
            .should()
            .callMethod(com.google.common.collect.Lists.class, "newArrayList")
            .orShould()
            // newArrayListWithExpectedSize is especially bad, as it allocates an array with the given size + 5.
            .callMethod(com.google.common.collect.Lists.class, "newArrayListWithExpectedSize", int.class)
            .orShould()
            // newArrayList(E...) is especially bad, as it allocates an array with the given size + 5.
            .callMethod(com.google.common.collect.Lists.class, "newArrayList", Object[].class)
            .orShould()
            .callMethod(com.google.common.collect.Lists.class, "newArrayListWithCapacity", int.class)
            .orShould()
            .callMethod(com.google.common.collect.Lists.class, "newCopyOnWriteArrayList")
            .orShould()
            .callMethod(com.google.common.collect.Lists.class, "newLinkedList")
            .because("These List creation factory methods are deprecated, see the notes on their Javadoc");

    @ArchTest
    public static final ArchRule guava_new_map_factories_are_deprecated =
        noClasses()
            .should()
            .callMethod(com.google.common.collect.Maps.class, "newConcurrentMap")
            .orShould()
            .callMethod(com.google.common.collect.Maps.class, "newHashMap")
            .orShould()
            .callMethod(com.google.common.collect.Maps.class, "newHashMap", Map.class)
            .orShould()
            .callMethod(com.google.common.collect.Maps.class, "newLinkedHashMap")
            .orShould()
            .callMethod(com.google.common.collect.Maps.class, "newLinkedHashMap", Map.class)
            .orShould()
            .callMethod(com.google.common.collect.Maps.class, "newIdentityHashMap")
            .orShould()
            .callMethod(com.google.common.collect.Maps.class, "newTreeMap")
            .orShould()
            .callMethod(com.google.common.collect.Maps.class, "newTreeMap", SortedMap.class)
            .orShould()
            .callMethod(com.google.common.collect.Maps.class, "newTreeMap", Comparator.class)
            .orShould()
            .callMethod(com.google.common.collect.Maps.class, "newEnumMap", Class.class)
            .orShould()
            .callMethod(com.google.common.collect.Maps.class, "newEnumMap", Map.class)
            .because("These Map creation factory methods are deprecated, see the notes on their Javadoc");

    @ArchTest
    public static final ArchRule guava_new_set_factories_are_deprecated =
        noClasses()
            .should()
            .callMethod(com.google.common.collect.Sets.class, "newCopyOnWriteArraySet")
            .orShould()
            .callMethod(com.google.common.collect.Sets.class, "newHashSet")
            .orShould()
            .callMethod(com.google.common.collect.Sets.class, "newLinkedHashSet")
            .orShould()
            .callMethod(com.google.common.collect.Sets.class, "newTreeSet")
            .orShould()
            .callMethod(com.google.common.collect.Sets.class, "newTreeSet", Iterable.class)
            .orShould()
            .callMethod(com.google.common.collect.Sets.class, "newTreeSet", Comparator.class)
            .because("These Set creation factory methods are deprecated, see the notes on their Javadoc");
}
