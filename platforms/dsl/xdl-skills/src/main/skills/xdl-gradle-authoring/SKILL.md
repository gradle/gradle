---
name: xdl-gradle-authoring
description: >-
  This skill is XDL-only: it applies when the task involves an actual `*.gradle.xdl` file (or XDL
  `defaults`/`presets`). A `.gradle`/`.gradle.kts` script, a `libs.versions.toml` version catalog, or
  adding a plugin/dependency to a non-XDL Gradle build is NOT this skill, even though it is "Gradle".
  For *consuming* Gradle XDL from a build: reading/writing settings.gradle.xdl and
  build.gradle.xdl files, and reasoning about how plugin/settings defaults interact with
  build-script values. Trigger when the task is on the build side: the file is a *.gradle.xdl; or
  the user mentions pluginManagement, a settings plugins list, include, rootProject, a defaults
  list/block in a build/settings script, a `presets` list or an invoked preset name (a named
  defaults bundle), or "what does property P resolve to". Also trigger for
  effective-value, provenance, and discovery questions about a Gradle build: "why does property P
  have value X", "which project has a version different from the default", "which values could be
  pulled into a default", "which projects use root baz", "which roots/extensions are
  available in this build", "which plugin provides extension foo for Bar traits". Example prompts:
  "add a plugin to this settings.gradle.xdl", "add a subproject to include", "configure this
  plugin's root in my build.gradle.xdl", "what does greeting resolve to and where from",
  "why is version 2.0 here". Complements (does
  not replace) the base xdl-authoring skill, which owns the .xdls/.xdl language mechanics. For
  *writing* a plugin (its .xdls schema, plugin descriptor, facades, or reactions) use the
  xdl-gradle-plugin-authoring skill instead. Do NOT trigger for authoring a Gradle plugin, for
  non-Gradle XDL (plain .xdls/.xdl with no Gradle context), plain Kotlin/Java Gradle-plugin
  development, or Groovy/Kotlin .gradle/.gradle.kts work without XDL.
---

# Gradle XDL authoring (build side)

Read and write the XDL files a Gradle build *uses*: **`settings.gradle.xdl`** and
**`build.gradle.xdl`** — and reason about **how defaults declared in settings and plugins interact
with the values a build script sets**.

This is the *consumer* layer. Two neighbours own the rest:
- The base `.xdls`/`.xdl` language itself (property forms, records/traits/extensions/unions/
  refinements, generic validation) belongs to the **`xdl-authoring`** skill (a prerequisite,
  installed with this one). Use it for any base-language mechanics.
