# xdl-gradle-sync

The module builds the `xdl-gradle-sync` program, which tells the XDL language server about a Gradle
build. It runs the build with Gradle over the Tooling API, computes the build's schema universes,
and writes them under the build's `.gradle/xdl/`, where the language server, `xdl-lsp`, reads them.
A universe is the set of schemas that a group of documents resolves against, such as the schemas
of the plugins that a build applies. The program also shows what a sync wrote, and deletes the files
of older syncs. This README is the program's user documentation.

The program runs only when someone runs it. A Gradle build writes nothing for the language server
otherwise.

## Usage

```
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
```

The program prints this text on standard output for `help`, `-h` or `--help`, and exits with `0`.
The command comes first. The options of a command may come before or after its build directory.
When an option is given twice, the last one counts. A second build directory, an option that the
command does not take, or a missing value is a usage error. The sections below give the details
that the text leaves out.

### `sync`

`sync <build-dir>` runs the build in `<build-dir>`, writes what it found, and exits. Give it
the directory of the root build, the directory that you open as the workspace in your editor.

The build runs on a Gradle distribution with the XDL integration, which reads `.gradle.xdl`
scripts and registers the model builders of the sync. Without `--gradle-installation`, `sync` runs
the build with the Gradle installation that holds the program, the one whose `tools/bin` you run it
from, whatever Gradle the build's wrapper pins. `./gradlew --print-tools-path`, run in the build,
prints the `tools` directory of the Gradle that the wrapper pins (see "Install").
`--gradle-installation <dir>` names another installation. A program that no installation holds,
such as the one of the install image of `installDist`, needs the option: without it, `sync` is a
usage error.

The sync covers the root build, every build that it includes and its `buildSrc`. It writes these
files under `<build-dir>/.gradle/xdl/`:

- `universes/<address>.json`, one file for each universe. The name is the first 16 hex digits of
  the SHA-256 of the file's bytes, so two identical universes share one file.
- `bootstrap/` and `derived/`, which hold copies of the schemas that the build resolves and that no
  directory of the workspace holds: the bootstrap schema of Gradle XDL, and the schemas and plugin
  descriptors of binary jars. The language server opens these copies.
- `lsp/multiverse-v<N>.manifest`, the manifest of the sync, which lists the universe files, one
  address per line. `<N>` is one more than the highest existing `<N>`.

The manifest is written last, and in one step, so the language server never reads a partly written
one. The server loads the manifest of the highest `<N>`, and loads it again when a newer one
appears. Each sync writes a new manifest, also when nothing changed, and deletes nothing. The older
manifests and their files stay until `gc` deletes them.

A plugin project is a project that applies the `xdl-gradle-plugin` plugin. The schemas of its
schema directory are read from that directory, and not copied. Run `sync` again after a change to
what the build resolves, such as a plugin applied, a build included or a dependency of a plugin
project. A schema edited in a plugin project needs no new sync. The universe of the plugin project
also sees a schema added to that directory, or deleted from it, with no new sync. The scripts that
apply the plugin see such a schema at the next load of the manifest, after a sync or the server's
`xdl.refreshSchemas` command.

The sync runs every build with the system property `xdl.sync.lenient=true`. With it, the syntax and
evaluation errors of a project's `build.gradle.xdl` do not fail the configuration of the project.
Gradle records them as problems of the build, and the sync reads the project. An error in the
settings script of the root build fails the sync. A build whose root project cannot be configured,
such as one whose build script throws, has no universe. The sync goes on with the other builds,
and its report line counts the build as skipped.

Two cases fail today, and are to change:

- Given a directory below the root build's, such as a subproject's, Gradle runs the root build, and
  the sync writes the universe files under the root build's directory. It writes the manifest under
  the directory it was given. The language server then finds no universe file there. When the build
  has isolated projects on, the sync fails instead, as in the next case.
- With isolated projects on, Gradle can answer a sync from its configuration cache, without
  computing the universes again. A universe file can then be missing, for example after you or
  `gc` deleted it. The sync then runs the build again with `--no-configuration-cache`, which Gradle
  refuses with isolated projects on. The sync fails with exit `1` and writes no manifest. Delete the
  configuration cache, `.gradle/configuration-cache/` in the build directory, and run `sync` again.

### `show`

`show <build-dir>` prints the universes that the latest manifest under `<build-dir>/.gradle/xdl/`
lists, in the order of its lines. It runs no Gradle.

With `--format tree`, the default, it prints a text tree on standard output:

```
multiverse  2 universes · 2 builds  (multiverse-v1.manifest)

● build-scripts  build=:  (root)
  ├─ selector config-scripts  **/*.gradle.xdl
  ├─ selector config-scripts  settings.gradle.xdl
  ├─ R3← :build-logic schemas (library)
  └─ member settings-bootstrap.xdls  [ro] gradle-bootstrap
● plugin-sources  build=:build-logic  proj=:
  ├─ selector plugin-sources  src/main/xdl/*.xdls,*.xdl
  └─ member settings-bootstrap.xdls  [ro] gradle-bootstrap
```

