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

package org.gradle.launcher

import groovy.json.JsonSlurper
import org.gradle.api.internal.tasks.userinput.UserInputHandler
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.executer.NoDaemonGradleExecuter
import org.gradle.launcher.daemon.client.DaemonDisappearedException
import org.gradle.launcher.daemon.client.SingleUseDaemonClient
import org.gradle.test.fixtures.ConcurrentTestUtil
import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.fixtures.server.http.BlockingHttpServer
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions
import org.gradle.util.GradleVersion
import org.junit.Rule

import java.util.concurrent.TimeUnit

@Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = "output is redirected by the command-line client")
class AgentModeIntegrationTest extends AbstractIntegrationSpec {

    private static final String BUILDS_DIR = ".gradle/agent/builds"

    @Rule
    BlockingHttpServer server = new BlockingHttpServer()

    def setup() {
        settingsFile << "rootProject.name = 'root'"
        buildFile << """
            tasks.register("hello") {
                doLast {
                    println("Hello from the task")
                    System.err.println("Error from the task")
                }
            }
            tasks.register("broken") {
                doLast {
                    throw new RuntimeException("task is broken")
                }
            }
        """
    }

    def "writes all output to a file and only prints a start line and a summary line"() {
        when:
        succeeds("hello", "--agent")

        then:
        def agentOutput = assertOnlyAgentJsonPrinted()
        errorOutput.trim().empty

        and:
        agentOutput.text.contains("> Task :hello")
        agentOutput.text.contains("Hello from the task")
        agentOutput.text.contains("Error from the task")
        agentOutput.text.contains("BUILD SUCCESSFUL")
    }

    def "prints only the start line and the summary line at log level #logLevel"() {
        when:
        succeeds("hello", "--agent", logLevel)

        then:
        def agentOutput = assertOnlyAgentJsonPrinted()
        errorOutput.trim().empty
        agentOutput.text.contains("Hello from the task")

        where:
        logLevel << ["--quiet", "--warn", "--info", "--debug"]
    }

    def "prints the outcome and paths of a successful build in the summary"() {
        when:
        succeeds("hello", "--agent")

        then:
        assertOnlyAgentJsonPrinted()
        def summary = parseJson(output.readLines()[1])
        summary.keySet() as List == ["type", "gradle_version", "outcome", "duration_ms", "base_path", "summary_file", "log_file", "aggregates"]
        summary.type == "summary"
        summary.gradle_version == GradleVersion.current().version
        summary.outcome == "SUCCESS"
        summary.duration_ms instanceof Number
        summary.duration_ms >= 0
        new File(summary.base_path) == testDirectory
        summary.summary_file ==~ /\.gradle\/agent\/builds\/[a-z2-7]{26}\/build-summary\.json/
        summary.log_file ==~ /\.gradle\/agent\/builds\/[a-z2-7]{26}\/build-output\.log/
    }

    def "prints the outcome of a failed build in the summary"() {
        when:
        fails("broken", "--agent")

        then:
        assertOnlyAgentJsonPrinted()
        parseJson(output.readLines()[1]).outcome == "FAILED"
    }

    def "writes the summary to a file over multiple lines"() {
        when:
        succeeds("hello", "--agent")

        then:
        def logFile = assertOnlyAgentJsonPrinted()
        def summaryLine = output.readLines()[1]
        def summaryFile = file(parseJson(summaryLine).summary_file)
        summaryFile.parentFile == logFile.parentFile
        summaryFile.readLines().size() > 1
        parseJson(summaryFile.text) == parseJson(summaryLine)
    }

    def "writes build failure to the file"() {
        when:
        fails("broken", "--agent")

        then:
        def agentOutput = assertOnlyAgentJsonPrinted()
        errorOutput.trim().empty

        and:
        agentOutput.text.contains("task is broken")
        agentOutput.text.contains("BUILD FAILED")
    }

    def "writes the failure of a task to the summary as the console shows it"() {
        when:
        fails("broken", "--agent")

        then:
        def logFile = assertOnlyAgentJsonPrinted()
        def failures = stdoutSummary().failures
        failures == consoleFailures(logFile)
        failures.size() == 1
        failures[0].where.startsWith("Build file '${buildFile}' line: ")
        failures[0].what.startsWith("Execution failed for task ':broken'")
        failures[0].what.contains("> task is broken")
        !failures[0].what.contains("\tat ")
        fileSummary().failures == failures
    }

