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

package org.gradle.launcher.daemon

import org.gradle.api.logging.configuration.WarningMode
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.daemon.DaemonLogsAnalyzer
import org.gradle.launcher.daemon.client.SingleUseDaemonClient
import org.gradle.launcher.daemon.configuration.DaemonParameters
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions

@Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = "Needs the real command-line client")
class BuildInClientProcessDeprecationIntegrationTest extends AbstractIntegrationSpec {
    private static final String DEPRECATION_SUMMARY = "Running the build in the Gradle client process has been deprecated."
    private static final String DEPRECATION_WARNING = DEPRECATION_SUMMARY + " " +
        "Starting with Gradle 10, builds with the Gradle Daemon disabled will always run in a single-use Daemon. " +
        "When the Gradle Daemon is disabled, Gradle runs the build in the client process if the client JVM is compatible with the build's requirements. " +
        "Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_9.html#deprecated_build_in_client_process"

    def tmpdir = buildContext.getTmpDir().createDir()

    def setup() {
        // Start the client JVM with the same JVM args as the build requests, so that the
        // client can run the build itself when the daemon is disabled. See SingleUseDaemonIntegrationTest.
        executer.beforeExecute { withoutExtraRepositories() }
        executer.requireIsolatedDaemons()
        executer.useOnlyRequestedJvmOpts()
        executer.requireDaemon()
        executer.withCommandLineGradleOpts(DaemonParameters.DEFAULT_JVM_ARGS)
        executer.withCommandLineGradleOpts("-Djava.io.tmpdir=${tmpdir}")
        file('gradle.properties').writeProperties('org.gradle.jvmargs': DaemonParameters.DEFAULT_JVM_ARGS.join(" ") + " -Djava.io.tmpdir=${tmpdir} -ea")

        buildFile "println 'hello from the build'"
    }

    def "deprecates running the build in the client process"() {
        given:
        executer.withArgument("--no-daemon")

        when:
        executer.expectDocumentedDeprecationWarning(DEPRECATION_WARNING)
        succeeds("help")

        then:
        ranInClientProcess()
    }

    def "deprecation of running the build in the client process honours --warning-mode=#warningMode"() {
        given:
        executer.withArgument("--no-daemon")
        executer.noDeprecationChecks()
        executer.withWarningMode(warningMode)

        when:
        if (warningMode == WarningMode.Fail) {
            fails("help")
        } else {
            succeeds("help")
        }

        then:
        ranInClientProcess()
        output.contains(DEPRECATION_SUMMARY) == showsWarning
        output.contains("Deprecated Gradle features were used in this build") == showsSummary
        if (warningMode == WarningMode.Fail) {
            failure.assertHasDescription("Deprecated Gradle features were used in this build, making it incompatible with Gradle 10")
        }

        where:
        warningMode         | showsWarning | showsSummary
        WarningMode.None    | false        | false
        WarningMode.Summary | false        | true
        WarningMode.All     | true         | false
        WarningMode.Fail    | true         | false
    }

    def "does not deprecate running the build in a single-use daemon"() {
        given:
        executer.withArgument("--no-daemon")
        // The client JVM no longer matches the build's requirements, so Gradle forks a single-use daemon
        file('gradle.properties').mergeProperties('org.gradle.jvmargs': '-Xmx64m')

        when:
        succeeds("help")

        then:
        outputContains(SingleUseDaemonClient.MESSAGE)
        outputDoesNotContain(DEPRECATION_SUMMARY)
        daemons.daemon.stops()
    }

    def "does not deprecate running the build in a daemon"() {
        when:
        succeeds("help")

        then:
        outputDoesNotContain(SingleUseDaemonClient.MESSAGE)
        outputDoesNotContain(DEPRECATION_SUMMARY)
        daemons.daemons.size() == 1
    }

    private void ranInClientProcess() {
        outputContains("hello from the build")
        outputDoesNotContain(SingleUseDaemonClient.MESSAGE)
        assert daemons.daemons.isEmpty()
    }

    private DaemonLogsAnalyzer getDaemons() {
        return new DaemonLogsAnalyzer(executer.daemonBaseDir)
    }
}