Each `●` line is a universe: its kind, the path of its build, `(root)` for the build scripts of the
root build, and the path of its project for a plugin project.

- A `build-scripts` universe is what the `.gradle.xdl` scripts of one build resolve against.
- A `plugin-sources` universe is what the schemas of one plugin project resolve against.

Under a universe, the lines are of three kinds.

- A `selector` line names a kind of files, a directory of the workspace relative to the build's
  directory, and the patterns of the files that the universe reads from it as they are on disk.
- An `R3←` line is the schema directory of another project, which the universe reads too: a plugin
  project that the build applies, or a project that a plugin project depends on. The line names its
  build path, followed by its project path when the project is not the root project of its build.
- A `member` line is a schema or a plugin descriptor that the build resolved, with `[ro]` when it is
  read-only, and with its owner, such as the jar it comes from.

With `--format html`, it prints an HTML page. The page has a flowchart, in which a build is a box,
a universe a node in it, and an `R3←` line a dashed edge from the plugin project's universe. It then
has a section for each universe, with its selectors and a table of its members. The page loads
Mermaid, which draws the flowchart, from `cdn.jsdelivr.net`. Offline, the page shows the text of the
flowchart under "diagram source". With `-o <file>`, `show` writes the page to `<file>`, and prints
`wrote <file>` on standard output. With `--format tree`, `-o` is ignored, and the tree goes to
standard output.

Without a manifest, `show` prints this message on standard error and exits with `1`. With a
manifest that it cannot read, it prints a warning first:

```
xdl-gradle-sync: no multiverse manifest under <build-dir>/.gradle/xdl/lsp; run `xdl-gradle-sync sync <build-dir>` first
```

A universe file that is missing, that cannot be read or that has another format version is left
out, with a warning on standard error.

### `gc`

`gc <build-dir>` deletes the files of older syncs under `<build-dir>/.gradle/xdl/`. It runs no
Gradle. It keeps as many manifests as `--keep` says, 1 by default, those of the highest `<N>`, and
deletes:

- the older manifests;
- the universe files that no kept manifest lists;
- the files under `bootstrap/` and `derived/` that no universe of a kept manifest uses, and then the
  empty directories under `derived/`, and `derived/` itself when it is left empty.

Without a manifest, `gc` keeps none, and deletes every universe file and every file under
`bootstrap/` and `derived/`. `gc` deletes nothing else: not the other files under `lsp/`, which the
language server writes, and no file outside `.gradle/xdl/`. With `-n` or `--dry-run`, it deletes
nothing, and prints what it would delete. `--keep` takes a whole number of at least 1.

A universe of a kept manifest that `gc` cannot read uses no file. `gc` prints a warning for it on
standard error, and deletes the files that only that universe uses.

`gc` deletes every universe file that no kept manifest lists, also one that a sync running at the
same time has written and not yet listed. Do not run `gc` while a `sync` of the same build runs.

On standard output, `gc` prints one line:

```
gc: removed 4 files — 1 manifest, 2 universes, 1 member; keeping 1 generation
gc (dry run): would remove 4 files — 1 manifest, 2 universes, 1 member; keeping 1 generation
gc: nothing to prune; keeping 1 generation
```

## Output and exit codes

Standard output carries the program's result: the report line of `sync`, the output of `show`, the
line of `gc`, or the usage text for `help`. A message goes to standard error as one line,
`xdl-gradle-sync: <message>`. A usage error prints its message and then the usage text there.

`sync` writes the output of Gradle to standard error. On success, it prints one line on standard
output, with the path of the manifest under the directory as given, and its counts:

```
wrote /home/me/my-build/.gradle/xdl/lsp/multiverse-v1.manifest (3 universes across 2 builds, 1 schema projects)
```

The counts are of the universe files that the manifest lists, of the builds that the sync covered,
skipped ones included, and of the plugin projects that have a universe. When a build was skipped,
the line ends with `; 1 build(s) skipped — could not be modelled` inside the parentheses. When
`sync` fails, it prints the message of the failure, then one `  caused by: <message>` line for each
other message of its causes.

| Exit | Meaning |
|---|---|
| `0` | success; `gc` exits with `0` also when there is no manifest |
| `1` | `sync` failed: the build directory does not exist, Gradle cannot be reached, the build failed, or a file cannot be written; or `show` found no manifest that it can read |
| `2` | a usage error |

A run that stops with a Java stack trace exits with `1` too, for example when `show` cannot write
the file of `-o`. So does a launcher that finds no `java`, or a `java` older than Java 17 (see
"Install").

## Examples