    def "writes the location of a build script error to the summary"() {
        given:
        buildFile << """
            notAMethod()
        """

        when:
        fails("hello", "--agent")

        then:
        def logFile = assertOnlyAgentJsonPrinted()
        def failures = stdoutSummary().failures
        failures == consoleFailures(logFile)
        failures.size() == 1
        failures[0].where.startsWith("Build file '${buildFile}' line: ")
        failures[0].what.contains("notAMethod()")
    }

    def "writes each failure of a build with several failures to the summary"() {
        given:
        buildFile << """
            tasks.register("alsoBroken") {
                doLast {
                    throw new RuntimeException("task is also broken")
                }
            }
        """

        when:
        fails("broken", "alsoBroken", "--agent", "--continue")

        then:
        def logFile = assertOnlyAgentJsonPrinted()
        def failures = stdoutSummary().failures
        failures == consoleFailures(logFile)
        // The tasks can run in parallel, so the failures can come in either order
        failures*.what.collect { it.readLines().last() }.sort() == ["> task is also broken", "> task is broken"]
    }

    def "keeps only the first and last lines of a long failure in the summary line, and all of it in the summary file"() {
        given:
        buildFile << """
            tasks.register("brokenAtLength") {
                doLast {
                    throw new RuntimeException((1..100).collect { "line \$it" }.join("\\n"))
                }
            }
        """

        when:
        fails("brokenAtLength", "--agent")

        then:
        assertOnlyAgentJsonPrinted()
        stdoutSummary().failures.size() == 1
        def stdoutFailure = stdoutSummary().failures[0]
        def fileFailure = fileSummary().failures[0]
        stdoutFailure.what_truncated == true
        stdoutFailure.what.readLines().size() < fileFailure.what.readLines().size()
        stdoutFailure.what.startsWith("Execution failed for task ':brokenAtLength'")
        stdoutFailure.what.contains(" lines not shown)\n")
        stdoutFailure.what.endsWith("line 100")
        fileFailure.what.contains("> line 1\n")
        !fileFailure.containsKey("what_truncated")
    }

    def "writes no failures to the summary of a successful build"() {
        when:
        succeeds("hello", "--agent")

        then:
        assertOnlyAgentJsonPrinted()
        !stdoutSummary().containsKey("failures")
        !fileSummary().containsKey("failures")
    }

    def "writes an unknown option of a task to the summary"() {
        when:
        fails("hello", "--agent", "--not-an-option")

        then:
        assertOnlyAgentJsonPrinted()
        def failures = stdoutSummary().failures
        failures.size() == 1
        failures[0].what.startsWith("Problem configuring task :hello from command line.")
        failures[0].what.contains("--not-an-option")
        fileSummary().failures == failures
    }

    def "writes a missing init script to the summary"() {
        when:
        fails("hello", "--agent", "--init-script", "missing.gradle")

        then:
        assertOnlyAgentJsonPrinted()
        def failures = stdoutSummary().failures
        failures == [[what: "The specified initialization script '${file("missing.gradle")}' does not exist."]]
        fileSummary().failures == failures
    }

    def "writes a daemon that disappears during the build to the summary"() {
        given:
        executer.requireDaemon().requireIsolatedDaemons()
        executer.withStackTraceChecksDisabled() // daemon log may contain stack traces
        buildFile << """
            tasks.register("exits") {
                doLast {
                    System.exit(0)
                }
            }
        """

        when:
        fails("exits", "--agent")

        then:
        assertOnlyAgentJsonPrinted()
        def failures = stdoutSummary().failures
        failures == [[what: DaemonDisappearedException.MESSAGE]]
        fileSummary().failures == failures
    }

