# The plugin project — layout, build setup, codegen

A Gradle plugin that participates in XDL ships, under `src/main/xdl/`, **two authoring artifacts**
in two different languages — a schema and a descriptor — plus JVM reaction code and a small build
setup.

```
my-plugin/
  settings.gradle.xdl            # applies the built-in declarative-plugins
  build.gradle.xdl               # declarativePlugins { } or declarativePluginsKotlin { } — the whole build setup
  gradlew                         # wrapper pinned to the xdl-integrated distribution
  gradle/wrapper/                 #   (see "Generate the wrapper" below)
  src/main/
    xdl/
      <name>.xdls                 # the schema (types)            → reference/schema.md
      <plugin-id>.xdl            # the plugin descriptor          → reference/plugin-descriptor.md
    java/  or  kotlin/
      …/MyReaction.java|kt        # reactions                      → reference/reactions.md
```

> Default to the **declarative setup** below for Java and Kotlin reactions alike — no hand-written
> `build.gradle[.kts]` at all. A Kotlin plugin additionally puts a Kotlin toolchain on the settings
> classpath (see "Build setup — Kotlin reactions").

## Build setup — declarative (Java reactions)

The XDL-integrated distribution ships a built-in **`declarative-plugins`**. The plugin
project's settings apply it, and the build file declares the `declarativePlugins` project type it
contributes — that is the complete setup:

```
// settings.gradle.xdl
settings {
  plugins [
    { id "declarative-plugins" }
  ]
  rootProject { name "my-plugin" }
}
```

```
// build.gradle.xdl
declarativePlugins {
}
```

The root's reaction applies the real machinery — `java-library`, `java-gradle-plugin`, and the
bundled `xdl-gradle-plugin` — so codegen, facade compilation, and plugin registration run exactly as
under a hand-written build file, and everything else stays single-sourced from `src/main/xdl/`.
Like `xdl-gradle-plugin` itself, the ecosystem is a distribution built-in: applied by bare id, no
version, no repository entry (see "Where `xdl-gradle-plugin` resolves from").

Dependencies are declared on the root and map onto the real `java-library` configurations
(`api`/`implementation`/`compileOnly`/`runtimeOnly`). Repositories are **settings-level** — the
project types deliberately expose no repository surface; declare them once per build in
`dependencyResolutionManagement` (Gradle's default `PREFER_PROJECT` mode serves them to every
project that declares none of its own):

```
// settings.gradle.xdl                     // build.gradle.xdl
settings {                                  declarativePlugins {
  plugins [                                   dependencies {
    { id "declarative-plugins" }                api ["org.example:lib:1.0", { project ":base" }]
  ]                                             implementation ["org.example:impl:1.0"]
  dependencyResolutionManagement {            }
    repositories [:mavenCentral]            }
  }
}
```

Each scope is a list of `DependencyDeclaration`s, and the two forms mix freely in one list:

- a module coordinate string, `"group:name:version"`;
- `{ project ":path" }`, another project of the same build, named by its full Gradle path
  (`":base"`, `":libs:core"`), exactly as `project(":base")` names it in a Kotlin DSL script.

The target project must be included in the settings. It is looked up when the dependency is added,
as with `project(":base")` in a Kotlin DSL script, so a wrong path is an error while the declaring
project is configured, not at dependency resolution. A project dependency in `api` or
`implementation` is also needed for one plugin project to import another plugin project's schema in
the same build (see `schema.md`, "Schema composition across projects").

A plugin authored as **included build logic** works the same way: the included build carries its own
`settings.gradle.xdl` (applying `declarative-plugins`) and `build.gradle.xdl`, and the
consuming build lists it under `pluginManagement { includedBuilds ["build-logic"] }` — nothing
imperative anywhere in the build logic.

You do **not** add an explicit dependency on
`xdl-gradle-api`: `xdl-gradle-plugin` adds `gradleApi()` at `compileOnly` scope, and the reaction
SPI (`org.gradle.api.xdl.*`) plus `org.gradle.api.provider.Provider` are part of the Gradle API — so
generated facades and your reactions compile against them with nothing further to declare.

## Build setup — Kotlin reactions

A Kotlin-reaction plugin is declarative too: `declarativePluginsKotlin { }` is the same project type
plus a Kotlin toolchain. The toolchain is not part of the distribution, so the settings must put one
on the build classpath — the reaction applies whichever is there:

