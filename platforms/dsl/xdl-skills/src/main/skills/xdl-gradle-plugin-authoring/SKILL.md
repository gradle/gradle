---
name: xdl-gradle-plugin-authoring
description: >-
  For writing a Gradle plugin that participates in XDL configuration: authoring the plugin's
  `.xdls` schema, its `<plugin-id>.xdl` plugin descriptor, the generated read-side
  facades, and the JVM reaction classes that consume the evaluated config. Trigger when the task is
  to *produce* an xdl plugin — a file under a plugin's `src/main/xdl/`, an
  `extension … for Settings`, a plugin's project root, a plugin descriptor (block name
  `plugin`) shipping `defaults` or `presets` (named opt-in bundles), a `Reaction<T, C>` /
  `@BindReaction`, a generated `Facade`, or the plugin project's build setup (the declarative
  `declarativePlugins { }` / `declarativePluginsKotlin { }` via the built-in
  `declarative-plugins`; the `embedded-kotlin` settings alias). Example prompts: "write a
  Gradle plugin that contributes a GreetingApp root", "add a reaction that reads my root and
  configures the project", "how do I bind a reaction to my plugin", "make my plugin ship a default".
  Complements the base `xdl-authoring` skill (which owns `.xdls`/`.xdl` language mechanics) and the
  `xdl-gradle-authoring` skill (which owns *consuming* `.gradle.xdl` build files). Do NOT trigger
  for editing a `settings.gradle.xdl`/`build.gradle.xdl` that merely *uses* a plugin (that is
  `xdl-gradle-authoring`), or for non-Gradle XDL. Writing a plain Kotlin/Java Gradle plugin that does
  NOT ship an `.xdls` schema or a `<plugin-id>.xdl` descriptor is NOT this skill, even though it is a
  "Gradle plugin".
---

# Authoring a Gradle XDL plugin

Write the artifacts a Gradle plugin ships to participate in XDL configuration: the **`.xdls`
schema**, the **`<plugin-id>.xdl` plugin descriptor**, the generated **read-side facades**,
and the **JVM reaction classes** that turn evaluated config into Gradle configuration.

This is the *producer* side. The base `.xdls`/`.xdl` language itself (property forms,
records/traits/extensions/unions/refinements, generic validation) belongs to the **`xdl-authoring`**
skill (a prerequisite, installed with this one). *Consuming* a plugin from a
`settings.gradle.xdl`/`build.gradle.xdl` belongs to the sibling **`xdl-gradle-authoring`** skill.
This skill adds only what it takes to *build the plugin*.

## Workflow

Load reference files on demand — don't read them all up front.

### 0. Preflight — check the skill version (HARD GATE)
**This is a hard gate. It runs first, every time this skill loads, and it is not optional.** Until
the gate has run and any version mismatch has been reconciled with the user, do **not** follow any
other guidance in this skill and do **not** run any Gradle command or build action for the user's
task — **not `./gradlew --print-tools-path`, not a sync, not a build, nothing.** None of those
checks the version and none substitutes for this gate; the only Gradle command the gate itself runs
is `./gradlew --version`, below. Do not skip, defer, or assume the result of this gate. (The one
exception is non-interactive automation — CI and the eval harness set `XDL_SKILLS_SKIP_VERSION_CHECK`
in the environment. Never set it yourself, and never treat it as license to skip the gate in
interactive use.)

This skill targets Gradle `@SKILL_VERSION@` — the version it was installed for. Run the gate:

1. **Read the build's Gradle version — the first Gradle you run.** If the build root has no
   `./gradlew`, there is no intended version to check against: the gate finds no target and passes,
   so proceed (e.g. you are scaffolding a new build). Otherwise run `./gradlew --version` **before
   any tools-path lookup, sync, or build**, read the `Gradle X.Y.Z` line, and strip any
   `-<timestamp>`/`-rc-N`/`-milestone-N` qualifier to the three-component base.