    def "writes the failure of a build that runs in the client process to the summary"() {
        given:
        def inProcess = new NoDaemonGradleExecuter(distribution, temporaryFolder, buildContext)

        when:
        def result = inProcess.withTasks("broken").withArguments("--agent").runWithFailure()

        then:
        def logFile = assertOnlyAgentJsonPrinted(result.output)
        !logFile.text.contains(SingleUseDaemonClient.MESSAGE)
        def failures = parseJson(result.output.readLines()[1]).failures
        failures == consoleFailures(logFile)
        failures.size() == 1
        failures[0].what.contains("> task is broken")

        cleanup:
        inProcess?.cleanup()
    }

    def "counts the tasks that run and the tasks that are up to date"() {
        given:
        buildFile << """
            ${writesFile("first")}
            ${writesFile("second")}
        """

        when:
        succeeds("first", "second", "--agent")

        then:
        def logFile = assertOnlyAgentJsonPrinted()
        taskCounts() == [executed: 2, avoided: 0, failed: 0]
        consoleTaskCounts(logFile) == "2 actionable tasks: 2 executed"

        when:
        succeeds("first", "second", "--agent")

        then:
        def secondLogFile = assertOnlyAgentJsonPrinted()
        taskCounts() == [executed: 0, avoided: 2, failed: 0]
        consoleTaskCounts(secondLogFile) == "2 actionable tasks: 2 up-to-date"
    }

    def "counts a task that is taken from the build cache as avoided"() {
        given:
        buildFile << """
            ${writesFile("cached")}
            tasks.named("cached") {
                outputs.cacheIf { true }
            }
        """

        when:
        succeeds("cached", "--agent", "--build-cache")
        file("build").deleteDir()
        succeeds("cached", "--agent", "--build-cache")

        then:
        def logFile = assertOnlyAgentJsonPrinted()
        taskCounts() == [executed: 0, avoided: 1, failed: 0]
        consoleTaskCounts(logFile) == "1 actionable task: 1 from cache"
    }

    def "counts a skipped task and a task without source as avoided"() {
        given:
        buildFile << """
            tasks.register("disabled") {
                onlyIf { false }
                doLast {}
            }
            tasks.register("noSource", Copy) {
                from("missing")
                into("build/copied")
            }
        """

        when:
        succeeds("disabled", "noSource", "--agent")

        then:
        assertOnlyAgentJsonPrinted()
        taskCounts() == [executed: 0, avoided: 2, failed: 0]
    }

    def "does not count a task without actions"() {
        given:
        buildFile << """
            tasks.register("lifecycle") {
                dependsOn("hello")
            }
        """

        when:
        succeeds("lifecycle", "--agent")

        then:
        def logFile = assertOnlyAgentJsonPrinted()
        taskCounts() == [executed: 1, avoided: 0, failed: 0]
        consoleTaskCounts(logFile) == "1 actionable task: 1 executed"
    }

    def "counts a failed task as executed and failed"() {
        when:
        fails("broken", "hello", "--agent", "--continue")

        then:
        def logFile = assertOnlyAgentJsonPrinted()
        taskCounts() == [executed: 2, avoided: 0, failed: 1]
        consoleTaskCounts(logFile) == "2 actionable tasks: 2 executed"
    }

    def "does not count a task that does not run because a task it depends on failed"() {
        given:
        buildFile << """
            tasks.register("afterBroken") {
                dependsOn("broken")
                doLast {}
            }
        """

        when:
        fails("afterBroken", "--agent", "--continue")

        then:
        assertOnlyAgentJsonPrinted()
        taskCounts() == [executed: 1, avoided: 0, failed: 1]
    }

    def "writes task counts of zero when the build fails before any task runs"() {
        given:
        buildFile << """
            notAMethod()
        """

        when:
        fails("hello", "--agent")

        then:
        assertOnlyAgentJsonPrinted()
        taskCounts() == [executed: 0, avoided: 0, failed: 0]
    }

    def "writes no aggregates when the build does not run because of #description"() {
        when:
        // Arguments come before the task, so that an unknown option is not taken as an option of the task
        executer.withArguments(["--agent"] + args)
        fails("hello")

        then:
        assertOnlyAgentJsonPrinted()
        stdoutSummary().failures[0].what.contains(failure)
        !stdoutSummary().containsKey("aggregates")
        !fileSummary().containsKey("aggregates")

        where:
        description             | args                                | failure
        "an unknown option"     | ["--not-an-option"]                 | "Unknown command-line option '--not-an-option'"
        "a missing init script" | ["--init-script", "missing.gradle"] | "does not exist"
    }

