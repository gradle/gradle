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

package org.gradle.test.precondition

import org.gradle.test.fixtures.lifecycle.FixtureContext
import org.gradle.test.preconditions.FileSystemTestPreconditions
import org.opentest4j.TestAbortedException
import spock.lang.Specification

class PreconditionVerifierTest extends Specification {
    def verifier = new PreconditionVerifier()

    def "runs a test whose preconditions hold"() {
        when:
        verifier.before(contextFor(symlinks ? "symlinks" : "noSymlinks"))
        verifier.before(contextFor("unannotated"))

        then:
        noExceptionThrown()
    }

    def "aborts a test whose preconditions do not hold"() {
        when:
        verifier.before(contextFor(symlinks ? "noSymlinks" : "symlinks"))

        then:
        def e = thrown(TestAbortedException)
        e.message == "Not all Requirements [${symlinks ? "NoSymlinks" : "Symlinks"}] are satisfied"
    }

    private static boolean isSymlinks() {
        TestPrecondition.satisfied(FileSystemTestPreconditions.Symlinks)
    }

    private static FixtureContext contextFor(String method) {
        FixtureContext.forTest(Sample, method, Sample.getDeclaredMethod(method))
    }

    static class Sample {
        @Requires(FileSystemTestPreconditions.Symlinks)
        void symlinks() {}

        @Requires(FileSystemTestPreconditions.NoSymlinks)
        void noSymlinks() {}

        void unannotated() {}
    }
}
