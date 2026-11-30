# Effective values, provenance & discovery (build side)

The base skill's `reference/effective-values.md` owns the generic `effective` / `explain` /
`catalog` / `list-scripts` verbs and their JSON shapes. This file layers the **Gradle** specifics:
layers provenance, settings-vs-project universes, cross-script analysis, and the proactive authoring
assist.

**Prerequisite — sync first.** Every `.gradle.xdl` needs a schema context that only
`xdl-gradle-sync` produces (see `tooling-sync.md`). All four verbs read that manifest, so run the
sync before the first query and always pass **`--root <build-dir>`** (the dir with
`settings.gradle.xdl`). If a verb reports an empty tree or `unknown root`, it's the same two
causes as validation — missing `--root`, or a missing/stale manifest.

## Layers provenance

A build's effective values come from four layers; the JSON's `provenance` / contribution
`layer` names which one won:

| layer | source | `provenance.kind` |
|---|---|---|
| `schema` | a plugin schema's `x: T = default` | `schemaDefault` |
| `plugin` | an applied plugin's own defaults (`<plugin-id>.xdl`) | `userDefault`, `layer: "plugin"` |
| `settings` | `settings { defaults [ … ] }` | `userDefault`, `layer: "settings"` |
| `project` | a project-layer `defaults [ … ]` a build script hosts | `userDefault`, `layer: "project"` |
| — | an **invoked preset** layer (`java17Lib {}`) | `preset`, `layer` + `preset` name (defaults.md) |
| — | a value written in the build script | `config` |

Precedence (low→high): schema ‹ plugin ‹ settings ‹ project ‹ init ‹ config. `explain`'s `contributions`
list is in exactly this fold order, so the last entry that isn't shadowed is the winner (also given
directly as `winner`).

## Settings vs project scripts

Both resolve the same way; they differ only in the universe:
- A **settings** script (`settings.gradle.xdl`) resolves against the bootstrap `Settings` root
  + settings-block extensions. `catalog settings.gradle.xdl` shows those.
- A **project** script (`build.gradle.xdl`) resolves against the plugin-contributed roots.
  `catalog app/build.gradle.xdl` shows those. Its `context` field reads `settings` vs `project`.

Pick the script matching the question's context ("which roots can I use in a build script?" →
`catalog` a `build.gradle.xdl`).

## Cross-script analysis (the skill aggregates)

The CLI is per-script; build-wide questions are answered by looping. Recipe (`<tools>` is the path
that SKILL.md step 1 found):

```bash
"<tools>/bin/xdl-lsp-client" list-scripts --root <build-dir>           # {"format":…,"scripts":[…]} — settings first
# then, for each script (the paths come from that `scripts` array):
"<tools>/bin/xdl-lsp-client" effective --root <build-dir> <script>     # winners + provenance
"<tools>/bin/xdl-lsp-client" explain   --root <build-dir> <script>     # contributions (for "why" / "vs default")
```

Then reason over the collected JSON. Question → how to answer:

- **"Which project has a version different from the default?"** — `list-scripts`, then `effective`
  each. For each script's `version`, compare `value` against the same property's default: it differs
  from the default exactly when `provenance.kind == "config"` **and** the config value ≠ the top
  non-config contribution in that property's `explain` output (or the `schemaDefault` value).
- **"Which projects use root `baz`?"** — `list-scripts`, then `effective` each; a script uses
  `baz` when its `root` (or a nested record `type`) is `baz`.
- **"Which values could be pulled into a default?"** — a value set identically in *several* project
  scripts (same property, same `value`, all `provenance.kind == "config"`) is a candidate to hoist
  into `settings { defaults [ … ] }`.
- **"Why does property `foo` have value `bar`?"** — `explain <script>`, read `properties.foo`:
  `winner` says which layer, `contributions` shows every contributor (incl. shadowed) with the
  document each came from. A property INSIDE a container is keyed with a bracketed step —
  `properties["deps[\"groovy\"].version"]`, `properties["deps[0].version"]` — so a `[String: Dep]`
  deep-merged from several plugins answers the same question per leaf (base skill's
  `reference/effective-values.md` has the grammar).
- **"Which roots/extensions are available in this build?" / "which extensions apply to root
  `foo`?" / "which plugin provides extension `foo` for `Bar`?"** — `catalog <script>`: `roots`,
  each root's `applicableExtensions`, each extension's `targetTraits` + `appliesTo` +
  `declaredIn` (the declaring plugin/document) — every relationship array holds qnames, joined as
  the base skill's `catalog` section describes. Two `roots` nodes may share a `name` (two
  applied plugins shipping one block name): a script's head then writes it qualified by the package
  of the node's `qname` — `com.a.greetingApp { … }` for `com.a.GreetingApp` (`build-scripts.md`,
  *Finding the plugin's root block name*). A target is named by its DECLARED name, never by the
  block it opens (`xdl.gradle.bootstrap.Settings`, `…bootstrap.DependencyResolutionManagement`, or
  an extension another plugin declared — not `settings { }` / `dependencyResolutionManagement { }`).

Always say what you looked at (which scripts) so the answer's scope is clear.

## Proactive authoring assist (fold into the Step-6 runbook)

After editing a `.gradle.xdl` and running sync + validate, also run `effective` (and `explain`
when a "why" is involved) and surface, without being asked:

- **Redundant-vs-default** — a property you set whose `value` already equals the default that would
  otherwise apply (config value == the top non-config contribution in `explain`). Note it: "greeting
  `"Hi"` already equals the settings default — you can drop this line." (The evaluator may also flag
  this as a `W-DEFAULT-REDUNDANT` diagnostic; the export makes it explicit.)
- **Pull-to-default opportunity** — the same value set in several project scripts; suggest hoisting
  it into `settings { defaults [ … ] }`.
- **Poison** — a property whose provenance/contribution is `poisoned` (conflicting defaults with no
  winner). Surface the conflict and its contributors; the value can't resolve until config sets it
  or the conflict is removed.

Keep it to genuinely useful catches — don't narrate every property.

## Degraded mode

An exit `2` means the verb produced no answer — stdout is empty and stderr carries one line,
`xdl-lsp-client: <reason>`, which says which case you are in. `cannot read file` is a **bad path you passed**
(fix it and re-run — not degraded mode); a missing/stale manifest means **re-sync first**;
`xdl-lsp export format mismatch` means the client and the server that answered it are from
different builds: tell the user (`tooling-sync.md` says where such a server comes from in a Gradle
build).
Only for a genuine tooling failure (absent client/server) fall back to reasoning from `defaults.md`
and flag the answer non-authoritative — the tool is the default path.