2. **Compare** that base with this skill's target, `@SKILL_VERSION@`:
   - **Equal** → the gate passes; continue.
   - **Different** (wrapper newer *or* older) → **STOP. Do not proceed with the task, and do not run
     anything else first.** The skill no longer matches the build and its guidance may be wrong. Tell
     the user the installed skill targets `@SKILL_VERSION@` but the wrapper is that other version, and
     get their decision before doing anything else:
     - **Resync** → find the tools path with `./gradlew --print-tools-path` and run
       `"<tools>/bin/xdl-gradle-sync" skills <build-root>`, then **STOP** and ask the user to restart
       or reload so the new skills load — the loaded skill cannot update itself mid-session. If
       `--print-tools-path` or the command fails, report it and print the exact command for the user
       to run by hand; still stop.
     - **Proceed anyway** → only when the user explicitly says so; then continue, but state plainly
       that the guidance may not match the build's Gradle version.

     **A pre-stated follow-up is not "Proceed anyway."** Naming a target Gradle version, or asking
     for commands that use it (e.g. "upgrade the wrapper to `<V>`, then …"), is the task — not
     permission to run on a mismatched skill. When the check finds a mismatch you still STOP and ask
     the user to choose resync or proceed; do not run the requested follow-up commands until they
     choose.
   - **A wrapper is present but `--version` could not be read** → you have not verified the version,
     so do not silently continue: tell the user it could not be verified and ask whether to proceed.

**Re-gate after any wrapper change.** The gate is not only a load-time check — it re-fires whenever
the build's Gradle version changes during the session. If you run `gradle wrapper --gradle-version
<V>` (or edit `gradle-wrapper.properties` / the distribution URL), or you scaffold a new plugin
project whose pinned version differs from this skill's target `@SKILL_VERSION@`, the installed skills
may no longer match the new wrapper. Treat that exactly like a mismatch above: re-run the check
against the new version and reconcile it (resync + reload) before continuing to rely on this skill —
do not keep following its guidance on the strength of the load-time check alone.

### 0b. Preflight — require the base skill
This skill REQUIRES the `xdl-authoring` skill. If `xdl-authoring` is not available to you, STOP and
tell the user: "The Gradle XDL skills require the xdl-authoring skill — install the XDL skills, then
retry." Do not proceed in a degraded mode — the Gradle skills build on base-language mechanics this
skill does not restate. (`xdl-gradle-sync skills` installs all the skills together — the two Gradle
skills and `xdl-authoring` — so `xdl-authoring` is normally present; this check guards the case where
a Gradle skill was installed on its own.)

### 1. Delegate base mechanics, and find the XDL programs
For any `.xdls`/`.xdl` syntax, semantics, or generic validation question, use the `xdl-authoring`
skill.

**Find the XDL programs once, before you run the first one.** `xdl-gradle-sync`, `xdl-lsp-client`
and the `xdl-lsp` server ship in the Gradle distribution the build runs with. Ask the build's own
Gradle, in the build root (from elsewhere, run `<build-dir>/gradlew` the same way). It runs no
build and starts no daemon:

```bash
./gradlew --quiet --print-tools-path      # a build with no wrapper: gradle --quiet --print-tools-path
```

- **Exit 0**: it prints one absolute path, `<tools>`. The programs are `"<tools>/bin/xdl-gradle-sync"`
  and `"<tools>/bin/xdl-lsp-client"`. Write that path out in full, quoted (it can hold spaces), in
  every command: a shell variable does not survive from one command to the next. The client starts
  the `xdl-lsp` beside it, so nothing has to be on `PATH`. **Every program that this skill or the
  base skill names bare (`xdl-lsp-client validate …`) is the one in `<tools>/bin`**; the runbook
  writes it out. In a Gradle build, this check replaces the base skill's `command -v
  xdl-lsp-client` (its step 2).
- **Any other exit**: this Gradle ships no XDL tools (a Gradle without the option prints `Unknown
  command-line option '--print-tools-path'`). Fall back to `PATH`: when `command -v xdl-lsp-client`
  and `command -v xdl-gradle-sync` both resolve, run the bare names wherever a command below
  writes `"<tools>/bin/…"`. Otherwise tell the user once that live validation is off because the
  build's Gradle ships no XDL tools and none are on `PATH`, and continue from the references.
- **No build yet** (you are scaffolding a plugin project): ask once its wrapper is written, before
  the first sync or build.

Tooling detail (which Gradle the sync runs, the failure modes) lives in the `xdl-gradle-authoring`
skill's `reference/tooling-sync.md`.

### 2. Classify the plugin-authoring task
- **schema** — the plugin's `.xdls`: project root, `extension … for Settings`, traits,
  cross-package composition.
- **plugin descriptor** — the `<plugin-id>.xdl` (block name `plugin`, bootstrap root
  `PluginDescriptor`): registration metadata, the `reactions` list, and a plugin-layer
  `defaults [ … ]` list.
- **facade** — reading the generated read-side Java facade for a declared type.
- **reaction** — a `Reaction<T, C>` class + how it binds to the plugin and dispatches.
- **build setup** — the plugin project's build: the declarative pair (`settings.gradle.xdl`
  applying `declarative-plugins` + `build.gradle.xdl` with `declarativePlugins { }` for
  Java reactions or `declarativePluginsKotlin { }` for Kotlin ones — the latter plus a settings-
  supplied Kotlin toolchain), how `xdlCodegen` wires everything, and — for a **new** project —
  a wrapper pinned to the latest xdl-enabled distribution.

### 3. Load the relevant reference
- Project layout, the declarative build setup (`declarative-plugins` /
  `declarativePlugins { }` / `declarativePluginsKotlin { }` + the `embedded-kotlin` settings alias),
  what `xdlCodegen` does, the compile classpath, and validation → `reference/plugin-project.md`.
- The `.xdls` schema (project root, settings extension, traits, cross-project composition) →
  `reference/schema.md`.
- The `<plugin-id>.xdl` descriptor (registration + `reactions` + `defaults`) →
  `reference/plugin-descriptor.md`.
- Reading facades + writing reactions (the full `Reaction<T, C>` contract, binding, dispatch,
  `ConfigurationNode`, `ReactionScope`, statelessness) → `reference/reactions.md`.
- Copy-ready starting points → `reference/examples/` (see its `README.md` index — the canonical demo
  plugin).

### 4. Author
Reuse the shapes in `reference/examples/`. The demo plugin (`com.example.greeting`) is one coherent
schema ↔ descriptor ↔ facade ↔ reaction story — adapt the closest file. Surgical edits: change only
what's needed; preserve layout, comments, and declaration order (order is never significant).

> **Wrote or edited any `.xdls` / `<plugin-id>.xdl` / `.gradle.xdl`? → run the Step 5 runbook now,
> before any `gradle build`.** This is the moment the LSP pass gets skipped — don't.

### 5. Validate — run this runbook (do not improvise)

Run these three commands **in order** every time you finish authoring. This is a procedure, not a
suggestion; step 3 is gated on step 2 being clean.

```bash
# 1. SYNC — a light TAPI build whose ONLY job is to (re)write the schema manifest. NOT a full build.
#    <tools> = what step 1 printed.
"<tools>/bin/xdl-gradle-sync" sync <build-dir>

