# XDL plugin carrier packages

> **Status:** design. Tracks gradle-private #5732. Targets 9.10.0 RC1, after the XDL integration
> (gradle/gradle#40040) merges and **before** the first release ships the carrier naming rule. The
> rule is visible to plugin authors — in their generated sources, their `gradlePlugin`
> registrations and the agent skills — so it must settle before it ships. This document is the
> design; §9.3c of [`gradle-scripting-language.md`](gradle-scripting-language.md) links here and
> states the rule that the code meets once this lands.

## 1. Context

`:xdl-plugins` generates, for each plugin descriptor `<plugin-id>.xdl`, a **carrier**: a
`Plugin<Settings>` class whose `apply` does nothing and whose annotations (`@PluginDefaults`,
`@BindReaction`) hold what a consuming build reads from the plugin (§9.3c). Two paths compute a
carrier's fully-qualified name **from the plugin id alone**, and must agree without reading each
other's output:

- **codegen** — `CarrierGenerator` / `CarrierNaming`, driven by `CodegenFiles.generate`, writes the
  carrier `.java`;
- **registration** — `PluginRegistrationsSource` names the carrier as a plugin's
  `implementation-class` when the descriptor declares no explicit `implementationClass`.

Today both compute `xdl.generated.plugins.<Name>Plugin`, where `<Name>` joins the id's segments
(split on `.`, `-`, `_`), each initial-capped: `com.example.foo` → `xdl.generated.plugins.ComExampleFooPlugin`.
Gradle's own built-in carriers and third-party carriers use the same rule.

The naming rule actually lives in **three** independent copies, which must agree:

- `CarrierNaming` (production, `:xdl-plugins`) — used by `CarrierGenerator` and
  `PluginRegistrationsSource`;
- `GenerateXdlCarrierManifests.carrierFqn` (build-logic) — a **hand-rolled re-implementation** of the
  same split/PascalCase/package rule, because build-logic cannot depend on the `:xdl-plugins` project.

In the distribution build, `GenerateXdlSources` writes the carrier `.java` (by calling
`CodegenFiles.generate`, which goes through `CarrierNaming`), while `GenerateXdlCarrierManifests`
writes the descriptor's `implementation-class` from its own copy — so the package and the simple name
are each derived more than once.

### The two problems (from #5732)

1. **Gradle's built-in carrier is not under `org.gradle`.** The plugin-development ecosystem ships
   `xdl.generated.plugins.DeclarativePluginsPlugin` in `lib/plugins`. It is the only non-`org.gradle`
   class in `lib/api/gradle-public-api-legacy` (the ABI stubs Kotlin DSL scripts compile against),
   and it adds `xdl/generated/plugins` to the relocation list of the generated `gradleApi()` jar
   (`api-relocated.txt`).
2. **All third-party carriers share one package, across plugin jars**, and two distinct ids can map
   to one carrier class — e.g. `a.b` and `a-b` both give `xdl.generated.plugins.ABPlugin` (the `TODO`
   in `CarrierNaming`). A consuming build that applies two colliding plugins then loads one class for
   two ids and silently loses one plugin's annotations.

## 2. Goals and non-goals

**Goals**

- Move Gradle's built-in carriers into an `org.gradle` package, using the same derived rule as any
  other plugin so there is no separate built-in naming path.
- Derive a carrier's package from its plugin id, so carriers are grouped per author/jar rather than
  pooled in one shared package, while codegen and registration still compute the same name from the
  id alone.
- Keep the mapping a pure function of the plugin id (no cross-task or cross-jar coordination).

**Non-goals**

- Backwards compatibility with the pre-9.10 `xdl.generated.plugins` names. Nothing has shipped; this
  changes the rule before the first release that would carry it.
- Readable packages for ids with `-`, keywords or leading digits. We prioritise injectivity
  (distinct ids → distinct carriers) over aesthetics; such ids get `$`-escaped packages (§4.3).

## 3. Built-in carriers

### Decision

A built-in carrier follows the **same derived rule as any other** (§4): its package and class come
from its plugin id. It takes no configured package. A built-in plugin's id is **fully qualified**
under `org.gradle`, so the derived package naturally lands there. The plugin-development descriptor
is therefore `org.gradle.declarative-plugins.xdl`, giving:

```
org.gradle.declarative-plugins  ->  org.gradle.declarative$h$plugins.xdl.DeclarativePluginsPlugin
```

The `$h$` is the escape for the hyphen in the id's last segment (§4.3); it ships in the distribution
package, which is the cost of keeping the public id `declarative-plugins`.

### Applying the plugin by its short or qualified id

Changing the descriptor filename from `declarative-plugins.xdl` to `org.gradle.declarative-plugins.xdl`
makes the registered id `org.gradle.declarative-plugins`, yet a build can still apply it as either
`declarative-plugins` or `org.gradle.declarative-plugins`, exactly as a core plugin (`java` vs
`org.gradle.java`). This is free, with no change to resolution code:

- `CorePluginResolver` accepts a request whose namespace is `null` or `org.gradle`
  (`isCorePluginRequest`), so an unqualified `declarative-plugins` reaches core resolution.
- `DefaultPluginRegistry.lookup` normalises an unqualified id to `org.gradle.<id>` **before** the
  descriptor lookup, so `declarative-plugins` resolves the `org.gradle.declarative-plugins.properties`
  descriptor.
- The companion-modules lookup uses the **resolved** (qualified) plugin id, and `GenerateXdlCarrierManifests`
  keys the companion-modules file by the same id it reads from the descriptor filename, so the two
  always agree.

### The one naming rule, re-derived in build-logic

Codegen (`CarrierNaming`, via `CodegenFiles.generate`) writes the carrier `.java`.
`GenerateXdlCarrierManifests` writes the descriptor's `implementation-class`. Build-logic cannot
depend on `:xdl-plugins`, so the manifest task **re-implements** the derivation — the full escaping
and last-segment rule, not a one-line PascalCase. That copy can drift from `CarrierNaming`. What
keeps them honest is `DeclarativePluginsDistributionIntegrationTest`, which asserts the built-in
carrier's `implementation-class` equals the class codegen actually emits in the distribution (§6).

### Done when

- The built-in carrier is under `org.gradle` (`org.gradle.declarative$h$plugins.xdl.DeclarativePluginsPlugin`).
  This is **not** the exact `org.gradle.xdl.ecosystem.plugindev.DeclarativePluginsPlugin` the issue
  named — a deliberate departure, chosen so the built-in uses the same rule as third-party plugins —
  but it still satisfies the two concrete distribution checks below.
- `api-relocated.txt` holds no `xdl/generated/plugins`, and `lib/api/gradle-public-api-legacy` holds
  only `org.gradle` classes.

## 4. Third-party carriers

The four questions #5732 leaves open, each with the options considered and the decision.

### 4.1 How a plugin id maps to a Java package

**Options considered**

- **A — Package mirrors the id (chosen).** The carrier package is the plugin id as a package path
  (segments sanitised, §4.2), plus a reserved marker segment (§4.2). Author-grouped; mirrors how the
  built-in carrier sits in its own `org.gradle.xdl.ecosystem.plugindev` namespace.
- **B — Reserved root + id subpackage.** A single fixed root (e.g. `org.gradle.xdl.carriers`) with
  the id beneath it. One root is easy to relocate and exclude from the reserved-package check, but it
  keeps every carrier under one Gradle-owned root rather than the author's namespace.
- **C — Flat package, unique class name.** Keep one shared package; make only the class name unique.
  Rejected: it does not solve problem #2 (carriers still share one package across jars).

**Decision: A.** `com.example.foo` → package `com.example.foo.xdl`.

### 4.2 The marker segment and the reserved-package check

A descriptor's id is usually also the author's own package root, so a carrier placed *directly* in
the id package would sit among the author's classes. A **marker segment** separates them.

**Options considered**

- **A — single `.xdl` suffix (chosen):** `com.example.foo.xdl`. Short, ecosystem-branded, and
  consistent with the built-in carrier's `xdl` segment.
- **B — single `.generated` suffix:** more self-describing, but `generated` is a likelier real
  sub-package name.
- **C — two-segment `.xdl.generated`:** most defensive, longest.
- **D — no marker:** shortest, highest risk of clashing with the author's own classes.

**Decision: A.** Append one `xdl` segment after the (sanitised) id.

**Reserved-package check.** `checkCarrierPathsAreFree` in `Codegen.kt` stays an **exact-path** check:
a schema may not generate a facade at a carrier's exact path. No whole-package reservation is needed
— the marker already keeps carriers clear of author code, and the check backstops the exact carrier
file. Its message updates to name the specific carrier path (and drops the single reserved-package
constant).

### 4.3 Segment sanitisation

Each id segment must become a legal Java package identifier. Plugin ids allow ASCII alphanumerics,
`.`, `_`, `-`; a segment may contain `-`, start with a digit, or be a Java keyword.

**Options considered**

- **A — provably-injective escaping (chosen):** distinct ids never map to the same carrier, fully
  meeting the issue's done-when, at the cost of visibly escaped packages for ids with `-`, keywords
  or leading digits.
- **B — simple `-`→`_` replacement:** readable packages for the common case, but not injective —
  `a-b` and `a_b` collide, and leading-digit / keyword segments emit uncompilable Java. Rejected.

**Decision: A — a delineated `$`-marker escaping.** `$` is a legal Java identifier character that can
**never** appear in a plugin id (the id alphabet is `[A-Za-z0-9._-]`), so it serves as an unambiguous
escape introducer. Each marker is `$<code>$` — bracketed by `$` on both sides so it is
self-delimiting — applied per segment:

- `-` → `$h$` (hyphen). Applied to every `-` in the segment.
- A segment that is a **Java reserved keyword** (or a `true`/`false`/`null` literal, or the reserved
  lone `_`) is prefixed with `$k$` (keyword).
- A segment that **starts with a digit** is prefixed with `$n$` (number).
- `_` is left unchanged (it is a legal identifier character and needs no escape).

Segments are escaped independently, then rejoined with `.`, so `.` stays the package separator.

**Injectivity.** The output alphabet is `[A-Za-z0-9_$]`, and every `$` in the output belongs to a
3-character `$<code>$` marker (the code is a single letter). No literal character is ever `$`, so the
transform is reversible — and therefore injective. Two distinct plugin ids can never produce the same
carrier FQN. (A keyword never contains `-` or starts with a digit, so the three rules never conflict;
a segment starting with `-` becomes `$h$…`, needing no keyword/digit prefix. Escaping is per segment
and `.` is never emitted or consumed, so the per-segment property composes over the rejoined path.)

**Premise: the id alphabet.** Injectivity (and legality) rests on the plugin id containing only
`[A-Za-z0-9._-]`, i.e. **never `$`**. Gradle's `DefaultPluginId` enforces this, but the XDL path does
**not** reach it: `PluginDescriptor.pluginIdOf` (`PluginDescriptor.kt:70`) derives the id by stripping
`.xdl` from the descriptor's file name, with no validation. A file name containing `$` (or any
out-of-alphabet character) would break the premise and could yield an illegal or colliding carrier.
The implementation must therefore **establish this premise**: validate the descriptor-derived id
against the plugin-id grammar and raise a located codegen error otherwise (the `classRefProblem` /
`JavaNames` machinery in `Codegen.kt` is the natural home), rather than assuming `CarrierNaming`
receives a clean id.

