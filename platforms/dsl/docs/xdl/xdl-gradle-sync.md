# `xdl-gradle-sync`: the schema universes of a build, discovered over the Tooling API

Status: normative, implemented, with the deviations that §4, §6 and §7 state, and the open
questions of §3 and §5.1.

This document specifies the sync of a Gradle build for the language server. The `xdl-gradle-sync`
program, of `:xdl-sync`, drives the build over the Tooling API, and the model builders of
`:xdl-tooling-builders` and the build action of `:xdl-sync` compute the schema universes of the
build in its Gradle daemon. The format of the files that they write is
`docs/specs/multiverse-manifest.md`.

## 0. Overview

The schema universes of the language server are discovered by an explicit, user-run CLI,
`xdl-gradle-sync sync <build-dir>`. It drives the target build over the Tooling API, and computes
every schema universe inside the daemon. The distribution registers the model builders in each
build, and the build action of the sync requests them per build and, in parallel, per project. The
result is content-addressed, human-readable universe JSON, which the daemon writes, plus a
multiverse manifest, which the CLI writes, under the build's `.gradle/xdl/`. The language server
reads them, and loads them again when a newer manifest appears. The XDL Gradle scripting-language
integration writes no manifest, and the builders that the distribution registers build nothing
until a sync requests a model. Its one hand-off to this tool is the universe
composition that it computes for its own registry assembly, which it freezes in the Build-scoped
`UniverseCompositionHolder`. The builders then read the build's own answer, and do not derive it
again.

The alternative, an emission of the universes during the settings evaluation of every build, would
make every build pay for the language server. With the sync, the settings evaluation only freezes in
memory a value that it computes anyway. Building the models, the JSON and the manifest cost
nothing unless someone runs the sync.

## 1. Architecture & data flow

```
            developer runs          Tooling API: a BuildAction
  ┌──────────────────────┐  connect  ┌──────────────────────────────────────────────┐
  │  xdl-gradle-sync     │ ────────▶ │  the daemon of the target build              │
  │  (CLI, TAPI client)  │           │  (XDL-integrated distribution)               │
  │                      │           │  lib/plugins/ of the distribution            │
  │  • GradleConnector   │           │   ├─ UniverseBuilderServices (registers)     │
  │  • CollectMultiverse │           │   ├─ MultiverseFragmentBuilder (per build)   │
  │  • manifest write    │   sends   │   └─ SchemaSourcesModelBuilder (per project) │
  │                      │ ────────▶ │  the CLI's classpath, for the action         │
  │                      │ ◀──────── │   └─ CollectMultiverse (the action: composes │
  │                      │ addresses │      the universes, writes their files)      │
  └──────────┬───────────┘           │                                              │
             │                       └──────────────────────┬───────────────────────┘
             ▼ writes                                       ▼ writes
  <build>/.gradle/xdl/
    ├─ universes/<contentAddr>.json     ← one human-readable JSON per universe (daemon)
    ├─ bootstrap/, derived/             ← the text of the resolved members (daemon)
    └─ lsp/
       └─ multiverse-v<N>.manifest      ← text, one universe content-address per line (CLI)

  xdl-lsp  ── ManifestWatcher: watches lsp/ for a newer multiverse-v*.manifest
           ── MultiverseLoader: maps the universes it lists onto the contexts (ContextSet)
```

**Division of labor**

| Concern | Where | Notes |
|---|---|---|
| Drive the build, send the action, write the manifest | `:xdl-sync` (CLI, TAPI client) | the only module of the integration with a dependency on `:tooling-api` |
| Compose a build's universes in the daemon, write the universe files | `:xdl-sync`, whose `BuildAction` the daemon loads from the classpath of the CLI | `CollectMultiverse` and `MultiverseAssembler` (§5.1) |
| Compute a build's universes in the daemon | `:xdl-tooling-builders` (registered by the distribution) | reuses `:xdl-runtime`; two `ToolingModelBuilder`s and the services that register them (§2) |
| The models that cross the Tooling API | `:xdl-tooling-models` | interfaces, which the builders implement and the action reads (§2) |
| Schema discovery / universe-composition primitives | `:xdl-runtime` (+ `:xdl-api`) | `SchemaArtifacts`, `ClasspathSchemaLoader`, `BootstrapSchemas`, `UniverseComposer` → `UniverseComposition`/`UniverseCompositionHolder` (the frozen hand-off types, in `:xdl-api`) |
| Consume the manifest, route universes into the editor | `:xdl-lsp` (`ManifestWatcher`, `MultiverseLoader`) | reads the files through `:xdl-lsp-manifest` |
| Route `.gradle.xdl`, host XDL runtime | the provider of the distribution (`:xdl-provider`) | writes no universe; it freezes its composition (§0) |