```
// settings.gradle.xdl
settings {
  plugins [
    { id "declarative-plugins" }
    { id "embedded-kotlin", apply false }
  ]
  dependencyResolutionManagement {
    repositories [:mavenCentral]
  }
}
```

```
// build.gradle.xdl
declarativePluginsKotlin {
}
```

`embedded-kotlin` here is an XDL front-end **alias** mirroring the Kotlin DSL accessor of the same
name: it desugars to the portal-published `org.gradle.kotlin.embedded-kotlin` plugin and — only when
the `version` is omitted — fills in the version the running distribution expects, keeping the
toolchain distribution-matched. An explicit `version` wins, and `apply false` is required (the
toolchain targets projects, not settings). Alternatively declare the official Kotlin plugin at a
version of your choosing — the reaction adapts:

```
    { id "org.jetbrains.kotlin.jvm", version "2.2.20", apply false }
```

The settings-level `dependencyResolutionManagement { repositories [:mavenCentral] }` is **required**
for a Kotlin plugin: neither toolchain configures repositories, and `kotlin-stdlib` plus the Kotlin
compiler's own artifacts resolve from a real repository — the toolchain pins versions, not
artifacts. A Java plugin needs it only when it declares `dependencies` (the XDL side itself is all
on `gradleApi()`). With the embedded toolchain, a version-skew warning from `EmbeddedKotlinPlugin`
is possible when the published bundle lags the distribution's embedded Kotlin; it is cosmetic.

### Fallback: a hand-written `build.gradle.kts`

Where the plugin project's build cannot be declarative, the imperative setup still works. (The
imperative fallback for a *Java* plugin is the same file minus the Kotlin lines:
`plugins { id 'java-gradle-plugin'; id 'xdl-gradle-plugin' }` — nothing else.)

```kotlin
// build.gradle.kts
plugins {
  id("java-gradle-plugin")
  `embedded-kotlin`                // Kotlin DSL accessor — portal-published, auto-versioned
  id("xdl-gradle-plugin")
}

repositories {
  mavenCentral()                   // required — the plugin pins the VERSION, not the artifacts
}
```

One near-miss to avoid in the fallback: `` `kotlin-dsl` `` — it resolves without a version too, but
it layers the Gradle Kotlin DSL conventions (SAM-with-receiver etc.) onto your sources, which
changes lambda semantics and breaks ordinary reaction code (`register("greet") { task -> … }` stops
compiling). It is for build scripts and precompiled script plugins, not plain plugin sources.

## Where `xdl-gradle-plugin` resolves from

`xdl-gradle-plugin` is not a third-party plugin you fetch from a repository. It ships in the
XDL-integrated Gradle distribution's `lib/plugins/`, so `plugins { id("xdl-gradle-plugin") }`
resolves like a builtin core plugin — **no version, no `pluginManagement` repository entry**. The
same is true of `declarative-plugins` (the declarative setup's settings plugin) and of the
routed `.gradle.xdl` support: they are the distribution, not dependencies.

## Generate the wrapper

Everything above assumes the build runs an **xdl-integrated distribution**, and the wrapper is how
the project pins one (`./gradlew` runs the wrapper's distribution, and so does the `xdl-gradle-sync`
that its `--print-tools-path` names, SKILL.md step 1). The distribution installs by version alone
from **Gradle's own distribution server**. When scaffolding a **new** plugin project, generate the
wrapper before the first sync/build: read the current version `<V>` from the "Update the Gradle
wrapper" section of `https://declarative.gradle.org/get-started/existing-build/index.md` — the
authoritative "what is current" pointer, whose `./gradlew wrapper --gradle-version <V>` command
names the version — write an empty `settings.gradle` stub (stock Gradle's wrapper task needs a
settings file it recognizes, and does not recognize an XDL-only directory), then, with any `gradle`
on `PATH`:

```bash
touch settings.gradle
gradle wrapper --gradle-version <V>
# run the task AGAIN through the wrapper just written: the first run records the version but
# writes the stock Gradle's scripts/jar; the second lets the pinned distribution write its own
./gradlew wrapper
# delete the stub now that the wrapper is written — an xdl-enabled Gradle finds the build
# through settings.gradle.xdl
rm settings.gradle
```

If the page is unreachable (tell the user, skip — never guess a version), no `gradle` is
on `PATH` (download a temporary copy of the pinned distribution and generate the wrapper with it —
`--no-daemon`, invoked by full path, temp dir removed after), or the build already has a wrapper,
follow the rules in the `xdl-gradle-authoring` skill's `reference/tooling-sync.md` ("Creating a new
build" — the download fallback, the tell-the-user cases, and never overwriting an existing wrapper
without asking).