**Examples**

| segment     | escaped       | why                         |
|-------------|---------------|-----------------------------|
| `foo`       | `foo`         | already legal               |
| `foo-bar`   | `foo$h$bar`   | hyphen                      |
| `a_b`       | `a_b`         | underscore unchanged        |
| `int`       | `$k$int`      | keyword                     |
| `9to5`      | `$n$9to5`     | leading digit               |
| `9-5`       | `$n$9$h$5`    | leading digit **and** hyphen |
| `a-b` vs `a_b` | `a$h$b` vs `a_b` | **no longer collide**   |

**Letter case.** Case is preserved, so `com.example.Foo` and `com.example.foo` give JVM-distinct
packages. Within a single project two case-only-differing ids are already impossible — their
descriptor file names `<id>.xdl` collide on a case-insensitive filesystem (macOS/Windows) before
codegen runs — so the only residual is across separate jars, where classes stay case-distinct. This
is a filesystem-path consideration, not a collision of the naming function itself (§5).

### 4.4 The carrier's simple class name

**Options considered**

- **A — fixed `GeneratedPlugin`:** the same name in every carrier package; sidesteps every
  last-segment edge case, but tells a reader nothing about which plugin a stack frame belongs to.
- **B — last segment, e.g. `FooPlugin` (chosen):** more readable in generated sources and stack
  traces. The class name need not be unique — the derived package already is (§4.3) — so a lossy
  last-segment rule is fine; it only has to produce a *legal* Java identifier.