    def "counts the tasks of buildSrc and of an included build"() {
        given:
        file("buildSrc/src/main/java/Thing.java") << "public class Thing {}"
        settingsFile << "\nincludeBuild('included')"
        file("included/settings.gradle") << "rootProject.name = 'included'"
        file("included/build.gradle") << """
            tasks.register("fromIncluded") {
                doLast {}
            }
        """

        when:
        succeeds("hello", ":included:fromIncluded", "--agent")

        then:
        def logFile = assertOnlyAgentJsonPrinted()
        // compileJava and jar of buildSrc, fromIncluded and hello; the buildSrc tasks without source are avoided
        def noSourceTasks = logFile.text.readLines().count { it ==~ /> Task :buildSrc:\S+ NO-SOURCE/ }
        noSourceTasks > 0
        taskCounts() == [executed: 4, avoided: noSourceTasks, failed: 0]
        consoleTaskCounts(logFile) == "4 actionable tasks: 4 executed"
    }

    def "prints the file location and streams output to the file while the build is still running"() {
        given:
        server.start()
        settingsFile << """
            print("Message from settings")
            print(" continued")
            ${server.callFromBuild("settings")}
        """

        when:
        def settings = server.expectAndBlock("settings")
        def build = executer.withTasks("hello").withArgument("--agent").start()
        settings.waitForAllPendingCalls()

        then:
        def agentOutput = assertOnlyStartLinePrinted(build.standardOutput)
        ConcurrentTestUtil.poll {
            assert agentOutput.text.contains("Message from settings continued")
        }
        !agentOutput.text.contains("BUILD SUCCESSFUL")

        when:
        settings.releaseAll()
        build.waitForFinish()

        then:
        agentOutput.text.contains("BUILD SUCCESSFUL")
    }

    def "only writes complete lines to the file"() {
        given:
        server.start()
        settingsFile << """
            println("Complete line from settings")
            print("Partial line from settings")
            new URL("${server.uri("settings")}").text
        """

        when:
        def settings = server.expectAndBlock("settings")
        def build = executer.withTasks("hello").withArgument("--agent").start()
        settings.waitForAllPendingCalls()

        then:
        def agentOutput = assertOnlyStartLinePrinted(build.standardOutput)
        ConcurrentTestUtil.poll {
            assert agentOutput.text.contains("Complete line from settings\n")
        }
        sleep(1000) // give the partial line a chance to reach the client
        agentOutput.text.endsWith("\n")
        !agentOutput.text.contains("Partial line from settings")

        when:
        settings.releaseAll()
        build.waitForFinish()

        then:
        agentOutput.text.contains("Partial line from settings")
    }

    def "writes an invalid option to the file"() {
        when:
        executer.withWarningMode(null)
        fails("hello", "--agent", "--warning-mode=bogus")

        then:
        def agentOutput = assertOnlyAgentJsonPrinted()
        errorOutput.trim().empty
        agentOutput.text.contains("Argument value 'bogus' given for --warning-mode option is invalid")
    }

    def "fails on the console when the output file cannot be opened"() {
        given:
        file(BUILDS_DIR).createFile()

        when:
        fails("hello", "--agent")

        then:
        output.empty
        errorOutput.contains("Could not open agent output file")
    }

    def "prints the file location before starting the daemon"() {
        given:
        executer.requireDaemon().requireIsolatedDaemons().withBuildJvmOpts("-Xnot-a-jvm-option")

        when:
        fails("hello", "--agent")

        then:
        assertOnlyAgentJsonPrinted().text.contains("Unable to start the daemon process")
    }

    def "writes the file to the root directory when run from a subproject"() {
        given:
        settingsFile << "\ninclude('sub')"
        file("sub/build.gradle") << "tasks.register('inSub')"

        when:
        executer.inDirectory(file("sub"))
        succeeds("inSub", "--agent")

        then:
        assertOnlyAgentJsonPrinted()
        !file("sub/.gradle/agent").exists()
    }

