# Validation & the sync manifest

Gradle XDL validation reuses the base skill's client — `xdl-lsp-client validate <file>` — but
with a Gradle-specific prerequisite: **every `.gradle.xdl` file needs a schema context that only
`xdl-gradle-sync` produces.**

## Why sync is required — even for settings scripts

The language server (`:xdl-lsp`) ships **no bootstrap schema and no plugin schemas of its own**
(it has no dependency on the Gradle-integration modules). So on its own it cannot resolve a
`settings.gradle.xdl` (unknown root `settings`) or a `build.gradle.xdl` (unknown
plugin root).

`xdl-gradle-sync` fills that gap. **`<build-dir>` is the build root** — the directory containing
`settings.gradle.xdl` — not a subproject directory holding a `build.gradle.xdl`; one sync at the
root covers every script in the build. `xdl-gradle-sync sync <build-dir>`:
- drives a Gradle build over the Tooling API (with which Gradle: see "Which Gradle the sync runs")
  and discovers the build's **schema universes** (bootstrap + each applied plugin's schemas,
  composed across included builds);
- writes content-addressed universe JSON + a `multiverse-v<N>.manifest` under
  `<build-dir>/.gradle/xdl/`;
- materializes the bootstrap schema under `<build-dir>/.gradle/xdl/bootstrap/`.

The server reads the latest manifest and resolves `.gradle.xdl` files against it. No manifest ⇒
nothing resolves.

## When to sync (skill-driven, on demand)

Run `xdl-gradle-sync sync <build-dir>`:
- **before the first validation** of any `.gradle.xdl` in a build (no manifest yet);
- when a validation reports an **unresolved `unknown root/extension`** — even for `settings`
  itself (a missing or stale manifest looks exactly like this);
- **after a structural change to `settings.gradle.xdl`** — a change to `pluginManagement`,
  `plugins`, or `include`, i.e. anything that changes which plugins/builds compose the schema
  universe;
- **after a plugin's `<plugin-id>.xdl` defaults descriptor changes** — a plugin's defaults are
  snapshotted into the manifest at sync time, so a consumer build won't see the change until re-sync.

Editing a plugin's **`.xdls` schema** in a source (or included-build) directory needs **no re-sync** —
the server reads those schemas live; only the structural and descriptor changes above go stale.

## Which Gradle the sync runs

The `xdl-gradle-sync` of `<tools>` runs the build with the **Gradle installation it ships in**,
whatever the wrapper pins. Found through the build's own `./gradlew --quiet --print-tools-path`
(SKILL.md step 1), that installation is the build's Gradle, so pass no `--gradle-installation`.
The option names another installation. A sync that runs outside any installation, such as one on
`PATH` after the fallback of step 1, may require it: it then exits 2 with `sync requires
--gradle-installation when the program runs outside a Gradle installation`. Unless the user names
the directory of an xdl-integrated Gradle installation to pass, treat that as a tooling failure
(degraded mode).

## Creating a new build — generate the wrapper

The build's Gradle must be an **xdl-integrated distribution** (see Prerequisites), and the wrapper
is how a build pins one: `./gradlew` runs it, and its `--print-tools-path` names the programs that
ship in it. When you scaffold a **brand-new build** (a fresh `settings.gradle.xdl` where none
existed), generate the wrapper **before the first sync**, then find the programs through it:

```bash
# 1. Look up the current version. The XDL site's "Update the Gradle wrapper" section is the
#    authoritative "what is current" pointer — its `./gradlew wrapper --gradle-version <V>`
#    command names the latest xdl-enabled version (V looks like 9.10.0-milestone-2).
curl -fsS https://declarative.gradle.org/get-started/existing-build/index.md

# 2. A brand-new all-XDL build first needs an empty settings.gradle: stock Gradle's wrapper task
#    refuses to run without a settings file it recognizes, and it does not recognize an XDL-only
#    directory. The stub is temporary — step 5 deletes it; an xdl-enabled Gradle finds the build
#    through settings.gradle.xdl.
touch settings.gradle

# 3. Generate the wrapper, installed by version alone. Any Gradle on PATH will do here — the
#    version generating the wrapper is irrelevant; the pinned version is what the build runs.
gradle wrapper --gradle-version <V>

# 4. Run the wrapper task AGAIN, through the wrapper just written: the first run recorded the
#    pinned version in gradle-wrapper.properties but wrote the SCRIPTS AND JAR of the stock
#    Gradle that ran it. The second run executes the pinned xdl-enabled distribution
#    (downloading it now instead of at first sync), which rewrites gradlew and the wrapper jar
#    as its own.
./gradlew wrapper

# 5. Delete the stub now that the wrapper is written.
rm settings.gradle
```

