# The plugin schema — `src/main/xdl/<name>.xdls`

A normal XDL schema (all base `xdl-authoring` rules apply). Two Gradle-specific moves: contributing
a **project-level root** and contributing a **settings-level block**.

```schema
package com.example.greeting

import xdl.gradle.bootstrap

/// Capability a component opts into.
trait Documented {
  publishDocs: Bool?
}

/// Extra config spliced into any Documented component.
extension Linting for Documented {
  linting {
    strict: Bool = false
  }
}

/// Letter case for the rendered greeting.
record case {
  /// Shout the greeting word in upper case.
  upper: Bool = false
}

/// The project-level root a `build.gradle.xdl` configures.
/// `with Defaults` lets a build script host its own project-layer `defaults [ … ]`.
root GreetingApp with Documented & Defaults {
  greetingApp {
    /// Who to greet.
    recipient: String
    /// The greeting word.
    greeting: String = "Hello"
    /// What the greeting marks — named in the `greet` task's output.
    for: String = "the build"
    /// How the greeting word is cased.
    letterCase: case?
    /// Hashtags appended to the rendered greeting — a list, composed across layers.
    tags: [String]?
  }
}

/// A settings-level block this plugin contributes (spliced into `settings { }`).
extension SiteInfo for Settings {
  siteInfo {
    url: String
  }
}
```

## Project-level config: a `root`