```sh
# Sync a build with the XDL distribution unpacked in ~/gradle-xdl, which holds the program.
$ ~/gradle-xdl/tools/bin/xdl-gradle-sync sync ~/my-build
wrote /home/me/my-build/.gradle/xdl/lsp/multiverse-v1.manifest (3 universes across 2 builds, 1 schema projects)

# Draw the universes of the last sync, then open the page in a browser.
$ xdl-gradle-sync show ~/my-build --format html -o /tmp/universes.html
wrote /tmp/universes.html

# See what gc would delete, keeping the last two syncs, then delete it.
$ xdl-gradle-sync gc ~/my-build --keep 2 --dry-run
gc (dry run): would remove 3 files — 1 manifest, 2 universes, 0 members; keeping 2 generations
$ xdl-gradle-sync gc ~/my-build --keep 2
gc: removed 3 files — 1 manifest, 2 universes, 0 members; keeping 2 generations
```

## Install

The XDL-integrated Gradle distribution ships the program in its `tools/` directory: the launcher is
`tools/bin/xdl-gradle-sync` of the Gradle installation, and its jars are in `tools/lib/`.
`./gradlew --quiet --print-tools-path`, run in a build, prints the absolute path of the `tools`
directory of the Gradle that the build's wrapper runs, on one line, with no daemon. Put its `bin`
directory on `PATH` to run the program as `xdl-gradle-sync`.

`./gradlew :xdl-sync:installDist` builds an install image of the program too, whose launcher is
`platforms/dsl/xdl-sync/build/install/xdl-gradle-sync/bin/xdl-gradle-sync`. No installation holds
it, so its `sync` needs `--gradle-installation`. This build does not publish the program.

The launcher runs the `java` of `JAVA_HOME`, else the one on `PATH`, which must be Java 17 or later.
Without a `java`, it prints an error on standard error and exits with `1`, with nothing on standard
output. An older `java` refuses the classes of the program with an `UnsupportedClassVersionError`,
and exits with `1`.

## For maintainers

The program drives the sync. The universes are computed inside the Gradle daemon by the model
builders of [`:xdl-tooling-builders`](../xdl-tooling-builders/README.md), which the distribution
registers in each build, and composed and written there by the build action of this module,
`CollectMultiverse`, whose classes the daemon loads from the classpath of the program. The files
are in the format of `:xdl-lsp-manifest`, a module of the XDL repository, which the program and the
action write and read through that module.

Production dependencies: `:xdl-tooling-models`, `:xdl-lsp-manifest` and the Tooling API, the project
`:tooling-api`, with `slf4j-nop` at run time. What the program takes from each is in the comments
of `build.gradle.kts`. `distributions-full` puts the program in `tools/`, with the shaded jar of the
Tooling API (`distributionTools` in its build script).

The design facts of the program are in the comments of `src/main/kotlin/xdl/gradle/sync/`, each at
the declaration that makes it true, and those of the build action in
`src/main/kotlin/xdl/gradle/model/`. The usage above is the command-line contract.
`ReadmeUsageSpec` asserts that its usage block is the program's `USAGE` text.

| Fact | Home |
|---|---|
| The design of the sync: the build action, the registration of the builders, what each universe holds, the generations and their pruning, the decisions behind the command line, the test harness and the builds the sync covers | `platforms/dsl/docs/xdl/xdl-gradle-sync.md` |
| The files that a sync writes, and where the code does not meet the format | `docs/specs/multiverse-manifest.md` |
| The facts of the command line that `USAGE` leaves out, the exit code of an exception that escapes `main`, and the two behaviors of `sync` to change | `main` in `Main.kt` |
| Why the program runs from a function that takes its output streams, and why a failure prints its whole cause chain | `runSync` and `runSyncCommand` |
| The run of the build, where the files go, and the retry after a configuration cache hit, with their `TODO`s | `performSync` in `Sync.kt` |
| The lenient property, and why the program spells its name | `LENIENT_SYNC_PROPERTY` |
| The installation that holds the program, the default of `--gradle-installation` | `installationHolding` and `shippingInstallation` in `Installation.kt` |
| The build action, its result, and the mapping of the models to the format | `CollectMultiverse`, `SyncResult` and `MultiverseAssembler`; `../xdl-tooling-builders/README.md` |
| The renderings of `show`, their order, and why Mermaid is not bundled | `Show` |
| What `gc` keeps and deletes, and the warning for a universe it cannot read | `Gc.run`, with its `TODO`s |
| The distribution of the golden tests, and why they pass it with `--gradle-installation` | `DistributionUnderTest`, in `src/integTest/kotlin/` |

`./gradlew :xdl-sync:test` runs the unit tests, in `src/test/kotlin/`. `ShowSpec` and `GcSpec` run
`show` and `gc` over hand-written files, with no Gradle. `InstallationSpec` checks how the program
finds the installation that holds it, and `MultiverseAssemblerSpec` the mapping of the models to the
universes. `ReadmeUsageSpec` checks the usage block above. `./gradlew :xdl-sync:forkingIntegTest`
runs `SyncGoldenSpec` and `LenientSyncGoldenSpec`, in `src/integTest/kotlin/`, which sync real builds
with the distribution under test; the scenarios of `SyncGoldenSpec` are in
`src/integTest/resources/sync-scenarios/`, in the format of `SyncScenarioLoader`. What each test
class checks is in its doc comment.
