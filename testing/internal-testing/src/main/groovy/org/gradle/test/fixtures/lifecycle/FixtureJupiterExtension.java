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

import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionConfigurationException;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Runs {@link Fixture} fields of JUnit Jupiter tests, in declaration order with superclass fields first.
 * Instance fields wrap each test, including its {@code @BeforeEach} and {@code @AfterEach} methods; static fields wrap the test class.
 */
public class FixtureJupiterExtension implements BeforeAllCallback, AfterAllCallback, BeforeEachCallback, AfterEachCallback {
    private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace.create(FixtureJupiterExtension.class);

    @Override
    public void beforeAll(ExtensionContext context) throws Exception {
        Class<?> testClass = context.getRequiredTestClass();
        start(context, FixtureContext.forClass(testClass), fixtures(testClass, null));
    }

    @Override
    public void afterAll(ExtensionContext context) throws Exception {
        finish(context);
    }

    @Override
    public void beforeEach(ExtensionContext context) throws Exception {
        Class<?> testClass = context.getRequiredTestClass();
        FixtureContext fixtureContext = FixtureContext.forTest(testClass, context.getRequiredTestMethod().getName(), context.getRequiredTestMethod());
        start(context, fixtureContext, fixtures(testClass, context.getRequiredTestInstance()));
    }

    @Override
    public void afterEach(ExtensionContext context) throws Exception {
        finish(context);
    }

    private static void start(ExtensionContext context, FixtureContext fixtureContext, List<LifecycleFixture> fixtures) {
        ExtensionContext.Store store = context.getStore(NAMESPACE);
        if (fixtures.isEmpty() || store.get(context.getUniqueId()) != null) {
            return;
        }
        Started started = new Started(fixtureContext);
        store.put(context.getUniqueId(), started);
        for (LifecycleFixture fixture : fixtures) {
            try {
                fixture.before(fixtureContext);
            } catch (Throwable t) {
                throw FixtureJupiterExtension.<RuntimeException>sneakyThrow(t);
            }
            started.fixtures.add(fixture);
        }
    }

    private static void finish(ExtensionContext context) {
        Started started = context.getStore(NAMESPACE).remove(context.getUniqueId(), Started.class);
        if (started == null) {
            return;
        }
        Throwable failure = context.getExecutionException().orElse(null);
        Throwable result = FixtureRunner.after(started.context, started.fixtures, failure);
        if (result != null && result != failure) {
            throw FixtureJupiterExtension.<RuntimeException>sneakyThrow(result);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T sneakyThrow(Throwable t) throws T {
        throw (T) t;
    }

    /**
     * Static fixture fields when the instance is null, otherwise instance fixture fields.
     */
    private static List<LifecycleFixture> fixtures(Class<?> testClass, @Nullable Object instance) throws IllegalAccessException {
        List<Class<?>> hierarchy = new ArrayList<>();
        for (Class<?> c = testClass; c != null && c != Object.class; c = c.getSuperclass()) {
            hierarchy.add(c);
        }
        Collections.reverse(hierarchy);
        List<LifecycleFixture> fixtures = new ArrayList<>();
        for (Class<?> c : hierarchy) {
            for (Field field : c.getDeclaredFields()) {
                if (!field.isAnnotationPresent(Fixture.class) || Modifier.isStatic(field.getModifiers()) != (instance == null)) {
                    continue;
                }
                if (!LifecycleFixture.class.isAssignableFrom(field.getType())) {
                    throw new ExtensionConfigurationException("The declared type of @Fixture field '" + field.getName() + "' does not implement LifecycleFixture.");
                }
                field.setAccessible(true);
                Object value = field.get(instance);
                if (value == null) {
                    throw new ExtensionConfigurationException("@Fixture field '" + field.getName() + "' must be initialized.");
                }
                fixtures.add((LifecycleFixture) value);
            }
        }
        return fixtures;
    }

    private static final class Started {
        final FixtureContext context;
        final List<LifecycleFixture> fixtures = new ArrayList<>();

        Started(FixtureContext context) {
            this.context = context;
        }
    }
}