## 2. Modules

- **`:xdl-sync`** (`platforms/dsl/xdl-sync`): the program `xdl-gradle-sync`, which the
  distribution ships in `tools/`, with the launcher `tools/bin/xdl-gradle-sync` and the jar
  `gradle-xdl-sync` in `tools/lib/`. It is not published. It also holds the `BuildAction`
  `CollectMultiverse`, with `MultiverseAssembler`, which composes the universes and writes their
  files through `:xdl-lsp-manifest` (§5.1), and the result of the action, `SyncResult`. Its
  dependencies, and what it takes from each, are in the comments of
  `platforms/dsl/xdl-sync/build.gradle.kts`. In `tools/lib/`, the program takes the Tooling API as
  its shaded jar, `gradle-tooling-api-shaded` (`configureAsDistributionToolClasspath` in
  `DistributionToolsExtension.kt`). The program writes no JSON in its own process. The build
  action writes the universe files in the daemon, through `:xdl-lsp-manifest` and the codec of
  `:xdl-json` (§5.1).

- **`:xdl-tooling-builders`** (`platforms/dsl/xdl-tooling-builders`): the part that the
  distribution runs in the daemon of the synced build, from its jar in `lib/plugins/`. It holds:
  - the daemon-side implementations of the models;
  - the two `ToolingModelBuilder`s, `MultiverseFragmentBuilder` for a build and
    `SchemaSourcesModelBuilder` for a project;
  - `UniverseBuilderServices`, which registers them (§5.2).

  It takes `:xdl-lsp-manifest` `compileOnly`, for constants of the format. Its dependencies, and
  what it takes from each, are in the comments of
  `platforms/dsl/xdl-tooling-builders/build.gradle.kts`. It is not published.

- **`:xdl-tooling-models`** (`platforms/dsl/xdl-tooling-models`): the model interfaces that cross
  the Tooling API. Its jar is in `lib/plugins/` and in `tools/lib/`. It takes the Kotlin standard
  library `compileOnly`, so that a client of the Tooling API takes the models with no Kotlin.

The model interfaces are in a leaf module of their own, as those of the declarative DSL are in
`declarative-dsl-tooling-models`. The program takes them without the builders and the projects of
Gradle that the builders depend on. The build action is in the program's module, and not beside
the builders: the daemon loads it from the classpath of the client, so `lib/` holds no jar of
`:xdl-lsp-manifest` or `:xdl-json`, which only the action uses.

## 3. The universe JSON (content-addressable, human-readable)

> **The format is specified elsewhere.** `docs/specs/multiverse-manifest.md` is the normative
> document: the disk layout, the manifest, content addressing, the universe document with its
> kinds, selector roles and member fields, byte determinism, the version policy and the decode
> policy. `:xdl-lsp-manifest` is the code that enforces it. This section gives the reasons of the
> design that the producer follows, and does not restate the fields.

One file per universe, named by the content address of its exact bytes
(`docs/specs/multiverse-manifest.md` §3). Two byte-identical universes collapse to one file, and a
consumer that keys its state on the address keeps it across a sync that changes nothing.

- **The kind, the build and the project** of a universe give `:xdl-lsp` the context that a
  document routes to. The selectors route the files of the context, and the members feed its
  registry and the writability of its diagnostics.
- **Live directories are selectors, and only resolved documents are members.** A plugin-sources
  universe gives its own schema directory as a `source` selector. Every view of the sources of
  another project, from a plugin-sources universe or from a build-scripts universe, is a `library`
  selector. The members are the documents that the build resolved and that no live directory of the
  workspace holds: the bootstrap schemas, and the schemas and descriptors of binary jars. So a
  schema edited, added or removed under a selector changes no universe file. The address of a
  universe changes only when what the build resolves changes. Members that listed the source files
  would change the address, and require a new sync, at each schema added.
- **What is live today.** `:xdl-lsp` routes the files of a `source` selector by its glob as they
  appear, with no new sync. It lists the directory of a `library` selector each time it loads the
  manifest (`docs/specs/multiverse-manifest.md` §3). A schema added to a library directory, or
  removed from it, then reaches the consuming universe at the next load, after a sync or the
  `xdl.refreshSchemas` command. An edit to an existing schema there is live. Whether a `library`
  selector should be live like a `source` selector, so that a new schema of an included build
  reaches the consuming universe with no new sync, is an open question.
