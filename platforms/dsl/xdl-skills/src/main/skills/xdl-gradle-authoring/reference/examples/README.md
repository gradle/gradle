# Gradle build-script example gallery

Known-valid **build-side** XDL files that *use* the demo plugin `com.example.greeting`. The plugin
itself — its `.xdls` schema, `<plugin-id>.xdl` descriptor, facades, and reactions — is the
**canonical** demo owned by the `xdl-gradle-plugin-authoring` skill's gallery; these scripts
configure the types it declares, so the type names must stay in lockstep.

## Files

| File | Use when you need… | Language / role |
|---|---|---|
| `settings.gradle.xdl` | a settings script: `rootProject`, `pluginManagement.includedBuilds`, `plugins`, a settings-layer `defaults [ … ]` (a scalar default plus a list **seed**), `include` (two projects) | routed `.gradle.xdl` |
| `build.gradle.xdl` | a project script configuring the plugin's root (including a nested record, a property whose name is a Java keyword — written verbatim — and a list property it **appends** to rather than replaces) + activating an extension (no `plugins {}`) | routed `.gradle.xdl` |
| `preset-build.gradle.xdl` | a project script that **invokes a plugin-shipped preset** (`friendlyGreeting {}`) instead of writing the root head — shows preset provenance/precedence | routed `.gradle.xdl` (scaffolded as `greeter/build.gradle.xdl`) |

## How these fit together

- `settings.gradle.xdl` applies `com.example.greeting` (from the `build-logic` included build),
  seeds settings-layer defaults — `greeting "Hi"` and the list seed `tags ["demo"]` — and includes
  two projects (`app`, `greeter`).
- `build.gradle.xdl` (in the `app` subproject) configures the plugin's `greetingApp` root —
  including `for "the 1.0 release"`, a property whose xdls name is a Java keyword: a config script
  writes such a name verbatim, and only the generated Java facade escapes it (`for_()`). Its
  `tags { append ["release"] }` composes with the settings seed, so the `greet` task prints
  `#demo #release`; `greeter` writes no `tags` and prints `#demo` alone (see `../defaults.md`).
- `preset-build.gradle.xdl` (scaffolded as `greeter/build.gradle.xdl`) invokes the plugin's
  `friendlyGreeting` preset — a named defaults bundle the plugin ships (see its descriptor) — so the
  build opts into `greeting "Hello there"` by name; `effective` shows it with `preset` provenance.
- The plugin's `demo-plugin.xdls` + `com.example.greeting.xdl` live in the
  **`xdl-gradle-plugin-authoring`** gallery — see that skill for what the plugin itself ships.

## Validation note

**Copied one of these into a real build and edited it? → run the SKILL.md Step 6 validation runbook
(`sync → LSP validate`) before any `gradle build`.** `.gradle.xdl` files validate only after
`xdl-gradle-sync` produces a manifest, and the LSP client (not a build) is the check (see
`../tooling-sync.md`). In the Gradle source repository, the end-to-end check (`GalleryEndToEndSpec` in
the `:xdl-skills` project) scaffolds a build from **both** galleries (this one for the scripts,
the plugin-authoring one for the schema/descriptor) and validates the whole set.
