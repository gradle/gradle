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

package xdl.gradle.sync

import xdl.lsp.manifest.ManifestLayout
import xdl.lsp.manifest.MultiverseRead
import java.io.File
import kotlin.system.exitProcess

private const val EXIT_OK = 0
private const val EXIT_FAILURE = 1
private const val EXIT_USAGE = 2

/**
 * The name of the program, which opens each message line. It is the `applicationName` of
 * `platforms/dsl/xdl-sync/build.gradle.kts`.
 */
private const val PROGRAM = "xdl-gradle-sync"

/**
 * Runs the `xdl-gradle-sync` program, whose command line is [USAGE].
 *
 * These facts of the contract are not in [USAGE]:
 *
 * - The program writes a message to standard error as one line, `xdl-gradle-sync: <message>`. After the message of a
 *   usage error, it prints [USAGE] there. `help`, `-h` and `--help` print [USAGE] on standard output.
 * - Without `--gradle-installation`, `sync` runs the build with the Gradle installation that holds the program
 *   ([shippingInstallation]). Outside an installation, `sync` without the option is a usage error.
 * - `sync` writes the output of Gradle to standard error. On standard output, it writes one line that names the
 *   manifest and counts the universes, the builds and the projects with a plugin-sources universe. The line also
 *   counts the skipped builds when there is one.
 * - When `sync` fails, the program prints the message of the failure, then the other messages of its causes, each on
 *   a line of its own.
 * - `show` and `gc` write each warning of [MultiverseRead] to standard error as a message. A warning about a universe
 *   does not stop them.
 * - Without a manifest, `show` exits with 1, and `gc` exits with 0.
 * - Like `sync`, `skills` without `--gradle-installation` uses the installation that holds the program, and is a usage
 *   error outside one. It reads that installation's `tools/skills`, and on standard output writes one line counting the
 *   skills installed, the links created, and the managed names removed. It fails with 1 (and makes no change) when the
 *   installation ships no skills, or when the source overlaps the destination; on a filesystem without symbolic links
 *   it installs the skills, skips the links with a warning, and exits 0. See [performSkills].
 *
 * When an exception escapes [runSync], for example when `show` cannot write the file of `-o`, the JVM prints its stack
 * trace and exits with 1.
 *
 * Two behaviors of `sync` are to change. Under isolated projects, it fails when the universe files are missing after a
 * configuration cache hit. Given the directory of a subproject, it writes the manifest under another directory than
 * the universe files that it lists. See the `TODO`s of [performSync].
 */
fun main(args: Array<String>) {
    exitProcess(runSync(args, System.out, System.err))
}

/**
 * The exit code of the program on [args]. Writes its output to [stdout] and [stderr].
 *
 * It takes its output streams as parameters, and is `internal`, so that a test runs the program in-process.
 */
internal fun runSync(args: Array<String>, stdout: Appendable, stderr: Appendable): Int {
    val command = try {
        parseArgs(args)
    } catch (e: UsageError) {
        stderr.appendMessageLine(e.message).append(USAGE)
        return EXIT_USAGE
    }
    return when (command) {
        Command.Help -> {
            stdout.append(USAGE)
            EXIT_OK
        }
        is Command.Sync -> runSyncCommand(command, stdout, stderr)
        is Command.Show -> runShowCommand(command, stdout, stderr)
        is Command.Gc -> runGcCommand(command, stdout, stderr)
        is Command.Skills -> runSkillsCommand(command, stdout, stderr)
    }
}

private fun runSyncCommand(command: Command.Sync, stdout: Appendable, stderr: Appendable): Int = try {
    val report = performSync(command.buildDir, command.gradleInstallation, stderr)
    stdout.append("wrote ").append(report.manifest.toString())
        .append(" (").append(report.universes.toString()).append(" universes across ")
        .append(report.builds.toString()).append(" builds, ")
        .append(report.schemaProjects.toString()).append(" schema projects")
    if (report.skipped > 0) stdout.append("; ").append(report.skipped.toString()).append(" build(s) skipped — could not be modelled")
    stdout.append(")\n")
    EXIT_OK
} catch (e: Exception) {
    // Deliberate: the program prints the messages of the whole cause chain, and not only the first. The Tooling API
    // wraps the cause of a failure, such as a failure of the build action in the daemon, in exceptions of its own.
    val messages = generateSequence<Throwable>(e) { it.cause }
        .map { it.message ?: it.toString() }
        .distinct()
        .toList()
    stderr.appendMessageLine(messages.first())
    messages.drop(1).forEach { stderr.append("  caused by: ").append(it).append('\n') }
    EXIT_FAILURE
}