    def "writes the output of an included build to the same file"() {
        given:
        settingsFile << "\nincludeBuild('included')"
        file("included/settings.gradle") << "rootProject.name = 'included'"
        file("included/build.gradle") << """
            tasks.register("fromIncluded") {
                doLast {
                    println("Hello from the included build")
                }
            }
        """

        when:
        succeeds("hello", ":included:fromIncluded", "--agent")

        then:
        def agentOutput = assertOnlyAgentJsonPrinted()
        agentOutput.text.contains("Hello from the task")
        agentOutput.text.contains("Hello from the included build")
        !file("included/.gradle/agent").exists()
    }

    def "can be enabled with a Gradle property and disabled on the command line"() {
        given:
        file("gradle.properties") << "org.gradle.agent=true"

        when:
        succeeds("hello")

        then:
        assertOnlyAgentJsonPrinted()

        when:
        succeeds("hello", "--no-agent")

        then:
        outputContains("Hello from the task")
        file(BUILDS_DIR).listFiles().size() == 1
    }

    def "property takes precedence over environment variable and command line flag over property"() {
        given:
        file("gradle.properties") << "org.gradle.agent=true"

        when:
        executer.withEnvironmentVars(ORG_GRADLE_AGENT: "false")
        succeeds("hello")

        then:
        assertOnlyAgentJsonPrinted()

        when:
        executer.withEnvironmentVars(ORG_GRADLE_AGENT: "false")
        succeeds("hello", "--no-agent")

        then:
        outputContains("Hello from the task")
        file(BUILDS_DIR).listFiles().size() == 1
    }

    def "agent mode is #expected with gradle.properties #gradleProperty, GRADLE_OPTS #gradleOpts, environment variable #envVar and args #args"() {
        given:
        if (gradleProperty != null) {
            file("gradle.properties") << "org.gradle.agent=$gradleProperty"
        }
        if (gradleOpts != null) {
            executer.withCommandLineGradleOpts("-Dorg.gradle.agent=$gradleOpts")
        }
        if (envVar != null) {
            executer.withEnvironmentVars(ORG_GRADLE_AGENT: envVar)
        }

        when:
        succeeds(["hello"] + args)

        then:
        file(BUILDS_DIR).exists() == expected
        expected ? assertOnlyAgentJsonPrinted() : output.contains("Hello from the task")

        where:
        gradleProperty | gradleOpts | envVar  | args           | expected
        "true"         | null       | null    | []             | true
        "true"         | "false"    | null    | []             | false
        "false"        | "true"     | null    | []             | true
        "false"        | null       | "true"  | []             | false
        "false"        | "true"     | "false" | []             | true
        "true"         | "false"    | "true"  | []             | false
        "true"         | "true"     | "true"  | ["--no-agent"] | false
        "false"        | "false"    | "false" | ["--agent"]    | true
    }

    def "explicit console option is ignored with a warning when agent mode is requested via #description"() {
        given:
        if (property) {
            file("gradle.properties") << "org.gradle.agent=true"
        }

        when:
        executer.withEnvironmentVars(envVars)
        succeeds(["hello", "--console=rich"] + args)

        then:
        def agentOutput = assertOnlyAgentJsonPrinted()
        errorOutput.trim().empty
        agentOutput.text.contains("The --console option has been ignored because agent mode is enabled.")
        agentOutput.text.contains("Hello from the task")

        where:
        description            | args        | envVars                    | property
        "command line flag"    | ["--agent"] | [:]                        | false
        "environment variable" | []          | [ORG_GRADLE_AGENT: "true"] | false
        "Gradle property"      | []          | [:]                        | true
    }

    def "does not warn about the console option when agent mode is not requested"() {
        when:
        succeeds("hello", "--console=plain")

        then:
        outputDoesNotContain("agent mode")
        outputContains("Hello from the task")
    }

    def "does not warn about a plain console option in agent mode"() {
        when:
        succeeds("hello", "--agent", "--console=plain")

        then:
        !assertOnlyAgentJsonPrinted().text.contains("--console")
    }

    def "does not warn about a console Gradle property in agent mode"() {
        given:
        file("gradle.properties") << "org.gradle.console=rich"

        when:
        succeeds("hello", "--agent")

        then:
        !assertOnlyAgentJsonPrinted().text.contains("--console")
    }