- **Writability is its own fact.** A document of a dependency can be editable: the files of a
  `library` selector are the live sources of another project of the workspace. So the format gives a
  member a read-only flag apart from its role. `:xdl-lsp` keys the suppression of diagnostics on
  writability, not on role (`docs/specs/multiverse-manifest.md` §4.3).
- **The sources of another project reach a universe through selectors.** The daemon knows the
  project that owns each schema root of a classpath (`SchemaRoot` in `:xdl-runtime`), so the producer
  needs no handshake with that project and guesses no file name. A plugin-sources universe gives a
  dependency on another project a `library` selector that names its owner by build path and project
  path. `MultiverseAssembler` sets the root of the selector to the `source` directory of the owner's
  plugin-sources universe. It also folds the `source` selectors of the projects that a build applies
  into the build's build-scripts universe (§5.3). A schema root that no project owns, the jar of a
  binary dependency, has no live directory. Its schemas and descriptors are read-only members that
  carry their text (`derivedMembers` and `descriptorMembers` in `DerivedMembers.kt`). A `library`
  selector whose owner has no plugin-sources universe adds no schema today; see
  `docs/specs/multiverse-manifest.md` §4.2.
- **The bootstrap schema** is a resource of `:xdl-runtime` (`BootstrapSchemas`), outside
  `META-INF/xdl/`. A build-scripts universe takes the bootstrap schemas from the composition of its
  build, the distribution's when the build froze it. A plugin-sources universe takes the copy that
  the builders run with (`bootstrapMembers`). Each is a member that carries its text.
  `MultiverseAssembler` writes the text to `.gradle/xdl/bootstrap/` in the daemon, in the action
  that writes the universe files (`docs/specs/multiverse-manifest.md` §1). A consumer then opens,
  hovers and navigates it as a file. Whether the bootstrap schema should reach a universe as a
  schema of the classpath, through the path of every other schema, is an open question.

## 4. The manifest and the lifecycle of a generation

The name, the atomic write and the content of the manifest are specified in
`docs/specs/multiverse-manifest.md` §2 and §3. The decisions behind them are here.

- **A generation per sync.** Each sync writes `lsp/multiverse-v<N>.manifest`, which lists the
  addresses of its universes, with `<N>` one above the highest existing one. The manifest is the
  last write of the sync, so it lists only universe files that exist. A consumer that loads the
  highest `<N>` then never reads a partly written generation, nor one that lists a missing file.
  The code does not meet this today when `sync` is given a directory below the root build's (§6).
- **No sync prunes.** Each sync adds a generation, and leaves the older manifests and universe
  files in place. They are cheap to keep, human-readable and diffable. The `gc` command deletes
  them when someone runs it (§6).
- **A counter.** A counter in the name, and not a modification time or a file written over in
  place, gives a consumer a cheap test of whether a newer generation exists. It also makes one
  atomic move the unit that publishes a generation.

## 5. In-daemon computation mechanism

### 5.1 The build action

The CLI sends one `BuildAction`, `CollectMultiverse`, which runs in the daemon of the build. It
requests the build-scripts model (`MultiverseFragment`) of the root project of the root build and
of each editable build, `buildSrc` included, build by build. It then requests the plugin-sources
model (`SchemaSourcesFragment`) of every project of those builds through `BuildController.run`,
which runs the requests in parallel where the build allows it. It composes the universes with
`MultiverseAssembler`, writes their files with `UniverseFiles`, and returns their content addresses
to the CLI in a `SyncResult`. Why the plugin-sources universe is a model of each project is in the
doc comment of `SchemaSourcesFragment`. Why the action requests every project, and why it writes
the files in the daemon, are in the comments of `CollectMultiverse`.

A build whose model fails, as when its configuration fails or it has no builder, is skipped, and the
action goes on with the other builds. A skipped build has no universe in the files, and only
`SyncResult.skippedBuildCount` counts it. Whether the files should record it, as a universe that
marks a boundary that the sync could not model, is an open question. Recording it would need a
field in the model, a change of the format with a new `FORMAT_VERSION`, and support in the
language server.

### 5.2 Registering the builders: services of the distribution

The distribution registers the builders, and the CLI injects nothing into the build: it writes no
init script, and sends only the build action, whose classes the daemon loads from the classpath of
the CLI (§5.1).

