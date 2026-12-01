/*
 * Copyright 2010 the original author or authors.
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

package org.gradle.api.internal.tasks.testing.retry;

import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Failed tests of a round, by class name. An empty set of test names means "the whole class".
 */
final class TestNames {

    private final Map<String, Set<String>> map = new HashMap<>();

    void add(@Nullable String className, String testName) {
        map.computeIfAbsent(className == null ? "" : className, ignored -> new HashSet<>()).add(testName);
    }

    void addClass(String className) {
        map.put(className, Collections.emptySet());
    }

    void remove(String className, Predicate<? super String> predicate) {
        Set<String> testNames = map.get(className);
        if (testNames != null) {
            // for a whole-class entry (empty set) this drops the entry
            testNames.removeIf(predicate);
            if (testNames.isEmpty()) {
                map.remove(className);
            }
        }
    }

    boolean remove(String className, String testName) {
        Set<String> testNames = map.get(className);
        if (testNames == null) {
            return false;
        }
        if (!testNames.isEmpty() && testNames.remove(testName)) {
            if (testNames.isEmpty()) {
                map.remove(className);
            }
            return true;
        }
        return false;
    }

    Map<String, Set<String>> asMap() {
        return map;
    }

    boolean isEmpty() {
        return map.isEmpty();
    }

    int size() {
        return map.values().stream().mapToInt(s -> Math.max(s.size(), 1)).sum();
    }
}
