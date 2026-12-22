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

import org.spockframework.runtime.InvalidSpecException;
import org.spockframework.runtime.extension.ExtensionException;
import org.spockframework.runtime.extension.IGlobalExtension;
import org.spockframework.runtime.extension.IMethodInterceptor;
import org.spockframework.runtime.extension.IMethodInvocation;
import org.spockframework.runtime.model.FeatureInfo;
import org.spockframework.runtime.model.FieldInfo;
import org.spockframework.runtime.model.IterationInfo;
import org.spockframework.runtime.model.SpecInfo;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Runs {@link Fixture} fields of Spock specifications.
 * Instance fields wrap each iteration, including setup and cleanup; shared fields wrap the whole specification.
 * Also runs {@link AfterSetup} methods after the setup methods of each iteration.
 */
public class FixtureSpockExtension implements IGlobalExtension {
    @Override
    public void visitSpec(SpecInfo spec) {
        List<FieldInfo> perIteration = new ArrayList<>();
        List<FieldInfo> perSpec = new ArrayList<>();
        for (FieldInfo field : spec.getAllFields()) {
            if (!field.isAnnotationPresent(Fixture.class)) {
                continue;
            }
            if (!LifecycleFixture.class.isAssignableFrom(field.getType())) {
                throw new InvalidSpecException("The declared type of @Fixture field '%s' does not implement LifecycleFixture.").withArgs(field.getName());
            }
            (field.isShared() || field.isStatic() ? perSpec : perIteration).add(field);
        }
        if (!perSpec.isEmpty()) {
            spec.addInterceptor(new SpecInterceptor(spec, perSpec));
        }
        if (!perIteration.isEmpty()) {
            IterationInterceptor interceptor = new IterationInterceptor(spec, perIteration);
            for (FeatureInfo feature : spec.getAllFeatures()) {
                // Outermost, so fixtures are ready before any JUnit 4 rule that is not ported yet.
                feature.getIterationInterceptors().add(0, interceptor);
            }
        }
        List<Method> afterSetup = afterSetupMethods(spec.getBottomSpec().getReflection());
        if (!afterSetup.isEmpty()) {
            // The bottom spec's setup runs last, after those of its super specs.
            spec.getBottomSpec().addSetupInterceptor(invocation -> {
                invocation.proceed();
                for (Method method : afterSetup) {
                    try {
                        method.invoke(invocation.getInstance());
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                }
            });
        }
    }

    private static List<Method> afterSetupMethods(Class<?> type) {
        List<Class<?>> hierarchy = new ArrayList<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            hierarchy.add(0, c);
        }
        Set<String> seen = new HashSet<>();
        List<Method> result = new ArrayList<>();
        for (int i = hierarchy.size() - 1; i >= 0; i--) {
            List<Method> declared = new ArrayList<>();
            for (Method method : hierarchy.get(i).getDeclaredMethods()) {
                if (method.isAnnotationPresent(AfterSetup.class) && seen.add(method.getName())) {
                    if (method.getParameterCount() != 0) {
                        throw new InvalidSpecException("@AfterSetup method '%s' must not take parameters.").withArgs(method.getName());
                    }
                    method.setAccessible(true);
                    declared.add(method);
                }
            }
            declared.sort(Comparator.comparing(Method::getName));
            result.addAll(0, declared);
        }
        return result;
    }

    private static List<LifecycleFixture> instances(List<FieldInfo> fields, Object target) {
        List<LifecycleFixture> fixtures = new ArrayList<>(fields.size());
        for (FieldInfo field : fields) {
            Object value = field.readValue(target);
            if (value == null) {
                try {
                    value = field.getType().getDeclaredConstructor().newInstance();
                } catch (Exception e) {
                    throw new ExtensionException("Auto-instantiating @Fixture field '%s' failed. You may have to instantiate it manually.", e).withArgs(field.getName());
                }
                field.writeValue(target, value);
            }
            fixtures.add((LifecycleFixture) value);
        }
        return fixtures;
    }

    private static final class IterationInterceptor implements IMethodInterceptor {
        private final SpecInfo spec;
        private final List<FieldInfo> fields;

        IterationInterceptor(SpecInfo spec, List<FieldInfo> fields) {
            this.spec = spec;
            this.fields = fields;
        }

        @Override
        public void intercept(IMethodInvocation invocation) throws Throwable {
            IterationInfo iteration = invocation.getIteration();
            FixtureContext context = FixtureContext.forTest(
                spec.getReflection(),
                iteration.getDisplayName(),
                iteration.getFeature().getFeatureMethod().getReflection()
            );
            FixtureRunner.run(context, instances(fields, invocation.getInstance()), invocation::proceed);
        }
    }

    private static final class SpecInterceptor implements IMethodInterceptor {
        private final SpecInfo spec;
        private final List<FieldInfo> fields;

        SpecInterceptor(SpecInfo spec, List<FieldInfo> fields) {
            this.spec = spec;
            this.fields = fields;
        }

        @Override
        public void intercept(IMethodInvocation invocation) throws Throwable {
            FixtureContext context = FixtureContext.forClass(spec.getReflection());
            FixtureRunner.run(context, instances(fields, invocation.getSharedInstance()), invocation::proceed);
        }
    }
}
