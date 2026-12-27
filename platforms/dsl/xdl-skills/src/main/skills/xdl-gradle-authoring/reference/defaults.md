# Defaults ↔ build-script values

A `defaults [ ]` list seeds values for properties a build script doesn't set. This is how a
plugin or a build ships "conventions." The interesting part is the **interaction**: when a build
script also sets the property, who wins, how multiple defaults **compose**, and how the effective
value records where it came from (**provenance**).

> **Syntax.** `defaults` is an **ordinary list property** — `defaults [ … ]`, not a `defaults { … }`
> block. Each element is a **rule**: a scope-headed record `Head { … }`. A rule targets its scope by
> naming it (`javaLibrary { … }`, `Component { … }`, `Component & Testable { … }`), bare or
> **qualified** (`tools.Component { … }`); there are no `for` or `extension` keywords. The slot is
> typed `defaults: [default]?`, carried by the bootstrap `Defaults` trait (named after the slot it
> carries).

## Two default sources (layers)

- **Settings layer** — `settings { defaults [ … ] }` in `settings.gradle.xdl` (the `Settings`
  root is `with Defaults`). Applies build-wide.
- **Plugin layer** — a plugin's `<plugin-id>.xdl` descriptor, `plugin { defaults [ … ] }`
  (see the `xdl-gradle-plugin-authoring` skill). Honored **only for plugins the build applies**.
- **Project layer** — a `build.gradle.xdl` root that is `with Defaults` can carry its own
  `defaults [ … ]`, layered on top of settings/plugin defaults (see `build-scripts.md`).

All three use the **same rule forms** below.

## The rule shape

Each element of the list is a rule: a **scope-expression head** followed by a body of property
assignments.

```configuration
settings {
  defaults [
    javaLibrary { javaVersion 17 }          // target a root by block name
    Component { publishJavadoc true }        // target every carrier of a trait
    Component & Testable { runTests true }   // target carriers of a trait intersection
    checkstyle { configFile "cfg/cs.xml" }   // target an extension by block name
  ]
}
```

