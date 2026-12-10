# `build.gradle.xdl` — project scripts

A project script configures a **plugin-contributed root**. Its top-level block name is the
block name of a `root` that one of the build's applied plugins ships — not a bootstrap type.

```configuration
greetingApp {
  recipient "world"
  greeting "Hi"
}
```

Here `greetingApp` is the block name of a plugin's `root GreetingApp { greetingApp { … } }`
(see the `xdl-gradle-plugin-authoring` skill). The script sets that root's properties and activates any of its
extensions.

A build script's **only** valid constructs are those the plugin root's **effective schema**
defines — its properties, its nested records, and the extensions applicable to it. Anything the
schema doesn't declare (including a top-level `plugins {}` block) is rejected.

## How it resolves

- **Single-pass** against the frozen schema registry assembled at settings time (the two-pass
  machinery is settings-only). Parse → evaluate against the registry → effective definition.
- The registry is assembled when the **settings** script runs; a `build.gradle.xdl` in a build
  whose settings were **not** XDL fails with an explicit message.
- Errors are located at `build.gradle.xdl:line:column`.

## Activating an extension

If a plugin contributes `extension Linting for <target>` — a trait, a root, another
extension, or a record — a build script activates it by its block name inside the body it targets:
the same extension-activation mechanics the base `xdl-authoring` skill covers, just with a
plugin-contributed extension. Blocks therefore nest: an extension targeting another extension
activates inside that one's block, and an extension targeting a record activates inside every
value of that record.

```configuration
greetingApp {
  recipient "world"
  linting {
    strict true
  }
}
```

## Project-layer defaults

If the plugin's root is declared `with Defaults` (the bootstrap capability trait), the build
script can host its own `defaults [ … ]` list — project-layer defaults layered on top of
settings/plugin defaults. The rule forms, composition, and precedence are in `defaults.md`.

```configuration
greetingApp {
  recipient "world"
  defaults [
    greetingApp { greeting "Hey" }
  ]
}
```

## Composing a list or map property

When the root property is a list or a map, a build script does not have to replace what lower
layers contributed: an op block composes with it. The demo settings script seeds `tags ["demo"]`;
this script appends, and the effective value is `["demo", "release"]` — each element with its own
provenance. A bare `tags ["release"]` would instead be a new *seed* (it wins the base value, while
sticky `prepend`/`append` contributions from below still survive). The full op vocabulary is in
`defaults.md`.

```configuration
greetingApp {
  recipient "world"
  tags { append ["release"] }
}
```

## Reading a build script's effective values

The value a property ends up with, and where it came from (a settings default, a plugin default,
or this script), is answered **authoritatively** by `xdl-lsp-client effective` / `explain` over the
synced manifest — see `effective-values.md`. The mechanics of how the layers interact are in
`defaults.md`. Only fall back to reasoning (flagged non-authoritative) when the tooling is genuinely
unavailable — a verb exiting 2 with `cannot read file` just means the path was wrong; the same facts
are also available via the editor's **Show Effective Definition** / **Explain Value** commands.

## Finding the plugin's root block name

The block name a build script starts with is the **inner block name** of a `root` one applied
plugin ships — e.g. `root GreetingApp { greetingApp { … } }` means the script starts with
`greetingApp` (the *block name*, not the type name `GreetingApp`). To find it, read the applied
plugins' `src/main/xdl/*.xdls` (or the sync-materialized universe). This is a **read** of the
plugin's schema; *authoring* that schema is the `xdl-gradle-plugin-authoring` skill.

Two applied plugins may ship roots with the **same** block name. The bare block name then names
neither, and the script fails at its head:
`ambiguous block name 'greetingApp': 'com.a.GreetingApp' (at …) and 'com.b.GreetingApp' (at …) both
declare this block name; qualify it as 'com.a.greetingApp' or 'com.b.greetingApp'`. Write the head
**qualified** by the package of the root you mean — `com.a.greetingApp { … }` (the editor offers
it as a **Qualify as** quick fix); the rest of the script is unchanged. If the message instead says
the roots `cannot be qualified apart`, both live in one package and only a plugin-side rename
helps. A root declared in no package cannot be qualified at all: the message still offers the
qualified spelling of any root that has one, and adds that the other `is in no package and cannot
be qualified, so reaching it requires renaming it`.

## Gotchas

- The block name is **not** `build` or a bootstrap type — it's the plugin root's block name (see
  above). If you don't know it, read the applied plugins' `src/main/xdl/*.xdls`. Qualify it
  (`pkg.greetingApp { … }`) only when the head is reported ambiguous.
- No `plugins {}` — declare plugins in settings.
- Property assignment is `name value` (no colon; colon is map-only — base skill).
- Validate with the LSP client first (fast), before any full Gradle build:
  `xdl-lsp-client validate --root <build-dir> <file>`. **Always pass `--root <build-dir>`** — without
  it the client can infer the wrong root and falsely report the root unresolved.
- Validation needs a current sync manifest that includes the plugin's schemas; an
  `unknown root/extension` error usually means you omitted `--root`, or the manifest is missing or
  stale (re-sync — see `tooling-sync.md`).
