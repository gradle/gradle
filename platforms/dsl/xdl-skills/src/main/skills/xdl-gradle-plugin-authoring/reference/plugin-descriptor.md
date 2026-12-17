# The plugin descriptor — `src/main/xdl/<plugin-id>.xdl`

A **config** file (not a schema), named for the plugin id (e.g. `com.example.greeting.xdl`), whose
top-level block name is **`plugin`**. It resolves against the plugin's own `.xdls` plus the folded
bootstrap `PluginDescriptor` host.

```configuration
plugin {
  displayName "Greeting"
  description "Adds a greeting to your build."
  // implementationClass :com.example.greeting.GreetingPlugin   // optional; a Symbol (ClassRef)
  // tags ["greeting", "demo"]
  reactions [:com.example.greeting.GreetingReaction]            // binds reactions — see reactions.md
  defaults [
    greetingApp { greeting "Hi" }
    Documented { publishDocs true }
    linting { strict true }
  ]
}
```

The descriptor has three roles.

## 1. Registration

`xdl-gradle-plugin` reads `displayName` / `description` / `tags` / `implementationClass` at your
build's configuration time and feeds Gradle's `gradlePlugin` extension — so you declare plugin
metadata once, here, not again in `build.gradle[.kts]`.

- With **no `implementationClass`**, codegen registers a **generated carrier**
  (`<your-plugin-id>.xdl.<LastSegment>Plugin`, e.g. `com.example.greeting` →
  `com.example.greeting.xdl.GreetingPlugin`) as the plugin's entry point.
- With an `implementationClass`, **your** class is the entry point, and **it must apply the generated
  carrier** — roles 2 and 3 both ride that carrier (the trap below).

### What a `ClassRef` is

`implementationClass` and `reactions` are **`ClassRef`s**: a Symbol carrying a class's
**fully-qualified name as written in Java source** — its *canonical* name, `:fully.qualified.Name`.
Not a JVM binary name: no `$`. The bootstrap types them with two aliases of `ClassRef` that name the
kind of class: `implementationClass: PluginClassRef?` takes a `Plugin`, and each element of
`reactions: [ReactionClassRef]?` takes a `Reaction`. The IDE reads these aliases to choose the classes
it offers when you complete one.

Tooling **maps** a `ClassRef` directly; it never **searches** for the class. A `reactions` entry is
pasted into `@BindReaction(<ref>.class)` (the Java compiler resolves it), `implementationClass` goes
straight to `Class.forName`, and the editor navigates to `<source-root>/<package>/<Simple>.java`.

Three consequences worth knowing before you type one:

- A **nested** class is bindable exactly where a `Class` is bound — in `reactions`
  (`:com.example.Outer.Inner` compiles fine) — and nowhere the name itself must be resolved. It
  will **not** load as an `implementationClass` (that needs a top-level class), and it will not
  navigate in the editor.
- The name must be spellable in Java. `Symbol` is a wider alphabet than a Java identifier, so
  `:my-plugin.Foo` and `:for.Foo` *parse* but are rejected — by `xdlCodegen` with the error located
  in the `.xdl`, and by the editor as you type: `class reference ':my-plugin.Foo' is not a valid
  Java class name: segment 'my-plugin' is not a Java identifier; a ClassRef is a class's
  fully-qualified name as written in Java source`.
- For a **Kotlin** reaction, editor navigation assumes the file is named after the class
  (`FooReaction.kt`); Kotlin does not require that, and a differently-named file simply will not be
  found — the binding itself is unaffected.

## 2. The `reactions` list (binding)

`reactions [ :Fqn, … ]` lists the reaction classes to bind. Codegen emits an `@BindReaction(Fqn.class)`
per entry **on the generated carrier**. The full rules, and the `implementationClass` trap, are in
**`reference/reactions.md`**. In short:

- **No custom `implementationClass`** → the generated carrier *is* the applied plugin, so the
  descriptor `reactions` list binds them. This is the low-ceremony path.
- **Custom `implementationClass`** → your class is applied, not the generated carrier, so the
  descriptor list **alone won't fire the reactions**. **Have your class apply the generated carrier**
  (`<your-plugin-id>.xdl.<LastSegment>Plugin`) — that is what the field's contract requires, and
  the only fix that also preserves the `defaults`/`presets` this descriptor ships: they ride the
  carrier's `@PluginDefaults`, which the consuming build reads only from *applied* carriers.
  Self-annotating `@BindReaction` on your class fires the reactions but **silently drops** those
  defaults and presets. (See the trap in `reactions.md`.)

## 3. Plugin-layer defaults

The `defaults [ ]` list ships plugin-layer defaults, honored **only by builds that apply this
plugin**. It uses the same scope-headed rule forms you would write in any `defaults [ ]` list — there is no
`for`/`extension` keyword, the head is just a name, and it may be written **qualified**
(`pkg.Name { … }`) when a bare one is ambiguous:

- `greetingApp { greeting "Hi" }` — default a property of a root/record by block name.
- `Documented { publishDocs true }` — default a property on every type carrying a trait.
- `linting { strict true }` — default a property inside an extension (by block name).