`UniverseBuilderServices`, in `:xdl-tooling-builders`, is a `GradleModuleServices` of the jar in
`lib/plugins/`, which Gradle's `DefaultServiceLocator` finds through the `META-INF/services` entry
of the module. It registers the two builders in the build-scoped tooling model registry of each
build of the build tree, `buildSrc` and included builds among them. How the model request of a
project finds the builders of its build, and why the registration builds nothing else, are in its
doc comment. The registration is in the builders' module, and not among the services of
`:xdl-provider`, which `:launcher` reaches, so that the builders stay off the runtime of a client.

In a build that no client syncs, the registration builds the two builders, which read nothing
(principle 1 of `README.md` beside this document).

### 5.3 What the builders compute (reusing `:xdl-runtime`)

The builders read every schema through `:xdl-runtime`: `BootstrapSchemas` for the bootstrap
schemas, `SchemaArtifacts.schemaRoots` for the schema roots of a classpath with their owning
component, `ClasspathSchemaLoader` for the schemas of a root and the descriptors of a jar, and
`UniverseComposer` for the composition of a build
(`platforms/dsl/docs/xdl/builtin-ecosystem-schemas.md`, "The universe composition and the
sync/LSP hand-off"). They build no registry and evaluate nothing. A universe holds selectors,
members and, on a build-scripts universe, the plugin defaults of the build, and the language server
assembles the registry of each. `SettingsRegistryAssembler`,
which assembles the registry of a build, is the runtime's reader of the composition, and the
builders never call it. The model stays small and the builders cheap, and every diagnostic of a
universe is the language server's.

Per universe kind:

- **build-scripts**: one for each build, the root build, an included build or `buildSrc`, which
  `MultiverseFragmentBuilder` builds as the model of the root project of the build. Its selectors
  are a `config` selector over `**/*.gradle.xdl` under the root directory of the build, and a
  `defaults` selector for each layer. The `config` selector lists the scripts of the build as its
  `paths`. Its members, its applied builds and its plugin defaults come from the composition that
  the settings evaluation of the build froze. When the build froze none, or the builder cannot read
  it, they come from a composition of the live settings state. The members are the bootstrap schemas
  and the schemas of the external roots of the settings plugin classpath (`buildScriptsMembers`).
  The assembler folds in the sources of a project on that classpath instead. The presets of the
  plugins are left out, since the format has no field for them (`docs/specs/multiverse-manifest.md`
  §4.4). The rules of the two compositions are in the doc comment of `MultiverseFragmentBuilder`.
- **plugin-sources**: one for each project with an `xdlCodegen` task and an existing schema
  directory, which `SchemaSourcesModelBuilder` builds. Its selectors are a `source` selector over
  the task's `schemasDir`, and the `generated` selectors over the packed copies of the schemas and
  descriptors. It also has a `library` selector for each project of its `runtimeClasspath` that has
  a schema root. Its members are the bootstrap schemas, and the schemas and descriptors of the
  external jars of its `runtimeClasspath`. The rules are in the doc comment of
  `SchemaSourcesModelBuilder`.

`MultiverseAssembler` then composes the universes of the build tree. The rule of each step is in the
doc comment of its function in `MultiverseAssembler`:

- a plugin-sources universe takes the root directory of its build;
- the root of each `library` selector becomes the `source` directory of its owner;
- a project dependency with no `library` selector gets one, such as a project that ships a
  descriptor and no schema;
- each build-scripts universe gets the `source` selectors of the projects on the settings plugin
  classpath of the build, transitively, as `library` selectors. So a build sees the sources of the
  plugins it applies and of their dependencies, and of no other project.

## 6. The command line

The command line of the program is its usage text, `USAGE` in `Main.kt` of `:xdl-sync`.
The facts of the contract that the text leaves out are in the doc comment of `main` there: the
output channels, the messages, and the exit code of each case. This section gives the decisions
behind the command line.

- **A verb first.** The command line opens with a verb, `sync`, `show`, `gc` or `help`, and each
  verb takes options of its own. A new command is a new verb, which leaves the options of the
  other verbs as they are.
- **One generation for each run of `sync`.** `sync` runs the build, writes one generation (§4) and
  exits. It runs the build a second time only when a universe file that the first run lists is
  missing (`performSync` in `Sync.kt`). It watches nothing. The person who runs it, or an editor,
  decides when to sync again. The language server loads each new manifest by itself (§1).
- **The distribution of the build.** `sync` connects with `GradleConnector.forProjectDirectory` on
  the directory it is given. `--gradle-installation` maps to `useInstallation`. Without it, `sync`
  runs the build with the Gradle installation that holds the program, whatever the build's wrapper
  pins: the program finds it from its own jar, under the `tools/lib/` of the installation
  (`shippingInstallation` in `Installation.kt`). Outside an installation, `sync` without the option
  is a usage error. The installation is the one that the build's wrapper runs when an editor finds
  the program through `./gradlew --print-tools-path`. The build needs a distribution with the XDL
  integration, whose builders the action requests; the tests pass the distribution under test with
  `--gradle-installation` (§8).
- **Lenient project scripts.** `sync` runs every build with the system property
  `LENIENT_SYNC_PROPERTY` of `Sync.kt` set to `true`. Under it, the provider reports the problems
  of a project script and does not fail the configuration of the project
  (`XdlApply.LENIENT_SYNC_PROPERTY` in `:xdl-provider`). A model request configures the project
  that it targets, and the models of the sync read nothing of the evaluation of a project script.
  Without the property, an error in a project script would fail the model requests that configure
  the project, and the sync would lose the universes that they compute.
- **No manifest after a failure.** When the connection or the build fails, `sync` exits with 1 and
  writes no manifest, so the language server keeps the generation that it loaded. A universe file
  that the build action wrote before the failure is listed by no manifest, and `gc` deletes it.
- **`show` and `gc` run no Gradle.** They read the files of `.gradle/xdl/` through `MultiverseRead`
  of `:xdl-lsp-manifest`, the reader of the language server, so they decode the files as the
  server does. `show` only reads, and `gc` deletes. What `show` renders, and why the program
  bundles no copy of Mermaid, are in the doc comment of `Show`. What `gc` keeps and deletes is in
  the doc comment of `Gc.run`. `Gc.run` reads the lines of the kept manifests itself today
  (`docs/specs/multiverse-manifest.md` §0).
- **`skills` installs the distribution's agent skills, and runs no Gradle.** It copies the flat raw
  skills of the installation's `tools/skills` into `<project-dir>/.agents/skills`, and links each
  from `<project-dir>/.claude/skills` with a relative symbolic link. Like `sync`, it defaults the
  source to the installation that holds the program (`--gradle-installation` overrides it), so the
  skills it installs are the ones that match the build's wrapper. It is a deterministic rewrite —
  it removes the skill names the source ships from both trees and reinstalls them, so it self-heals
  and never touches a skill the user keeps under another name. It fails (exit 1, no change) when the
  installation ships no skills or when the source overlaps the destination; on a filesystem without
  symbolic links it installs the skills, skips the links, and tells the user to copy them by hand.
  `Skills.kt` holds the logic. The full mechanism — the version stamp and the skills' load-time
  staleness check — is in `version-specific-skills.md`.

Two behaviors of `sync` do not meet the contract today. Given a directory below the root build's,
such as a subproject's, it writes the manifest under that directory, and not beside the universe
files (`docs/specs/multiverse-manifest.md` §1). After a configuration cache hit under isolated
projects, its retry for missing universe files fails the sync (§2 of that spec). The `TODO`s of
`performSync` in `Sync.kt` state the work.

## 7. The builds the sync covers

Each case below is a scenario of the golden test of §8, in
`platforms/dsl/xdl-sync/src/integTest/resources/sync-scenarios/`, named by the number of its
file.

- **01**, a build with no build logic of its own: one build-scripts universe, whose only member is
  the bootstrap schema.
- **02**, an included build of build logic with a plugin project, whose settings plugin the root
  build applies: a plugin-sources universe for the project, a build-scripts universe for each
  build, and the project's `source` selector folded into the root build's universe as a `library`
  selector.
- **03**, a chain of plugin projects in two included builds, the first depending on the second: the
  plugin-sources universe of the first has a `library` selector over the sources of the second, and
  the root build's universe folds both, since the settings plugin classpath holds both.
- **04**, a build of several projects: every project is requested, and only the plugin project has
  a plugin-sources universe.
- **05**, a jar with schemas on the `runtimeClasspath` of a plugin project: a read-only member that
  carries its text, written under `.gradle/xdl/derived/`.
- **06**, a `schemasDir` set to another directory than the convention: the `source` selector follows
  it.
- **07**, a dependency on a subproject of an included build of several projects: the `library`
  selector resolves to the subproject's own source directory, and the subproject's universe has the
  path of its build (`buildPathOf`), not its build-tree path.
- **08**, an included build whose plugin the root build does not apply: it has universes of its
  own, and nothing of it is folded into the root build's universe.
- **09**, a jar with schemas on the settings plugin classpath, through an applied plugin: a member
  of the root build's build-scripts universe.
- **10**, an included build whose own settings apply the plugin of a third build: the third build's
  sources are folded into the included build's universe, and not into the root build's.
- **11**, a build with a `buildSrc`: the builders are registered in `buildSrc` too, which has a build-scripts
  universe of its own.
- **12**, an included build whose configuration fails: the action skips it (§5.1), and writes the
  universes of the other builds.
- **13**, a jar that packs a schema and a plugin descriptor: the descriptor is a member of kind
  `descriptor`, with its plugin id (`docs/specs/multiverse-manifest.md` §4.3).
- **14**, two sibling plugin projects of one included build, the first depending on the second,
  which ships a descriptor and no schema: the first project's universe has a `library` selector
  over the second's source directory.

The document names of the members of jars, and the files that hold their texts, follow
`docs/specs/multiverse-manifest.md` §1 and §4.3, which state where the code does not meet them (the
`TODO`s at `derivedMembers` and at `MultiverseAssembler.assemble`). No scenario has two jars of one
file name, or two texts of one document name.

## 8. Test harness

- **Real builds with the XDL distribution.** `SyncGoldenSpec` syncs each scenario of §7 in a real
  build. It runs the program in-process, with the distribution under test, which routes the
  `.gradle.xdl` scripts, registers the builders and holds the runtime that they reuse. It is an
  integration test of `:xdl-sync`, in `src/integTest/kotlin/`, and passes the installation of the
  distribution to `sync` as `--gradle-installation`, since the program runs there from the classes
  of its project, which no installation holds (`DistributionUnderTest`).
- **A scenario.** A scenario file declares the files of a build tree, the binary jars to write into
  it, and the expected universes as a text dump. The format is at `SyncScenarioLoader`, and the
  dump is the text of `dumpUniverses` in `SyncGoldenSpec.kt`, with `<buildDir>` for the directory of
  the build. It holds no content address, which the bytes of a universe file determine.
- **The builders under test.** The builders that a scenario runs are those of the distribution
  under test (§5.2). No task of the build passes their jar to the test.
- **Slow, and the one faithful way.** Each scenario runs a real build, which is slow. It is the one
  way to exercise included builds and the resolution of classpaths, on which the universes depend.

`LenientSyncGoldenSpec` syncs a build whose root project's script fails its evaluation, with a
distribution whose provider reads the lenient property (§6). `ShowSpec` and `GcSpec` run `show` and
`gc` over hand-written files, with no distribution.

`XdlToolsIntegrationTest`, in `:xdl-integ-tests`, runs `tools/bin/xdl-gradle-sync` of the same
distribution with no installation argument, as a user does, and reads what it writes through the
`xdl-lsp-client` and the `xdl-lsp` server of that distribution (`docs/specs/multiverse-manifest.md`).

## 9. The boundary between a build and the language server

The language server learns of the universes of a build only from the files of §3 and §4. It runs
no code of the build and starts no Gradle process. It reads the files through `MultiverseRead` of
`:xdl-lsp-manifest`, and `MultiverseLoader` in `:xdl-lsp` maps each universe onto a context of its
routing (§1). The scripting-language integration writes no file for it (§0). So the server sees
the universes of a build as of its last sync, and loads a new generation when one appears.

## 10. Decisions

1. **Module split**: the model interfaces are in `:xdl-tooling-models`, the builders in
   `:xdl-tooling-builders`, and the build action with the program in `:xdl-sync` (§2). None of the
   three is published.
2. **Builder output**: selectors, members and, on a build-scripts universe, the plugin defaults of
   the build, with no diagnostic of a build or an evaluation in the JSON (§5.3).
3. **Build enumeration**: every editable build, `buildSrc` included, has a build-scripts universe
   of its own, so that its own `*.gradle.xdl` scripts can be edited with the language server. The
   schemas of `buildSrc` reach no universe of another build (§5.3). The builders are registered in
   `buildSrc` (§7, scenario 11).
4. **Lifecycle**: one generation for each run of `sync`, which a person or an editor starts. No
   sync prunes, and `gc` deletes the older generations (§4 and §6).
5. **The version of the Tooling API**: the program takes the Tooling API of this build,
   `:tooling-api`, so it is of the version of the distribution that ships it in `tools/`, the
   distribution that `sync` drives unless `--gradle-installation` names another (§6).
