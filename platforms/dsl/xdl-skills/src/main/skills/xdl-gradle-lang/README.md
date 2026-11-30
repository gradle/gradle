# xdl-gradle-lang

A Claude Code plugin that layers **Gradle-specific** XDL knowledge over the base
[`xdl-lang`](../xdl-lang/README.md) plugin. It bundles **two skills**, split by
which side of the plugin/build boundary you are on:

- **`xdl-gradle-authoring`** — the *consumer* side: reading and writing the XDL files a build
  *uses*.
  - **`settings.gradle.xdl`** — the bootstrap `Settings` schema (`pluginManagement`, `plugins`,
    `rootProject`, `include`, and settings-level `defaults`).
  - **`build.gradle.xdl`** — project scripts that configure a plugin-contributed root.
  - **Defaults interaction** — how `defaults` declared in settings and plugins interact with the
    values set in a build script, and the effective-value provenance that results.
- **`xdl-gradle-plugin-authoring`** — the *producer* side: writing a Gradle plugin that
  participates in XDL.
  - The **`.xdls` schema** a plugin ships under `src/main/xdl/` (project root,
    `extension … for Settings`, traits, cross-project composition).
  - The **`<plugin-id>.xdl` plugin descriptor** (registration, the `reactions` list,
    plugin-layer defaults).
  - The generated **read-side facades** and the **`Reaction<T, C>`** classes that turn evaluated
    config into Gradle configuration — plus the plugin project's build setup (the declarative
    `declarativePlugins { }` / `declarativePluginsKotlin { }` via the built-in
    `declarative-plugins`, with the `embedded-kotlin` settings alias for the Kotlin
    toolchain).

The base `.xdls`/`.xdl` language mechanics (syntax, semantics, generic validation) stay owned by
the `xdl-authoring` skill; both skills **delegate** to it and add only the Gradle domain.

## Install, with the `xdl-lang` plugin

`xdl-gradle-lang` is a **hard layer** on top of `xdl-lang` — it provides the base
`xdl-authoring` skill and the live-validation tooling this skill reuses. Both plugins ship in the
Gradle distribution, in the `skills` directory of its XDL tools directory, which is one
marketplace, `xdl-gradle`. On Claude Code the `dependencies` field in
**`.claude-plugin/plugin.json`** declares the layer on `xdl-lang`, which Claude Code resolves in
that marketplace, so installing `xdl-gradle-lang` installs `xdl-lang` with it. From the root of a
build whose Gradle ships them:

```bash
claude plugin marketplace add "$(./gradlew --quiet --print-tools-path)/skills"
claude plugin install xdl-gradle-lang@xdl-gradle   # installs xdl-lang with it
```

`--print-tools-path` prints the tools directory of the build's Gradle installation (use `gradle`
for a build with no wrapper). A Gradle that ships no XDL tools fails the first command with
`Unknown command-line option '--print-tools-path'`.

If you installed `xdl-lang@xdl` from XDL's own marketplace before, uninstall it
(`claude plugin uninstall xdl-lang@xdl`). Both copies would stay enabled, and Claude Code runs the
hooks of only one plugin of a name.

### When the build moves to another Gradle version

Claude Code reads the marketplace, and the two plugins in it, in place from that directory, which
belongs to one Gradle installation. After the build changes its Gradle version, the plugins are
still those of the old installation, and once that installation is deleted, `claude plugin list`
shows both as `failed to load`. Run the same `marketplace add` command again from the build:

```bash
claude plugin marketplace add "$(./gradlew --quiet --print-tools-path)/skills"
```

Claude Code reports that the marketplace `xdl-gradle` "now points at" the new directory, and the
installed plugins read from it, with no new install. A running session sees them at its next start
or after `/reload-plugins`. A marketplace name is registered once per user, so with builds on
several Gradle versions, the skills are those of the directory you added last.

## Install as an Agent Plugin

This plugin directory also conforms to the [Agent Plugins](https://agent-plugins.org/) v1.0.0
standard (a root `plugin.json` beside the Claude `.claude-plugin/plugin.json`; the same `skills/`
serves both). On a non-Claude harness, point the harness at the `xdl-gradle-lang/` directory of
the distribution's skills, `"$(./gradlew --quiet --print-tools-path)/skills/xdl-gradle-lang"`.

**Install `xdl-lang` first.** The Agent Plugins standard has no dependency mechanism, so there is
no auto-install off a `dependencies` field outside Claude — you must install the `xdl-lang` plugin
yourself. Both Gradle skills **refuse to run** (preflight bail) when the base `xdl-authoring` skill
is not available, telling you to install `xdl-lang`. Validation tooling (`xdl-lsp`,
`xdl-lsp-client`, `xdl-gradle-sync`) in the `bin` directory of the tools directory works
identically to the Claude story below.

## Live validation of Gradle XDL files

Validation reuses the base skill's `xdl-lsp-client validate <file>` flow, with one Gradle
wrinkle: **every `.gradle.xdl` file needs a schema context that only `xdl-gradle-sync`
produces.** The language server ships no bootstrap or plugin schemas of its own; the
`xdl-gradle-sync` CLI drives a Gradle build, discovers the build's schema universes, and writes
a content-addressed manifest under `<build-dir>/.gradle/xdl/` (plus the materialized bootstrap
under `<build-dir>/.gradle/xdl/bootstrap/`) that the server reads. So a settings **or** build
script only resolves after a sync.

Three programs make this work, and the Gradle distribution ships them in the `bin` directory of
its tools directory, beside `skills`:

- **`xdl-lsp`** / **`xdl-lsp-client`** — the language server + the thin client (from `xdl-lang`).
  The client starts the server beside it.
- **`xdl-gradle-sync`** — the universe-discovery CLI this skill drives on demand. It runs the build
  with the Gradle installation it ships in.

Nothing has to be on your `PATH`: the skills ask the build's own Gradle for the directory
(`./gradlew --quiet --print-tools-path`), as an ordinary command that you see, and run the programs
by their absolute paths. With a Gradle that ships no XDL tools, they use the programs on your
`PATH`, if there are any, and otherwise answer from their references without validating.

Validating a Gradle build script also requires a Gradle distribution that routes `.gradle.xdl`
(the XDL-integrated distro).

The demo plugin is one coherent story split across the two galleries: its `.xdls`/`.xdl`/facade/
reaction live in the **plugin-authoring** gallery (the canonical owner); the `settings.gradle.xdl`/
`build.gradle.xdl` that consume it live in the **authoring** gallery. The end-to-end example check
(which assembles a build from both) is `GalleryEndToEndSpec` in the Gradle repo's `:xdl-skills`
project (`./gradlew :xdl-skills:forkingIntegTest`).