# 2. LSP VALIDATE — runs NO Gradle at all (milliseconds). Pass EVERY xdl text file you touched:
#    the .xdls schema AND any .gradle.xdl you wrote to exercise the plugin. Always pass --root.
"<tools>/bin/xdl-lsp-client" validate --root <build-dir> <yours.xdls> <settings.gradle.xdl> <app/build.gradle.xdl> …

# 3. ONLY IF step 2 is clean — a full build, for the two things the LSP CANNOT check:
#    the <plugin-id>.xdl descriptor (validated by xdlCodegen) and reactions/facades (Java/Kotlin compile).
./gradlew build
```

**Gate — do not skip:**
- ☐ Step 1 sync succeeded.
- ☐ Step 2 LSP is **clean on every touched `.xdls` and `.gradle.xdl`** — **REQUIRED before any
  `gradle build`.**

**Anti-pattern to reject (the exact trap):** *"The descriptor and the reaction are what I care about,
and the LSP validates neither — so I'll just run `gradle build`."* No. The descriptor and reactions
**do** need a build (step 3), **but that is not a reason to skip step 2.** Your `.xdls` and any
`.gradle.xdl` still validate via the LSP, catch errors in milliseconds, and a broken `.xdls` will
make the build's codegen fail anyway. Run step 2 on them first — never jump straight to `gradle build`.

**Three different invocations — don't conflate them** (this is what makes "I need Gradle anyway →
just build it" a false step):
| Invocation | Runs Gradle? | Purpose |
|---|---|---|
| `xdl-gradle-sync sync` | light TAPI build | (re)writes the schema manifest — nothing else |
| `xdl-lsp-client validate` | **no Gradle at all** | validates `.xdls` + `.gradle.xdl` in milliseconds |
| `./gradlew build` | full build | codegen (descriptor) + compile (reactions/facades) |

Needing Gradle for the *sync* is **not** a reason to run the *full build*. `--root <build-dir>` on
validate is mandatory (without it the client mis-infers the root and falsely reports roots
unresolved). Details + the silent-skip failure mode: the `xdl-gradle-authoring` skill's
`tooling-sync.md`.

After changing the `<plugin-id>.xdl` descriptor — or making a structural change to a
`settings.gradle.xdl` (`pluginManagement` / `plugins` / `include`) — **re-sync** (step 1): a plugin's
defaults/presets are snapshotted into the manifest at sync time, so consumers won't see the change
until then. A `.xdls` **schema** edit in a source directory needs no re-sync — the server reads those
schemas live.

### 6. Safety
- Confirm before **removing** a schema element (root/trait/extension/property) that build scripts
  depend on — a removed block name breaks every script configuring it.
- Renaming a type is a breaking change for every consumer *and* its facade/reaction; update all three
  (schema, facade, reaction) together.

## Quick rules (plugin-specific)

The mistakes most worth catching before you write:
- The schema (`.xdls`) and the descriptor (`<plugin-id>.xdl`) are **separate files in different
  languages**. Type declarations go in the `.xdls`; `plugin { … }` goes in the `.xdl`.
- A **new plugin project** gets a **wrapper pinned to the latest xdl-enabled distribution**,
  generated before the first sync/build: read the current version `<V>` from the "Update the
  Gradle wrapper" section of `https://declarative.gradle.org/get-started/existing-build/index.md`
  (its `./gradlew wrapper --gradle-version <V>` command names the version), write an empty
  `settings.gradle` stub so the wrapper task finds a build, then run the wrapper task **twice** —
  `gradle wrapper --gradle-version <V>` (any `gradle` on `PATH`) then `./gradlew wrapper`, since the
  first run only records the version and writes the stock Gradle's scripts/jar while the second lets
  the pinned distribution write its own — and delete the stub afterward. Page-unreachable /
  no-gradle / never-overwrite rules: `reference/plugin-project.md` ("Generate the wrapper").
