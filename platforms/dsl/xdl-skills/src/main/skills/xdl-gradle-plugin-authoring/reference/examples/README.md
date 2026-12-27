# Plugin-authoring example gallery

The **canonical** source of truth for the demo plugin `com.example.greeting` — one coherent
schema ↔ descriptor ↔ facade ↔ reaction story. The `xdl-gradle-authoring` (consumer) skill's gallery
defers here; its `settings.gradle.xdl` / `build.gradle.xdl` configure the very types this plugin
declares, so **the type names must stay in lockstep** (a rename here silently breaks those scripts —
`GalleryEndToEndSpec` in the Gradle repo's `:xdl-skills` project is what catches the drift).

## The demo plugin

`demo-plugin.xdls` declares:
- trait `Documented` (`publishDocs: Bool?`),
- `extension Linting for Documented` (`linting { strict: Bool = false }`),
- `record case` (`upper: Bool = false`) — a declared name Java cannot spell,
- `root GreetingApp with Documented & Defaults` (`greetingApp { recipient; greeting = "Hello";
  for = "the build"; letterCase: case?; tags: [String]? }`),
- `extension SiteInfo for Settings` (`siteInfo { url: String }`).

`for` and `case` are ordinary xdls names (the structural keywords are contextual) and reserved Java
ones, so they are the gallery's live example of the `_`-escape: the facade accessor is `for_()`, the
record's interface is `case_`, and a build script still writes `for "…"`. `reactions.md` §3 has the
rule; `GreetingReaction` reads both.

`tags` is the gallery's live example of a **composed** list property: the consumer gallery's settings
script seeds it (`tags ["demo"]`) and its project script appends to it (`tags { append ["release"] }`),
so the reaction prints `#demo #release` for `app` and `#demo` for `greeter` — the composed value, not
either file's literal. A list cannot carry a schema default (the schema literal grammar is scalar-only),
which is why the seed lives in a `defaults` rule.

## Files

| File | Role | Language |
|---|---|---|
| `demo-plugin.xdls` | the plugin **schema**: project root `with Defaults`, a component trait + extension, a nested `record`, and an `extension … for Settings` | `.xdls` schema |
| `com.example.greeting.xdl` | the **plugin descriptor** (block name `plugin`, filename = plugin id): registration + a `reactions` list + a `defaults [ … ]` list + a `presets [ … ]` list (the `friendlyGreeting` named bundle consumers invoke) | `.xdl` config, validated by codegen |
| `GreetingApp.java` | **verbatim `xdlCodegen` output** for the root facade a reaction reads — what lands in `build/generated/xdl/java/com/example/greeting/`. A constructible facade in full: the accessors, the `from` factory, then the nested `final class Impl$` that `from` builds. Never hand-written, never copied into `src/` (it would collide with codegen); the naming/supertype/accessor conventions it illustrates are spelled out in `../reactions.md` §3 | Java (generated) |
| `case_.java` | **verbatim `xdlCodegen` output** for the record declared `case` — the escaped-name reference: `interface case_`, with the generated `/// xdl record \`case\`.` note | Java (generated) |
| `GreetingReaction.java` | a **reaction** reacting to `GreetingApp` in `Project` context, reading the escaped `for_()`, the `case_` record, and the composed `tags()` list | Java |
| `GreetingReaction.kt` | the same reaction in Kotlin | Kotlin |
| `settings.gradle.xdl` | the plugin project's settings (**Java** reaction variant): applies the built-in `declarative-plugins` | `.gradle.xdl` |
| `build.gradle.xdl` | the plugin project's build (**Java** reaction variant): `declarativePlugins { }` — the whole build setup, no `build.gradle[.kts]` | `.gradle.xdl` |
| `settings-kotlin.gradle.xdl` | the plugin project's settings (**Kotlin** reaction variant): the ecosystem plus the `embedded-kotlin` alias (`apply false`) supplying the distribution-matched Kotlin toolchain, and the required settings-level `dependencyResolutionManagement { repositories [:mavenCentral] }` | `.gradle.xdl` |
| `build-kotlin.gradle.xdl` | the plugin project's build (**Kotlin** reaction variant): `declarativePluginsKotlin { }` — the whole build setup (repositories live in settings) | `.gradle.xdl` |

## How they fit together

- `demo-plugin.xdls` + `com.example.greeting.xdl` are what the plugin ships under `src/main/xdl/`.
- `xdlCodegen` turns the schema into facades like `GreetingApp.java` / `case_.java` and reads the
  descriptor for registration + reaction binding. (`GalleryCodegenSpec` runs the real generator over
  `demo-plugin.xdls` and asserts both gallery facades are byte-identical to its output, so they can't
  drift from codegen; `GalleryEndToEndSpec` then dispatches a reaction that reads the escaped names,
  so the whole chain — codegen → javac/kotlinc → plugin jar → binder — is covered by real artifacts.)
- `GreetingReaction` reacts to the evaluated `greetingApp` root. It is bound via the descriptor's
  `reactions` list because the plugin declares no custom `implementationClass` (Path A in
  `../reactions.md`); with a custom `implementationClass`, that class must apply the generated
  carrier — otherwise the descriptor's `defaults`/`presets` are silently dropped too.
- Both build setups are **declarative**: `settings.gradle.xdl` + `build.gradle.xdl` for Java
  reactions, `settings-kotlin.gradle.xdl` + `build-kotlin.gradle.xdl` for Kotlin ones (same
  project shape; the Kotlin variant's settings add the `embedded-kotlin` toolchain alias and the
  build-wide `dependencyResolutionManagement { repositories [:mavenCentral] }` a Kotlin build needs —
  repositories are settings-level, never per project). A hand-written `build.gradle.kts` remains only
  as a fallback — see `../plugin-project.md`.

## The consumer side

`settings.gradle.xdl` (applies this plugin, seeds settings defaults), `build.gradle.xdl`
(configures `greetingApp`), and `preset-build.gradle.xdl` (invokes this plugin's `friendlyGreeting`
preset) live in the **`xdl-gradle-authoring`** skill's gallery — they are how a build *uses* this
plugin, not how it is built.

## Validation note

**Copied one of these into a real project and edited it? → run the SKILL.md Step 5 validation runbook
(`sync → LSP validate → then build`) before any `gradle build`.** The LSP validates the `.xdls` and
any `.gradle.xdl` in milliseconds; the build then covers what it can't — the descriptor (`xdlCodegen`)
and reactions/facades (Java/Kotlin compile). The end-to-end check (`GalleryEndToEndSpec` in the Gradle
repo's `:xdl-skills` project) scaffolds a build from this gallery (plugin) + the consumer
gallery (scripts) and validates the whole set.