private fun runShowCommand(command: Command.Show, stdout: Appendable, stderr: Appendable): Int {
    val mv = MultiverseRead.load(command.buildDir, messageSink(stderr))
    if (mv == null) {
        stderr.appendMessageLine(
            "no multiverse manifest under ${ManifestLayout.lspDir(command.buildDir).path}; " +
                "run `xdl-gradle-sync sync ${command.buildDir.path}` first",
        )
        return EXIT_FAILURE
    }
    when (command.format) {
        ShowFormat.TREE -> stdout.append(Show.renderTree(mv))
        ShowFormat.HTML -> {
            val html = Show.renderHtml(mv)
            if (command.output != null) {
                command.output.writeText(html)
                stdout.append("wrote ").append(command.output.path).append('\n')
            } else {
                stdout.append(html)
            }
        }
    }
    return EXIT_OK
}

private fun runGcCommand(command: Command.Gc, stdout: Appendable, stderr: Appendable): Int {
    val r = Gc.run(command.buildDir, command.keep, command.dryRun, messageSink(stderr))
    val lead = if (r.dryRun) "gc (dry run): would remove" else "gc: removed"
    if (r.deletedCount == 0) {
        stdout.append("gc: nothing to prune; keeping ").append(plural(r.keptManifests.size, "generation")).append('\n')
    } else {
        stdout.append(lead).append(' ').append(plural(r.deletedCount, "file"))
            .append(" — ").append(plural(r.deletedManifests.size, "manifest"))
            .append(", ").append(plural(r.deletedUniverses.size, "universe"))
            .append(", ").append(plural(r.deletedMembers.size, "member"))
            .append("; keeping ").append(plural(r.keptManifests.size, "generation")).append('\n')
    }
    return EXIT_OK
}

private fun runSkillsCommand(command: Command.Skills, stdout: Appendable, stderr: Appendable): Int {
    val result = try {
        performSkills(command.projectDir, command.gradleInstallation, stderr)
    } catch (e: SkillsError) {
        stderr.appendMessageLine(e.message)
        return EXIT_FAILURE
    }
    val links = if (result.linksSkipped != null) {
        "links skipped — copy the skill directories into .claude/skills to use them"
    } else {
        "${result.linkedCount} linked in .claude/skills"
    }
    stdout.append("installed ").append(plural(result.installed.size, "skill"))
        .append(" into .agents/skills (").append(links)
        .append(", ").append(result.removedCount.toString()).append(" removed)\n")
    result.failures.forEach { stderr.appendMessageLine(it) }
    return if (result.failures.isEmpty()) EXIT_OK else EXIT_FAILURE
}

internal fun Appendable.appendMessageLine(message: String?): Appendable =
    append(PROGRAM).append(": ").append(message).append('\n')

/** The sink of the warnings of [MultiverseRead], which carry no program name. */
private fun messageSink(stderr: Appendable): (String) -> Unit = { stderr.appendMessageLine(it) }

internal fun plural(n: Int, noun: String): String = "$n $noun" + if (n == 1) "" else "s"

/** The format of the output of `show`, which `--format` selects. */
internal enum class ShowFormat { TREE, HTML }

/** The command that [parseArgs] reads from the command line: `help`, or a verb with its arguments. */
private sealed interface Command {
    data object Help : Command
    data class Sync(val buildDir: File, val gradleInstallation: File) : Command
    data class Show(val buildDir: File, val format: ShowFormat, val output: File?) : Command
    data class Gc(val buildDir: File, val keep: Int, val dryRun: Boolean) : Command
    data class Skills(val projectDir: File, val gradleInstallation: File) : Command
}

/**
 * The failure of [parseArgs] for a command line that is not valid, with the reason as its message. [runSync] prints
 * the message and [USAGE] on standard error.
 */
private class UsageError(message: String) : RuntimeException(message)

private fun parseArgs(args: Array<String>): Command =
    when (val verb = args.firstOrNull()) {
        null -> throw UsageError("missing command")
        "-h", "--help", "help" -> Command.Help
        "sync" -> parseSync(args.drop(1))
        "show" -> parseShow(args.drop(1))
        "gc" -> parseGc(args.drop(1))
        "skills" -> parseSkills(args.drop(1))
        else -> throw UsageError("unknown command: $verb")
    }

@Suppress("ThrowsCount") // Each throw is one usage error of the command line, with its own message.
private fun parseSync(args: List<String>): Command.Sync {
    var buildDir: File? = null
    var gradleInstallation: File? = null
    var i = 0
    while (i < args.size) {
        when (val a = args[i]) {
            "--gradle-installation" -> {
                gradleInstallation = File(args.getOrNull(i + 1) ?: throw UsageError("--gradle-installation requires a path"))
                i += 2
            }
            else -> {
                buildDir = buildDirArgument(a, buildDir)
                i += 1
            }
        }
    }
    return Command.Sync(
        buildDir = buildDir ?: throw UsageError("sync requires a build directory"),
        gradleInstallation = gradleInstallation ?: shippingInstallation()
            ?: throw UsageError("sync requires --gradle-installation when the program runs outside a Gradle installation"),
    )
}

