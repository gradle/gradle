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

package org.gradle.integtests.tooling.r910

import org.gradle.integtests.fixtures.executer.GradleExecuter
import org.gradle.integtests.fixtures.executer.NoDaemonGradleExecuter
import org.gradle.integtests.tooling.fixture.TargetGradleVersion
import org.gradle.integtests.tooling.fixture.TestResultHandler
import org.gradle.integtests.tooling.fixture.ToolingApi
import org.gradle.integtests.tooling.fixture.ToolingApiSpecification
import org.gradle.integtests.tooling.fixture.ToolingApiVersion
import org.gradle.internal.jvm.Jvm
import org.gradle.test.fixtures.server.http.BlockingHttpServer
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions
import org.gradle.tooling.BuildCancelledException
import org.gradle.tooling.GradleConnectionException
import org.gradle.tooling.GradleConnector
import org.gradle.tooling.ProjectConnection
import org.gradle.tooling.UnsupportedVersionException
import org.gradle.tooling.model.gradle.GradleBuild
import org.gradle.util.internal.RedirectStdOutAndErr
import org.junit.Rule
import spock.lang.Timeout
import spock.util.concurrent.PollingConditions

@Timeout(120)
@ToolingApiVersion(">=9.10.0")
class StopDaemonsCrossVersionSpec extends ToolingApiSpecification {

    @Rule
    BlockingHttpServer server = new BlockingHttpServer()

    @Rule
    RedirectStdOutAndErr stdOutAndErr = new RedirectStdOutAndErr()

    def waitFor = new PollingConditions(timeout: 60, initialDelay: 0, factor: 1.25)

    def setup() {
        toolingApi.requireIsolatedDaemons()
    }

    @TargetGradleVersion(">=9.10.0")
    def "stops daemon started by this connection"() {
        when:
        withConnection { ProjectConnection connection ->
            connection.model(GradleBuild).get()
            toolingApi.daemons.daemon.assertIdle()
            connection.stopDaemons()
        }

        then:
        assertNoRunningDaemons()
    }

    @TargetGradleVersion(">=9.10.0")
    @Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = "explicitly requires a daemon")
    def "stops daemon not started by the Tooling API"() {
        given:
        daemonExecutor().run()
        toolingApi.daemons.daemon.assertIdle()

        when:
        withConnection { ProjectConnection connection ->
            connection.stopDaemons()
        }

        then:
        assertNoRunningDaemons()
    }

    @TargetGradleVersion(">=9.10.0")
    def "succeeds when no daemons are running"() {
        when:
        withConnection { ProjectConnection connection ->
            connection.stopDaemons()
        }

        then:
        noExceptionThrown()
        toolingApi.daemons.daemons.empty
    }

    @TargetGradleVersion(">=9.10.0")
    def "does not stop daemons when cancelled before stopping"() {
        given:
        def cancellationTokenSource = GradleConnector.newCancellationTokenSource()
        cancellationTokenSource.cancel()

        when:
        withConnection { ProjectConnection connection ->
            connection.model(GradleBuild).get()
            connection.stopDaemons(cancellationTokenSource.token())
        }

        then:
        thrown(BuildCancelledException)
        toolingApi.daemons.daemon.assertIdle()
    }

    @TargetGradleVersion(">=9.10.0")
    def "stops busy daemon and fails its running build"() {
        given:
        server.start()
        buildFile << """
            tasks.register("hang") {
                doLast {
                    ${server.callFromBuild("waiting")}
                }
            }
        """
        def sync = server.expectAndBlock("waiting")
        def resultHandler = new TestResultHandler()

        when:
        withConnection { ProjectConnection connection ->
            connection.newBuild().forTasks("hang").run(resultHandler)
            sync.waitForAllPendingCalls(resultHandler)
            toolingApi.daemons.daemon.assertBusy()
            connection.stopDaemons()
            resultHandler.finished()
        }

        then:
        resultHandler.assertFailedWith(GradleConnectionException)
        assertNoRunningDaemons()

        cleanup:
        sync?.releaseAll()
    }

    @TargetGradleVersion(">=9.10.0")
    def "connection can be used after stopping daemons"() {
        def firstDaemon

        when:
        withConnection { ProjectConnection connection ->
            connection.model(GradleBuild).get()
            firstDaemon = toolingApi.daemons.daemon
            connection.stopDaemons()
            connection.model(GradleBuild).get()
        }

        then:
        waitFor.eventually {
            def daemons = toolingApi.daemons.daemons
            assert daemons.size() == 2
            firstDaemon.assertStopped()
            daemons.find { it.context.pid != firstDaemon.context.pid }.assertIdle()
        }
    }

    @TargetGradleVersion(">=9.10.0")
    def "can disconnect after stopping daemons"() {
        given:
        def connector = toolingApi.connector()
        ProjectConnection connection = connector.connect()
        connection.model(GradleBuild).get()

        when:
        connection.stopDaemons()
        connector.disconnect()

        then:
        noExceptionThrown()
        assertNoRunningDaemons()
    }

    @TargetGradleVersion(">=9.10.0")
    def "does not write to System.out or System.err"() {
        given:
        withConnection(connectorWithoutOutputRedirection()) { ProjectConnection connection ->
            connection.model(GradleBuild).get()
        }

        when:
        withConnection(connectorWithoutOutputRedirection()) { ProjectConnection connection ->
            connection.stopDaemons()
            connection.stopDaemons()
        }

        then:
        assertNoRunningDaemons()
        def output = stdOutAndErr.stdOut + stdOutAndErr.stdErr
        !output.contains("Stopping Daemon")
        !output.contains("Daemon stopped")
        !output.contains("Daemons stopped")
        !output.contains("No Gradle daemons are running")
    }

    @TargetGradleVersion("<9.10.0")
    def "fails for target Gradle versions that do not support stopping daemons"() {
        when:
        withConnection { ProjectConnection connection ->
            connection.stopDaemons()
        }

        then:
        def e = thrown(UnsupportedVersionException)
        e.message.contains("does not support the Stop daemons API")
        e.message.contains("Support for this is available in Gradle 9.10")
    }

    private void assertNoRunningDaemons() {
        waitFor.eventually {
            toolingApi.daemons.daemons*.assertStopped()
        }
    }

    private GradleExecuter daemonExecutor() {
        Jvm jvm = ToolingApi.getJvmOverride(targetDist)
        new NoDaemonGradleExecuter(targetDist, temporaryFolder, getBuildContext())
            .tap {
                if (jvm != null) {
                    withJvm(jvm)
                }
            }
            .withDaemonBaseDir(toolingApi.daemonBaseDir)
            .withBuildJvmOpts(["-Djava.io.tmpdir=${buildContext.getTmpDir().absolutePath}".toString()] + NORMALIZED_BUILD_JVM_OPTS)
            .useOnlyRequestedJvmOpts()
            .requireDaemon()
    }
}
