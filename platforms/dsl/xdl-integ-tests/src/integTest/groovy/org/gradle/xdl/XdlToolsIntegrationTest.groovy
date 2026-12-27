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

package org.gradle.xdl

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.daemon.DaemonLogsAnalyzer
import org.gradle.internal.jvm.Jvm
import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.JdkVersionTestPreconditions
import org.gradle.test.preconditions.OsTestPreconditions

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.TimeUnit

/**
 * The programs of the {@code tools} directory of the distribution under test, run from {@code tools/bin} as an editor,
 * an agent or a user runs them.
 *
 * The tests that sync a build run {@code xdl-gradle-sync} with no Gradle installation, so that it runs the build with
 * the distribution that holds it, and read what it wrote through {@code xdl-lsp-client} and the {@code xdl-lsp} server
 * that the client starts. They keep the writer and the reader of the universe files, which ship together, in step.
 */
@Requires(
    value = [JdkVersionTestPreconditions.Jdk17OrLater, OsTestPreconditions.NotWindows],
    reason = "the programs run on Java 17 or later, the tests run their Unix start scripts, and xdl-lsp-client reaches its server through a Unix domain socket"
)
class XdlToolsIntegrationTest extends AbstractIntegrationSpec {

    private int runs

    private File socketDir

    def setup() {
        // The syncs start daemons through the Tooling API in this Gradle user home, which the cleanup stops
        executer.requireOwnGradleUserHomeDir("the syncs start daemons that the test stops")
    }

    def cleanup() {
        stopServers()
        DaemonLogsAnalyzer.newAnalyzer(executer.gradleUserHomeDir.file("daemon"), distribution.version.version).killAll()
    }

    def "the start scripts run the programs of tools/bin"() {
        expect:
        def fmt = run("xdl-fmt", ["--help"])
        fmt.exitCode == 0
        fmt.stdout.startsWith("Usage: xdl-fmt")

        def sync = run("xdl-gradle-sync", ["--help"])
        sync.exitCode == 0
        sync.stdout.contains("xdl-gradle-sync")

        def client = run("xdl-lsp-client", [])
        client.exitCode == 2
        client.stderr.contains("xdl-lsp-client validate")
    }

    def "xdl-fmt formats a file in place"() {
        given:
        def schema = file("schema.xdls")
        schema.text = "root  Greeting   {\n  greeting {\n        label: String\n  }\n}\n"

        when:
        def check = run("xdl-fmt", ["--check", schema.absolutePath])

        then:
        check.exitCode == 1
        check.stderr.contains(schema.absolutePath)

        when:
        def write = run("xdl-fmt", ["-w", schema.absolutePath])

        then:
        write.exitCode == 0
        schema.text == "root Greeting {\n  greeting {\n    label: String\n  }\n}\n"
        run("xdl-fmt", ["--check", schema.absolutePath]).exitCode == 0
    }

    def "xdl-lsp answers initialize over standard input and output, with the extensions on its classpath"() {
        given:
        def logFile = file("xdl-lsp.log")
        def process = start("xdl-lsp", ["--log-file", logFile.absolutePath])

        when:
        send(process, [jsonrpc: "2.0", id: 1, method: "initialize", params: [
            processId: null,
            rootUri: testDirectory.toURI().toString(),
            workspaceFolders: [[uri: testDirectory.toURI().toString(), name: "tools"]],
            capabilities: [:],
        ]])
        def initializeResult = receiveResponse(process, 1)

        then:
        initializeResult.serverInfo.name == "xdl-lsp"
        def commands = initializeResult.capabilities.executeCommandProvider.commands as List<String>
        commands.containsAll(["xdl.editorModel", "xdl.planEdit", "xdl.planEdits"])

        and: "the server names the extensions that it found with ServiceLoader"
        def initLine = logFile.readLines().find { it.contains(" init: ") }
        initLine != null
        ["xdl.lsp.planner.PlannerServerExtension", "xdl.lsp.editor.EditorServerExtension", "xdl.lsp.gradle.GradleServerExtension"].every {
            initLine.contains(it)
        }

        when:
        send(process, [jsonrpc: "2.0", id: 2, method: "shutdown"])
        receiveResponse(process, 2)
        send(process, [jsonrpc: "2.0", method: "exit"])

        then:
        process.waitFor(1, TimeUnit.MINUTES)
        process.exitValue() == 0
    }

