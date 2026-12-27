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

package org.gradle.test.fixtures.lifecycle

class RecordingFixture implements LifecycleFixture {
    static final List<String> EVENTS = []

    final String name
    final boolean failBefore
    final boolean failAfter

    RecordingFixture() {
        this("default")
    }

    RecordingFixture(String name, boolean failBefore = false, boolean failAfter = false) {
        this.name = name
        this.failBefore = failBefore
        this.failAfter = failAfter
    }

    @Override
    void before(FixtureContext context) {
        def issue = context.getAnnotation(spock.lang.Issue)
        EVENTS << "before $name ${context.displayName}${issue ? " " + issue.value()[0] : ""}".toString()
        if (failBefore) {
            throw new IllegalStateException("$name failed")
        }
    }

    @Override
    void after(FixtureContext context, Throwable failure) {
        EVENTS << "after $name ${failure?.message}".toString()
        if (failAfter) {
            throw new IllegalStateException("$name after failed")
        }
    }
}