@Suppress("ThrowsCount") // Each throw is one usage error of the command line, with its own message.
private fun parseShow(args: List<String>): Command.Show {
    var buildDir: File? = null
    var format = ShowFormat.TREE
    var output: File? = null
    var i = 0
    while (i < args.size) {
        when (val a = args[i]) {
            "--format" -> {
                format = when (args.getOrNull(i + 1)) {
                    "tree" -> ShowFormat.TREE
                    "html" -> ShowFormat.HTML
                    null -> throw UsageError("--format requires tree|html")
                    else -> throw UsageError("unknown format: ${args[i + 1]} (expected tree|html)")
                }
                i += 2
            }
            "-o", "--output" -> {
                output = File(args.getOrNull(i + 1) ?: throw UsageError("$a requires a path"))
                i += 2
            }
            else -> {
                buildDir = buildDirArgument(a, buildDir)
                i += 1
            }
        }
    }
    return Command.Show(
        buildDir = buildDir ?: throw UsageError("show requires a build directory"),
        format = format,
        output = output,
    )
}

@Suppress("ThrowsCount") // Each throw is one usage error of the command line, with its own message.
private fun parseGc(args: List<String>): Command.Gc {
    var buildDir: File? = null
    var keep = 1
    var dryRun = false
    var i = 0
    while (i < args.size) {
        when (val a = args[i]) {
            "--keep" -> {
                keep = (args.getOrNull(i + 1) ?: throw UsageError("--keep requires a number"))
                    .toIntOrNull() ?: throw UsageError("--keep requires a number")
                if (keep < 1) throw UsageError("--keep must be at least 1")
                i += 2
            }
            "-n", "--dry-run" -> { dryRun = true; i += 1 }
            else -> {
                buildDir = buildDirArgument(a, buildDir)
                i += 1
            }
        }
    }
    return Command.Gc(
        buildDir = buildDir ?: throw UsageError("gc requires a build directory"),
        keep = keep,
        dryRun = dryRun,
    )
}

@Suppress("ThrowsCount") // Each throw is one usage error of the command line, with its own message.
private fun parseSkills(args: List<String>): Command.Skills {
    var projectDir: File? = null
    var gradleInstallation: File? = null
    var i = 0
    while (i < args.size) {
        when (val a = args[i]) {
            "--gradle-installation" -> {
                gradleInstallation = File(args.getOrNull(i + 1) ?: throw UsageError("--gradle-installation requires a path"))
                i += 2
            }
            else -> {
                projectDir = buildDirArgument(a, projectDir)
                i += 1
            }
        }
    }
    return Command.Skills(
        projectDir = projectDir ?: throw UsageError("skills requires a project directory"),
        gradleInstallation = gradleInstallation ?: shippingInstallation()
            ?: throw UsageError("skills requires --gradle-installation when the program runs outside a Gradle installation"),
    )
}

/**
 * The build directory that the argument [arg] names. [previous] is the build directory that an earlier argument
 * named, or null when none did.
 */
private fun buildDirArgument(arg: String, previous: File?): File {
    if (arg.startsWith("-")) throw UsageError("unknown option: $arg")
    if (previous != null) throw UsageError("unexpected extra argument: $arg")
    return File(arg)
}

/**
 * The command line, which the program prints on standard output for `help`, and on standard error after the message
 * of a usage error. A test asserts that the user documentation shows it verbatim.
 */
private val USAGE = """
    Usage: xdl-gradle-sync <command> [options]

    Discovers the schema universes of a Gradle build over the Tooling API and writes them,
    content-addressed, under <build-dir>/.gradle/xdl/, with a multiverse manifest the xdl LSP loads.

    Commands:
      sync   <build-dir>     Discover and write universes.
      show   <build-dir>     Render the discovered universes (text tree or HTML).
      gc     <build-dir>     Prune stale sync generations.
      skills <project-dir>   Install the distribution's agent skills into the project.
      help                   Show this help.

    sync options:
      --gradle-installation <dir>   Drive this Gradle installation (default: the one this program ships in).

    show options:
      --format tree|html            Output format (default: tree, to stdout).
      -o, --output <file>           Write HTML to <file> instead of stdout.

    gc options:
      --keep <N>                    Keep the N most recent manifest generations (default: 1).
      -n, --dry-run                 Report what would be pruned without deleting anything.

    skills options:
      --gradle-installation <dir>   Install the skills of this Gradle installation (default: the one this program ships in).

    skills copies each skill into <project-dir>/.agents/skills and links it from <project-dir>/.claude/skills.
    It REMOVES the existing skill directories and links at those names before reinstalling them.

    Exit codes: 0 ok · 1 build/connection or read failure · 2 usage error
""".trimIndent() + "\n"