- The build setup is **declarative** for Java and Kotlin reactions alike: `settings.gradle.xdl`
  applies `declarative-plugins`, `build.gradle.xdl` declares `declarativePlugins { }` or
  `declarativePluginsKotlin { }` — no `build.gradle[.kts]`. A Kotlin plugin adds
  `{ id "embedded-kotlin", apply false }` to the settings plugins list (the alias fills in the
  version; `org.jetbrains.kotlin.jvm` + explicit version is the alternative) and settings-level
  `dependencyResolutionManagement { repositories [:mavenCentral] }` — repositories are always
  settings-level, never on the root (`reference/plugin-project.md`).
- **`Reaction<T, C>` is facade-first**: `T` is the facade (the dispatch target), `C` is the context
  (`Project` / `Settings`). The method is `void on(T data, C context, ReactionScope scope)`. Package
  `org.gradle.api.xdl`.
- A plugin's carrier is a **`Plugin<Settings>`**, yet a `Reaction<MyRoot, Project>` runs in
  **`Project`** context. The carrier scopes *when* reactions are live; `C` decides *where* each runs.
- **Two ways to bind a reaction**: list it in the descriptor's `reactions [ :Fqn ]` (codegen puts
  `@BindReaction` on the generated carrier), **or** self-annotate `@BindReaction` on a hand-written
  `Plugin<Settings>`. With a custom `implementationClass`, your class **must apply the generated
  carrier** — self-annotating alone fires the reactions but silently drops the descriptor's
  `defaults`/`presets`. See the trap in `reactions.md`.
- An **extension** reaction fires **only when its block is activated** in config. A root reaction
  fires for the root; nested records are dispatch points too but are silent when unmatched.
- Reactions must be **stateless** — no instance fields anywhere in the class hierarchy (enforced at
  plugin-apply). Everything arrives through `on(...)`.