A **scope-expression head** is `Name (& Name)*`, where each `Name` may be written bare or
**qualified** as `pkg.Name`. A single BARE name resolves in **one widened namespace** — a root
block name, a root/record/extension **type name**, an extension **block name**, a trait, or a record
— whichever the schema declares. Both spellings of one scope collapse to the same target. `&` forms
a **trait intersection** (only traits combine with `&`), and each trait may appear in it once: a
repeat, however it is spelled (`Dup & Dup`, `Dup & a.Dup`), is an error at the repeat —
`repeated component 'a.Dup' in a trait intersection; '&' is idempotent, so each trait may appear
once`. The editor avoids writing a repeat: completion after `&` leaves out every trait named by a
component written *before* the cursor (completion sees nothing after it), and neither a did-you-mean
nor a **Qualify as** fix — which read the whole head — offers a trait another component names. One
kind of trait is barred from the *single*-name form: a trait whose only properties are `[default]` /
`[String: default]` slots (the bootstrap's `Defaults` and `Presets`), since a rule body may never
assign such a slot (`trait 'Defaults' cannot head a defaults rule on its own: …`) — inside a `&`
intersection it is fine (`Defaults & Documented { … }` targets every scope carrying both and sets
`Documented`'s properties).

A **qualified** name resolves **absolutely** by qualified name, exactly as a type reference does in a
schema, and so names at most one declaration:

```configuration
settings {
  defaults [
    tools.Component { publishJavadoc true }   // not the `Component` some other package declares
    a.Buildable & b.Testable { runTests true } // each component qualified independently
  ]
}
```

Reach for a qualified head when a bare one reports `ambiguous target '…'` — that is what it is for.
That diagnostic is **`C-AMBIGUOUS-TARGET`** (*ambiguous target 'Foo' in a defaults rule; it matches
a.Foo, b.Foo — qualify the name to disambiguate*) in an ordinary rule exactly as in a preset head —
see **Preset diagnostics** for the rest of that table — and the editor offers each rewrite that
would resolve as a **Qualify as 'a.Foo'** quick fix. No kind prefix exists or is needed: a package
declares each name once across every kind. A qualified rule head always names a **declared** name,
so a root is qualified by its type name (`tools.JavaLibrary { … }`), never by its block name —
`tools.javaLibrary { … }` here is an unknown target whose did-you-mean is `tools.JavaLibrary`. The
qualified *block name* is the spelling of a top-level body instead (`tools.javaLibrary { … }` as a
build script), needed only when two applied plugins ship roots with the same block name: the bare
block name then fails at the top level, and as a bare rule head it is the ambiguity above.

## The scope-expression heads

Each head form produces a provenance string in the effective definition. (Enumerated from
the evaluator's `defaults` scenarios — treat these as the canonical set. `<layer>` is `settings`,
`plugin`, or `project`, whichever supplied the rule.)

| Head form | Example rule | Applies to | Provenance string |
|---|---|---|---|
| **Root block name** | `greetingApp { greeting "Hi" }` | that root | `<layer> default for root greetingApp` |
| **Extension block name** | `linting { strict true }` | an **activated** extension | `<layer> default for extension linting` |
| **Single trait** | `Documented { publishDocs true }` | every root/record carrying the trait | `<layer> default for trait Documented` |
| **Trait intersection** | `Documented & Testable { runTests true }` | roots carrying **both** traits | `<layer> default for trait Documented & Testable` |
| **Record type** | `Contact { email "n/a" }` | every value of that record type | `<layer> default for record Contact` |

Plus the base provenance the effective definition already uses:
- `(config)` — set explicitly in the script.
- `(default)` — the schema's declared default.

A label names the **resolved** scope, not the spelling that selected it, so a head labels exactly as
its bare equivalent does: a type-name head (`GreetingApp { … }`) and a qualified one
(`com.example.greeting.GreetingApp { … }`) both read `<layer> default for root greetingApp`,
and `a.Documented { … }` reads `… for trait Documented`. A label spells a qname in one place only —
an intersection member that shares its simple name with another member of the same intersection:
`a.Dup & b.Dup { … }` reads `… for trait a.Dup & b.Dup`, while `a.Dup & Named { … }` reads
`… for trait Dup & Named`.

> The provenance label **names the layer** that supplied the rule: `settings default for root
> greetingApp`, `plugin default for root greetingApp`, `project default for root greetingApp` —
> so the label tells you which layer won.

## Precedence (who wins)

A property's value is decided by `(layer, authority, specificity)`. The **layers**, from lowest
priority to highest, are:

`schema ‹ plugin ‹ settings ‹ project ‹ init ‹ config`

(`init` is the machine owner's init-script layer — above every layer a build declares;
most builds have no init-layer defaults.)

A higher layer dominates every layer below it. So:

1. An explicit **config value** in the build/settings script always wins — `config` is the highest
   layer.
2. Below config, the **layer order** above decides: `init` beats `project` beats `settings` beats
   `plugin`, and each beats the schema's own declared default.
3. Within the plugin layer, **authority** breaks ties: a plugin's defaults outrank those of plugins
   it depends on.
4. Within one contributor, **specificity** breaks ties: `trait ‹ intersection ‹ record/extension ‹
   root` (a more-specific head wins). Specificity never compares **across** contributors.
5. The schema's own **declared default** (`x: Int = 8`) is the floor.
6. A property with no value at any level is a missing-required-property error.

## Composition (lists and maps deep-merge)

When the target property is a **list** `[T]` or **map** `[K: V]`, defaults don't just replace — they
**compose** across layers and contributors via six ops, written inside the property's value block:

- **Lists:** `seed`, `prepend`, `append`, `remove`, `reset`, `restrict`.
- **Maps:** `seed`, `put`, `remove`, `reset`, `restrict`.

```configuration
defaults [
  Tags { tags { prepend ["base"] append ["audit"] } }   // list ops
  Catalog { versions { put [junit: "5.10"] } }           // map op
]
```

- A **bare literal** desugars to a `seed`: `tags ["a"]` ≡ `tags { seed ["a"] }`.
- `prepend`/`append` (lists) and `put` (maps) are **sticky** — they survive composition from other
  levels and accumulate. Disjoint map keys never conflict.
- `remove` drops matching elements/keys contributed **strictly below** it. A `remove` that matches
  nothing below warns: `'remove' "one" in property 'tags' on root 'Lib' (…) matches nothing
  below it (W-COMPOSE-NOOP-REMOVE)`. A `remove` inside a named preset (`presets [...]`) means
  remove-if-present: it drops what it meets where the preset is invoked, and never warns. The
  effective definition lists one that drops nothing as `unmatched remove: "kitchen" (…)`.
- `reset E` is a **floor** — the value is exactly `E` here; everything below is discarded; higher
  layers still compose on top. `restrict E` is a **lock** — exactly `E` here; higher layers are
  forbidden from adding; lower layers still compose.

> **Empty-seed trap.** A bare `[]` / `[:]` in config is an **empty seed**, not "empty the value" —
> sticky contributions below still survive. If defaults would still leave content, you get
> `'[]' sets an empty seed but 1 contributed element(s) remain — write '{ reset [] }' to empty the
> value (W-COMPOSE-NONEMPTY-EMPTY-SEED)`. To own the value outright, write `{ reset [] }`.

## Conflicts (poison)

Two contributions that the fold can't order **conflict**, and the cell is **poisoned**:

- **At assembly** (config-independent) you get a warning naming the two contributors, at the rule
  that wrote them, and identifying the cell by its **declaring scope** — the kind plus the type name:
  ```
  conflicting defaults for property 'publishJavadoc' on root 'JavaLibrary': plugin-a = true
  and plugin-b = false (incomparable — neither depends on the other)
  ```
- **When a build actually materializes** the poisoned cell (no override above it), it's a hard
  error, reported at the configuration and identifying the cell by the **instance** it landed on —
  the block name you wrote, quoted and with no kind — plus the escape line:
  ```
  conflicting defaults for property 'publishJavadoc' on 'javaLibrary': plugin-a = true and
  plugin-b = false (incomparable — neither depends on the other); set it explicitly to resolve
  the conflict
  ```
  Same-contributor same-specificity disagreement reads `(defined at the same specificity)` instead.
  A container cell names the exact leaf it poisoned and lists its escapes inside the parentheses —
  `property 'versions' key "groovy" on 't': plugin-a = "1" and plugin-b = "2" (incomparable —
  neither depends on the other; escapes: a reset at a strictly higher point, or an authority edge
  between them); set it explicitly to resolve the conflict`.

  Both diagnostics carry a stable `code` (surfaced in `xdl-lsp-client validate` output):
  `W-DEFAULT-CONFLICT` for the assembly-time warning, `C-DEFAULT-CONFLICT` for the whole-cell
  materialization error, and `C-DEFAULT-CONFLICT-LEAF` when only one `[K: Record]`/`[K: [T]]` leaf
  is poisoned. Key on the code or the message.

Poison is **localized**: in a `[K: Record]` or `[K: [T]]`, only the exact conflicting **leaf/key** is
poisoned — sibling keys and leaves still compose and project. **Escapes** — the diagnostic names the
ones that apply: set the property explicitly, add a `reset` at a strictly higher point, introduce an
authority edge (a declared plugin dependency) between the two contributors, or, when the two sides
collide on the *same sticky list plane* (`append` vs `append`, `prepend` vs `prepend`), switch one
side to the opposite plane — `prepend` and `append` commute. A contributor's OWN same-specificity tie
has one escape only, a differentiating specificity rank (`defined at the same specificity; escape: a
differentiating specificity rank`) — an authority edge never orders a contributor against itself.
A `restrict` sitting *above* another `restrict`, and a `reset` above a `restrict`, have none of
these — the pair is already ordered, so their diagnostics say so and name structural fixes instead
(drop one of the two ops, or make their values agree). Two *incomparable* `restrict`s are an
ordinary cross-contributor poison and do keep the reset / authority-edge escapes.

**Redundant default** (a warning, not a conflict): one contributor writing two identical rules at the
same specificity on the same cell resolves normally but warns —
`redundant default for property 'publishJavadoc' on root 'JavaLibrary': trait Component = true
repeats an identical contribution at the same specificity (W-DEFAULT-REDUNDANT)`.

## Presets (named, opt-in defaults)

A `defaults [ … ]` rule applies **ambiently** — it finds its targets by matching. A **preset** is
the *named* twin: a rule you give a name and **invoke by that name**. It ships in a
`presets [ … ]` list (a `[String: default]` map) beside `defaults`, on the same hosts (`settings {
presets [ … ] }` and a plugin's `plugin { presets [ … ] }` — both bootstrap roots carry the
`Presets` trait alongside `Defaults`, each named after the slot it carries).

```configuration
// settings.gradle.xdl
settings {
  presets [
    java17Lib: javaLib { javaVersion 17 }    // name: Head { body }
    java21Lib: javaLib { javaVersion 21 }
  ]
}
```

Then a build script **opts in** by invoking the name at head position — the effective definition is
a plain `javaLib`, only the provenance records the preset:

```configuration
// core17/build.gradle.xdl
java17Lib {}
⇒ javaLib (root JavaLibrary)
    javaVersion: Int = 17 (settings preset 'java17Lib' for root javaLib)
```

**A preset is configuration-only.** No facade, no reaction, nothing on the wire — a reaction bound
to `JavaLibrary` fires identically for `java17Lib {}` and a hand-written `javaLib {}`. It is *not* a
root: its body is a defaults layer over an existing scope, not new surface.

### Declaring presets

- **`name: Head { body }`** — the key is the invocable name; the value is a rule.
- **Keys** must be invocable identifiers (`[a-zA-Z_][a-zA-Z0-9_-]*`), bare or quoted. A
  non-invocable string key (`"my lib!"`) is a located error.
- **Heads** name a **root**, **extension**, **record** (either spelling) — or **another preset**
  (see Refinement). A **trait** or **trait-intersection** head (`Component`, `A & B`) is an error:
  those match ambiently, so they belong in `defaults [ … ]`, not `presets`. (This is the one real
  difference from a `defaults` rule's head set — an ambient rule's head, conversely, is always a
  schema name: it can never name a preset.)
- Bodies **validate eagerly** against the target scope at declaration — unknown properties, type
  errors, and extension applicability all surface at the entry, before anyone invokes it.
- **Closure:** a preset body may not *assign* a `[default]`/`presets`-typed property (no
  defaults-in-presets), but it MAY *invoke* another preset (see References).

### Invoking presets — three positions (by head kind)

| Head kind | Invoke at | Example |
|---|---|---|
| **root** | top-level body | `java17Lib {}` as the whole build script |
| **record** | value position — a record-typed property (or a union branch it matches) | `dep bigMem { … }` |
| **extension** | activation position inside a carrier it applies to | `checkstyleStrict {}` inside a root body |

Resolution is **schema names first, preset table second** — a preset can never shadow a root/
extension block name, a record type, or a union branch (one that does is dead: a compose-time
warning, *"preset 'javaLib' is shadowed by … and can never be invoked or referenced"*). The
invocation body is an ordinary config body of the target scope: literals carry `config` provenance
and win, extensions activate, nested records nest, container ops compose.

Because **invocation IS the activation**, an extension activates at most once per body: invoking an
extension-headed preset whose target is already activated there — by a written `checkstyle { … }`
or by another preset — is an error at the invocation, whichever order the two are written in. Pick
one: drop the written block and let the preset supply it (refining inside the invocation body), or
drop the invocation.

> **Bootstrap-ordering limit.** A preset can NOT rename the settings document's own top-level head
> (`settings`) — settings pass-1 runs before any preset table exists. Nested positions inside the
> settings document resolve normally.

### Precedence of an active preset

An invoked preset's layer is **instance-scoped** (its extent is the invocation node's subtree only)
and enters at a new most-specific rank, **above every ambient rule** of the same layer but still
under `config` and still subject to **layer dominance**:

- config literal (in the invocation body or the doc) **beats** the preset — `config` outranks all rules.
- the preset **beats** the invoking project's own ambient `defaults`, and settings/plugin ambient defaults.
- only a **strictly higher-layer** ambient default survives — an `init` default beats a preset a
  *project* script invokes (the machine owner keeps override power). A **settings** default does
  **not**: it sits *below* project on the ladder, so a project-invoked preset shadows it.
- along one nesting path, the **innermost** activation of *different* presets wins at overlapping
  cells; sibling invocations are disjoint (they share no cells). Re-invoking a preset that is
  already applied is not a new activation — see below.

Provenance reads `<layer> preset '<name>' for <scope>` and navigates to the preset's *definition*
site. The effective-definition **header stays the target's** — the preset name is provenance, not
identity.

### Re-invoking and respecifying an applied preset

A preset is applied **once per position**. When a bundle already applied a preset somewhere, the
configuration can adjust it there:

```configuration
// settings.gradle.xdl
presets [
  hot: Heating { upToTemperature 30, fanSpeed 3 }
  relaxedHot: climateControl {
    thermals hot { upToTemperature 35 }   // the bundle customizes `hot`
  }
]

// build.gradle.xdl
relaxedHot {
  thermals hot {          // `hot` is already applied here: this only adds the body
    fanSpeed 4
  }
}
// thermals: upToTemperature 35 (relaxedHot), fanSpeed 4 (config)
```

- **Re-invoking an applied preset composes.** It adds its body and nothing else: the bundle's
  `upToTemperature 35` stays. `thermals hot { … }` there means exactly `thermals { … }`. A preset's
  head refinements count as applied too: under `veryHot: hot { … }`, re-invoking `hot` keeps
  `veryHot`'s values.
- **Invoking a different preset adds it on top.** A preset is not a union-branch switch: where the
  new preset declares a property its value wins, and everything else stays, the previous preset's
  other properties included. `thermals mild {}` with `mild: Heating { upToTemperature 20 }` gives
  `upToTemperature 20` while `hot`'s `fanSpeed 3` stays.
- **A refinement overrides its base.** In `relaxedWarm: relaxedHot { thermals warm {} }`, the body's
  `warm` wins over the `hot` that `relaxedHot` applies, wherever the two disagree, as a literal in the
  body would; what `warm` does not set stays as `relaxedHot` left it. A refinement's list and map ops
  apply after its base's, also where a `defaults` rule writes the same list. This holds within one preset:
  two plugins whose presets of one name disagree still conflict.
- **Name the most specific applied preset.** Naming the position by something less specific keeps
  the applied preset but hides it, and warns (`W-PRESET-RESPECIFIED`): the record type at a
  union-typed property (`thermals Heating { … }` over `hot`), the extension's block name (`checkstyle { … }` over an
  applied extension preset), a preset the applied one refines (`thermals hot { … }` under
  `veryHot`), or a base's preset the refinement replaced (`thermals hot { … }` under `relaxedWarm`). *"preset 'hot' is still applied here by preset 'relaxedHot'; use 'hot { … }' instead
  of 'Heating { … }' to avoid confusion"*. A plain block (`thermals { … }`) never warns.