Rules:
- **The wrapper task runs twice whenever the Gradle running it is not the pinned distribution** —
  the wrapper task writes the scripts/jar of the Gradle that RAN it, not of the version it
  records, so a single run from stock Gradle leaves a stock `gradlew`/jar pointed at the xdl
  version. The second run, through `./gradlew`, lets the pinned distribution write its own. This
  applies to the offer-a-wrapper path on an existing build too, where the first run is
  `./gradlew wrapper --gradle-version <V>` through the existing wrapper.
- **XDL site unreachable** — there is no fallback pin: tell the user once that the current
  version couldn't be determined (naming the page URL), skip wrapper generation, and continue.
  Don't guess a version.
- **No `gradle` on PATH** — don't give up: download a temporary copy of the pinned distribution and
  generate the wrapper with it (the `#get-gradle` step of the XDL site's *Create new builds* page,
  `https://declarative.gradle.org/get-started/new-builds/index.md`). Because that distribution *is*
  `<V>`, it is xdl-aware — it recognizes `settings.gradle.xdl` directly, so **no `settings.gradle`
  stub** is needed and a **single** wrapper run writes a complete wrapper (this replaces steps 2–5
  above). Invoke the downloaded `gradle` by its full path — do **not** put it on `PATH` — pass
  `--no-daemon` so no daemon from the temporary distribution survives the cleanup, and use
  `./gradlew` for everything afterward. Run the whole block as a **single shell invocation** so
  `$TMP` stays set across the lines:

  ```bash
  # <V> is the version you already read in step 1.
  TMP=$(mktemp -d)
  curl -fsSLo "$TMP/gradle-<V>-bin.zip" "https://services.gradle.org/distributions/gradle-<V>-bin.zip"
  unzip -q "$TMP/gradle-<V>-bin.zip" -d "$TMP"
  "$TMP/gradle-<V>/bin/gradle" wrapper --gradle-version <V> --no-daemon
  rm -rf "$TMP"   # --no-daemon left nothing holding the temp distribution
  ```

  Only if the download itself cannot run — no `curl`/`unzip`, or no network — tell the user once the
  exact `gradle wrapper …` commands to run and continue without a wrapper. Don't hand-write wrapper
  files.
- **Existing builds** — for a build that already exists but has **no** wrapper, *offer* to generate
  one. Never overwrite an existing `gradle/wrapper/gradle-wrapper.properties` without asking — it
  may deliberately pin a different distribution.

## The validation loop

**Validate with the LSP client first — before any full Gradle build.** `xdl-lsp-client validate`
returns diagnostics in milliseconds against the sync manifest; a `./gradlew build` (or even a routed
configure) is far slower and is *not* how you check a `.gradle.xdl` is well-formed. The only Gradle
work the loop needs is the lightweight `xdl-gradle-sync` that produces the manifest. Reach for a
real build only after the LSP is clean (and only if you actually need to run the build).

**Three different invocations — do not conflate them.** The trap is reasoning "the sync runs Gradle,
so I have to run Gradle anyway → I'll just `gradle build`." These are three separate things:

| Invocation | Runs Gradle? | Purpose |
|---|---|---|
| `xdl-gradle-sync sync` | a **light** TAPI build | (re)writes the schema manifest — nothing else |
| `xdl-lsp-client validate` | **no Gradle at all** | validates `.gradle.xdl` in milliseconds — *this is the check* |
| `./gradlew build` | a **full** build | only when you actually need to run the build |

Needing Gradle for the *sync* is not a reason to run the *full build*.

```
# ensure schema context exists / is fresh (the one Gradle step — light, TAPI-driven).
# <tools> = what SKILL.md step 1 printed.
"<tools>/bin/xdl-gradle-sync" sync <build-dir>

# validate — ALWAYS pass --root <build-dir> (see the gotcha below).
# Same contract as the base skill: 0 clean · 1 diagnostics · 2 nothing validated (read the stderr
# reason: `cannot read file` = bad path -> fix it; anything else / any other code = degraded).
"<tools>/bin/xdl-lsp-client" validate --root <build-dir> <build-dir>/settings.gradle.xdl <build-dir>/app/build.gradle.xdl
```

On exit 2 nothing was validated: stdout is empty and stderr carries the reason
(`xdl-lsp-client: <reason>`). If it reads `cannot read file`, a path you passed is wrong (the client
pre-flights its inputs) — fix it and re-run rather than degrading; if it reads `xdl-lsp export
format mismatch`, the client and the server that answered it are from different builds — the
server already listening for the workspace was started from elsewhere, such as an `xdl-lsp` on
`PATH` — so tell the user, since nothing was answered; any other reason is a genuine tooling
failure.