    def "does not prompt for user input"() {
        given:
        buildFile << """
            def handler = services.get(${UserInputHandler.name})
            tasks.register("askYesNo") {
                def result = handler.askUser { it.askYesNoQuestion("thing?") }
                doLast {
                    println("result = " + result.getOrElse("<default>"))
                }
            }
        """
        executer.withStdinPipe().withForceInteractiveSession(true)

        when:
        def build = executer.withTasks("askYesNo").withArgument("--agent").start()
        build.stdinPipe.close()
        build.waitForFinish()

        then:
        def agentOutput = assertOnlyAgentJsonPrinted(build.standardOutput)
        !agentOutput.text.contains("thing? [yes, no]")
        agentOutput.text.contains("result = <default>")
    }

    def "suppresses warnings unless a warning mode is given"() {
        given:
        buildFile << """
            tasks.register("deprecated") {
                doLast {
                    org.gradle.internal.deprecation.DeprecationLogger.deprecate("Something").willBeRemovedInGradle10().undocumented().nagUser()
                }
            }
        """
        executer.noDeprecationChecks().withWarningMode(null)

        when:
        succeeds("deprecated", "--agent")

        then:
        !assertOnlyAgentJsonPrinted().text.contains("Something has been deprecated")

        when:
        executer.noDeprecationChecks().withWarningMode(null)
        succeeds("deprecated", "--agent", "--warning-mode=all")

        then:
        assertOnlyAgentJsonPrinted().text.contains("Something has been deprecated")
    }

    def "writes the stack trace of a failure to the file"() {
        when:
        fails("broken", "--agent")

        then:
        def agentOutput = assertOnlyAgentJsonPrinted()
        agentOutput.text.contains("task is broken")
        agentOutput.text.contains("java.lang.RuntimeException: task is broken")
        agentOutput.text.contains("at ")

        when:
        fails("broken")

        then:
        failure.assertHasCause("task is broken")
        !result.error.contains("java.lang.RuntimeException: task is broken")
    }

    def "writes newlines to standard error while the build is running"() {
        given:
        buildFile << """
            tasks.register("slow") {
                doLast {
                    Thread.sleep(2000)
                }
            }
        """

        when:
        executer.withCommandLineGradleOpts("-Dorg.gradle.internal.agent.heartbeat.millis=100")
        succeeds("slow", "--agent")

        then:
        assertOnlyAgentJsonPrinted()
        result.error ==~ /\n{5,}/
    }

    def "does not write a heartbeat when agent mode is not enabled"() {
        given:
        buildFile << """
            tasks.register("slow") {
                doLast {
                    Thread.sleep(1000)
                }
            }
        """

        when:
        executer.withCommandLineGradleOpts("-Dorg.gradle.internal.agent.heartbeat.millis=100")
        succeeds("slow")

        then:
        result.error.empty
    }

    def "writes #option output to the file"() {
        when:
        succeeds(option, "--agent")

        then:
        assertOnlyAgentJsonPrinted().text.contains(expectedOutput)

        where:
        option      | expectedOutput
        "--help"    | "USAGE: gradle [option...] [task...]"
        "--version" | "Gradle ${GradleVersion.current().version}"
    }

    def "environment variable value #value is treated as #expected"() {
        when:
        executer.withEnvironmentVars(ORG_GRADLE_AGENT: value)
        succeeds("hello")

        then:
        file(BUILDS_DIR).exists() == expected

        where:
        value   | expected
        "true"  | true
        "TRUE"  | true
        "false" | false
        "1"     | false
        ""      | false
    }

    def "writes the file to the requested project cache directory"() {
        when:
        succeeds("hello", "--agent", "--project-cache-dir", "custom-cache")

        then:
        assertOnlyAgentJsonPrinted(output, "custom-cache/agent/builds").text.contains("Hello from the task")
        !file(BUILDS_DIR).exists()
    }

    def "writes the output of each build to a separate file"() {
        when:
        succeeds("hello", "--agent")
        def first = assertOnlyAgentJsonPrinted()
        fails("broken", "--agent")
        def second = assertOnlyAgentJsonPrinted()

        then:
        first != second
        first.text.contains("Hello from the task")
        !first.text.contains("task is broken")
        second.text.contains("task is broken")
        !second.text.contains("Hello from the task")
    }