- **Reading a facade**: a scalar/list/map leaf, a refinement, a `Symbol`-set enum, and a **union**
  property all return `Provider<…>`; the ONE direct accessor is a **required record-typed** property
  (`Dep dep()`), an optional one is `Provider<Dep>` (never `Optional`). A refinement generates a Java
  `record`, a `Symbol`-set refinement an `enum`, a union a `sealed interface` — all VALUES, no `Facade`
  marker. A type's `from` takes `(node)` alone when it reaches no xdl record (refinement/enum/primitive
  wrapper — it is then a `NodeMapper`, usable as `X::from`), and `(node, providers)` when it reaches a
  record (every facade; a union/wrapper with a record branch — pass `n -> X.from(n, providers)`).
- A union `sealed interface U` **permits** a branch Java can subtype — a record generated into U's own
  package THIS run, or a refinement/enum — and **wraps** every other branch in a nested record
  `U.<Label>Value(value)`: a primitive, a list/map, or a named record NOT generated into U's package
  this run (a library import). Read a wrapped branch via `.value()`; `resolvedBranch()` labels stay the
  xdl names.
- `xdlCodegen` **refuses** a few schemas the language accepts but Java can't express, each **located**
  at the offending text: a wrapper record that would repeat its union's own Java name, and a
  package/type segment **captured** by a type in scope (a union's wrapper record, a same-package or
  imported type). Rename as the message says — these are codegen-only (the LSP won't flag them).
- `extension … for Settings` needs `import xdl.gradle.bootstrap`.
- A root's **block name** must not be `settings` or `plugin` (the bootstrap's — codegen refuses
  it), and should not be one another plugin's root uses: a shared block name makes every
  consumer qualify the head (`com.example.greeting.greetingApp { … }`).
- The `defaults`/`presets` rules a descriptor ships resolve in each consumer's universe, where a bare
  head can become ambiguous (another applied plugin declaring the same name) and fail a build its
  author cannot fix; a head qualified by **declared** name (`com.example.greeting.GreetingApp { … }`)
  cannot.
- A descriptor can ship **presets** — named opt-in defaults bundles — in `plugin { presets [ name:
  Head { … } ] }` beside `defaults` (the head names a root/extension/record — or another preset
  from the composed table, which refines it, inheriting its kind and its leaves; never a trait).
  The table you may refine from is your own presets plus those of the plugins this descriptor
  declares in `plugins [ "com.example.base" ]` (a sibling descriptor in the same project counts);
  refining an undeclared plugin's preset is a located codegen error telling you to declare it. A
  preset is configuration-only (no facade, no reaction binds to it), and its **name is API** — renaming or
  dropping a shipped preset breaks consumers who invoke it. Full rules: the `xdl-gradle-authoring`
  skill's `defaults.md`; the descriptor form is in `reference/plugin-descriptor.md`.
- Editing the **descriptor** (`<plugin-id>.xdl`), or a structural `settings.gradle.xdl` change,
  stales the sync manifest — re-sync before consumers validate. Editing a **`.xdls` schema** in a
  source directory does not: those are read live, no re-sync needed.
- After any edit, **run the Step 5 validation runbook** (sync → LSP validate → *then* build) — the
  LSP pass on your `.xdls`/`.gradle.xdl` is required before `gradle build`, even when the change you
  care about is a reaction or descriptor the LSP can't check. Don't jump straight to `gradle build`.

## Additional resources

- `reference/plugin-project.md` — project layout, `build.gradle[.kts]` (Java + Kotlin), `xdlCodegen`,
  compile classpath, wrapper generation, validation.
- `reference/schema.md` — the `.xdls`: project root, `extension … for Settings`, traits,
  cross-project schema composition.
- `reference/plugin-descriptor.md` — the `<plugin-id>.xdl` descriptor: registration, the `reactions`
  list, plugin-layer defaults.
- `reference/reactions.md` — reading generated facades and writing reactions: the `Reaction<T, C>`
  contract, binding (+ the `implementationClass` trap), dispatch/activation, `ConfigurationNode`,
  `ReactionScope`, statelessness, Java + Kotlin.
- `reference/examples/` — the canonical `com.example.greeting` demo plugin, end to end.