- **C — full-id name, e.g. `ComExampleFooPlugin`:** redundant with the package.
- **D — `Carrier`:** like A, names the concept.

**Decision: B.** The simple name is the id's last `.`-segment, split on `-`/`_` and PascalCased, plus
`Plugin`. So `com.example.foo` → `com.example.foo.xdl.FooPlugin`, and `a-b` → `a$h$b.xdl.ABPlugin`.

Because the name need not be injective, its edge cases are handled by simple sanitisation rather than
the `$`-marker escaping of §4.3:

- a **keyword** last segment becomes a legal class name once its first letter is capitalised
  (`int` → `IntPlugin`); no escape needed;
- a **`-` or `_`** in the last segment splits it (`foo-bar` → `FooBarPlugin`);
- a **leading-digit** last segment would start the class name with a digit, which Java forbids, so the
  name is prefixed with `_` (`9to5` → `_9to5Plugin`).

This is the one naming rule, applied to built-in and third-party carriers alike (§3).

### 4.5 Plugin ids without a namespace (no `.`)

**Options considered**

- **A — uniform rule (chosen):** `greeting` → `greeting.xdl.GreetingPlugin`. The `.xdl` marker
  already makes a valid two-segment package, distinct from the author's own top-level `greeting`
  package. Consistent with every other id.