    def "build #description cleans up build output that is older than 7 days"() {
        given:
        def oldOutput = createAgentOutput("old", 8)
        def recentOutput = createAgentOutput("recent", 6)

        when:
        succeeds(["hello"] + args)

        then:
        ConcurrentTestUtil.poll {
            oldOutput.assertDoesNotExist()
        }
        recentOutput.assertExists()

        where:
        description          | args
        "in agent mode"     | ["--agent"]
        "not in agent mode" | []
    }

    private TestFile createAgentOutput(String invocation, int daysAgo) {
        def lastModified = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(daysAgo)
        def dir = file("$BUILDS_DIR/$invocation").createDir()
        dir.file("build-output.log").createFile().lastModified = lastModified
        dir.lastModified = lastModified
        return dir
    }

    /**
     * Asserts that the given standard output of a finished build is nothing but the start line and the summary line, and returns the log file.
     */
    private TestFile assertOnlyAgentJsonPrinted(String standardOutput = output, String buildsDir = BUILDS_DIR) {
        def lines = standardOutput.readLines()
        assert lines.size() == 2
        def logFile = assertStartLine(lines[0], buildsDir)
        def summary = parseJson(lines[1])
        assert summary.type == "summary"
        assert summary.log_file == parseJson(lines[0]).log_file
        return logFile
    }

    /**
     * Asserts that the given standard output of a running build is nothing but the start line, and returns the log file.
     */
    private TestFile assertOnlyStartLinePrinted(String standardOutput) {
        def lines = standardOutput.readLines()
        assert lines.size() == 1
        return assertStartLine(lines[0], BUILDS_DIR)
    }

    private TestFile assertStartLine(String line, String buildsDir) {
        def start = parseJson(line)
        assert start.keySet() as List == ["type", "base_path", "log_file"]
        assert start.type == "start"
        assert new File(start.base_path) == testDirectory
        def logFile = file(start.log_file)
        assert logFile.name == "build-output.log"
        assert logFile.parentFile.name ==~ /[a-z2-7]{26}/
        assert logFile.parentFile.parentFile == file(buildsDir)
        return logFile
    }

    /**
     * Returns the task counts from the summary line, after checking that the summary file has the same aggregates.
     */
    private Map<String, Object> taskCounts() {
        def aggregates = stdoutSummary().aggregates
        assert fileSummary().aggregates == aggregates
        assert aggregates.keySet() as List == ["tasks", "tests"]
        return aggregates.tasks
    }

    /**
     * Returns the "actionable tasks" line that the console wrote to the log file.
     */
    private static String consoleTaskCounts(TestFile logFile) {
        def lines = logFile.text.readLines().findAll { it ==~ /\d+ actionable tasks?: .*/ }
        assert lines.size() == 1
        return lines[0]
    }

    private static String writesFile(String name) {
        return """
            tasks.register("${name}") {
                def output = file("build/${name}.txt")
                outputs.file(output)
                doLast {
                    output.text = "${name}"
                }
            }
        """
    }

    private Map<String, Object> stdoutSummary() {
        return parseJson(output.readLines()[1])
    }

    private Map<String, Object> fileSummary() {
        return parseJson(file(stdoutSummary().summary_file).text)
    }

    /**
     * Returns the "Where" and "What went wrong" blocks that the console wrote to the log file, as summary entries.
     */
    private static List<Map<String, String>> consoleFailures(TestFile logFile) {
        def lines = logFile.text.readLines()
        def failures = []
        String where = null
        lines.eachWithIndex { line, i ->
            if (line == "* Where:" || line == "* What went wrong:") {
                def block = lines.drop(i + 1).takeWhile { !it.empty }.join("\n")
                if (line == "* Where:") {
                    where = block
                } else {
                    failures << (where == null ? [what: block] : [where: where, what: block])
                    where = null
                }
            }
        }
        return failures
    }

    private static Map<String, Object> parseJson(String json) {
        return new JsonSlurper().parseText(json) as Map<String, Object>
    }
}