- *Writing a Gradle plugin* — its `.xdls` schema, `<plugin-id>.xdl` plugin descriptor,
  generated facades, and reaction classes — belongs to the sibling **`xdl-gradle-plugin-authoring`**
  skill. This skill only *reads* a plugin's schema (to find the root block name a build script
  configures); to *modify* the plugin, switch to that skill.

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
<V>` (or edit `gradle-wrapper.properties` / the distribution URL), or you scaffold a new build whose
pinned version differs from this skill's target `@SKILL_VERSION@`, the installed skills may no longer
match the new wrapper. Treat that exactly like a mismatch above: re-run the check against the new
version and reconcile it (resync + reload) before continuing to rely on this skill — do not keep
following its guidance on the strength of the load-time check alone.

### 0b. Preflight — require the base skill
This skill REQUIRES the `xdl-authoring` skill. If `xdl-authoring` is not available to you, STOP and
tell the user: "The Gradle XDL skills require the xdl-authoring skill — install the XDL skills, then
retry." Do not proceed in a degraded mode — the Gradle skills build on base-language mechanics this
skill does not restate. (`xdl-gradle-sync skills` installs all the skills together — the two Gradle
skills and `xdl-authoring` — so `xdl-authoring` is normally present; this check guards the case where
a Gradle skill was installed on its own.)

### 1. Delegate base mechanics, and find the XDL programs
For any `.xdls`/`.xdl` syntax, semantics, or generic validation question, use the
`xdl-authoring` skill.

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
  the `xdl-lsp` beside it, so nothing has to be on `PATH`. **Every program that this skill, its
  references or the base skill names bare (`xdl-lsp-client validate …`) is the one in
  `<tools>/bin`**; the runbooks write it out. In a Gradle build, this check replaces the base
  skill's `command -v xdl-lsp-client` (its step 2).
- **Any other exit**: this Gradle ships no XDL tools (a Gradle without the option prints `Unknown
  command-line option '--print-tools-path'`). Fall back to `PATH`: when `command -v xdl-lsp-client`
  and `command -v xdl-gradle-sync` both resolve, run the bare names wherever a command below
  writes `"<tools>/bin/…"`. Otherwise continue in reference-only mode.
- **No build yet** (you are scaffolding one, step 5): ask once its wrapper is written, before the
  first sync. A file in no Gradle build: the base skill's check applies.

**Availability messaging:** in a Gradle build, this check decides whether live validation is on.
In reference-only mode, tell the user once that live validation is off because the build's Gradle
ships no XDL tools and none are on `PATH`; never add a contradictory "tools are present" claim.

### 2. Classify the Gradle task
- **settings script** — `settings.gradle.xdl` (`pluginManagement`, `plugins`, `rootProject`,
  `include`, settings-level `defaults`).
- **build (project) script** — `build.gradle.xdl` configuring a plugin-contributed root.
- **defaults-interaction question** — "what does P resolve to / where did it come from?"
- **reading/explaining** a Gradle xdl file.

> Writing/modifying a plugin's `.xdls` schema, `<plugin-id>.xdl` descriptor, facades, or reactions
> is **not** this skill — use **`xdl-gradle-plugin-authoring`**.

### 3. Load the relevant Gradle reference
- Settings scripts → `reference/settings-schema.md`.
- Build/project scripts → `reference/build-scripts.md`.
- Any defaults / provenance / "how do settings and plugin defaults interact" →
  `reference/defaults.md`.
- Authoritative effective values, "why does P = X", cross-script analysis ("which project differs
  from the default"), or discovery ("which roots/extensions are available") →
  `reference/effective-values.md`.
- How Gradle validation resolves schemas + when to run `xdl-gradle-sync` →
  `reference/tooling-sync.md`.
- Copy-ready starting points → `reference/examples/` (see its `README.md` index).

### 4. Read / analyze
Read the target file with its schema in mind:
- **Read files with the Read, Glob and Grep tools**, several in one message when you need several.
  The build is the working directory, so call Glob and Grep with no `path` to search it. Never
  point them at a scratchpad or temp folder, which holds none of the build. Do not read files
  through Bash loops, `cd … &&` chains or shell variables. Claude Code refuses those commands
  before they run, and each refusal costs a turn.
- A **settings script** resolves against the bootstrap `Settings` root (block name `settings`).
- A **build script** resolves against a **plugin-contributed root** — locate it in the
  applied plugins' `src/main/xdl/*.xdls` (or the sync-materialized universe).
- **Effective-value / provenance / discovery reads** — "what does `greeting` resolve to?", "is it a
  settings default, a plugin default, or set in the build?", "why does P have value X?", "which
  projects differ from the default?", "which roots/extensions are available?" — answer them
  **authoritatively** with the JSON export verbs (`xdl-lsp-client effective|explain|catalog|
  list-scripts`, over the synced manifest). Cross-script questions loop `list-scripts` → per-script
  `effective`/`explain`, then aggregate. See `reference/effective-values.md` (layers, recipes,
  question→command mappings). Only when a verb exits 2 for a tooling reason (no tooling / no
  manifest) fall back to reasoning from `reference/defaults.md`, flagged non-authoritative — an
  exit 2 whose stderr says `cannot read file` is a wrong path you passed; fix it and re-run.

### 5. Create / modify
**Structured edits first.** For any change to an existing `.xdl` that an op expresses, do not edit the
text. Run one command, `xdl-lsp-client edit <file> '<ops>'`, with the ops as JSON in one
single-quoted argument. The ops are one op, or an array planned in order. Put every step of one
request in one array. Do not use a heredoc, which the Bash tool refuses. Do not use `--dry-run`,
because `edit` writes and `undo` reverts. Node ids are paths: `port`, `res.cpu`, `deps[1]`,
`env["TZ"]`, and inside a defaults rule or preset `defaults[1].logLevel`. Run `xdl-lsp-client model
--dump <file>` first only for a value the file does not write, or to see ids. A line of it reads `id
"Title": Type  STATE  = value  (source)`. The ops are `set` {node, literal}, `reset`, `override`,
`add`, `activate`, `deactivate`, `switchBranch` {branch, literal?}, `switchRoot` {root},
`addElement` {node, literal or branch, at or index}, `addEntry` {key, literal}, `removeElement`,
`restoreElement`, `moveElement` {index}, `renameKey` {key}, `own`,
`addRule`/`removeRule`/`moveRule`/`setHead` {head}, `addPreset` {key, head}, `removePreset`,
`applyPreset` {preset}, `clearPreset`. A `literal` is `.xdl` text (`"\"x\""`, `":debug"`, `"8080"`).
`"$1.version"` names what op 1 produced. Before you set a property of a record that the file does
not write, `add` that record in the same array. When a switch or a new element requires values that
the request gives (`added` lists them), set them in the same array. Exit 0 means the change was
written and checked. `changed` shows the lines written, and each step's `now` shows the node's new
value and source. No `validate`, sync or `effective` is needed. When the answer has `lost`, the
change removed what it lists. If the request implies that loss (the fields a requested switch cannot
keep), say in your reply what was removed. Otherwise, tell the user and offer to restore it with
`xdl-lsp-client undo <file> <resultSha>`, or restore it and ask. `needs` lists the required values
that are still missing. Ask the user for them. Exit 3 means that the change cannot be done as asked.
Say why. Exit 2 means that the tool failed, or that this install has no edit planner. Then edit
by hand and validate. `reference/planner.md` has the full reference.
This paragraph is enough for most edits. For structured edits, you need no `syntax.md`, `semantics.md`
or `errors.md`. Edit by hand only for new files, `.xdls` schemas, comments and docs, a change that
no op expresses, or when `edit` exits 2. Then validate as step 6 says. In a Gradle build, pass
`--root <build-dir>` (before the file).

Honor the Gradle-specific rules (see the Quick rules below and the reference). Reuse the shapes in
`reference/examples/`. Surgical edits: change only what's needed; preserve layout, comments, and
declaration order (order is never significant). New files: adapt the closest example.

**Scaffolding a brand-new build** (a fresh `settings.gradle.xdl` where none existed)? Also
**generate the wrapper** against the latest xdl-enabled Gradle distribution, before the first
sync: read the current version `<V>` from the "Update the Gradle wrapper" section of
`https://declarative.gradle.org/get-started/existing-build/index.md` — its `./gradlew wrapper
--gradle-version <V>` command names the version (the distribution installs by version alone from
Gradle's own server; if the page is unreachable, tell the user and skip — never guess a version).
A build that has only XDL files needs an empty `settings.gradle` stub for the wrapper task to find
a build (stock Gradle does not recognize an XDL-only directory); write one, and delete it once the
wrapper is written. Then run the wrapper task **twice**: first with the build's current Gradle —
`./gradlew wrapper --gradle-version <V>` if it already has a wrapper, otherwise `gradle wrapper
--gradle-version <V>` with any `gradle` on `PATH` — then `./gradlew wrapper` a second time, so the
pinned xdl-enabled distribution writes its own `gradlew` scripts and wrapper jar.
No `gradle` on `PATH` and no existing wrapper → download the pinned `<V>` distribution to a temp
dir and generate the wrapper with it. That distribution *is* `<V>`, so it is xdl-aware: it needs no
`settings.gradle` stub and a single `gradle wrapper --gradle-version <V> --no-daemon` run writes a
complete wrapper. Invoke it by its full path (never put it on `PATH`), use `--no-daemon` so no
daemon from the temp distribution survives the cleanup, then remove the temp dir and use `./gradlew`
thereafter. Only with no `curl`/`unzip` or no network → tell the user the exact commands once and
continue without a wrapper. For an existing build with no wrapper, *offer* it; never overwrite an
existing wrapper without asking. Full rules: `reference/tooling-sync.md` ("Creating a new build").

> **Edited any `.gradle.xdl` by hand? → run the Step 6 runbook now, before any `gradle build`.** The LSP
> pass is where you'd otherwise skip; don't.

### 6. Validate — run this runbook (do not improvise)

**After a structured edit (`edit` exit 0), skip this step.** The tool evaluated the result before writing it, and its answer gives each changed node's value and source. The runbook is for edits made by hand.

Run these commands **in order** after editing. It is a procedure, not a suggestion.

```bash
# 1. SYNC — a light TAPI build whose ONLY job is to (re)write the schema manifest. NOT a full build.
#    <build-dir> = the build root (dir with settings.gradle.xdl). <tools> = what step 1 printed.
"<tools>/bin/xdl-gradle-sync" sync <build-dir>

# 2. LSP VALIDATE — runs NO Gradle (milliseconds). This is the check — not `gradle build`.
#    Pass every .gradle.xdl you touched. Always pass --root.
#    Exit: 0 clean · 1 diagnostics · 2 nothing validated (stdout empty, reason on stderr:
#    `cannot read file` = bad path you passed -> fix it and re-run; anything else = degraded).
"<tools>/bin/xdl-lsp-client" validate --root <build-dir> <build-dir>/settings.gradle.xdl <build-dir>/app/build.gradle.xdl
```

**Gate:** ☐ Step 1 sync succeeded; ☐ Step 2 LSP **clean on every touched
`.gradle.xdl`** — this is the validation. You do **not** need a `./gradlew build` to check a
`.gradle.xdl` is well-formed; run one later only if you actually need to run the build.

**Step 3 — effective-value assist (proactive, after the file is clean).** Run `effective` (and
`explain` when a "why" is in play) on each touched script and surface, unprompted, any high-value
catch: a value you set that **already equals the default** it overrides (droppable), a value set
identically across several project scripts (a **pull-to-default** candidate for
`settings { defaults }`), or a **poisoned** property (conflicting defaults). Keep it to real catches.
```bash
"<tools>/bin/xdl-lsp-client" effective --root <build-dir> <build-dir>/app/build.gradle.xdl
```
See `reference/effective-values.md` for how to read the JSON. Skip this step in degraded mode.

**Three different invocations — don't conflate them** ("I need Gradle for the sync → just build it"
is a false step):
| Invocation | Runs Gradle? | Purpose |
|---|---|---|
| `xdl-gradle-sync sync` | light TAPI build | (re)writes the schema manifest — nothing else |
| `xdl-lsp-client validate` | **no Gradle at all** | validates `.gradle.xdl` in milliseconds — the check |
| `./gradlew build` | full build | only if you actually need to run the build |

Notes:
- `<build-dir>` is the **build root** (dir with `settings.gradle.xdl`), not a subproject dir; one sync
  covers every script. Sync before the first validation, or when the manifest may be stale.
- On exit 1, map diagnostics via the base skill's `errors.md`. On an **`unknown root/extension`**
  (even for `settings`), rule out two causes in order: (a) you omitted `--root <build-dir>` (the
  mis-inference looks identical); (b) a missing/stale manifest — re-sync. Only then assume the script
  is wrong.
- On exit 2 **nothing was validated** — stdout is empty; read the reason on stderr. `cannot read file`
  means one of the paths you passed is wrong (a subproject dir, a typo, a script you haven't written
  yet): fix the path and re-run — never report those scripts as clean. Any other reason is a tooling
  failure (no client/server, no distro) → degraded mode.
- A plugin's own `<plugin-id>.xdl` descriptor is validated by the plugin's **codegen**,
  not the LSP client (that is the producer skill's concern). Never run `xdl-gradle-sync` automatically
  outside this loop — it drives a real (if light) Gradle build. Full details: `reference/tooling-sync.md`.

### 7. Safety
- Confirm before **removing** a plugin request from `settings.plugins` or an entry from `include` —
  it can strip a root a build script still configures, or drop a subproject.
- If a build script suddenly can't resolve a root, rule out `--root` and a missing/stale manifest
  first (`tooling-sync.md`) before assuming the script is wrong — a source plugin's `.xdls` edits are
  read live, but a plugin version/dependency change or a structural settings change needs a re-sync.

## Quick rules (Gradle-specific)

The mistakes most worth catching before you write:
- A **settings** script's top-level block name is exactly **`settings`**; its blocks
  (`pluginManagement`, `plugins`, `dependencyResolutionManagement`, `rootProject`, `include`, plus
  the `defaults` and `presets` lists its traits contribute) are all **optional**.
- A **build** script has **no `plugins {}` block** — the build hard-fails on a top-level `plugins`
  body with `project-local plugins are not supported in v1; declare plugins in settings.plugins`,
  the problem "Project-local plugins are not supported in XDL" (`Gradle > Build Definition`).
  `validate` names no such rule: it reports `'plugins' is not a valid root; did you mean 'plugin'?`
  (don't take it; `plugin` is a descriptor's block), or `multiple top-level bodies are not yet
  supported` beside the root. Declare plugins in `settings.plugins`.
- `plugins` is a list of plugin requests: `plugins [ { id "…", version "…" }, { id "…", apply false } ]`.
- A plugin can contribute a **new settings block** via `extension X for Settings` (you *configure*
  such a block in `settings { }`; *authoring* it is the plugin-authoring skill).
- **Defaults** a build sees come from `settings { defaults [ … ] }` (settings layer), a plugin's
  own defaults (honored only for **applied** plugins), and any project-layer `defaults [ … ]` a build
  script hosts. `defaults` is a **list of scope-headed rules** (`Head { … }`; there is no
  `for`/`extension` keyword — the head is just a name). A head may be written **qualified**
  (`pkg.Name { … }`), which resolves **absolutely** by qualified name — reach for that when a bare
  head reports `ambiguous target '…'` (the editor offers it as a `Qualify as '<qname>'` quick fix);
  a qualified rule head names a *declared* name (`pkg.JavaLibrary`), never a block name. A build-script **value overrides** a default; between defaults the
  **layer** decides (`plugin ‹ settings ‹ project`), and only *within one contributor* does a
  more-specific head beat a less-specific one (`trait ‹ intersection ‹ record/extension ‹ root`)
  — specificity never compares **across** contributors, so two applied plugins that neither
  declares the other and that disagree at one cell **poison** it; list/map defaults **compose**;
  the schema default is the floor. Provenance renders as `(config)`, `(default)`,
  or `<layer> default for root|extension|trait|record <name>` (layer = `settings`/`plugin`/`project`),
  and `(composed)` / `(poisoned: …)` for composed list/map cells.
- **Presets** are the *named* twin of defaults: `settings { presets [ name: Head { … } ] }` (a
  `[String: default]` map), invoked by name at head position — top-level (root head), value
  position (record head), or activation (extension head). A head names a root/extension/record
  — never a trait or `A & B` — or **another preset**, which refines it (inheriting its kind and its
  leaves). Schema names resolve before preset names; an invoked
  preset beats ambient defaults of its layer but loses to `config` and to a higher layer.
  Provenance: `<layer> preset '<name>' for <scope>`. Full rules in `reference/defaults.md`.
- A **new build** gets a **wrapper pinned to the latest xdl-enabled distribution** (version from
  the XDL site's "Update the Gradle wrapper" section → empty `settings.gradle` stub →
  `gradle wrapper --gradle-version <V>`, run **twice**, the second time as `./gradlew wrapper` so
  the pinned distribution writes its own scripts/jar → delete the stub) — the wrapper is what makes
  `./gradlew`, and the `xdl-gradle-sync` that its `--print-tools-path` names, run an xdl-integrated
  Gradle (`reference/tooling-sync.md`, "Creating a new build").
- After any edit, **run the Step 6 validation runbook** (sync → LSP validate). The LSP client — not
  `gradle build` — is how you check a `.gradle.xdl`; always pass `--root <build-dir>`.

## Additional resources

- `reference/settings-schema.md` — the bootstrap `Settings` schema and every settings block.
- `reference/build-scripts.md` — project scripts, plugin-contributed roots, the
  no-project-local-plugins rule, project-layer defaults.
- `reference/defaults.md` — the full defaults granularity set and the effective-value provenance
  that results from settings/plugin defaults meeting build-script values (the canonical definition of
  the granularity forms).
- `reference/effective-values.md` — the build-side layer over the base skill's export verbs: layers
  provenance, settings-vs-project universes, cross-script analysis recipes (question→command), and
  the proactive authoring assist.
- `reference/tooling-sync.md` — why Gradle validation needs `xdl-gradle-sync`, when to run it,
  which Gradle it runs, generating a new build's wrapper against the latest xdl-enabled
  distribution, and the authoritative effective-value/provenance/catalog verbs over the synced
  manifest.
- `reference/examples/` — known-valid settings/build scripts for one coherent demo plugin (whose
  schema lives in the `xdl-gradle-plugin-authoring` gallery).

To *write* the plugin these scripts consume, use the **`xdl-gradle-plugin-authoring`** skill.