- **B — fixed synthetic root** for namespaceless ids: avoids a top-level package named like the id,
  at the cost of an inconsistent rule.
- **C — reject at build:** strictest; blocks legal (if discouraged) ids and diverges from how
  Gradle's own core plugins (`java`, `application`) are named.

**Decision: A.**

### 4.6 Mapping examples

| plugin id          | carrier FQN                                  |
|--------------------|----------------------------------------------|
| `com.example.foo`  | `com.example.foo.xdl.FooPlugin`              |
| `a.b`              | `a.b.xdl.BPlugin`                            |
| `a-b`              | `a$h$b.xdl.ABPlugin`                         |
| `a_b`              | `a_b.xdl.ABPlugin`                           |
| `com.foo-bar`      | `com.foo$h$bar.xdl.FooBarPlugin`             |
| `com.int.9to5`     | `com.$k$int.$n$9to5.xdl._9to5Plugin`         |
| `com.example.Foo`  | `com.example.Foo.xdl.FooPlugin`              |
| `greeting`         | `greeting.xdl.GreetingPlugin`                |
| *(built-in)* `org.gradle.declarative-plugins` | `org.gradle.declarative$h$plugins.xdl.DeclarativePluginsPlugin` |

(`a-b` and `a_b` share the simple name `ABPlugin` but differ in package, so the FQNs stay distinct.)

## 5. Collisions and edge cases

The `$`-marker escaping (§4.3) is **injective**: distinct plugin ids always produce distinct carrier
FQNs. The #5732 done-when *"two distinct plugin ids no longer give the same carrier class"* is fully
met — the `a.b` vs `a-b` collision it names, the `a-b` vs `a_b` within-segment case, and the
case-only families are all resolved. Two *identical* ids across jars (a project descriptor `a.b`
beside a dependency `a.b`) are the intended sibling-replaces-dependency case, not a collision.

Escaping also removes the other failure mode: a leading-digit or keyword segment now produces a
**valid** Java package (`$n$9to5`, `$k$int`), so the carrier always compiles. There is no
uncompilable-Java gap and no need for a separate located-error check.

The one remaining consideration is **not** a collision of the naming function:

- **Case on case-insensitive filesystems.** `com.example.Foo` and `com.example.foo` are
  JVM-distinct packages, but their generated `.java` file paths collide on macOS/Windows. Within one
  project this is already impossible — the descriptor file names `<id>.xdl` collide on disk first —
  so the residual is only across separate jars, where the compiled classes stay case-distinct. No
  special handling; documented here for completeness.

## 6. Affected code, tests and docs

**Production (`platforms/dsl/xdl-plugins`)**

- `CarrierNaming` — one rule: `<escaped-id>.xdl` package via the `$`-marker escaping (`escapeSegment`),
  last-segment `<Name>Plugin` simple name (`simpleName`), and the `pluginIdProblem` grammar guard;
  drop the `PACKAGE` constant and the old `carrierSimpleName`. No `carrierPackage` parameter.
- `CarrierGenerator` — emit the derived package/name; no carrier-package override.
- `Codegen.kt` — `checkCarrierPathsAreFree` message and exact-path behaviour; the duplicate-carrier
  check is a defensive assertion (naming is injective, so it is unreachable).
- `CodegenFiles.generate` — unchanged 5-arg signature (no overload).
- `XdlGradlePlugin` — the doc comment cites the new rule, not `xdl.generated.plugins`.

**Build logic (`build-logic/packaging`)**

- `GenerateXdlCarrierManifests` — `carrierFqn` re-implements the full `CarrierNaming` rule (escaping +
  last segment), since build-logic cannot depend on `:xdl-plugins`; no `carrierPackage` input.
- `XdlBuiltinEcosystemExtension` + `gradlebuild.xdl-builtin-ecosystem.gradle.kts` — no `carrierPackage`;
  `GenerateXdlSources` needs no extra wiring.

**Built-in module**

- Rename the descriptor `declarative-plugins.xdl` → `org.gradle.declarative-plugins.xdl` so the id is
  fully qualified; the carrier then derives under `org.gradle`. The short id still applies (§3).

**Tests asserting carrier paths**

