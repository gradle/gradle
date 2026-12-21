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

package org.gradle.internal.serialize

import org.gradle.api.internal.tasks.testing.report.VerifiesGenericTestReportResults
import org.gradle.api.tasks.testing.TestResult
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.tooling.GradleConnectionException
import spock.lang.Issue

import static org.gradle.util.Matchers.containsText
import static org.hamcrest.CoreMatchers.containsString

class ExceptionPlaceholderIntegrationTest extends AbstractIntegrationSpec implements VerifiesGenericTestReportResults {
    @Issue("https://github.com/gradle/gradle/issues/1618")
    def "internal exception should not be thrown"() {
        given:
        buildFile << """
            apply plugin: 'java'

            ${mavenCentralRepository()}

            dependencies {
                testImplementation 'junit:junit:4.13.2'
                testImplementation 'org.mockito:mockito-core:2.3.7'
            }
        """

        file('src/test/java/example/Issue1618Test.java') << '''
            package example;

            import org.junit.Test;

            import static org.mockito.Mockito.doThrow;
            import static org.mockito.Mockito.mock;

            public class Issue1618Test {

                public static class Bugger {
                    public void run() {
                    }
                }

                @Test
                public void thisTestShouldBeMarkedAsFailed() {
                    RuntimeException mockedException = mock(RuntimeException.class);
                    Bugger bugger = mock(Bugger.class);
                    doThrow(mockedException).when(bugger).run();
                    bugger.run();
                }
            }
        '''

        when:
        fails 'test'

        then:
        outputContains "Issue1618Test > thisTestShouldBeMarkedAsFailed FAILED"
    }

    @Issue("https://github.com/gradle/gradle/issues/9487")
    def "best effort to capture multi-cause exceptions"() {
        given:
        buildFile << """
            apply plugin: 'java-library'

            ${mavenCentralRepository()}

            dependencies {
                testImplementation 'junit:junit:4.13.2'
                testImplementation 'org.opentest4j:opentest4j:1.2.0'
            }
        """

        file('src/test/java/example/Issue9487Test.java') << '''
            package example;

            import org.junit.Test;
            import org.opentest4j.MultipleFailuresError;
            import java.util.List;
            import java.util.ArrayList;

            public class Issue9487Test {

                @Test
                public void allCausesShouldBeCaptured() {
                    List<Throwable> errors = new ArrayList<Throwable>();
                    errors.add(new AssertionError("error 1"));
                    errors.add(new RuntimeException("error 2"));
                    throw new MultipleFailuresError("oh noes", errors);
                }
            }
        '''

        when:
        fails "test"

        then:
        def testResult = resultsFor()
        testResult.assertAtLeastTestPathsExecuted("example.Issue9487Test")
        testResult.testPath("example.Issue9487Test", "allCausesShouldBeCaptured").onlyRoot()
            .assertHasResult(TestResult.ResultType.FAILURE)
            .assertFailureMessages(containsText("oh noes (2 failures)"))
            .assertFailureMessages(containsText("java.lang.AssertionError: error 1"))
            .assertFailureMessages(containsText("java.lang.RuntimeException: error 2"))
    }

    @Issue("https://github.com/gradle/gradle/issues/9487")
    def "best effort to capture multi-cause exceptions using adhoc exception type (methodName=#methodName)"() {
        given:
        buildFile << """
            apply plugin: 'java-library'

            ${mavenCentralRepository()}

            dependencies {
                testImplementation 'junit:junit:4.13.2'
            }
        """

        file("src/test/java/example/AdhocError.java") << """
            package example;

            import java.util.List;

            public class AdhocError extends AssertionError {
                private final List<Throwable> causes;

                public AdhocError(List<Throwable> errors) {
                   this.causes = errors;
                }

                public List<Throwable> $methodName() {
                    return causes;
                }
            }
            """

        file('src/test/java/example/Issue9487Test.java') << '''
            package example;

            import org.junit.Test;
            import java.util.List;
            import java.util.ArrayList;

            public class Issue9487Test {

                @Test
                public void allCausesShouldBeCaptured() {
                    List<Throwable> errors = new ArrayList<Throwable>();
                    errors.add(new AssertionError("error 1"));
                    errors.add(new RuntimeException("error 2"));
                    throw new AdhocError(errors);
                }
            }


        '''

        when:
        fails "test"

        then:
        def testResult = resultsFor()
        testResult.assertAtLeastTestPathsExecuted("example.Issue9487Test")
        testResult.testPath("example.Issue9487Test", "allCausesShouldBeCaptured").onlyRoot()
            .assertHasResult(TestResult.ResultType.FAILURE)
            .assertFailureMessages(containsText("example.AdhocError"))
            .assertFailureMessages(containsText("Cause 1: java.lang.AssertionError: error 1"))
            .assertFailureMessages(containsText("Cause 2: java.lang.RuntimeException: error 2"))

        where:
        methodName << [
            'getFailures',
            'getCauses'
        ]
    }