Ship a `root`. Its **block name** (the inner block name — `greetingApp`, not the type name
`GreetingApp`) is what a `build.gradle.xdl` starts with. A build script sets that root's
properties and activates any of its extensions (the consumer side — see the `xdl-gradle-authoring`
skill's `build-scripts.md`).

- **`with Defaults`** (the bootstrap capability trait — needs `import xdl.gradle.bootstrap`) lets a
  build script that configures this root host its own project-layer `defaults [ … ]` list.
  Include it when you want build authors to seed conventions locally.
- The root is also the natural **reaction target**: a `Reaction<GreetingApp, Project>` fires for
  it (`reference/reactions.md`).

## Settings-level config: `extension X for Settings`

To contribute a **new block to the settings body**, declare `extension X for Settings`. This is the
spec-legal `extension … for <Root>` form (the bootstrap `Settings` is a root), and it
requires `import xdl.gradle.bootstrap`.

- It **adds a new block** to `settings { }` — it does **not** change the declared shape of the
  built-in `plugins`/`pluginManagement`/`rootProject`/`include` blocks (the settings schema is
  owner-gated; see the `xdl-gradle-authoring` skill's `settings-schema.md`).
- `Settings` is not the only door. A `for` target may be a trait, a **root**, an **extension**
  or a **record**, and every body is extensible unless its author declared it `closed` — so a
  plugin can also target the bootstrap's open records, `extension Repos for
  DependencyResolutionManagement` or `extension Vcs for RootProject`, which add a nested block
  inside `dependencyResolutionManagement { }` / `rootProject { }` rather than reshaping them.
- `PluginDescriptor`, `PluginRequest`, `PluginManagement` and the `Defaults`/`Presets` traits are
  declared **`closed`**, so naming one after `for` fails the schema build
  (`'PluginDescriptor' is closed and cannot be extended`) — your own descriptor still writes its
  fields normally.
- A `Reaction<SiteInfo, Settings>` fires for it when a build activates the block.

## Extending another plugin's block

A `for` clause can name **another plugin's extension** — `extension Snapshots for Dependencies`
splices `snapshots { … }` into that plugin's `dependencies { … }` block wherever it is active — or
**another plugin's record**, reaching every instance of it. Nothing is required of that plugin
beyond leaving the body open: it does not have to have anticipated you with a trait. Put the
declaring plugin on your `api`/`implementation` classpath so its schema package is importable, and
declare its plugin id in your descriptor's `plugins` list if your defaults depend on it
(`reference/plugin-descriptor.md`).

Targeting by name reaches exactly that one body; targeting a **trait** is still how you reach a
family of bodies, including ones written after you. And the author's counter-move is `closed`: a
closed body refuses every target, which is an API break for its extenders reported at their `for`
clause.

## Traits, records, unions, refinements

The base-language building blocks (`xdl-authoring`'s `reference/syntax.md` and
`reference/semantics.md`) work here as everywhere; what follows is what they mean for a plugin's
generated Java. Traits are capability contracts a `with`-clause opts into; they are also reaction
targets (`Reaction<Documented, Project>` fires for every type declared `with Documented`) and facade
supers (`GreetingApp`'s facade `extends RootFacade, Documented`).

**A union is a closed, addressable set**, and codegen leans on all three of the language's rules: its
named branches carry distinct names, it holds at most one branch per primitive kind and at most one
list and one map branch, and composing unions merges a type reached twice. That is what lets the
generated `sealed interface` give every branch exactly one `case` arm. A branch this codegen run does
not generate into the union's own package — one in another package of yours, and anything from a
library schema — cannot be a Java subtype of the union and rides a nested wrapper record instead;
`reference/reactions.md` §3 has the shape and how a reaction matches it.

**A map's key type is a primitive or a refinement of one.** A record, list, map or union at key
position is refused when the schema is built, so a key always lowers to a boxed primitive or a
generated refinement/enum type.

**A `Symbol` set refinement enumerates.** `type LogLevel = Symbol where it in [:trace, :debug]` is
the schema way to spell a closed set of symbols, and codegen turns it into a Java `enum` rather than
a plain string — so a reaction reads a constant and `switch`es on it. Any member spells a
constant: `.` and `-` are legal in an XDL `Symbol` but not in a Java identifier, so they are mapped
(`:reject-all` → `rejectAll`, `:a.b` → `a_b`), and a reserved one like `:for` escapes to `for_`;
`toString()` always gives back the symbol you wrote. Only two *different* members landing on the
same constant fails codegen. Any other predicate (`where it == :on`) becomes a one-component Java
`record` instead. Details in `reference/reactions.md` §3.

**Naming a slot-only capability trait.** A trait whose entire surface is one slot is named after
that slot, as a bare noun — the bootstrap's `Defaults { defaults: [default]? }` and
`Presets { presets: [String: default]? }`. `Has<Slot>` is reserved for the case where the slot's
TYPE already claims the name, as Gradle's built-in ecosystem schemas do — package
`org.gradle.xdl.ecosystem.common.dsl` declares both `record Dependencies` and
`trait HasDependencies { dependencies: Dependencies? }` — which is why a root legitimately reads
`with HasDependencies & Defaults`: one rule, two spellings, decided by whether the type took the
name first.

## Schema composition across projects

A plugin can `import` packages another plugin declares **if it depends on that plugin in `api` or
`implementation`**: a project dependency on it, or a module dependency with `META-INF/xdl/` schemas
in its jar. `compileOnly` and `runtimeOnly` are not enough: the imported schemas are read from the
runtime classpath, and the generated Java is compiled against the compile classpath. In a
`declarativePlugins` project the project dependency is written on the root:

```
declarativePlugins {
  dependencies {
    api [{ project ":base" }]
  }
}
```

(`api(project(":base"))` in a hand-written `build.gradle.kts`.) Schema universes compose across
project boundaries — a downstream plugin's schema resolves upstream types. This is how a
`build-logic` convention plugin builds on a base plugin's types.

- Use `api` (not `implementation`) when your **public** schema references the dependency's
  types, so consumers of your plugin also see them.
- Codegen resolves the whole universe: an unresolved `import` or unknown type fails `xdlCodegen` with
  a located diagnostic.

## Gotchas

- The **block name** (inner block name) is what consumers write, not the type name. `root
  GreetingApp { greetingApp { … } }` → a build script starts with `greetingApp`.
- Pick a block name **no other root in your consumers' builds uses**. Block names are not
  qualified, so if another applied plugin ships a root with the same one, every consumer must
  write `com.example.greeting.greetingApp { … }` instead of `greetingApp { … }` (the bare head
  becomes an `ambiguous root` error). Codegen warns when a root of your source set shares
  its block name with one in your own universe (`roots '…' and '…' both declare block name
  'greetingApp'; …`).
- Never use the bootstrap's own block names, **`settings`** or **`plugin`**: every build writes
  `settings { … }` and every plugin descriptor `plugin { … }`, so a second root rooted either
  would break them all. `xdlCodegen` refuses it at the block name: `block name 'settings' is the Gradle
  bootstrap's ('xdl.gradle.bootstrap.Settings'); every consuming build writes it, so a plugin
  root must choose another block name`.
- `extension … for Settings` needs `import xdl.gradle.bootstrap`; without it the target is
  unresolved.
- A settings extension **adds** a block; it cannot modify the built-in settings blocks.
- Renaming a root/trait/extension/property is breaking for every consumer and for the type's
  facade + reaction — change all together.
- XDLS's structural keywords (`record`, `for`, `type`, `with`, `extension`, …) are **contextual** —
  legal as names — but a name Java cannot spell is `_`-escaped in the generated facade, and a
  **package** segment that is a Java keyword/literal fails codegen outright (`package for.type`).
  A `Symbol` set refinement member is mapped rather than escaped (`:reject-all` → `rejectAll`), and
  fails only when two different members collide on one constant.
  The schema above is the live example: `for: String` → `Provider<String> for_()` inside
  `examples/GreetingApp.java`, `record case` → `interface case_` in `examples/case_.java`. Rules in
  `reference/reactions.md` §3.
- A `///` doc can **name another declaration** — `[GreetingApp]`, `[GreetingApp.recipient]`, a bare
  `[upper]` inside the declaring record, `[extension:linting]` for a block name — and codegen turns it
  into a real javadoc link under the *Java* name, leaving your text alone (`[case]` reads "case",
  links to `case_`). A name that resolves to nothing stays literal text plus a warning; it never
  fails the build. Forms in `reference/reactions.md` §3, syntax in the `xdl-authoring` skill's
  `reference/syntax.md`.
