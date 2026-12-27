/*
 * Copyright 2023 the original author or authors.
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

package org.gradle.test.precondition

import org.gradle.test.fixtures.lifecycle.FixtureContext
import org.gradle.test.fixtures.lifecycle.JUnit4CompatibleFixture
import org.opentest4j.TestAbortedException

class PreconditionVerifier implements JUnit4CompatibleFixture {
    @Override
    void before(FixtureContext context) {
        List<Class<? extends TestPrecondition>> preconditions = context.getAnnotation(Requires)?.value()?.toList() ?: []
        PredicatesFile.checkValidCombinations(preconditions, PredicatesFile.DEFAULT_ACCEPTED_COMBINATIONS)
        if (!TestPrecondition.allSatisfied(preconditions.toArray(new Class<? extends TestPrecondition>[0]))) {
            throw new TestAbortedException("Not all Requirements ${preconditions*.simpleName} are satisfied")
        }
    }
}
