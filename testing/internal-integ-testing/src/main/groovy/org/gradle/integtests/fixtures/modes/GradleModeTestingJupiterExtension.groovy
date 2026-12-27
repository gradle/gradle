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

package org.gradle.integtests.fixtures.modes

import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler
import org.opentest4j.TestAbortedException

import java.lang.annotation.Annotation
import java.util.function.Function

import static org.gradle.integtests.fixtures.modes.GradleModeTesting.CONFIGURATION_CACHE
import static org.gradle.integtests.fixtures.modes.GradleModeTesting.ISOLATED_PROJECTS
import static org.gradle.integtests.fixtures.modes.GradleModeTesting.bottomSpecMatches
import static org.gradle.integtests.fixtures.modes.GradleModeTesting.iterationMatches
import static org.gradle.integtests.fixtures.modes.GradleModeTesting.unsupportedSkipReason

/**
 * Gradle mode testing for JUnit Jupiter tests: skips a test, or expects it to fail, like {@link GradleModeTestingExtension} does for Spock.
 */
class GradleModeTestingJupiterExtension implements BeforeEachCallback, TestExecutionExceptionHandler, AfterEachCallback {
    private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace.create(GradleModeTestingJupiterExtension)
    private static final String EXPECTED_FAILURE_MODE = "expectedFailureMode"
    private static final String FAILED = "failed"

    @Override
    void beforeEach(ExtensionContext context) {
        List<Check> checks = [
            check(context, CONFIGURATION_CACHE, ToBeFixedForConfigurationCache, { it.skipBecause() }),
            check(context, CONFIGURATION_CACHE, UnsupportedWithConfigurationCache, { unsupportedSkipReason(it.because()) }),
            check(context, ISOLATED_PROJECTS, ToBeFixedForIsolatedProjects, { it.skipBecause() }),
            check(context, ISOLATED_PROJECTS, UnsupportedWithIsolatedProjects, { unsupportedSkipReason(it.because()) }),
        ].findAll()
        String expectedFailureMode = null
        for (Check applicable : checks) {
            if (applicable.skipReason) {
                throw new TestAbortedException("Skipping for '${applicable.mode.displayName()}' mode: ${applicable.skipReason}")
            }
            expectedFailureMode = expectedFailureMode ?: applicable.mode.displayName()
        }
        if (expectedFailureMode != null) {
            context.getStore(NAMESPACE).put(EXPECTED_FAILURE_MODE, expectedFailureMode)
        }
    }

    @Override
    void handleTestExecutionException(ExtensionContext context, Throwable throwable) throws Throwable {
        def store = context.getStore(NAMESPACE)
        String mode = store.get(EXPECTED_FAILURE_MODE, String)
        if (mode == null || throwable instanceof TestAbortedException) {
            throw throwable
        }
        System.err.println("Failed with '$mode' mode as expected:")
        throwable.printStackTrace()
        store.put(FAILED, true)
    }

    @Override
    void afterEach(ExtensionContext context) {
        def store = context.getStore(NAMESPACE)
        String mode = store.get(EXPECTED_FAILURE_MODE, String)
        if (mode != null && !store.get(FAILED, Boolean) && !context.executionException.present) {
            throw new ToBeFixedUnexpectedSuccessException(mode)
        }
    }

    private static <A extends Annotation> Check check(ExtensionContext context, GradleModeTesting mode, Class<A> annotationType, Function<A, String> skipReason) {
        def annotation = context.requiredTestMethod.getAnnotation(annotationType) ?: context.requiredTestClass.getAnnotation(annotationType)
        if (annotation == null || !mode.active) {
            return null
        }
        boolean bottomSpec = bottomSpecMatches(annotation.bottomSpecs() as String[]) { context.requiredTestClass.name.endsWith(".$it") }
        boolean iteration = iterationMatches(annotation.iterationMatchers() as String[], context.requiredTestMethod.name)
        if (!bottomSpec || !iteration) {
            return null
        }
        return new Check(mode, skipReason.apply(annotation))
    }

    private static class Check {
        final GradleModeTesting mode
        final String skipReason

        Check(GradleModeTesting mode, String skipReason) {
            this.mode = mode
            this.skipReason = skipReason
        }
    }
}