- **A preset's list and map ops rank as if written where it is invoked.** They sit above every
  default of the invoking file, the project's own `defaults [...]` included, just as a preset's
  scalar wins there, and an inner preset's ops sit above an enclosing preset's.
- **Invoking a preset does not hide a defaults conflict.** If two defaults rules conflict on a
  list or map, invoking a preset that adds to it still reports the conflict, as writing the block
  plainly does. Only an escape resolves it, such as a `reset` in the preset or a value set in the
  configuration.

### References — bundles from bundles

A preset body may **invoke another preset** from the table, reusing instead of duplicating:

```configuration
presets [
  strictCheckstyle: checkstyle { strict true }
  hardenedLib: javaLib {
    strictCheckstyle {}   // reference — activates that layer, then refines
    javaVersion 21
  }
]
```

References resolve at **compose time**, over a topologically ordered name graph, and are **late
bound** — a higher layer redefining a referenced name flows into every referencer automatically.
Reference bodies **refine**: the referenced layer joins the referencing rule's own composition one
plane below its literals, so a scalar the body assigns wins outright while a `[T]`/`[K: V]` leaf
**composes** — the referenced layer's ops sit under the body's own, exactly as two ordinary
contributions would. The referenced layer's cells enter as contributions of the *referencing*
point — its layer, its contributor — on an inherited plane below that point's own written body, so
the rule's own literal always beats what it delegates to; the definition site's layer is a display
fact, not an ordering one. What a higher layer can do is redefine the referenced NAME, which flows
in by late binding (and warns — see Refinement below). Two incomparable contributors referencing
different bundles that disagree at one leaf poison that leaf like any other conflict.
A **preset is a bundle, not a value**, wherever it is referenced. At a record- or union-typed
property (`dep base { … }`) a reference contributes exactly what writing the body inline would —
so two incomparable contributors delegating the same property to the **same** bundle *converge*
(one bare, one refining, compose into one result) instead of colliding, and two delegating to
**different** bundles *union their leaves silently*, each leaf naming the bundle it came from.
Nothing announces the mix: per-leaf provenance is how you see it. Only a genuine disagreement at
one leaf poisons — that one leaf, its siblings unaffected. A bundle's leaves also reach exactly as far as
the equivalent inline body's do: they land at the property you referenced it from, not on every
value of that record type (a rule is a subtree merged at its head, so `dep base { … }` under `t`
sets `t`'s `dep`, and only a `Dep { … }`-headed rule reaches every `Dep`). For a union property the bundle
picks the **branch**, so two references to different-branch bases are the one branch-switch
conflict, and a contributor that names a branch explicitly beats a reference with no conflict.
Provenance keeps the **innermost** referenced preset's name. A reference **cycle** poisons every name in it
(`preset reference cycle: a → b → a`), and referencing a poisoned name propagates the poison
(`references poisoned preset 'y' (via …)`). References are legal in **named preset bodies only** —
an ambient `defaults [ … ]` body never resolves a preset name, so writing one there falls through to
the ordinary unknown-property error (e.g. *"property 'fast' is not declared on extension 'x'"*).

### Refinement — a preset head naming another preset

A named rule's head may be another preset name, defining this name as that one **refined**:

```configuration
presets [
  baseLib: javaLib { javaVersion 17  debug true }
  releaseLib: baseLib { debug false }   // refinement — inherits javaVersion 17
]
```

Resolution is the same **schema names first, preset table second** order, so a head that matches
any root/extension/record resolves to *that* and never to a same-named preset. A **qualified**
head (`a.JavaLibrary`) resolves absolutely against the schema alone — a preset name is a map key and
always bare, so it can never be reached that way. **Kind is
inherited**: `releaseLib` is root-headed because `baseLib` is, so it invokes exactly where its
base would — the position table above reads the *resolved* head, nothing else.

The base's whole layer joins the refiner's own composition one plane below its literals — the same
machinery a reference body uses, with the same consequences: the refiner's own assignment wins
outright, a `[T]`/`[K: V]` leaf **composes** above the base's ops, and provenance keeps the
**innermost** preset that supplied each leaf (so a three-hop chain reports three different names).
Refinement is flat once composed: invoking a refined name costs exactly what invoking a
hand-written one costs.

Heads are reference edges, so everything References says applies: refinement **cycles** (including
`a: a { … }`) poison every name involved, and refining a poisoned name propagates the poison. And
because a head is API, a higher layer redefining the *base* with a different head changes the
refiner's scope out from under it — its body then re-validates against the new scope as a located
error in *its own* text, with the interposition warning naming the flip (*"…, redefining its head
from record Jvm to root JavaLibrary"* — unquoted, and a root renders by its TYPE name).

### Preset diagnostics (stable `code`s)

| Situation | Diagnostic (message shape) | `code` |
|---|---|---|
| compound (`A & B`) head | `a preset head must be a single root, extension, or record name; 'Buildable & Testable' is a trait intersection` | C-PRESET |
| trait head | `a preset head must name a root, extension, or record; 'Buildable' is a trait` | C-PRESET |
| head matches both a trait and a concrete kind, or two concrete kinds | `ambiguous target 'Foo' in a defaults rule; it matches a.Foo, b.Foo — qualify the name to disambiguate` — qualify the head (`a.Foo { … }`), which the editor offers as a **Qualify as 'a.Foo'** quick fix | C-AMBIGUOUS-TARGET |
| head matches no schema name **and no preset** | `unknown target 'basePrefb' in a defaults rule; did you mean 'basePreset'?` — the ordinary unknown-target error, did-you-mean widened by the already-composed table names | C-DID-YOU-MEAN |
| **qualified** head matching nothing | `unknown target 'a.Fooo' in a defaults rule; did you mean 'a.Foo'?` — the did-you-mean draws that package's own names; a qualified head never reaches the preset table (see *Refinement* above) | C-DID-YOU-MEAN |
| **qualified** head spelled with a block name, e.g. `a.javaLib` | `unknown target 'a.javaLib' in a defaults rule; a qualified rule head names a declaration by its declared name; did you mean 'a.JavaLibrary'?` — a qualified head names the *declared* name; this exact suggestion replaces the near misses whenever the last segment is the block name of a root or extension that package declares | C-DID-YOU-MEAN |
| key not an invocable identifier | `preset name 'X' is not an invocable identifier` | C-PRESET |
| invoked at the wrong position | `preset 'bigMem' targets record 'Jvm' — usable at a Jvm-typed property, not as a top-level body` | C-PRESET-KIND-MISMATCH |
| activates an extension already activated in this body | `preset 'strict' activates extension 'checkstyle', which is already activated directly` · `… which is already activated by preset 'lenient'` | — |
| the same name invoked twice in one body | `preset 'strict' is invoked more than once` | — |
| conflicting contributions for one name | `conflicting preset 'name': …` (compose-time warning + located error on invocation) | C-PRESET-CONFLICT |
| name shadowed by a schema name | `preset 'javaLib' is shadowed by … and can never be invoked or referenced` | (W1 shape) |
| reference cycle / poisoned reference | `preset reference cycle: a → b → a` · `references poisoned preset 'y' (via …)` | C-PRESET / C-PRESET-CONFLICT |
| refining a poisoned base | `references poisoned preset 'y' (via …)` at the **head** | C-PRESET |
| a higher-layer reference interposed | late binding working as designed, made loud | W-PRESET-INTERPOSITION |
| …and it changed the resolved head | same warning + `, redefining its head from record Jvm to root JavaLibrary` | W-PRESET-INTERPOSITION |

A preset-sourced value carries `provenance.kind == "preset"` in the JSON exports (see
`effective-values.md`), with the preset `name`, `layer`, and `scope`.

## Worked examples (from the evaluator's own scenarios)

> These use the evaluator's own `demo` schema (`JavaLibrary`/`JavaApp`/`Checkstyle`), **not** the
> `com.example.greeting` gallery used elsewhere — they are the authoritative source for the exact
> provenance strings. The heads above already use the `greetingApp` vocabulary; only this section
> switches. A `host { defaults [ … ] }` block feeds the defaults; the `config:` is evaluated against it.

Schema:
```schema
package demo
trait Component { publishJavadoc: Bool? }
trait Testable  { runTests: Bool? }
root JavaLibrary with Component {
  javaLibrary { name: String; version: String = "1.0"; javaVersion: Int = 8 }
}
root JavaApp with Component & Testable { javaApp { name: String } }
extension Checkstyle for Component { checkstyle { configFile: String? } }
```

**A root default overrides the schema default; the script still wins over both.**
```
defaults [ javaLibrary { javaVersion 17 } ]
config:   javaLibrary { name "app" }
⇒ javaVersion: Int = 17 (settings default for root javaLibrary)

defaults [ javaLibrary { javaVersion 17 } ]
config:   javaLibrary { name "app", javaVersion 21 }
⇒ javaVersion: Int = 21 (config)        # explicit value beats the default
```

**A single-trait default fans out to every carrying root.**
```
defaults [ Component { publishJavadoc true } ]
config:   javaLibrary { name "app" }
⇒ publishJavadoc: Bool = true (settings default for trait Component)
```

**A trait-intersection default needs BOTH traits.**
```
defaults [ Component & Testable { runTests true } ]
config:   javaApp     { name "svc" }   # JavaApp is `with Component & Testable`  → runTests true
config:   javaLibrary { name "app" }   # JavaLibrary is Component only           → no runTests
```

**An extension-block name default projects onto an *activated* extension.**
```
defaults [ checkstyle { configFile "cfg/cs.xml" } ]
config:   javaLibrary { name "app", checkstyle { } }   # checkstyle activated
⇒ checkstyle (extension Checkstyle)
    configFile: String = "cfg/cs.xml" (settings default for extension checkstyle)
```

**A `Record`-headed default supplies a property to values of that record — but does not
materialize an absent optional record.**
```
record Library { module: String; ref: String? }
root Catalog { catalog { lib: Library } }

defaults [ Library { ref "1.0" } ]
config:   catalog { lib { module "g:a" } }
⇒ lib: Library
    module: String = "g:a" (config)
    ref: String = "1.0" (settings default for record Library)
```
If an *optional* record property is entirely absent in the config, a `Record`-headed default does
**not** conjure it into existence.

**A composed list/map shows every contributing origin.**
```
plugin-prepend (plugin):  defaults [ Tags { tags { prepend ["p"] } } ]
plugin-append  (plugin):  defaults [ Tags { tags { append  ["a"] } } ]
⇒ tags: [String] (composed)
    [0]: "p" (plugin-prepend, plugin)
    [1]: "a" (plugin-append, plugin)
```
A composed cell dump can also carry `; overrides <origin>, <layer>` (a higher layer shadowed a
key) and `; also <origin>, <layer>` (another contributor agreed), and renders poisoned keys inline:
```
versions: [String: String] (composed)
  "groovy": "4.0" (settings.gradle.xdl, settings; overrides com.example.base, plugin)
  "junit": "5.10" (com.acme.tools, plugin; also com.corp.stack, plugin)
  "checkstyle": (poisoned: com.acme.oss = "10" vs com.corp.internal = "11")
```

## Reading provenance authoritatively

Concrete "what does P resolve to / where did it come from?" answers are the evaluator's job — and you
can get the evaluator's own answer from `xdl-lsp-client effective` / `explain` over the synced
manifest (see `effective-values.md`). Prefer that to hand-reasoning: `explain` gives per-property
contributions in fold order (value, head, layer, document) including shadowed defaults and any
poison. This file explains *how* the layers compose so you can interpret that output. Only when the
tooling is genuinely unavailable (exit 2 with a tooling reason on stderr — an exit 2 reading `cannot read file`
means the path you passed was wrong) fall back to reasoning from this file and **flag the answer
non-authoritative** — state the value, the head that supplied it, the layer, and your assumption.
The same facts are also available via the editor's **Show Effective Definition** / **Explain Value**
commands.
