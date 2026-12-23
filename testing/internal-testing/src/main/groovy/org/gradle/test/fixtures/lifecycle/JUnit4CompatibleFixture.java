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

package org.gradle.test.fixtures.lifecycle;

import org.junit.AssumptionViolatedException;
import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;
import org.jspecify.annotations.Nullable;
import org.opentest4j.TestAbortedException;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.util.Collections;

/**
 * A lifecycle fixture that also works as a JUnit 4 rule, for tests that have not moved to {@link Fixture} yet.
 * Goes away with JUnit 4.
 */
public interface JUnit4CompatibleFixture extends LifecycleFixture, TestRule {
    @Override
    default Statement apply(Statement base, Description description) {
        FixtureContext context = description.getMethodName() == null
            ? FixtureContext.forClass(description.getTestClass())
            : FixtureContext.forTest(description.getTestClass(), description.getMethodName(), testMethod(description));
        return new Statement() {
            @Override
            public void evaluate() throws Throwable {
                try {
                    FixtureRunner.run(context, Collections.singletonList(JUnit4CompatibleFixture.this), base::evaluate);
                } catch (TestAbortedException e) {
                    // JUnit 4 reports a TestAbortedException as a failure, not a skip
                    throw new AssumptionViolatedException(e.getMessage(), e);
                }
            }
        };
    }

    static AnnotatedElement testMethod(Description description) {
        for (Class<?> type = description.getTestClass(); type != null; type = type.getSuperclass()) {
            try {
                return type.getDeclaredMethod(description.getMethodName());
            } catch (NoSuchMethodException e) {
                // look in the superclass
            }
        }
        return new DescriptionAnnotations(description);
    }

    final class DescriptionAnnotations implements AnnotatedElement {
        private final Description description;

        DescriptionAnnotations(Description description) {
            this.description = description;
        }

        @Override
        public <T extends Annotation> @Nullable T getAnnotation(Class<T> annotationClass) {
            return description.getAnnotation(annotationClass);
        }

        @Override
        public Annotation[] getAnnotations() {
            return description.getAnnotations().toArray(new Annotation[0]);
        }

        @Override
        public Annotation[] getDeclaredAnnotations() {
            return getAnnotations();
        }
    }
}