## What `xdlCodegen` does

`xdl-gradle-plugin` registers the `xdlCodegen` task, which on each build:

1. Reads every `.xdls` under `src/main/xdl/` (folding in the bootstrap settings schema so
   `extension … for Settings` resolves).
2. **Generates one read-side Java file per declared type that generates one** into
   `build/generated/xdl/java/` — a facade interface for a root, extension, record or trait; a
   `record` for a refinement; an `enum` for a `Symbol` set refinement; a `sealed interface` for a
   union alias; nothing for a transparent alias. All are auto-wired into the `main` source set, so
   they compile in and are visible to your reactions (`reference/reactions.md`).
3. **Packs the source schemas into the jar** under `META-INF/xdl/`, so downstream plugins and the
   consuming build can compose against your types.
4. **Reads the `<plugin-id>.xdl` descriptor** for plugin registration (feeds Gradle's `gradlePlugin`
   extension) and generates the plugin's carrier (`reference/plugin-descriptor.md`).
5. **Validates** the schema and the descriptor against the plugin's schema universe — a parse error,
   an unknown trait/property, or a bad defaults-host structure fails the build with a
   `file:line:column` diagnostic.

## Validation

**Run the validation runbook in SKILL.md Step 5** (`sync → LSP validate → then build`) — that is the
one procedure; this section only explains *what each step covers*.

- **The LSP pass (step 2) validates your `.xdls` and any `.gradle.xdl`** — instantly, running no
  Gradle — and is **required before any `gradle build`**. Always pass `--root <build-dir>`.
- **The build (step 3) covers what the LSP can't:** the **`<plugin-id>.xdl` descriptor** is validated
  by `xdlCodegen` (a bad host structure / unknown trait / unknown property fails the build, located in
  the file); **facades + reactions** are plain Java/Kotlin, so a compile error is the only signal.
  `xdl-gradle-sync` already builds the plugin, so the sync in step 1 surfaces codegen errors too.

> **Do not let this list talk you out of the LSP pass.** "The descriptor/reaction I care about needs a
> build" is true — and still not a reason to skip step 2. The `.xdls` and `.gradle.xdl` validate in
> milliseconds, and a broken `.xdls` makes codegen fail anyway. LSP-check them first; never jump
> straight to `gradle build`.

After editing the **descriptor** (`<plugin-id>.xdl`), **re-sync** so consumers see the change: a
plugin's defaults/presets are snapshotted into the manifest at sync time, so the manifest is
otherwise stale. Editing the **`.xdls` schema** needs no re-sync — the server reads schemas in source
directories live.

## Gotchas

- The `.xdls` and the `.xdl` are **separate files in different languages** — don't put `plugin { … }`
  in the `.xdls`, don't put type declarations in the `.xdl`.
- A plugin project needs **no `build.gradle[.kts]`** — the declarative pair (`settings.gradle.xdl`
  applying `declarative-plugins` + `build.gradle.xdl` with `declarativePlugins { }` /
  `declarativePluginsKotlin { }`) is the whole build setup. Don't add a build script beside it.
- The declarative `build.gradle.xdl` is a routed XDL file like any other — LSP-validate it in the
  Step 5 runbook along with your `.xdls`.
- No explicit `xdl-gradle-api` dependency — `gradleApi()` (added by the plugin at `compileOnly`)
  covers `org.gradle.api.xdl.*`.
- A Kotlin plugin needs a toolchain in the settings plugins list (`{ id "embedded-kotlin",
  apply false }` — the alias fills in the version — or `org.jetbrains.kotlin.jvm` with an explicit
  version) *and* settings-level `dependencyResolutionManagement { repositories [:mavenCentral] }`
  for the Kotlin artifacts; a Java setup needs neither. There is NO per-project `repositories` —
  repositories are always settings-level.
- `xdl-gradle-plugin` and `declarative-plugins` have no version/repository — they are
  builtins of the XDL distro. `embedded-kotlin` is NOT a builtin: the alias resolves the
  portal-published kotlin-dsl plugins bundle, so `pluginManagement.repositories` must keep the
  portal (the default when the block is absent).
