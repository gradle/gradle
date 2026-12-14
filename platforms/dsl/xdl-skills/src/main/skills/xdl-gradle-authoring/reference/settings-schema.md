# `settings.gradle.xdl` — the bootstrap Settings schema

A settings script is one top-level body whose block name is exactly **`settings`**, resolved against
the built-in **bootstrap schema** (`package xdl.gradle.bootstrap`). Every block is
**optional** — a `settings { }` that omits every block still validates.

```configuration
settings {
  pluginManagement {
    repositories [:mavenCentral, "https://repo.example.com/m2"]
    includedBuilds ["build-logic"]
  }
  plugins [
    { id "com.example.greeting", version "1.0" },
    { id "com.example.optional", version "1.0", apply false }
  ]
  rootProject {
    name "my-build"
  }
  include ["app", "lib"]
}
```

## The schema (what you're writing against)

The **authoritative** bootstrap schema is whatever `xdl-gradle-sync` resolves for your build. It
ships inside the XDL-integrated Gradle distribution (not with this skill), so a sync materializes
the exact schema text your distro carries at:

```
<build-dir>/.gradle/xdl/bootstrap/settings-bootstrap.xdls
```

Read that file to see the canonical, in-effect schema — don't treat the excerpt below as the source
of truth. The block-by-block notes in this doc explain the *semantics* the raw schema can't; the
schema text there is what pins the exact property names, types, and defaults for your build.

The core you write against is the `Settings` root (illustrative excerpt):

```schema
closed trait Defaults { defaults: [default]? }        // merged in via `with`
closed trait Presets  { presets: [String: default]? } // merged in via `with`

root Settings with Defaults & Presets {
  settings {
    pluginManagement: PluginManagement?
    plugins: [PluginRequest]?
    dependencyResolutionManagement: DependencyResolutionManagement?
    rootProject: RootProject?
    include: [String]?
    // defaults: [default]?          // from `Defaults` — the settings-layer defaults list
    // presets: [String: default]?   // from `Presets`  — the settings-layer preset table
  }
}
```

where `PluginManagement`, `PluginRequest`, and `RootProject` are records the same schema declares:

```schema
closed record PluginRequest {
  id: String
  version: String?
  apply: Bool = true      // omit to apply; set `apply false` to stage without applying
}

closed record PluginManagement {
  repositories: [RepositoryNotation]?   // builtin symbol or String maven URL
  includedBuilds: [String]?             // root-project paths of plugin-contributing builds
}

record RootProject {
  name: String            // required when the block is declared
}
```

## Block-by-block

### `pluginManagement`
Where settings-level plugins resolve **from** — not the list of plugins applied (that's
`plugins`).
- `repositories: [RepositoryNotation]?` — each entry is a **builtin symbol** (`:gradlePluginPortal`
  or `:mavenCentral`) or a **String** maven URL. Mixed lists are fine: `[:mavenCentral, "https://…"]`.
- `includedBuilds: [String]?` — root-project paths of included builds that contribute plugins (the
  convention-plugin / `build-logic` pattern).

### `plugins`
A **list of plugin requests** (`[PluginRequest]`). Each request is a record:
- `id: String` — the plugin id (required).
- `version: String?` — optional (omit for a plugin from an included build, or for a built-in
  ecosystem the distribution ships — `{ id "declarative-plugins" }` — which contributes its
  schema only when applied here).
- `apply: Bool = true` — set `apply false` to put a plugin on the classpath without applying it.
- `embedded-kotlin` is a front-end **alias**: it desugars to the portal-published
  `org.gradle.kotlin.embedded-kotlin` plugin and, only when `version` is omitted, fills in the
  version the running distribution expects. Declare it `apply false` (it targets projects, not
  settings) — the plugin-authoring skill's Kotlin setup is its main use.

```configuration
plugins [
  { id "com.example.greeting", version "1.0" },
  { id "com.example.diagnostics", apply false }
]
```

### `dependencyResolutionManagement`
Build-wide repositories for **project dependency resolution** — the same `RepositoryNotation` list
`pluginManagement.repositories` uses (`:mavenCentral` / `:gradlePluginPortal` symbols, or a String
maven URL). Maps onto Gradle's `dependencyResolutionManagement` in its default `PREFER_PROJECT`
mode, so these serve every project. This is the ONLY repository surface for projects — the built-in
ecosystem's project types (`declarativePlugins`, `declarativePluginsKotlin`) deliberately expose no
`repositories` property, and a third-party plugin's project types are expected to do the same.

