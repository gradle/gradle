/*
 * Copyright 2009 the original author or authors.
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
package org.gradle.api.internal.tasks.testing;

import org.apache.commons.lang3.StringUtils;
import org.gradle.api.internal.tasks.testing.filter.TestSelectionMatcher;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * A test definition which denotes a single test class.
 */
@NullMarked
public final class ClassTestDefinition implements TestDefinition {
    private final String testClassName;
    private final Set<String> includedTests;
    private final Set<String> uniqueIds;

    /**
     * Creates a definition that runs the tests of the class that the test filter of the test framework selects.
     */
    public ClassTestDefinition(String testClassName) {
        this(testClassName, Collections.<String>emptySet(), Collections.<String>emptySet());
    }

    /**
     * Creates a definition that runs some tests of the class, to run failed tests again.
     *
     * @param includedTests the test name patterns that select the tests to run, in addition to the test filter of the test framework. All tests when empty.
     * @param uniqueIds the unique identifiers for the test framework of the tests to run. When not empty, the test framework runs these tests,
     * or the tests that the patterns select when it cannot find one of them.
     */
    public ClassTestDefinition(String testClassName, Set<String> includedTests, Set<String> uniqueIds) {
        if (StringUtils.isEmpty(testClassName)) {
            throw new IllegalArgumentException("testClassName is empty!");
        }

        this.testClassName = testClassName;
        this.includedTests = Collections.unmodifiableSet(new LinkedHashSet<String>(includedTests));
        this.uniqueIds = Collections.unmodifiableSet(new LinkedHashSet<String>(uniqueIds));
    }

    /**
     * The test name patterns that select the tests of the class to run, in addition to the test filter of the test framework.
     * Empty when no further tests are filtered out.
     */
    public Set<String> getIncludedTests() {
        return includedTests;
    }

    /**
     * The unique identifiers for the test framework of the tests to run. Empty when the tests are not selected this way.
     */
    public Set<String> getUniqueIds() {
        return uniqueIds;
    }

    public String getTestClassName() {
        return testClassName;
    }

    @Override
    public String getDisplayName() {
        return "test class '" + testClassName + "'";
    }

    /**
     * {@inheritDoc}
     * @implNote Returns the name of the test class.
     */
    @Override
    public String getId() {
        return getTestClassName();
    }

    @Override
    public boolean matches(TestSelectionMatcher matcher) {
        return matcher.mayIncludeClass(getId());
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }

        ClassTestDefinition that = (ClassTestDefinition) o;

        return testClassName.equals(that.testClassName) && includedTests.equals(that.includedTests) && uniqueIds.equals(that.uniqueIds);
    }

    @Override
    public int hashCode() {
        return testClassName.hashCode();
    }

    @Override
    public String toString() {
        return "ClassTestDefinition(" + getId() + ')';
    }
}