    def "xdl-lsp announces the features of the three extensions on its classpath"() {
        given:
        def process = start("xdl-lsp", [])

        when:
        send(process, [jsonrpc: "2.0", id: 1, method: "initialize", params: [processId: null, capabilities: [:]]])
        def initializeResult = receiveResponse(process, 1)

        then: "the planner, the editor extension and the Gradle extension each announce one feature"
        // The names and versions are those that a client compares with its own (`docs/specs/language-server.md` §7).
        // They are literals on purpose, and not read from the XDL modules: a new version of a feature changes what a
        // client of this distribution can read, and this build must notice it when it takes a new XDL version.
        initializeResult.capabilities.experimental == [xdl: [features: [classRef: 1, editPlanner: 1, editorModelChanged: 1]]]

        when:
        send(process, [jsonrpc: "2.0", id: 2, method: "shutdown"])
        receiveResponse(process, 2)
        send(process, [jsonrpc: "2.0", method: "exit"])

        then:
        process.waitFor(1, TimeUnit.MINUTES)
        process.exitValue() == 0
    }

    def "xdl-lsp-client validates files through the xdl-lsp server beside it in tools/bin, with no xdl-lsp on PATH"() {
        given:
        def schema = file("schema.xdls")
        schema.text = "root Greeting {\n  greeting {\n    label: String\n  }\n}\n"
        def config = file("greeting.xdl")
        config.text = "greeting {\n  label \"hello\"\n}\n"
        def broken = file("broken.xdl")
        broken.text = "greeting {\n  label 42\n}\n"

        when:
        def clean = runClient(["validate", "--root", testDirectory.absolutePath, schema.absolutePath, config.absolutePath])

        then:
        clean.exitCode == 0
        clean.stdout.trim() == "[]"

        and: "the server that the client started runs from the tools/lib of the distribution"
        def server = startedServerCommandLine()
        server.contains(toolsDir.file("lib").canonicalPath + File.separator)
        server.contains("xdl.lsp.MainKt")

        when:
        def failing = runClient(["validate", "--root", testDirectory.absolutePath, broken.absolutePath])

        then:
        failing.exitCode == 1
        def diagnostics = new JsonSlurper().parseText(failing.stdout) as List<Map>
        diagnostics.size() == 1
        diagnostics[0].file == broken.absolutePath
    }

    def "xdl-gradle-sync writes a manifest that the server of the distribution loads, routes, and builds a registry from"() {
        given:
        def buildDir = testDirectory.createDir("e2e")
        buildDir.file("settings.gradle.xdl").text = "settings {\n  rootProject {\n    name \"e2e\"\n  }\n}\n"
        buildDir.file("gradle.properties").text = "org.gradle.unsafe.isolated-projects=true\n"

        when: "the sync runs the build with the distribution that holds it"
        def sync = run("xdl-gradle-sync", ["sync", buildDir.absolutePath])

        then:
        sync.exitCode == 0
        !sync.stdout.contains("build(s) skipped")

        and: "the sync draws one universe of build scripts"
        def show = run("xdl-gradle-sync", ["show", buildDir.absolutePath])
        show.exitCode == 0
        show.stdout.contains("build-scripts")

        and: "the server lists the settings script from the manifest"
        def scripts = runClient(["list-scripts", "--root", buildDir.absolutePath])
        scripts.exitCode == 0
        (new JsonSlurper().parseText(scripts.stdout) as Map).scripts == ["settings.gradle.xdl"]

        and: "the server routes the settings script to that universe, whose registry resolves settings from the bootstrap schema"
        def validate = runClient(["validate", "--root", buildDir.absolutePath, buildDir.file("settings.gradle.xdl").absolutePath])
        validate.exitCode == 0
        validate.stdout.trim() == "[]"
    }

