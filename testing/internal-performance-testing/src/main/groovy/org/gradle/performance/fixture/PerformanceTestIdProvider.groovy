/*
 * Copyright 2017 the original author or authors.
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

package org.gradle.performance.fixture

import org.gradle.test.fixtures.lifecycle.FixtureContext
import org.gradle.test.fixtures.lifecycle.JUnit4CompatibleFixture

class PerformanceTestIdProvider implements JUnit4CompatibleFixture {

    private PerformanceTestRunner testSpec
    private String methodName
    private String className

    PerformanceTestIdProvider() {}

    @Override
    void before(FixtureContext context) {
        methodName = context.methodName
        className = context.testClass.name
        updateId()
    }

    void setTestSpec(PerformanceTestRunner testSpec) {
        this.testSpec = testSpec
        updateId()
    }

    def updateId() {
        if (methodName != null && testSpec != null) {
            if (testSpec.testId == null) {
                testSpec.testId = methodName
            }

            if (testSpec.testClassName == null) {
                testSpec.testClassName = className
            }
        }
    }
}