On exit 1, map diagnostics via the base skill's `errors.md` and fix. An `unknown root/extension`
has two usual causes — rule them out in order:
1. **Missing `--root`** — you validated without `--root <build-dir>` and the client mis-inferred the
   root (see the gotcha below).
2. **Missing/stale manifest** — no sync yet, or a structural `settings.gradle.xdl` change or a
   plugin descriptor change went stale; re-sync.

Only after both are ruled out should you assume the script itself is wrong.

An `ambiguous block name '<name>'` on a script's head is **not** a sync problem: the universe holds two
roots declaring that block name — typically two applied plugins each shipping one. Re-syncing
changes nothing. Qualify the head as the message says (`com.a.greetingApp { … }`; see
`build-scripts.md`); `xdl-gradle-sync show <build-dir>` lists which schemas the universe holds. The
editor also warns at a declaring `.xdls` the workspace edits — a plugin built from source here, the
warning possibly tagged with the consuming build's context (`W-ROOT-BLOCK-NAME-SHARED`) — but not
inside a plugin jar's schema or the bootstrap: diagnostics in those read-only schemas stay hidden
unless the server's `suppressReadOnlySchemaDiagnostics` initialization option is `false`. A Gradle
build reports only the error at the head that trips over it.

### Always pass `--root <build-dir>`

Without `--root`, the client infers the workspace root from **git toplevel** (then
`$CLAUDE_PROJECT_DIR`, then the CWD). When the build is nested inside a larger git repo (a monorepo,
or the build sitting below the repo root), git toplevel is **not** the build root, so the client
looks for the manifest in the wrong place and mis-resolves — a classic symptom is
`'settings' is not a valid root` on the settings script **even though the manifest is correct and
a build script in the same build resolves fine**. This is *not* a stale manifest; `xdl-gradle-sync
show <build-dir>` will confirm the root universe already holds both the bootstrap and the plugin
schemas. The fix is to pass `--root <build-dir>` (the directory containing `settings.gradle.xdl`)
explicitly on every validate. Make it a habit for `.gradle.xdl` files, not a fallback.

## The plugin descriptor is validated by codegen, not the client

A plugin's `<plugin-id>.xdl` descriptor is **not** an LSP-validated
`.gradle.xdl`. It is checked by the plugin's own `xdlCodegen` task when the plugin builds. To
validate a descriptor, build the plugin (or run its `xdlCodegen`) and read the codegen
diagnostics — they are located in the `.xdl`.

## Inspecting the discovered universes

- `xdl-gradle-sync show <build-dir>` — render the multiverse (`--format tree` default, or
  `--format html` for a Mermaid diagram).
- `xdl-gradle-sync gc <build-dir>` — prune stale generations (`--keep N`, `--dry-run`).

## Effective values, provenance & discovery (authoritative, over the same manifest)

The client is not limited to diagnostics. Against the same synced manifest it also exports the
evaluator's own answers as JSON:

```
"<tools>/bin/xdl-lsp-client" effective    --root <build-dir> <script>   # resolved values + layers provenance
"<tools>/bin/xdl-lsp-client" explain      --root <build-dir> <script>   # per-property contributions (the "why")
"<tools>/bin/xdl-lsp-client" catalog      --root <build-dir> <script>   # roots/extensions available here
"<tools>/bin/xdl-lsp-client" list-scripts --root <build-dir>            # the build's scripts (for cross-script analysis)
```

So "what does property P resolve to?", "is P a settings default, a plugin default, or set in the
build?", "why does P have value X?", and "which roots/extensions are available?" are
**machine-verified** — use these instead of reasoning. They need the same synced manifest and
`--root <build-dir>` as `validate`; an empty tree or `unknown root` has the same two causes
(missing `--root`, or a missing/stale manifest). Full JSON shapes, layers, cross-script
recipes, and the proactive assist are in **`effective-values.md`** (which builds on the base skill's
generic `effective-values.md`). Only fall back to reasoning from `defaults.md` (flagged
non-authoritative) when a verb exits `2` for a tooling reason — an exit `2` whose stderr reads
`cannot read file` is a wrong path, so fix the path instead. The same facts are also available inside an editor via
**Show Effective Definition** / **Explain Value at Cursor**.

## Prerequisites

This skill assumes that the build's Gradle is an **xdl-integrated distribution** — one that ships
`xdl-gradle-plugin` and routes `.gradle.xdl` (the build's wrapper is assumed to point at one). Such a
distribution also ships `xdl-gradle-sync`, `xdl-lsp-client` and `xdl-lsp` in its tools directory.
SKILL.md step 1 finds them through the build's own `./gradlew --quiet --print-tools-path`, falls back
to programs on `PATH`, and otherwise continues in reference-only mode, with the notice it gives.
