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

package org.gradle.testing.testng

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.testing.retry.TestAttemptsFixture

/**
 * Test sources shared by the tests of retrying TestNG tests, which can be run by Gradle's TestNG support or by a JUnit Platform engine.
 */
abstract class AbstractTestNGTestRetryIntegrationTest extends AbstractIntegrationSpec implements TestAttemptsFixture {

    static final List<String> LIFECYCLES = ["BeforeTest", "BeforeClass", "BeforeMethod", "AfterMethod", "AfterClass", "AfterTest"]

    def setup() {
        buildFile << """
            plugins {
                id("java")
            }
            ${mavenCentralRepository()}
            test.retry.maxRetries = 1
        """
        writeAttemptsClass()
    }

    void lifecycleTests(String lifecycle, int passingAttempt) {
        file("src/test/java/acme/LifecycleTests.java") << """
            package acme;

            public class LifecycleTests {
                @org.testng.annotations.${lifecycle}
                public ${lifecycle.contains('Class') ? 'static ' : ''}void lifecycle() {
                    Attempts.failUntil("lifecycle", ${passingAttempt});
                }

                @org.testng.annotations.Test
                public void successTest() {
                    Attempts.record("successTest");
                }
            }
        """
    }

    void otherSuccessfulTests() {
        file("src/test/java/acme/OtherTests.java") << """
            package acme;

            public class OtherTests {
                @org.testng.annotations.Test
                public void otherTest() {
                    Attempts.record("otherTest");
                }
            }
        """
    }

    void parameterizedTests(String className = "ParameterTest", boolean isAbstract = false) {
        file("src/test/java/acme/${className}.java") << """
            package acme;

            import org.testng.annotations.*;

            public ${isAbstract ? 'abstract ' : ''}class ${className} {
                @DataProvider(name = "parameters")
                public Object[] createParameters() {
                    return new Object[]{0, 1};
                }

                @Test(dataProvider = "parameters")
                public void test(int number) {
                    Attempts.record("parameter-" + number);
                    if (number != 0) {
                        throw new RuntimeException("fail me!");
                    }
                }
            }
        """
    }

    void parameterizedTestsInSuperClass() {
        parameterizedTests("AbstractTest", true)
        file("src/test/java/acme/ParameterTest.java") << """
            package acme;

            public class ParameterTest extends AbstractTest {
                @org.testng.annotations.Test
                public void other() {
                }
            }
        """
    }

    void parameterizedTestsWithToString(String representation) {
        file("src/test/java/acme/ParameterTest.java") << """
            package acme;

            import org.testng.annotations.*;

            public class ParameterTest {
                public class Foo {
                    final int value;

                    public Foo(int value) {
                        this.value = value;
                    }

                    public String toString() {
                        return ${representation};
                    }
                }

                @DataProvider(name = "parameters")
                public Object[] createParameters() {
                    return new Object[]{new Foo(0), new Foo(1)};
                }

                @Test(dataProvider = "parameters")
                public void test(Foo foo) {
                    Attempts.record("parameter-" + foo.value);
                    if (foo.value != 0) {
                        throw new RuntimeException("fail me!");
                    }
                }
            }
        """
    }

    void inheritedTests() {
        file("src/test/java/acme/AbstractTest.java") << """
            package acme;

            public abstract class AbstractTest {
                @org.testng.annotations.Test
                public void parent() {
                    Attempts.failUntil("parent", 2);
                }
            }
        """
        file("src/test/java/acme/FlakyTests.java") << """
            package acme;

            public class FlakyTests extends AbstractTest {
                @org.testng.annotations.Test
                public void inherited() {
                    Attempts.record("inherited");
                }
            }
        """
    }

    void dependentTests() {
        file("src/test/java/acme/OrderedTests.java") << """
            package acme;

            import org.testng.annotations.*;

            public class OrderedTests {
                @Test(dependsOnMethods = {"childTest"})
                public void grandChildTest() {
                    Attempts.record("grandChildTest");
                }

                @Test(dependsOnMethods = {"parentTest"})
                public void childTest() {
                    Attempts.failUntil("childTest", 2);
                }

                @Test
                public void parentTest() {
                    Attempts.record("parentTest");
                }
            }
        """
    }

    void groupDependentTests() {
        file("src/test/java/acme/GroupedTests.java") << """
            package acme;

            import org.testng.annotations.*;

            public class GroupedTests {
                @Test(dependsOnGroups = {"child"})
                public void grandChildTest() {
                    Attempts.record("grandChildTest");
                }

                @Test(groups = {"child"}, dependsOnGroups = {"parent"})
                public void childTest() {
                    Attempts.failUntil("childTest", 2);
                }

                @Test(groups = {"parent"})
                public void parentTest() {
                    Attempts.record("parentTest");
                }

                @Test
                public void otherTest() {
                    Attempts.record("otherTest");
                }
            }
        """
    }

    void skippedOnRetryTests() {
        file("src/test/java/acme/SkippedOnRetryTests.java") << """
            package acme;

            public class SkippedOnRetryTests {
                @org.testng.annotations.Test
                public void skippedOnRetry() {
                    if (Attempts.record("skippedOnRetry") > 1) {
                        throw new org.testng.SkipException("Skip me");
                    }
                    throw new RuntimeException("fail me!");
                }
            }
        """
    }

    void classRetryAnnotation() {
        file("src/test/java/acme/ClassRetry.java") << """
            package acme;

            import java.lang.annotation.ElementType;
            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;
            import java.lang.annotation.Target;

            @Target(ElementType.TYPE)
            @Retention(RetentionPolicy.RUNTIME)
            public @interface ClassRetry {
            }
        """
    }

    void flakyTests(String annotation = "") {
        file("src/test/java/acme/FlakyTests.java") << """
            package acme;

            ${annotation}
            public class FlakyTests {
                @org.testng.annotations.Test
                public void a() {
                    Attempts.record("a");
                }

                @org.testng.annotations.Test
                public void b() {
                    Attempts.failUntil("b", 2);
                }
            }
        """
    }
}