Note that a shipped rule is resolved in each *consumer's* schema universe, not yours. A bare head (a
block name such as `greetingApp`, or a type name such as `GreetingApp`) matches every declaration of
that name the consumer's build holds, so a rule that is clean in your build becomes `ambiguous target
'…' in a defaults rule` — failing the consumer's settings — if they also apply a plugin declaring the
same name, and they cannot edit your rule. A head qualified by **declared** name
(`com.example.greeting.GreetingApp { … }`) resolves to that one declaration and cannot become
ambiguous. It is the declared name that qualifies, not the block name:
`com.example.greeting.greetingApp { … }` is an unknown target at a rule head (`did you mean
'com.example.greeting.GreetingApp'?`) — the qualified block name is the spelling of a *build script's*
top-level head only. The same holds for a preset's head.

Inside the plugin layer a plugin's own defaults outrank those of the plugins it **declares** in
this descriptor's `plugins [ … ]` list (see §4) — authority comes from that declared list, not from
the dependency classpath, so two plugins where neither reaches the other through declared plugins
(directly or transitively) stay incomparable and a cell they disagree on is poisoned.

The **syntax, precedence, composition, and provenance** of these forms are defined once, in the
`xdl-gradle-authoring` skill's `defaults.md` — consult it for how a plugin default interacts with
settings defaults, schema defaults, and a build script's own values. This file only *illustrates* the
forms a descriptor uses.

## 4. Plugin presets (named, opt-in bundles)

The bootstrap `PluginDescriptor` host also carries the `Presets` trait, so a descriptor can ship
**presets** — named defaults layers a consuming build opts into by invoking the name — in a
`presets [ … ]` list (a `[String: default]` map) beside `defaults`:

```configuration
plugin {
  reactions [:com.example.greeting.GreetingReaction]
  // plugins ["com.example.base"]                             // reference/refine its presets, out-rank its defaults, imply its application
  presets [
    friendlyGreeting: greetingApp { greeting "Hello there" }   // name: Head { body }
  ]
}
```

A build applying the plugin then invokes `friendlyGreeting {}`. A head names a **root /
extension / record** — never a trait or `A & B` intersection — or **another preset**, which refines
it (inheriting its kind and its leaves); a preset body may likewise *reference* another preset
(bundles from bundles). The **full semantics** — declaration rules, the three invocation positions,
precedence (config › preset › ambient defaults, under layer dominance), references, refinement,
provenance (`<layer> preset '<name>' for <scope>`), and diagnostics — live in the
`xdl-gradle-authoring` skill's `defaults.md`. Three producer-side notes:

- **Cross-plugin references need a declaration.** The reference table spans every plugin in the
  composition, but visibility is **direct-declaration-only**: to *reference* — or *refine* — a preset
  another plugin ships, list that plugin in this descriptor's own `plugins`:
  `plugin { plugins ["com.example.base"] }`. That one declaration does three things — it grants
  reference visibility to that plugin's contributions (only to plugins you declare yourself; reaching
  one *through* a declared plugin grants no further rights), orders this plugin's defaults **authority**
  above theirs inside the plugin layer, and implies **application** (applying this plugin applies the
  declared ones, transitively and idempotently). Each declared id must resolve on the dependency
  classpath or on a sibling `<plugin-id>.xdl` in this project (a sibling wins an id collision;
  self-declaration is an error). Without the declaration, codegen fails located at the reference — or at
  the refining **head** — with `preset 'basePreset' is defined by plugin 'com.example.base', which this
  plugin does not declare; add it to plugins [ … ] to reference it`. Referencing a *settings*-defined
  preset from a plugin (the "hook pattern") is never legal: you may reference only the presets of
  plugins you declare at your own level.
- **Names are API.** Late binding makes a plugin-shipped preset name semantically load-bearing
  across sources — renaming or dropping one is a breaking change for consumers who invoke it, the
  same version-skew contract schema names have.
- A preset is **configuration-only**: no facade, no reaction binds to it; a reaction bound to the
  target root fires identically whether the build wrote `greetingApp {}` or `friendlyGreeting {}`.

## Validation

Codegen validates this descriptor against the plugin's schema universe: a bad host structure, an
unknown trait, or an unknown property fails the build with the error located in the `.xdl`. The
same pass checks every `ClassRef` (`implementationClass`, each `reactions` entry) against the Java
name grammar, so an unspellable reference fails here rather than as a `javac` error inside
`build/generated` or a `ClassNotFoundException` in someone else's build.

## Gotchas

- The descriptor's block name is `plugin`; its **filename must be the plugin id**. It may also be
  headed `xdl.gradle.bootstrap.plugin { … }` — the bootstrap `PluginDescriptor`'s qualified
  block name; your schema may not declare a root rooted `plugin` (see `schema.md`).
- A shipped `defaults`/`presets` rule resolves in the consumer's build, where a bare head can turn
  ambiguous; a head qualified by **declared** name cannot (§3).
- It is a `.xdl` **config**, not a `.xdls` schema — no type declarations here.
- Class references (`implementationClass`, `reactions`) are `ClassRef` Symbols (`:a.b.C`) — the
  canonical Java-source name, never a `$` binary name; `-` and Java keywords in a segment are a
  located codegen error and an editor diagnostic.
- A custom `implementationClass` changes how reactions bind **and whether this file's
  `defaults`/`presets` reach consumers at all** — read the trap in `reactions.md`.
- `defaults` is a **list** (`defaults [ … ]`), not a block. A plugin whose carrier ships a
  `defaults { … }` block instead contributes **nothing**: extraction skips a non-list payload, so
  those defaults never apply and the consuming build reports no error. Rebuild the plugin against the
  current `xdl-gradle-plugin`. (The one carrier
  shape that *does* fail loudly is a malformed `presets` payload: `plugin '<id>' ships its presets in
  an unexpected shape for '<property>'; rebuild the plugin against the current xdl-gradle-plugin to
  regenerate its carrier as '<property> [ name: Head { … }, … ]'`.)
- Editing this file stales the sync manifest — a plugin's defaults/presets are snapshotted into the
  manifest at sync time, so re-sync before consumers validate. (Editing the `.xdls` schema beside it
  does **not**: schemas in source directories are read live.)