    @Issue("https://github.com/gradle/gradle/issues/34280")
    def "preserves build failure when an exception method signature cannot be resolved"() {
        given:
        jarWithClasses(file('buildSrc/libs/optional.jar'), 'repro/MissingSignatureType': '''
            package repro;

            public final class MissingSignatureType {
            }
        ''')
        file('buildSrc/build.gradle') << '''
            plugins { id 'java' }
            dependencies { compileOnly files('libs/optional.jar') }
        '''
        file('buildSrc/src/main/java/repro/BrokenException.java') << '''
            package repro;

            public final class BrokenException extends RuntimeException {
                public BrokenException(String message) {
                    super(message);
                }

                public MissingSignatureType methodWithMissingReturnType() {
                    return null;
                }
            }
        '''
        file('buildSrc/src/main/java/repro/FailingTask.java') << '''
            package repro;

            import org.gradle.api.DefaultTask;
            import org.gradle.api.tasks.TaskAction;

            public abstract class FailingTask extends DefaultTask {
                @TaskAction
                public void fail() {
                    throw new BrokenException("Intentional task failure");
                }
            }
        '''
        buildFile << '''
            tasks.register('reproduce', repro.FailingTask)
        '''

        when:
        fails 'reproduce'

        then:
        failure.assertHasFailures(1)
        failure.assertHasFailure("Execution failed for task ':reproduce' (registered in build file 'build.gradle').") {
            it.assertHasCauses(1)
            it.assertHasCause('Intentional task failure')
        }
        // Without the fix, serializing the failure for the client adds a second failure and breaks the daemon connection
        failure.assertNotOutput('MissingSignatureType')
        failure.assertNotOutput('Could not receive a message from the daemon')
    }

    @Issue("https://github.com/gradle/gradle/issues/34280")
    def "preserves build failure from a #isolationMode worker with an exception method signature dependency"() {
        given:
        jarWithClasses(file('libs/worker-exception.jar'),
            'repro/MissingSignatureType': '''
                package repro;

                public final class MissingSignatureType {
                }
            ''',
            'repro/BrokenException': '''
                package repro;

                public final class BrokenException extends RuntimeException {
                    public BrokenException(String message) {
                        super(message);
                    }

                    public MissingSignatureType methodWithMissingReturnType() {
                        return null;
                    }
                }
            '''
        )
        file('buildSrc/build.gradle') << '''
            plugins { id 'java' }
            dependencies { compileOnly files('../libs/worker-exception.jar') }
        '''
        file('buildSrc/src/main/java/repro/FailingWork.java') << '''
            package repro;

            import org.gradle.workers.WorkAction;
            import org.gradle.workers.WorkParameters;

            public abstract class FailingWork implements WorkAction<WorkParameters.None> {
                @Override
                public void execute() {
                    throw new BrokenException("Intentional worker failure");
                }
            }
        '''
        buildFile << """
            import org.gradle.workers.WorkerExecutor

            abstract class FailingWorkerTask extends DefaultTask {
                @Classpath
                abstract ConfigurableFileCollection getWorkerClasspath()

                @Inject
                abstract WorkerExecutor getWorkerExecutor()

                @TaskAction
                void fail() {
                    workerExecutor.${isolationMode} { spec ->
                        spec.classpath.from(workerClasspath)
                    }.submit(repro.FailingWork) {}
                }
            }

            tasks.register('reproduce', FailingWorkerTask) {
                workerClasspath.from(files('libs/worker-exception.jar'))
            }
        """

        when:
        fails 'reproduce'

        then:
        failure.assertHasFailures(1)
        failure.assertHasFailure("Execution failed for task ':reproduce' (registered in build file 'build.gradle').") {
            it.assertHasCauses(2)
            it.assertHasFirstCause('A failure occurred while executing repro.FailingWork')
            it.assertHasCause('Intentional worker failure')
        }
        // Without the fix, serializing the failure for the client adds a second failure and breaks the daemon connection
        failure.assertNotOutput('MissingSignatureType')
        failure.assertNotOutput('Could not receive a message from the daemon')

        where:
        isolationMode << ['classLoaderIsolation', 'processIsolation']
    }

