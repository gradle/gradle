/*
 * Copyright 2021 the original author or authors.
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

package org.gradle.testing.testsuites

import org.gradle.api.internal.tasks.testing.junit.JUnitTestFramework
import org.gradle.api.internal.tasks.testing.junitplatform.JUnitPlatformTestFramework
import org.gradle.api.internal.tasks.testing.testng.TestNGTestFramework
import org.gradle.api.testing.toolchains.internal.JUnit4TestToolchain
import org.gradle.api.testing.toolchains.internal.JUnitJupiterTestToolchain
import org.gradle.api.testing.toolchains.internal.KotlinTestTestToolchain
import org.gradle.api.testing.toolchains.internal.SpockTestToolchain
import org.gradle.api.testing.toolchains.internal.TestNGTestToolchain
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.JUnitXmlTestExecutionResult
import spock.lang.Issue
import org.gradle.integtests.fixtures.modes.UnsupportedWithIsolatedProjects

class TestSuitesIntegrationTest extends AbstractIntegrationSpec {
    def "new test suites adds appropriate test tasks"() {
        buildFile << """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            testing {
                suites {
                    eagerTest(JvmTestSuite)
                    register("registerTest", JvmTestSuite)
                }
            }
        """

        expect:
        succeeds("eagerTest")
        succeeds("registerTest")
    }

    def "built-in test suite does not have any testing framework set at the test suite level"() {
        buildFile << """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            tasks.test {
                doLast {
                    assert testFramework instanceof ${JUnitTestFramework.canonicalName}
                    assert classpath.empty
                }
            }
        """

        expect:
        succeeds("test")
    }

    def "configuring test framework on built-in test suite is honored in task and dependencies with JUnit"() {
        buildFile << """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            testing {
                suites {
                    test {
                        useJUnit()
                    }
                }
            }

            tasks.test {
                doLast {
                    assert testFramework instanceof ${JUnitTestFramework.canonicalName}
                    assert classpath.size() == 2
                    assert classpath.any { it.name == "junit-${JUnit4TestToolchain.DEFAULT_VERSION}.jar" }
                }
            }
        """

        expect:
        succeeds("test")
    }

    def "configuring test framework on built-in test suite is honored in task and dependencies with JUnit and explicit version"() {
        buildFile << """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            testing {
                suites {
                    test {
                        useJUnit("4.12")
                    }
                }
            }

            tasks.test {
                doLast {
                    assert testFramework instanceof ${JUnitTestFramework.canonicalName}
                    assert classpath.size() == 2
                    assert classpath.any { it.name == "junit-4.12.jar" }
                }
            }
        """

        expect:
        succeeds("test")
    }

    def "configuring test framework on built-in test suite using a Provider is honored in task and dependencies with JUnit and explicit version"() {
        buildFile << """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            Provider<String> junitVersion = project.provider(() -> '4.12')

            testing {
                suites {
                    test {
                        useJUnit(junitVersion)
                    }
                }
            }

            tasks.test {
                doLast {
                    assert testFramework instanceof ${JUnitTestFramework.canonicalName}
                    assert classpath.size() == 2
                    assert classpath.any { it.name == "junit-4.12.jar" }
                }
            }
        """

        expect:
        succeeds("test")
    }

    def "configuring test framework on built-in test suite is honored in task and dependencies with JUnit Jupiter"() {
        buildFile << """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            testing {
                suites {
                    test {
                        useJUnitJupiter()
                    }
                }
            }

            tasks.test {
                doLast {
                    assert test.testFramework instanceof ${JUnitPlatformTestFramework.canonicalName}
                    assert classpath.size() == 8
                    assert classpath.any { it.name =~ /junit-platform-launcher-.*.jar/ }
                    assert classpath.any { it.name == "junit-jupiter-${JUnitJupiterTestToolchain.DEFAULT_VERSION}.jar" }
                }
            }
        """

        expect:
        succeeds("test")
    }

    def "configuring test framework on built-in test suite is honored in task and dependencies with JUnit Jupiter with explicit version"() {
        buildFile << """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            testing {
                suites {
                    test {
                        useJUnitJupiter("5.7.2")
                    }
                }
            }

            tasks.test {
                doLast {
                    assert testFramework instanceof ${JUnitPlatformTestFramework.canonicalName}
                    assert classpath.size() == 9
                    assert classpath.any { it.name == "junit-jupiter-5.7.2.jar" }
                }
            }
        """

        expect:
        succeeds("test")
    }

    def "configuring test framework on built-in test suite using a Provider is honored in task and dependencies with JUnit Jupiter with explicit version"() {
        buildFile << """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            Provider<String> junitVersion = project.provider(() -> '5.7.2')

            testing {
                suites {
                    test {
                        useJUnitJupiter(junitVersion)
                    }
                }
            }

            tasks.test {
                doLast {
                    assert testFramework instanceof ${JUnitPlatformTestFramework.canonicalName}
                    assert classpath.size() == 9
                    assert classpath.any { it.name == "junit-jupiter-5.7.2.jar" }
                }
            }
        """

        expect:
        succeeds("test")
    }

    def "conventional test framework on custom test suite is JUnit Jupiter"() {
        buildFile << """
            plugins {
                id 'java'
            }
            ${mavenCentralRepository()}
            testing {
                suites {
                    integTest(JvmTestSuite)
                }
            }
            tasks.integTest {
                doLast {
                    assert testFramework instanceof ${JUnitPlatformTestFramework.canonicalName}
                    assert classpath.size() == 8
                    assert classpath.any { it.name =~ /junit-platform-launcher-.*.jar/ }
                    assert classpath.any { it.name == "junit-jupiter-${JUnitJupiterTestToolchain.DEFAULT_VERSION}.jar" }
                }
            }
        """

        expect:
        succeeds("integTest")
        succeeds("test")
    }

    def "configuring test framework on custom test suite is honored in task and dependencies with #testingFrameworkDeclaration"() {
        buildFile << """
            plugins {
                id 'java'
            }
            ${mavenCentralRepository()}
            testing {
                suites {
                    integTest(JvmTestSuite) {
                        ${testingFrameworkDeclaration}
                    }
                }
            }
            tasks.integTest {
                doLast {
                    assert testFramework instanceof ${testingFrameworkType.canonicalName}
                    assert classpath.any { it.name == "${testingFrameworkDep}" }
                }
            }
        """

        expect:
        succeeds("integTest")

        where: // When testing a custom version, this should be a different version that the default
        testingFrameworkDeclaration  | testingFrameworkType       | testingFrameworkDep
        'useJUnit()'                 | JUnitTestFramework         | "junit-${JUnit4TestToolchain.DEFAULT_VERSION}.jar"
        'useJUnit("4.12")'           | JUnitTestFramework         | "junit-4.12.jar"
        'useJUnitJupiter()'          | JUnitPlatformTestFramework | "junit-jupiter-${JUnitJupiterTestToolchain.DEFAULT_VERSION}.jar"
        'useJUnitJupiter("5.7.1")'   | JUnitPlatformTestFramework | "junit-jupiter-5.7.1.jar"
        'useSpock()'                 | JUnitPlatformTestFramework | "spock-core-${SpockTestToolchain.DEFAULT_VERSION}.jar"
        'useSpock("2.3-groovy-3.0")' | JUnitPlatformTestFramework | "spock-core-2.3-groovy-3.0.jar"
        'useSpock("2.3-groovy-4.0")' | JUnitPlatformTestFramework | "spock-core-2.3-groovy-4.0.jar"
        'useSpock("2.4-groovy-4.0")' | JUnitPlatformTestFramework | "spock-core-2.4-groovy-4.0.jar"
        'useKotlinTest()'            | JUnitPlatformTestFramework | "kotlin-test-junit5-${KotlinTestTestToolchain.DEFAULT_VERSION}.jar"
        'useKotlinTest("1.5.30")'    | JUnitPlatformTestFramework | "kotlin-test-junit5-1.5.30.jar"
        'useTestNG()'                | TestNGTestFramework        | "testng-${TestNGTestToolchain.DEFAULT_VERSION}.jar"
        'useTestNG("7.3.0")'         | TestNGTestFramework        | "testng-7.3.0.jar"
    }

    def "configuring test framework on custom test suite using a Provider is honored in task and dependencies with #testingFrameworkMethod version #testingFrameworkVersion"() {
        buildFile << """
            plugins {
                id 'java'
            }
            ${mavenCentralRepository()}
            Provider<String> frameworkVersion = project.provider(() -> '$testingFrameworkVersion')
            testing {
                suites {
                    integTest(JvmTestSuite) {
                        $testingFrameworkMethod(frameworkVersion)
                    }
                }
            }
            tasks.integTest {
                doLast {
                    assert testFramework instanceof ${testingFrameworkType.canonicalName}
                    assert classpath.any { it.name == "$testingFrameworkDep" }
                }
            }
        """

        expect:
        succeeds("integTest")

        where: // When testing a custom version, this should be a different version that the default
        testingFrameworkMethod       | testingFrameworkVersion      | testingFrameworkType       | testingFrameworkDep
        'useJUnit'                   | '4.12'                       | JUnitTestFramework         | "junit-4.12.jar"
        'useJUnitJupiter'            | '5.7.1'                      | JUnitPlatformTestFramework | "junit-jupiter-5.7.1.jar"
        'useSpock'                   | '2.2-groovy-3.0'             | JUnitPlatformTestFramework | "spock-core-2.2-groovy-3.0.jar"
        'useSpock'                   | '2.2-groovy-4.0'             | JUnitPlatformTestFramework | "spock-core-2.2-groovy-4.0.jar"
        'useKotlinTest'              | '1.5.30'                     | JUnitPlatformTestFramework | "kotlin-test-junit5-1.5.30.jar"
        'useTestNG'                  | '7.3.0'                      | TestNGTestFramework        | "testng-7.3.0.jar"
    }

    def "can override previously configured test framework on a test suite"() {
        buildFile << """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            testing {
                suites {
                    integTest(JvmTestSuite) {
                        useJUnit()
                        useJUnitJupiter()
                    }
                }
            }

            testing {
                suites {
                    integTest {
                        useJUnit()
                    }
                }
            }

            tasks.integTest {
                doLast {
                    assert testFramework instanceof ${JUnitTestFramework.canonicalName}
                    assert classpath.size() == 2
                    assert classpath.any { it.name == "junit-4.13.2.jar" }
                }
            }
        """

        expect:
        succeeds("integTest")
    }

    def "task configuration overrules test suite configuration"() {
        file('src/integTest/java/FooTest.java') << """
            import org.junit.Test;

            public class FooTest {
                @Test
                public void test() {
                    System.out.println("Hello from FooTest");
                }
            }
        """.stripIndent()

        buildFile << """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            testing {
                suites {
                    integTest(JvmTestSuite) {
                        // uses junit jupiter by default, but we'll change it to junit4 on the task
                        dependencies {
                            implementation 'junit:junit:4.13.2'
                        }
                        targets {
                            all {
                                testTask.configure {
                                    useJUnit()
                                    doFirst {
                                        assert testFramework instanceof ${JUnitTestFramework.canonicalName}
                                    }
                                }
                            }
                        }
                    }
                }
            }
        """

        expect:
        succeeds("integTest")

        and:
        result.assertTaskScheduled(":integTest")
    }

    def "task configuration overrules test suite configuration with test suite set test framework"() {
        file("src/integTest/java/FooTest.java") << """
            import org.junit.jupiter.api.Test;

            public class FooTest {
                @Test
                public void test() {
                    System.out.println("Hello from FooTest");
                }
            }
        """.stripIndent()

        buildFile << """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            testing {
                suites {
                    integTest(JvmTestSuite) {
                        // set it to junit in the suite, but then we'll change it to junit platform on the task
                        useJUnit()
                        dependencies {
                            implementation 'org.junit.jupiter:junit-jupiter:5.7.1'
                            runtimeOnly 'org.junit.platform:junit-platform-launcher'
                        }
                        targets {
                            all {
                                testTask.configure {
                                    useJUnitPlatform()
                                    doFirst {
                                        assert testFramework instanceof ${JUnitPlatformTestFramework.canonicalName}
                                    }
                                }
                            }
                        }
                    }
                }
            }
        """

        expect:
        succeeds("integTest")

        and:
        result.assertTaskScheduled(":integTest")
    }

    @Issue("https://github.com/gradle/gradle/issues/18622")
    def "by convention custom Test tasks have no classpath or test classes"() {
        buildFile << """
            tasks.withType(Test) {
                // realize all test tasks
            }
            tasks.register("mytest", Test)
            apply plugin: 'java'

            ${mavenCentralRepository()}

            testing {
                suites {
                    test {
                        useJUnit()
                    }
                }
            }
        """

        // Define some test classes in the convention test directory
        // Previously, Gradle would have used these for all Test tasks by default
        file('src/test/java/example/UnitTest.java') << '''
            package example;

            import org.junit.Assert;
            import org.junit.Test;

            public class UnitTest {
                @Test
                public void unitTest() {
                    Assert.assertTrue(true);
                }
            }
        '''

        when:
        succeeds("mytest")

        then:
        // No sources, so mytest is skipped
        result.assertTaskSkipped(":mytest")
    }

    @Issue("https://github.com/gradle/gradle/issues/18622")
    def "custom Test tasks still function if java plugin is never applied to create sourcesets"() {
        buildFile << """
            tasks.withType(Test) {
                // realize all test tasks
            }

            def customClassesDir = file('src/custom/java')
            tasks.register("mytest", Test) {
                // Must ensure a base dir is set here
                testClassesDirs = files(customClassesDir)
            }

            task assertNoTestClasses {
                inputs.files mytest.testClassesDirs

                doLast {
                    assert inputs.files.contains(customClassesDir)
                }
            }
        """

        expect:
        succeeds("mytest", "assertNoTestClasses")
    }

    def "multiple gets for toolchain on a test suite return same instance"() {
        given:
        buildFile << """
            plugins {
                id 'java'
            }

            def first = testing.suites.test.getTestToolchain()
            def second = testing.suites.test.getTestToolchain()

            tasks.register('assertSameFrameworkInstance') {
                doLast {
                    assert first.getOrNull() === second.getOrNull()
                }
            }""".stripIndent()

        expect:
        succeeds("assertSameFrameworkInstance")
    }

    def "the default test suite does NOT use JUnit 4 by default"() {
        given: "a build which uses the default test suite and doesn't specify a testing framework"
        file("build.gradle") << """
            plugins {
                id 'java-library'
            }

            ${mavenCentralRepository()}

            testing {
                suites {
                    test {
                        // Empty
                    }
                }
            }
        """

        and: "containing a test which uses JUnit 4"
        file("src/test/java/org/test/MyTest.java") << """
            package org.test;

            import org.junit.Test;
            import org.junit.Assert;

            public class MyTest {
                @Test
                public void testSomething() {
                    Assert.assertEquals(1, MyFixture.calculateSomething());
                }
            }
        """

        expect: "does NOT compile due to a missing dependency"
        fails("test")
        failure.assertHasErrorOutput("Compilation failed; see the compiler output below.")
        failure.assertHasErrorOutput("error: package org.junit does not exist")
    }

    def "eagerly iterating over dependency scope does not break automatic dependencies for test suite"() {
        buildFile << """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            testing {
                suites {
                    integTest(JvmTestSuite)
                }
            }

            // mimics behavior from https://github.com/JetBrains/kotlin/commit/4a172286217a1a7d4e7a7f0eb6a0bc53ebf56515
            configurations.integTestImplementation.dependencies.all { }

            testing {
                suites {
                    integTest {
                        useJUnit('4.12')
                    }
                }
            }

            tasks.integTest {
                doLast {
                    assert classpath.any { it.name == "junit-4.12.jar" }
                }
            }
        """

        expect:
        succeeds("integTest")
    }

    @Issue("https://github.com/gradle/gradle/issues/20846")
    def "when tests are NOT run they are NOT configured"() {
        given: "a build which will throw an exception upon configuring test tasks"
        file("build.gradle") << """
            plugins {
                id 'java-library'
            }

            ${mavenCentralRepository()}

            tasks.withType(Test).configureEach {
                throw new RuntimeException('Configuring tests failed')
            }
        """

        and: "containing a class to compile"
        file("src/main/java/org/test/App.java") << """
            public class App {
                public String getGreeting() {
                    return "Hello World!";
                }
            }
        """

        and: "containing a test"
        file("src/test/java/org/test/MyTest.java") << """
            package org.test;

            import org.junit.*;

            public class MyTest {
                @Test
                public void testSomething() {
                    App classUnderTest = new App();
                    Assert.assertNotNull(classUnderTest.getGreeting(), "app should have a greeting");
                }
            }
        """

        expect: "compilation does not configure tests"
        succeeds("compileJava")

        and: "running tests fails due to configuring tests"
        fails("test")
        failure.assertHasErrorOutput("Configuring tests failed")
    }

    @Issue("https://github.com/gradle/gradle/issues/20846")
    def "when tests are NOT run they are NOT configured - even when adding an implementation dep"() {
        given: "a build which will throw an exception upon configuring test tasks"
        file("build.gradle") << """
            plugins {
                id 'java-library'
            }

            ${mavenCentralRepository()}

            dependencies {
                implementation 'com.google.guava:guava:33.8.0-jre'
            }

            tasks.withType(Test).configureEach {
                throw new RuntimeException('Configuring tests failed')
            }
        """

        and: "containing a class to compile"
        file("src/main/java/org/test/App.java") << """
            public class App {
                public String getGreeting() {
                    return "Hello World!";
                }
            }
        """

        and: "containing a test"
        file("src/test/java/org/test/MyTest.java") << """
            package org.test;

            import org.junit.*;

            public class MyTest {
                @Test
                public void testSomething() {
                    App classUnderTest = new App();
                    Assert.assertNotNull(classUnderTest.getGreeting(), "app should have a greeting");
                }
            }
        """

        expect: "compilation does NOT configure tests"
        succeeds("compileJava")

        and: "running tests fails due to configuring tests"
        fails("test")
        failure.assertHasErrorOutput("Configuring tests failed")
    }

    @Issue("https://github.com/gradle/gradle/issues/20846")
    def "when tests are NOT run they are NOT configured - even when adding an implementation dep to the integration test suite"() {
        given: "a build which will throw an exception upon configuring test tasks"
        file("build.gradle") << """
            plugins {
                id 'java-library'
            }

            ${mavenCentralRepository()}

            tasks.withType(Test).configureEach {
                throw new RuntimeException('Configuring tests failed')
            }

            testing {
                suites {
                    integrationTest(JvmTestSuite) {
                        useJUnit()
                    }
                }
            }

            dependencies {
                integrationTestImplementation 'com.google.guava:guava:33.8.0-jre'
            }
        """

        and: "containing a class to compile"
        file("src/main/java/org/test/App.java") << """
            public class App {
                public String getGreeting() {
                    return "Hello World!";
                }
            }
        """

        and: "containing an integration test"
        file("src/integrationTest/java/org/test/MyTest.java") << """
            package org.test;

            import org.junit.*;

            public class MyTest {
                @Test
                public void testSomething() {
                    App classUnderTest = new App();
                    Assert.assertNotNull(classUnderTest.getGreeting(), "app should have a greeting");
                }
            }
        """

        expect: "compilation does NOT configure tests"
        succeeds("compileJava")

        and: "running integration tests fails due to configuring tests"
        fails("integrationTest")
        failure.assertHasErrorOutput("Configuring tests failed")
    }

    @Issue("https://github.com/gradle/gradle/issues/19065")
    def "test suites can add platforms using a #platformType with #format via coordinates"() {
        given: "a project defining a platform"
        file('platform/build.gradle') << """
            plugins {
                id 'java-platform'
            }

            group = "org.example.gradle"

            dependencies {
                constraints {
                    api 'org.assertj:assertj-core:3.22.0'
                }
            }
        """

        and: "an application project with a test suite using the platform"
        file('app/build.gradle') << """
            plugins {
                 id 'java'
            }

            ${mavenCentralRepository()}

            testing {
                suites {
                    test {
                        useJUnitJupiter()

                        dependencies {
                            implementation($expression)
                            implementation 'org.assertj:assertj-core'
                        }
                    }
                }
            }
        """
        file('app/src/test/java/org/example/app/ExampleTest.java') << """
            package org.example.app;

            import org.junit.jupiter.api.Test;
            import static org.assertj.core.api.Assertions.assertThat;

            public class ExampleTest {
                @Test public void testOK() {
                    assertThat(1 + 1).isEqualTo(2);
                }
            }
        """

        settingsFile << """
            dependencyResolutionManagement {
                includeBuild("platform")
            }

            rootProject.name = 'example-of-platform-in-test-suites'

            include("app")
        """

        expect: "should be able to reference the platform without failing"
        succeeds ':app:test'
        def unitTestResults = new JUnitXmlTestExecutionResult(testDirectory, 'app/build/test-results/test')
        unitTestResults.assertTestClassesExecuted('org.example.app.ExampleTest')

        where:
        format                              | platformType  | expression
        'single GAV string'                 | 'platform'            | "platform('org.example.gradle:platform')"
        'referencing project.dependencies'  | 'platform'            | "project.dependencies.platform('org.example.gradle:platform')"
        'single GAV string'                 | 'enforcedPlatform'    | "enforcedPlatform('org.example.gradle:platform')"
        'referencing project.dependencies'  | 'enforcedPlatform'    | "project.dependencies.enforcedPlatform('org.example.gradle:platform')"
    }

    @Issue("https://github.com/gradle/gradle/issues/19065")
    def "test suites can add project dependencies via coordinates"() {
        given: "a project used as a dependency"
        file('dep/build.gradle') << """
            plugins {
                id 'java-library'
            }

            group = "org.example.gradle"
        """
        file('dep/src/main/java/org/example/dep/Dep.java') << """
            package org.example.dep;
            public class Dep {}
        """

        and: "an application project with a test suite using a project dependency"
        file('app/build.gradle') << """
            plugins {
                 id 'java'
            }

            ${mavenCentralRepository()}

            testing {
                suites {
                    test {
                        useJUnitJupiter()

                        dependencies {
                            implementation('org.example.gradle:dep')
                        }
                    }
                }
            }
        """
        file('app/src/test/java/org/example/app/ExampleTest.java') << """
            package org.example.app;

            import org.junit.jupiter.api.Test;
            import org.example.dep.Dep;

            public class ExampleTest {
                @Test public void testOK() {
                    new Dep();
                }
            }
        """

        settingsFile << """
            dependencyResolutionManagement {
                includeBuild("dep")
            }

            rootProject.name = 'example-of-project-reference-in-test-suites'

            include("app")
        """

        expect: "should be able to reference the project without failing"
        succeeds ':app:test'
        def unitTestResults = new JUnitXmlTestExecutionResult(testDirectory, 'app/build/test-results/test')
        unitTestResults.assertTestClassesExecuted('org.example.app.ExampleTest')
    }

    @Issue("https://github.com/gradle/gradle/issues/19065")
    def "test suites can add self project dependency via coordinates"() {
        given: "an application project with a custom test suite with a dependency on the project"
        file('app/src/main/java/org/example/dep/Dep.java') << """
            package org.example.dep;
            public class Dep {}
        """
        file('app/build.gradle') << """
            plugins {
                 id 'java'
            }

            ${mavenCentralRepository()}

            group = "org.example.gradle"
            version = "1.0"

            testing {
                suites {
                    integrationTest(JvmTestSuite) {
                        useJUnitJupiter()

                        dependencies {
                            implementation('org.example.gradle:app:1.0')
                        }
                    }
                }
            }

            tasks.named('compileIntegrationTestJava') {
                dependsOn(tasks.named('jar'))
            }
        """
        file('app/src/integrationTest/java/org/example/app/ExampleTest.java') << """
            package org.example.app;

            import org.junit.jupiter.api.Test;
            import org.example.dep.Dep;

            public class ExampleTest {
                @Test public void testOK() {
                    new Dep();
                }
            }
        """

        settingsFile << """
            rootProject.name = 'example-of-project-reference-in-test-suites'

            include("app")
        """

        expect: "should be able to reference the project without failing"
        executer.expectDocumentedDeprecationWarning("Depending on the current project by its module coordinates has been deprecated. Starting with Gradle 10, this dependency will be resolved from repositories instead. To continue resolving to the current project, use a project dependency instead. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_9.html#module_identity_for_root_component")
        succeeds ':app:assemble', ':app:integrationTest'

        def unitTestResults = new JUnitXmlTestExecutionResult(testDirectory, 'app/build/test-results/integrationTest')
        unitTestResults.assertTestClassesExecuted('org.example.app.ExampleTest')
    }

    @Issue("https://github.com/gradle/gradle/issues/25604")
    def "test suite configurations can not be copied"() {
        buildFile << """
            plugins {
                id 'java-library'
            }

            ${mavenCentralRepository()}
            testing {
                suites {
                    test {
                        useJUnitJupiter()
                        dependencies {
                            implementation 'org.assertj:assertj-core:3.24.2'
                        }
                    }
                }
            }

            // alphabetical ordering seems to interfere here, if we used `s` instead of `t`, the check passes just fine
            def testImplHolder = configurations.create("uasdf")
            def testCopy = configurations.testImplementation.copy()
            testImplHolder.extendsFrom(testCopy)

            task assertCopyCanBeResolved {
                def resolved = testImplHolder
                doLast {
                    assert resolved.files.size() == 9
                }
            }
        """
        expect:
        fails("assertCopyCanBeResolved")
        failureDescriptionContains("A problem occurred evaluating root project '${buildFile.parentFile.name}'.")
        failureCauseContains("""Calling configuration method 'copy()' is not allowed for configuration 'testImplementation', which has permitted usage(s):
\tDeclarable - this configuration can have dependencies added to it
This method is only meant to be called on configurations which allow the (non-deprecated) usage(s): 'Resolvable'.""")
    }

    def "configuring different test suites with different framework versions is allowed"() {
        buildFile << """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            testing {
                suites {
                    test {
                        useJUnit("4.12")
                        targets.all {
                            testTask.configure {
                                doLast {
                                    assert testFramework instanceof ${JUnitTestFramework.canonicalName}
                                    assert classpath.size() == 2
                                    assert classpath.any { it.name == "junit-4.12.jar" }
                                }
                            }
                        }
                    }
                    anotherTest(JvmTestSuite) {
                        useJUnit("4.13")
                        targets.all {
                            testTask.configure {
                                doLast {
                                    assert testFramework instanceof ${JUnitTestFramework.canonicalName}
                                    assert classpath.size() == 2
                                    assert classpath.any { it.name == "junit-4.13.jar" }
                                }
                            }
                        }
                    }
                }
            }
        """

        expect:
        succeeds("test", "anotherTest")
    }

    @Issue("https://github.com/gradle/gradle/issues/36428")
    @UnsupportedWithIsolatedProjects(because = "Tests the reported regression for subprojects {} configuration in the root project, which Isolated Projects does not allow")
    def "cross-project dependency manipulation with allDependencies.configureEach does not break test suite creation"() {
        given: "a multi-project build with cross-project configuration accessing allDependencies"
        settingsFile << """
            include 'sub'
        """

        buildFile << """
            subprojects {
                configurations.configureEach {
                    allDependencies.configureEach {
                        // This is bad practice but should not cause a failure
                    }
                }
            }
        """

        file('sub/build.gradle') << """
            plugins {
                id 'java-library'
            }

            ${mavenCentralRepository()}
        """

        expect: "the build should succeed without errors about finalized properties"
        succeeds(":sub:dependencies")
    }
}
