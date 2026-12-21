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

import org.jspecify.annotations.Nullable;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;

/**
 * The test or test class a {@link LifecycleFixture} runs around.
 */
public final class FixtureContext {
    private final Class<?> testClass;
    private final @Nullable String methodName;
    private final @Nullable AnnotatedElement method;

    private FixtureContext(Class<?> testClass, @Nullable String methodName, @Nullable AnnotatedElement method) {
        this.testClass = testClass;
        this.methodName = methodName;
        this.method = method;
    }

    public static FixtureContext forClass(Class<?> testClass) {
        return new FixtureContext(testClass, null, null);
    }

    /**
     * @param methodName the name of the test, which for a Spock iteration is its display name
     */
    public static FixtureContext forTest(Class<?> testClass, String methodName, @Nullable AnnotatedElement method) {
        return new FixtureContext(testClass, methodName, method);
    }

    public Class<?> getTestClass() {
        return testClass;
    }

    /**
     * The class that declares the test method, which can be a superclass of the test class.
     */
    public Class<?> getDeclaringClass() {
        return method instanceof Method ? ((Method) method).getDeclaringClass() : testClass;
    }

    public String getClassName() {
        return testClass.getName();
    }

    /**
     * Null for a fixture around the whole test class.
     */
    public @Nullable String getMethodName() {
        return methodName;
    }

    public <A extends Annotation> @Nullable A getAnnotation(Class<A> type) {
        return method == null ? null : method.getAnnotation(type);
    }

    public String getDisplayName() {
        return methodName == null ? testClass.getName() : methodName + "(" + testClass.getName() + ")";
    }
}