    def "sibling plugin projects: the server reads both from the manifest and resolves the reference across them"() {
        given:
        def buildDir = testDirectory.createDir("e2e-sibling")
        writeSiblingPluginProjects(buildDir)

        when:
        def sync = run("xdl-gradle-sync", ["sync", buildDir.absolutePath])

        then:
        sync.exitCode == 0
        // The sync skips a build that it cannot model and exits with 0
        !sync.stdout.contains("build(s) skipped")

        and: "each descriptor validates in the universe of its project, where plugin-a reaches the preset of plugin-b"
        def pluginA = buildDir.file("build-logic/plugin-project-a/src/main/xdl/plugin-a.xdl")
        def pluginB = buildDir.file("build-logic/plugin-project-b/src/main/xdl/plugin-b.xdl")
        def validate = runClient(["validate", "--root", buildDir.absolutePath, pluginA.absolutePath, pluginB.absolutePath])
        validate.exitCode == 0
        validate.stdout.trim() == "[]"

        and: "the plugin-sources universes of the two projects are distinct"
        def show = run("xdl-gradle-sync", ["show", buildDir.absolutePath])
        show.exitCode == 0
        show.stdout.contains("plugin-project-a/src/main/xdl")
        show.stdout.contains("plugin-project-b/src/main/xdl")
    }

    private TestFile getToolsDir() {
        distribution.gradleHomeDir.file("tools")
    }

    private ProgramResult runClient(List<String> args) {
        if (socketDir == null) {
            // A Unix domain socket path has a short limit, which a path under the test directory exceeds
            socketDir = Files.createTempDirectory(Paths.get("/tmp"), "xdl").toFile()
        }
        // When no server listens on the socket of the workspace, the client starts the `xdl-lsp` beside it in
        // `tools/bin`. The PATH of the client holds no `xdl-lsp`, so a client that looked only on PATH would fail.
        run("xdl-lsp-client", args, [
            PATH: pathWithoutServer(),
            XDG_RUNTIME_DIR: socketDir.absolutePath,
        ])
    }

    /**
     * The PATH of the test with every directory that holds an {@code xdl-lsp} left out.
     */
    private static String pathWithoutServer() {
        System.getenv("PATH").split(File.pathSeparator).findAll { !new File(it, "xdl-lsp").exists() }.join(File.pathSeparator)
    }

    /**
     * The command line of the one server that the clients of the test started, read from the process id file that the
     * client records beside the socket.
     */
    private String startedServerCommandLine() {
        def pidFiles = socketDir.listFiles().findAll { it.name.endsWith(".pid") }
        assert pidFiles.size() == 1
        def pid = pidFiles[0].text.trim() as long
        def process = ProcessHandle.of(pid).orElseThrow { new AssertionError("no process with the recorded id $pid") }
        process.info().commandLine().orElseThrow { new AssertionError("the command line of process $pid is not readable") }
    }

    private void stopServers() {
        if (socketDir == null) {
            return
        }
        // The servers stay up for the next client, and the client records the process id of each server that it starts
        socketDir.listFiles().findAll { it.name.endsWith(".pid") }.each { pidFile ->
            ["kill", pidFile.text.trim()].execute().waitFor()
        }
        socketDir.deleteDir()
    }

    private ProgramResult run(String program, List<String> args, Map<String, String> environment = [:]) {
        def run = ++runs
        def stdout = file("runs/$run-${program}.out")
        def stderr = file("runs/$run-${program}.err")
        stdout.parentFile.mkdirs()
        def process = processBuilder(program, args, environment)
            .redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")))
            .redirectOutput(stdout)
            .redirectError(stderr)
            .start()
        assert process.waitFor(5, TimeUnit.MINUTES): "$program $args did not finish"
        new ProgramResult(process.exitValue(), stdout.text, stderr.text)
    }

    private Process start(String program, List<String> args) {
        def stderr = file("runs/${++runs}-${program}.err")
        stderr.parentFile.mkdirs()
        processBuilder(program, args, [:]).redirectError(stderr).start()
    }

    private ProcessBuilder processBuilder(String program, List<String> args, Map<String, String> environment) {
        def builder = new ProcessBuilder([toolsDir.file("bin/$program").absolutePath] + args).directory(testDirectory)
        builder.environment().put("JAVA_HOME", Jvm.current().javaHome.absolutePath)
        builder.environment().put("GRADLE_USER_HOME", executer.gradleUserHomeDir.absolutePath)
        builder.environment().putAll(environment)
        builder
    }