    @Issue("https://github.com/gradle/gradle/issues/9487")
    def 'break cycles with suppressed and cause exceptions'() {
        given:
        buildFile << """
            task doIt {
                doLast {
                    RuntimeException custom = new CustomException("Dang!")
                    RuntimeException other = new IllegalStateException("Woops!", custom)
                    custom.addSuppressed(other)
                    throw new RuntimeException("Boom!", custom)
                }
            }

            class CustomException extends RuntimeException {
                CustomException(String msg) {
                    super(msg);
                }
            }
        """

        when:
        fails 'doIt', '-s'

        then:
        failureCauseContains('Boom!')
        failure.assertHasErrorOutput('Suppressed:')
        failure.assertHasErrorOutput('CIRCULAR REFERENCE:')
    }

    @Issue("https://github.com/gradle/gradle/issues/9487")
    def 'break cycles with suppressed exceptions'() {
        given:
        buildFile << """
            task doIt {
                doLast {
                    RuntimeException custom = new CustomException("Dang!")
                    RuntimeException other = new IllegalStateException("Woops!")
                    custom.addSuppressed(other)
                    other.addSuppressed(custom)
                    throw new RuntimeException("Boom!", custom)
                }
            }

            class CustomException extends RuntimeException {
                CustomException(String msg) {
                    super(msg);
                }
            }
        """

        when:
        fails 'doIt', '-s'

        then:
        failureCauseContains('Boom!')
        failure.assertHasErrorOutput('Suppressed:')
        failure.assertHasErrorOutput('CIRCULAR REFERENCE:')
    }

    @Issue("https://github.com/gradle/gradle/issues/34738")
    def 'shows test-classpath-only cause of GradleConnectionException from test worker'() {
        given:
        buildFile << """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            dependencies {
                testImplementation gradleTestKit()
                testImplementation 'org.junit.jupiter:junit-jupiter:5.12.2'
                testRuntimeOnly 'org.junit.platform:junit-platform-launcher'
            }

            test {
                useJUnitPlatform()
            }
        """

        file('src/test/java/example/Issue34738Test.java') << """
            package example;

            import org.junit.jupiter.api.Test;

            public class Issue34738Test {
                static class ExceptionNotPresentOnTestRunnerClasspath extends Exception {
                    ExceptionNotPresentOnTestRunnerClasspath(String message) {
                        super(message);
                    }
                }

                @Test
                public void throwGCE() {
                    // We use GradleConnectionException because it has a getFailures which doesn't return List<Throwable>
                    // and therefore doesn't have causes listed in it.
                    throw new ${GradleConnectionException.name}(
                        "An irrelevant message",
                        new ExceptionNotPresentOnTestRunnerClasspath("The real cause")
                    );
                }
            }
        """

        when:
        fails 'test'

        then:
        def testResults = resultsFor()
        testResults.testPath("example.Issue34738Test", "throwGCE()").onlyRoot().assertHasResult(TestResult.ResultType.FAILURE)
            .assertFailureMessages(containsString("The real cause"))
    }
}