```configuration
dependencyResolutionManagement {
  repositories [:mavenCentral]
}
```

### `rootProject`
Renames the root project. Declaring the block **requires** `name` — an empty `rootProject {}`
would configure nothing and is a validation error.

### `include`
A list of subproject paths: `include ["app", "lib", "shared"]`.

### `defaults` (settings layer)
`Settings` is `with Defaults`, the bootstrap trait declaring `defaults: [default]?`, so a settings
script can host a build-level `defaults [ … ]` **list** that seeds defaults for the
roots/traits/extensions/records the build's plugins declare. Each element is a scope-headed rule
(`Head { … }`; no `for`/`extension` keyword). See `defaults.md` for the head forms (bare, qualified,
`&`), composition, and how these interact with build-script values.

In the example below, `greetingApp` and `Documented` are **not** bootstrap types — they come from
the applied `com.example.greeting` plugin's schema (see the `xdl-gradle-plugin-authoring` skill); the `defaults`
list resolves against the full registry the build's plugins contribute.

```configuration
settings {
  plugins [ { id "com.example.greeting", version "1.0" } ]
  defaults [
    greetingApp { greeting "Hi" }      // root-block name rule (plugin type)
    Documented { publishDocs true }    // single-trait rule (plugin trait)
  ]
  include ["app"]
}
```

### `presets` (settings layer)
`Settings` also carries the bootstrap `Presets` trait, which declares `presets: [String: default]?`
— a **map** of invocable names to defaults rules (`name: Head { … }`). A preset is the *named, opt-in*
twin of an ambient `defaults` rule: it does nothing until a config document invokes its name where
the target's own head would go (top level for a root head, value position for a record head,
activation position for an extension head). The head names a root, extension, or record — or
another preset, which **refines** it, inheriting its kind and its leaves; never a trait or trait
intersection. Bodies validate eagerly at declaration time. See `defaults.md` for invocation,
precedence, and diagnostics.

```configuration
settings {
  plugins [ { id "com.example.greeting", version "1.0" } ]
  presets [
    casualGreeting: greetingApp { greeting "Hey" }   // root-headed — invoked as a whole body
  ]
  include ["app"]
}
```

## Scope

The settings schema is intentionally small; a plugin adds settings-level configuration by
contributing an `extension … for Settings` (see the `xdl-gradle-plugin-authoring` skill), not by
extending this schema in place.

Several bootstrap declarations are **`closed`** — the modifier that withdraws a body from
extension. No extension applies inside one, and naming it as a `for` target is a schema-build
error (`'PluginManagement' is closed and cannot be extended`):

- `PluginRequest` and `PluginManagement` — the build reads them before any plugin is applied, so
  there is no plugin there yet to have contributed a block.
- `PluginDescriptor` — the toolchain reads a fixed set of fields from a descriptor.
- `Defaults` and `Presets` — data-slot traits, not splice points; an extension targeting one would
  land in every host that carries it.

`Settings` itself stays open, and so do `RootProject` and `DependencyResolutionManagement`:
`extension … for Settings` is the plugin contract, and a `closed` declaration still merges its
`with`-clause traits and still receives trait-headed defaults rules.

## Gotchas

- The block name must be exactly `settings`; a wrong block name resolves as an unknown root. It
  may also be written qualified, `xdl.gradle.bootstrap.settings { … }` — needed only if some jar
  on the settings classpath declares a second root rooted `settings`, which makes the bare
  head ambiguous.
- Every block is optional; **don't** invent required settings properties.
- `defaults` is a **list**, `presets` is a **map** — the `name:` colon in a preset entry is the
  map-key colon, not a property assignment.
- `plugins` entries use record syntax (`{ id "…" }`), and `id`/`version` are **`name value`**
  (no colon — colon is map-only; see the base skill).
- Repository symbols are the two builtins only; anything else must be a String URL.
- Validating a settings script still needs a sync manifest — see `tooling-sync.md`.