    private static void send(Process process, Map<String, Object> message) {
        def body = JsonOutput.toJson(message).getBytes(StandardCharsets.UTF_8)
        def output = process.outputStream
        output.write("Content-Length: ${body.length}\r\n\r\n".getBytes(StandardCharsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    /**
     * The result of the response to the request [id], read from the server's standard output after any notification or
     * request of the server.
     */
    private static Map receiveResponse(Process process, int id) {
        def input = new DataInputStream(process.inputStream)
        while (true) {
            int length = -1
            String header
            while ((header = readHeaderLine(input)) != "") {
                if (header.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                    length = header.substring("content-length:".length()).trim() as int
                }
            }
            assert length >= 0: "a message of the server has no Content-Length"
            def body = new byte[length]
            input.readFully(body)
            def message = new JsonSlurper().parse(body, "UTF-8") as Map
            if (message.id == id && message.method == null) {
                assert message.error == null: "the server failed the request $id: ${message.error}"
                return message.result as Map
            }
        }
    }

    private static String readHeaderLine(DataInputStream input) {
        def line = new StringBuilder()
        int c
        while ((c = input.read()) != '\n') {
            assert c != -1: "the server closed its standard output"
            if (c != '\r') {
                line.append((char) c)
            }
        }
        line.toString()
    }

    private static class ProgramResult {
        final int exitCode
        final String stdout
        final String stderr

        ProgramResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode
            this.stdout = stdout
            this.stderr = stderr
        }

        @Override
        String toString() {
            "exit $exitCode\n--- stdout\n$stdout\n--- stderr\n$stderr"
        }
    }

    /**
     * Writes two plugin projects of the included build {@code build-logic}, where {@code plugin-project-a} depends on
     * {@code plugin-project-b} and the root build applies {@code plugin-a}. The descriptor of {@code plugin-a} has a
     * preset whose value names {@code depRequest}, a preset of {@code plugin-b}.
     */
    private static void writeSiblingPluginProjects(TestFile buildDir) {
        buildDir.file("settings.gradle.xdl").text = """
            settings {
              rootProject { name "sib-root" }
              pluginManagement {
                includedBuilds ["build-logic"]
              }
              plugins [
                { id "plugin-a" }
              ]
            }
        """.stripIndent().trim() + "\n"
        buildDir.file("gradle.properties").text = "org.gradle.unsafe.isolated-projects=true\n"
        buildDir.file("build-logic/settings.gradle.kts").text = """
            rootProject.name = "build-logic"
            include("plugin-project-a")
            include("plugin-project-b")
        """.stripIndent().trim() + "\n"
        buildDir.file("build-logic/gradle.properties").text = "org.gradle.unsafe.isolated-projects=true\n"
        ["a", "b"].each { name ->
            def upper = name.toUpperCase(Locale.ROOT)
            buildDir.file("build-logic/plugin-project-$name/build.gradle.kts").text = """
                plugins {
                  id("java-gradle-plugin")
                  id("xdl-gradle-plugin")
                }
                group = "plugin.$name"
                ${name == "a" ? 'dependencies { implementation(project(":plugin-project-b")) }' : ''}
                gradlePlugin {
                  plugins {
                    create("plugin$upper") {
                      id = "plugin-$name"
                      implementationClass = "plugin.${name}.Plugin${upper}SettingsPlugin"
                    }
                  }
                }
            """.stripIndent().trim() + "\n"
            buildDir.file("build-logic/plugin-project-$name/src/main/java/plugin/$name/Plugin${upper}SettingsPlugin.java").text = """
                package plugin.$name;
                import org.gradle.api.Plugin;
                import org.gradle.api.initialization.Settings;
                public class Plugin${upper}SettingsPlugin implements Plugin<Settings> {
                    @Override public void apply(Settings target) {}
                }
            """.stripIndent().trim() + "\n"
        }
        buildDir.file("build-logic/plugin-project-a/src/main/xdl/plugin-a-types.xdls").text = """
            package plugin.a

            root Greeting {
              greeting {
                label: String
              }
            }
        """.stripIndent().trim() + "\n"
        buildDir.file("build-logic/plugin-project-a/src/main/xdl/plugin-a.xdl").text = """
            plugin {
              plugins ["plugin-b"]
              presets [
                mine: Settings {
                  plugins [ depRequest {} ]
                }
              ]
            }
        """.stripIndent().trim() + "\n"
        buildDir.file("build-logic/plugin-project-b/src/main/xdl/plugin-b.xdl").text = """
            plugin {
              presets [
                depRequest: PluginRequest {
                  id "plugin-b"
                }
              ]
            }
        """.stripIndent().trim() + "\n"
    }
}
