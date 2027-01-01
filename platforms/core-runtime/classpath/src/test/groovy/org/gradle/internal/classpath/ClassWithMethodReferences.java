/*
 * Copyright 2026 Gradle and contributors.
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

package org.gradle.internal.classpath;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * References in the same class share a single lambda deserialization method.
 */
public class ClassWithMethodReferences {
    public static final Function<List<?>, Integer> LIST_HASH = List::hashCode;
    public static final Function<Set<?>, Integer> SET_HASH = Set::hashCode;
    public static final Supplier<Integer> BOUND_LIST_HASH = Collections.emptyList()::hashCode;
    public static final Supplier<Integer> BOUND_SET_HASH = Collections.emptySet()::hashCode;
    public static final Function<CharSequence, String> STRING = CharSequence::toString;
    public static final Function<List<?>, String> LIST_STRING = List::toString;
    public static final BiPredicate<List<?>, Object> LIST_EQUALS = List::equals;
    public static final Function<List<?>, Integer> LIST_SIZE = List::size;
    public static final Function<String, String> REQUIRE_STRING = Objects::requireNonNull;
    public static final Function<Integer, Integer> REQUIRE_INTEGER = Objects::requireNonNull;
}
