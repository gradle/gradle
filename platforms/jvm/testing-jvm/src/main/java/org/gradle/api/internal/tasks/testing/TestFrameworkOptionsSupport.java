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

package org.gradle.api.internal.tasks.testing;

import org.gradle.api.tasks.testing.TestFrameworkOptions;
import org.gradle.api.tasks.testing.TestParameters;
import org.gradle.api.tasks.testing.junit.JUnitOptions;
import org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions;
import org.gradle.api.tasks.testing.testng.TestNGOptions;
import org.gradle.api.tasks.testing.testng.TestNGOptionsParameters;
import org.gradle.internal.UncheckedException;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Links the eager options of a test framework to the parameters object of the task.
 */
@NullMarked
public final class TestFrameworkOptionsSupport {

    private TestFrameworkOptionsSupport() {
    }

    public static void applyDefaults(TestNGOptionsParameters parameters) {
        parameters.getConfigFailurePolicy().convention(TestNGOptions.DEFAULT_CONFIG_FAILURE_POLICY);
        parameters.getThreadCount().convention(-1);
        parameters.getSuiteThreadPoolSize().convention(1);
        parameters.getUseDefaultListeners().convention(false);
        parameters.getSuiteName().convention("Gradle suite");
        parameters.getTestName().convention("Gradle test");
        parameters.getPreserveOrder().convention(false);
        parameters.getGroupByInstances().convention(false);
    }

    /**
     * Attaches the options of the framework to their parameters object in {@code parameters}, and returns the framework.
     * A framework whose options are not one of Gradle's option types is left alone.
     */
    public static <T extends TestFramework> T attach(T framework, TestParameters parameters) {
        TestFrameworkOptions options = framework.getOptions();
        if (options instanceof JUnitPlatformOptions) {
            attach(JUnitPlatformOptions.class, options, parameters.getOptions().getJunitPlatform());
        } else if (options instanceof JUnitOptions) {
            attach(JUnitOptions.class, options, parameters.getOptions().getJunit());
        } else if (options instanceof TestNGOptions) {
            attach(TestNGOptions.class, options, parameters.getOptions().getTestNG());
        }
        return framework;
    }

    // The option classes are in other packages and must not get a public member for this, so their private attach method is called reflectively
    private static void attach(Class<?> optionsType, Object options, Object target) {
        Method attach = attachMethod(optionsType);
        try {
            attach.invoke(options, target);
        } catch (InvocationTargetException e) {
            throw UncheckedException.throwAsUncheckedException(e.getCause());
        } catch (IllegalAccessException e) {
            throw UncheckedException.throwAsUncheckedException(e);
        }
    }

    private static Method attachMethod(Class<?> optionsType) {
        @Nullable Method found = null;
        for (Method method : optionsType.getDeclaredMethods()) {
            if (method.getName().equals("attach") && method.getParameterCount() == 1) {
                found = method;
            }
        }
        if (found == null) {
            throw new IllegalStateException(optionsType.getName() + " has no attach method.");
        }
        found.setAccessible(true);
        return found;
    }
}