- `platforms/dsl/xdl-plugins`: `CarrierGeneratorSpec`, `CodegenFilesSpec`, `XdlGradlePluginSpec`,
  `XdlCodegenTaskSpec`, `CodegenGoldenSpec`, the `codegen-scenarios` resources, plus
  `DefaultsValidationSpec` / `PresetValidationSpec` where they assert the reserved package.
- `platforms/dsl/xdl-integ-tests`: `DeclarativePluginsDistributionIntegrationTest`,
  `DeclarativePluginsKotlinDistributionIntegrationTest`.
- `platforms/dsl/xdl-provider`: `PresetsFixture`.

New coverage to add:
- a unit test asserting the escaping is **injective and reversible** over the tricky cases (`a-b` vs
  `a_b`, keyword, leading-digit, `9-5`, multiple/leading/trailing hyphens) — a round-trip
  decode, or a distinctness assertion over a representative id set;
- a test that a descriptor id with an out-of-alphabet character (e.g. `$` in the file name) raises the
  located codegen error (§4.3 premise);
- an end-to-end assertion (in the `DeclarativePluginsDistributionIntegrationTest`s) that the built-in
  carrier's manifest `implementation-class` equals the class codegen emits (§3).

**Docs and skills**

- `gradle-scripting-language.md` §9.3c — restate the rule and link here.
- `platforms/dsl/xdl-plugins/README.md`.
- `xdl-gradle-plugin-authoring` skill references `plugin-descriptor.md` and `reactions.md`, plus the
  skill's example/eval files that mention `xdl.generated.plugins`. Note the eval at
  `evals.json:264-268` asserts the *semantics* ("the package codegen writes each plugin's generated
  carrier into"), which is false for third-party plugins after this change — it needs its expected
  answer rewritten, not just a string swap.

Note: `CarrierNaming` and `CodegenFiles` are in package `xdl.gradleplugin[.internal]`, **not**
`org.gradle.*`, so they are internal API — no `accepted-public-api-changes.json` entry is needed.

## 7. Done-when checklist (maps to #5732)

- [ ] The built-in carrier is under `org.gradle`
      (`org.gradle.declarative$h$plugins.xdl.DeclarativePluginsPlugin`) — a deliberate departure from
      the exact `org.gradle.xdl.ecosystem.plugindev.DeclarativePluginsPlugin` the issue named, so the
      built-in uses the same derived rule as any plugin (§3).
- [ ] `api-relocated.txt` holds no `xdl/generated/plugins`; `lib/api/gradle-public-api-legacy` holds
      only `org.gradle` classes.
- [ ] A carrier is in a package derived from its id (`<escaped-id>.xdl.<Name>Plugin`), built-in and
      third-party alike.
- [ ] Two distinct ids no longer give the same carrier class — fully met, by the injective
      `$`-marker escaping (§4.3, §5).

## 8. Known costs and open questions

- **The `$` trips tooling that treats it as a nested-class separator.** The built-in carrier is under
  `org.gradle`, so it falls inside Gradle's own binary-compatibility check (`checkSinceForNonPublicApi`),
  whose japicmp reads `org.gradle.declarative$h$plugins.xdl.DeclarativePluginsPlugin` as a nested class
  of `org.gradle.declarative` and fails to find its source. The fix is an exclusion of the generated
  carriers from that check (`org/gradle/**/xdl/*Plugin` in `gradlebuild.binary-compatibility.gradle`) —
  they are generated, non-authored classes. Third-party carriers are outside `org.gradle` and so not
  scanned. If more such tooling surfaces, the same exclusion approach applies.
- **A built-in id must not derive a carrier in a public Gradle API package.** Because the package is
  derived from the id, a built-in whose id fell under a `PublicApi.includes` prefix (e.g.
  `org.gradle.api.*`, `org.gradle.jvm.*`, `org.gradle.plugins.*`) would put its carrier in a public-API
  package, where it would surface in the public-API javadoc and be checked as public API — which a
  generated carrier is not. `GenerateXdlCarrierManifests` guards against this: it fails the ecosystem's
  build when a carrier's derived package matches `PublicApi.isPublicApiPackage`, telling the author to
  pick another id. Today's `org.gradle.declarative-plugins` is clear (`declarative$h$plugins` is not an
  included second segment). Third-party carriers are never in the distribution, so this does not apply
  to them.
- Whether the escaped packages (`foo$h$bar`, `$k$int`, and the built-in's own `declarative$h$plugins`)
  are acceptable in author-visible generated sources, shipped distribution packages and `gradlePlugin`
  registrations, or whether common ids deserve a cleaner rendering while keeping injectivity, given the
  `$` tooling friction above.
