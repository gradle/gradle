/*
 * Copyright 2010 the original author or authors.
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

package org.gradle.testing.retry

import org.gradle.test.fixtures.file.TestFile

/**
 * Provides the tests of a build under test with a way to record how often they ran,
 * so that retries can be verified without depending on how a test framework reports its tests.
 */
trait TestAttemptsFixture {

    static final int NEVER_PASSES = Integer.MAX_VALUE

    abstract TestFile file(Object... path)

    void writeAttemptsClass() {
        file("src/test/java/acme/Attempts.java") << """
            package acme;

            import java.nio.file.Files;
            import java.nio.file.Path;
            import java.nio.file.Paths;
            import java.nio.file.StandardOpenOption;

            public class Attempts {
                /**
                 * Records an attempt and fails unless this is at least the given attempt.
                 */
                public static void failUntil(String id, int passingAttempt) {
                    if (record(id) < passingAttempt) {
                        throw new RuntimeException("fail me!");
                    }
                }

                /**
                 * Records an attempt and fails if this is the given attempt.
                 */
                public static void failOn(String id, int failingAttempt) {
                    if (record(id) == failingAttempt) {
                        throw new RuntimeException("fail me!");
                    }
                }

                /**
                 * Records an attempt and returns the number of attempts so far.
                 */
                public static long record(String id) {
                    try {
                        Files.write(file(id), "x".getBytes(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                        return count(id);
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }

                /**
                 * Returns the number of attempts so far, without recording one.
                 */
                public static long count(String id) {
                    try {
                        return Files.exists(file(id)) ? Files.size(file(id)) : 0;
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }

                private static Path file(String id) {
                    return Paths.get("attempts-" + id + ".txt");
                }
            }
        """
    }

    int attempts(String id) {
        def attempts = file("attempts-${id}.txt")
        attempts.exists() ? attempts.text.length() : 0
    }
}
