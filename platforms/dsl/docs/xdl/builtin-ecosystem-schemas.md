XDL schemas in the Gradle distribution. Shipping built-in ecosystem schemas (JVM, Native, plugin-dev, …), activating them only when a build opts in, and letting third parties build on them.

> Companion to [`gradle-scripting-language.md`](gradle-scripting-language.md) (the settings/project evaluation model and the §6 registry assembly this builds on) and its [§9.3a/§9.3b](gradle-scripting-language.md#93a-java-names-and-the-nested-implementation) (the read-side facade shape).
> The mechanism ships in Gradle 9.10, with the API of `org.gradle.api.xdl` incubating, and the integration tests of the distribution run it end to end ("What's proven"). This is the single spec — design, the decisions taken, the known limitations, and the questions still open (the facade ABI, reusable reactions, one subproject per ecosystem).
>
> **Scope note:** the mechanism is general, and the distribution ships one ecosystem, **plugin development**. Its plugin id is `declarative-plugins`, and its schemas are `common.xdls`, with `Dependencies` and `HasDependencies`, and `plugin-development.xdls`, with the roots `DeclarativePlugins` and `DeclarativePluginsKotlin`. A JVM or Native ecosystem, and the root `javaLibrary { }` below, illustrate the design and are not something a build can apply. User-facing docs and skills say only what ships.

## The problem

The JVM stack, the Native stack, Gradle-plugin development — these want to ship *in the distribution*, versioned with Gradle, no resolution or download. 
But a build must not see all of them. If every built-in schema were active in every build, project-file completion would fill with roots the build can't use — 
a Native application offered `javaLibrary { }`. 

So "shipped in the distribution" must not imply "active in this build".

XDL reads schemas from two places, and neither, by itself, holds a built-in ecosystem: 
* user-plugin jars (`META-INF/xdl/**/*.xdls`, discovered off the resolved plugin classpath), which a distribution plugin does not join, since its classes load from the distribution and not from a resolved artifact, and 
* the bootstrap schema (`xdl-bootstrap/settings-bootstrap.xdls`, deliberately outside the `META-INF/xdl/` prefix), which every build holds. 

A built-in ecosystem is richer than the bootstrap schema, which declares the settings and the plugin descriptor, and, unlike a user plugin's schema, is present without resolution.

## Three properties, kept apart, plus a consumption requirement

"Available without applying anything" was hiding three separable things. Pulling them apart is what makes the completion constraint tractable.

* *Distributed* — the `.xdls` and facades physically ride in the distribution.
* *Active/visible* — the schema is in the registry the current file is evaluated and completed against.
* *Applied* — naming it causes behavior (plugin apply, reactions).

Completion pollution bites only on *active/visible*; it says nothing against *distributed*. 
So the move is to decouple them: ship JVM/Native/plugin-dev in the distribution, keep them inert and invisible until the build opts in. 
Completion stays a derivative of the activated set rather than something filtered heuristically after the fact.

A fourth, orthogonal property is *consumable*: a plugin that builds on a built-in ecosystem must be able to `import` its schema types into its own `.xdls`, reference its facade interfaces 
in reactions, and read its runtime build model. That's a publish/dependency concern, not an activation one — handled by shipping each ecosystem's schema+facades as a published library.

## Activation — apply the ecosystem's plugin by id

A built-in ecosystem is a distribution-bundled plugin the build applies by id in `plugins` of the settings file, without specifying a version.

The difference from third-party plugins is in how they get resolved. External plugins appear in the `CLASSPATH_CONFIGURATION`; 
a distribution plugin is *already* on the Gradle classpath, and its classes add nothing to the configuration.

We can't simply widen discovery to the Gradle classpath — that would make everything active at once, the exact pollution we're avoiding. 

The built-in ecosystems need their own contribution channel, filtered by what's applied in the settings.

The scope is one build: one declared set of ecosystem plugins in the build's `Scope.Build`-frozen registry gives uniform completion across all projects of the build. 
An included build or `buildSrc` has settings and a registry of its own, and applies its own ecosystems (`gradle-scripting-language.md` §6). 
We may later narrow it down to project-subtree scopes, if the plugin mechanism in general gets that capability.

## Built-in schemas through ordinary dependency resolution

Discovery is done over a resolved configuration, not a classloader scan: `SchemaArtifacts.schemaRoots` resolves an `artifactView` (triggering `SchemaExtractionTransform`) 
over the settings script handler's `CLASSPATH_CONFIGURATION`. An external plugin lands there. 

A core/distribution plugin resolves via `CorePluginResolver` to a `SimplePluginResolution`, which visits no artifact of the plugin, only the companion modules of piece 1 below — 
core plugins load from the core classloader, bypassing artifact resolution. So the classpath path does not get the built-in plugins by construction (no whole-distribution pollution to filter), 
and on its own it would be blind to distribution schemas. 

The design keeps the classpath path as the ONE channel: for each applied built-in ecosystem, the ecosystem's **published library** is injected into that same resolution, so its schemas arrive 
through the same transform as everything else and the universe is uniformly resolution-derived — for build evaluation and for the sync/LSP model alike. Three pieces:

1. **The companion declaration — a manifest of the distribution.** The build of each ecosystem module (`gradlebuild.xdl-builtin-ecosystem`) maps every carrier's plugin id to 
   `org.gradle:<schema-module>` (transitive schema libraries such as the common ecosystem arrive through the published metadata, so only the ecosystem's own library is named), and the 
   distribution build merges these into `distribution-companion-modules.properties` in `gradle-runtime-api-info` (`distributionCompanionModulesOnly` in 
   `packaging/distributions-full/build.gradle.kts`). A daemon reads the manifest once (`DistributionCompanionModules`, a global service). Core plugin resolution (`CorePluginResolver`, in 
   gradle core) looks up the id of the plugin it just located and returns a resolution that VISITS each companion as an ordinary plugin dependency at `GradleVersion.current()` — 
   `DefaultPluginRequestApplicator` then adds it to the still-unresolved settings classpath through the exact seam repository-resolved plugins use (`PluginResolutionVisitor.visitDependency` → 
   `addScriptClassPathDependency`). No scan at runtime, no hand-rolled loader lists, no ordering subtleties: the build generates the manifest, and the plugin infrastructure reads it at its own 
   moment, so a request for any other core plugin costs a map lookup. (Reading the declaration from each plugin's descriptor instead walked the jars of the distribution on every core plugin 
   request: the 1,500 requests of a 500-project build made it 4–6% slower in the performance tests.) The mechanism is general — any distribution plugin module can offer companion modules 
   (variant `distributionCompanionModulesElements`). Core plugin resolution reads them whatever the language of the settings script, while the repository and the pin below 
   are the XDL provider's (see "Known limitations"). A companion the repository cannot serve fails resolution loudly, naming the coordinates. (Libs and carriers also carry a purpose-named opt-out marker, 
   `META-INF/gradle/no-kotlin-dsl-extensions.marker` — empty, presence-only, distribution-BUILD metadata: the Kotlin DSL extensions generation excludes marker-bearing jars, keeping the 
   carriers' plugin ids and the libs' generated facades out of the generated public API. The runtime never reads it.)
2. **The embedded repository.** The distribution image carries a Maven repository at `<gradleHome>/repo`. It serves the built-in ecosystem libraries, `org.gradle:gradle-xdl-common-ecosystem` 
   and `org.gradle:gradle-xdl-plugin-development` (`distributionRepositoryOnly` in `packaging/distributions-full/build.gradle.kts`), with their POM and their 
   Gradle Module Metadata, at the version of the distribution, so that they resolve offline, with no external repository. It serves no other module; "The running 
   distribution wins over a published copy" states why it needs none of the `org.gradle.xdl` group.

   The `gradlebuild.distribution-repository` convention produces the repository, as a `Sync` over the outputs of the generation tasks of the publication, and the 
   distribution build merges it into the image. A `PublishToMavenRepository` task would declare itself incompatible with the configuration cache, and would cost every assembly of the 
   distribution that cache. The facility is generic. It is the intended home of any distribution component that takes part in dependency resolution, and not only in the module registry.

   The provider adds the repository to the repositories of the settings script handler when the Gradle home holds one (`XdlApply.addDistributionRepository`). It does not add it to 
   the `pluginManagement` repositories, so that the resolution of plugin markers does not change, and a `pluginManagement` with no repository still searches the Gradle Plugin Portal. One 
   change remains: Gradle refuses exclusive content in the `pluginManagement` repositories beside a repository of the script handler (the `TODO` at `XdlApply.applySettings`). The 
   content filter of the repository admits the `org.gradle:gradle-xdl-*` modules, and no module of the `org.gradle.xdl` group.
3. **The version pin.** An `eachDependency` rule on the classpath configuration (`XdlApply.pinBuiltinEcosystemLibraries`) rewrites any requested `org.gradle:gradle-xdl-*` version to the 
   version of the distribution, with `because("built-in XDL ecosystem libraries are pinned to the running Gradle distribution")`. The rule applies whether the Gradle home holds the 
   repository or not. See "The running distribution wins over a published copy" below.

The resolved roots then flow into the build's **universe composition** (below), which `SettingsRegistryAssembler.assemble(composition)` materializes into the registry — an applied built-in 
ecosystem's library is an ordinary external classpath root owned by its module coordinate, indistinguishable in kind from a third-party plugin's schemas.

### The universe composition and the sync/LSP hand-off

Built-in ecosystems ask nothing special of the sync side: the model builders' (`xdl-tooling-builders`) live fallback derives a build's universe members from the settings plugin classpath's 
resolution results, and the companion injection lands an applied ecosystem's library exactly there — the builders see it the way they see any third-party module. The hand-off 
described below is therefore not a built-in channel; it exists on its own merits, and built-ins simply ride it as ordinary composition entries.

More generally, the builders could *re-derive* everything the LSP needs about a build's universe from live settings state (classpath re-reads, carrier re-extraction, a bundled bootstrap 
copy), a second construction of what the settings apply has already decided, with room to drift. So the settings apply composes what the universe is made of exactly once — 
`xdl.gradle.UniverseComposer.compose`, producing `org.gradle.api.xdl.internal.UniverseComposition`: the bootstrap schemas (text-carried), the classpath schema roots (an applied built-in 
ecosystem's injected library among them, an ordinary external root owned by its module coordinate), the applied closure (from the resolution *result*, so a schema-less applied plugin build 
still folds), and the applied carriers' `@PluginDefaults` contributions — and both consumers materialize from it: `SettingsRegistryAssembler.assemble(composition)` builds the runtime registry, 
and the settings apply freezes the same value into the build-scoped `UniverseCompositionHolder` service for `MultiverseFragmentBuilder`, which turns it into universe 
members/appliedBuilds/pluginDefaults.

Freeze discipline: composed early (feeding the concurrent registry assembly), completed with the carriers' contributions, and frozen **once, as soon as the universe inputs are complete**. 
When that is, and what a failure before or after it leaves in the holder, is the contract of `UniverseCompositionHolder.freeze`. The holder is 
tri-state on purpose: `composition()` is `null` until a freeze, and a frozen composition with nothing beyond the bootstrap is an answer (`UniverseCompositionHolder.composition`). The builders fall back to a best-effort 
composition — the SAME `UniverseComposer.compose` over live settings state — **only on `null`**, never on leanness; in a composite the fallback is the common path (every non-xdl editable build 
takes it). Built-in ecosystems need no fallback leg of their own: the injected library rides the classpath the fallback re-reads.

The service interface — and the composition's whole reachable graph — lives in `xdl-api` under `org.gradle.api.xdl.internal`, and that placement carries the design: a model builder 
can ride an **init-script classpath** that a tool injects into a build, where a class of an `xdl.*` package, which the Gradle API classloader does not export, is a *different* `Class` for it than for the distribution-loaded provider — a service keyed by it would 
be invisible across the boundary, and an `xdl.*` type in a shared signature would compile on both sides and then fail at the consumer's call site with a loader-constraint `LinkageError` 
(invisible to any single-loader test; `UniverseCompositionSeamSpec` pins the constraint mechanically). Only the packages that the Gradle API classloader exports, those under `org.gradle` among them, resolve parent-first in every script and init classloader — 
the same reason the reaction SPI annotations live there, and why `PluginContributions` can read `@PluginDefaults` typed off distribution-loaded carriers. The composition interfaces are 
JDK-shaped (File/String/List getters, fielded — no sum type: Java `sealed` can't span jars, and `instanceof` dispatch would lose exhaustiveness). Text-carrying the bootstrap also keeps the 
versions coherent: the LSP mirrors the *distribution's* bootstrap, not a copy bundled with the builders. The `internal` package keeps the seam out of the Gradle public API surface; evolution 
is additive-only (the consumer may be compiled against a different copy of the interface than the distribution registered), and the builders' reads degrade to the fallback on `LinkageError`. The builders of the sync ride no init-script classpath: the distribution registers them in each build (`UniverseBuilderServices` of `xdl-tooling-builders`, in `lib/plugins/`), and the sync injects nothing into the build (`xdl-gradle-sync.md` §5.2).

## Module shape — a published lib plus a distribution-only carrier

Each ecosystem is two subprojects:
* the ecosystem project is for the schemas (and the generated JVM facades), as well as public models. 
  It is published as a library, and third parties can depend on it individually (as opposed to `gradleApi()`);
* the plugin part is the reactions code and the plugin descriptor. It is only shipped in the distribution, not published as a library.
  * We may want to ship some of the reactions as reusable code for depending third-party plugins — see "Reactions are not consumable yet" below for what publishing them entails.

So the module containing the reactions depends on projects of this build that are not published: `:core-api` for `:xdl-plugin-development-plugin`, 
and the project of each task type that a reaction registers. Those are internal-project dependencies, which the externally-available gate of `gradlebuild.jvm-library` (`ExternallyAvailableLibraryAttribute`) forbids on a published library.

| ecosystem | lib (published) | carrier (distribution-only) |
|---|---|---|
| common | `:xdl-common-ecosystem` | — |
| plugin development | `:xdl-plugin-development` | `:xdl-plugin-development-plugin` |

These are the ecosystem modules of the distribution. A further ecosystem takes the same shape: a
published lib whose schema imports the common one, and a distribution-only carrier.

The plugin-development ecosystem carries two roots: `declarativePlugins { }` (Java reactions) and
`declarativePluginsKotlin { }` (Kotlin reactions). The Kotlin one needs a toolchain the distribution
does not ship, so the settings put one on the build classpath — `{ id "embedded-kotlin", apply false }`,
an XDL front-end **alias** the provider desugars exactly as the Kotlin DSL's accessor of the same
name does (full id `org.gradle.kotlin.embedded-kotlin`; the version defaults to the distribution's
`expectedKotlinDslPluginsVersion` only when omitted, an explicit one wins), or
`{ id "org.jetbrains.kotlin.jvm", version "…", apply false }` for a chosen Kotlin — and the reaction
applies whichever is present (apply-and-catch on `UnknownPluginException`; why a registry miss
throws it is the comment at the lock of the project's classloader scope in `XdlScriptPluginFactory`).

The carrier is a *pure* carrier: only its `.xdl` and reactions, no local `.xdls`. 
It imports the schema from the lib it depends on, which the jar of the lib on its runtime classpath resolves (`gradlebuild.xdl-codegen`). 
A module with no local `.xdls` still generates its carrier (`CodegenFiles.generate`, the entry point that the build of this repository calls; `gradle-scripting-language.md` §8).

A runtime build model that a reaction exposes belongs in the published lib, not the carrier, so that a third party can read it. 
It references only public Gradle API, so the `compileOnly` dependency on `:core-api` that `gradlebuild.xdl-codegen` adds covers it and the lib stays publishable. 
The plugin-development reactions register no model: they apply Gradle's plugins by id. The one model type of the libs, `TestReports` in `:xdl-common-ecosystem`, is exposed by no ecosystem (the `TODO` at `TestReports`).

Carriers register builtin-grade through `PluginsManifest`, as `xdl-gradle-plugin` does (`gradle-scripting-language.md` §8).

## Decisions on schema format, assembly, facades, ecosystem fragmentation (JVM, Native etc.)

Schema format and home — settled. `.xdls` source, parsed and compiled fresh at settings time; no pre-built form. 
Home is each ecosystem's published lib under `META-INF/xdl/`. 

Assembly — settled. An applied ecosystem's library joins the one registry of the build as a classpath schema root like any
other ("Built-in schemas through ordinary dependency resolution"), with no registry of its own.

Facades — the least settled. The generated facades live in the published lib under
`org.gradle.xdl.ecosystem.*`, generated by the codegen of `xdl-gradle-plugin`, which `gradlebuild.xdl-codegen` runs at the build time of this repository. The
mechanism does not fix their package: the name of a facade class is a function of the qualified name of its schema
declaration, in codegen and in the reflective binding (`ReflectiveFacadeBinder`).

Open: do they become Gradle public API (ABI-stable, `@since`/`@Incubating`, semver)?
"Always on the compile/IDE classpath regardless of activation" would reintroduce a JVM-level flavour of the completion problem.

It is possible to keep them out of the public API by publishing them as Gradle libraries, but this requires the consumers to depend on a versioned library, which
might be fine.

Fragmentation — realized on module boundaries. 
A shared `:xdl-common-ecosystem` (`Dependencies` + the `HasDependencies` trait), 
imported by the plugin-development schema, as by the schema of any further ecosystem. Versioning is lockstep with the distribution. 
Repositories are deliberately NOT part of the ecosystem surface: they are declared once per build in the settings 
(`dependencyResolutionManagement { repositories [ … ] }`, bound to Gradle's dependencyResolutionManagement in its 
default `PREFER_PROJECT` mode), so the project types carry only the dependency surface.

## What's proven

The `:xdl-integ-tests` subproject runs the mechanism end to end (`forkingIntegTest`), in a distribution 
built from source, which takes the toolkit as published modules (`gradle-scripting-language.md` §8).

The negative case (`DeclarativePluginsDistributionIntegrationTest`) proves the scoping of evaluation: with no ecosystem applied, naming `declarativePlugins { }` 
— a top-level root owned by the unapplied plugin-development ecosystem, which *is* in the distribution — fails evaluation with the problem `Gradle:DSL Evaluation:XDL evaluation error`, 
because that root never reached the frozen registry. That's the property the whole design exists for. 
`XdlBuiltinEcosystemSyncModelIntegrationTest` checks the input of completion, the frozen composition: a build that applies no ecosystem freezes one with no classpath root, 
and a build that applies `declarative-plugins` freezes the two libraries as classpath roots, at the distribution version. 
The distribution ships one ecosystem, so no test applies several ecosystems together.

## Consuming the published libs

A third party that builds on a built-in ecosystem compiles its plugin against the published library from a repository, such as `org.gradle:gradle-xdl-plugin-development`, 
`import`s its schema package, such as `org.gradle.xdl.ecosystem.plugindev.dsl`, into its own `.xdls`, and applies its plugin beside the built-in one. 
No test of this build authors such a plugin against a published library (see "Technical problems"). The integration tests cover the two halves around it: 
a declarative plugin project that builds on the schema of another project (`DeclarativePluginsDistributionIntegrationTest`), and a plugin published to a repository 
with a dependency on an ecosystem library, applied beside `declarative-plugins` (`XdlDistributionRepositoryIntegrationTest`).

### The running distribution wins over a published copy

A consuming build can end up requesting the same ecosystem twice: from the running distribution (it applies the ecosystem by id, so core plugin resolution injects the library at the distribution 
version) *and* from a published library version on its plugin classpath (a third-party plugin it also applies depends on `org.gradle:gradle-xdl-plugin-development` at whatever stamped version its 
author compiled against). The running distribution must win: its schema versions are the ones evaluated and its classes the ones loaded.

The property is expressed as **version coherence in ordinary conflict resolution**: the version pin, piece 3 of "Built-in schemas through ordinary dependency resolution", 
makes resolution converge on the embedded repository's copy. The result is one schema root, at the version whose classes the distribution's 
parent-first classloading serves. The `org.gradle.xdl.ecosystem.*` facades pass the `org.gradle` prefix of the Gradle API filtering classloader, so the class copies of the classpath jar 
never load. The resolution result of the settings classpath records `SELECTED_BY_RULE` for the library, with the `because` of the pin as its 
reason. The sync and the language server need no rule of their own, since they materialize the universe from the composition 
that the pinned resolution produced. The pin is on the settings classpath only. A plugin project, a `declarativePlugins { }` project included, resolves the ecosystem 
library that it declares by ordinary resolution, which no pin rewrites.

The alternative, dropping the schema root of the published copy when a marker identifies it and reporting a Problems advisory, is not taken. With the pin, the build keeps one 
root through ordinary conflict resolution, and the resolution result records why.

The pin leaves the `org.gradle.xdl` group alone, and the embedded repository serves no module of it: the published metadata of the libraries names no module of the toolkit, 
so the resolution of a library requests none, and the toolkit modules that the provider runs on are in the distribution's `lib/`. 
The libraries take `:xdl-api` `compileOnly`, which no published metadata names, for the reason at that dependency in `gradlebuild.xdl-ecosystem-library`. 
The classes of `org.gradle.api.xdl` load parent-first from the distribution, so a plugin runs 
against the API of the running distribution, and the published metadata of the libraries holds no constraint on that API for a resolution to check.

> **Not done: empty runtime variants.** Publishing *empty* jars for the runtime variants of the ecosystem libraries, or a variant specific to the Gradle runtime with a real variant kept 
> for tests run outside it, would give a Gradle consumer that resolves a library no classes at all. With the pin, the resolved jar is already the distribution's version, so this is a 
> further guarantee and not a fix.

### Reactions are not consumable yet — publishing them re-raises the version question

The published surface is the schema layer only: the `.xdls` sources, the facades, and the public-API-only build models. The reactions live in the distribution-only carriers, 
so a third party can *extend* a built-in ecosystem's schema but cannot *reuse* its reaction code — subclassing or delegating to `DeclarativePluginsReaction`, or picking up an ecosystem's 
wiring helpers, such as `DeclaredDependencies`, has no artifact to compile against.

Publishing reaction code recreates the two-copies situation that the pin resolves for the schemas: a plugin compiled against a published reactions artifact at its author's stamped version, 
applied in a build whose distribution carries another. The same "running distribution wins" treatment has to extend to it, and it mostly does so by construction:

* **The pin and the content filter — free.** Both match by name pattern (`org.gradle:gradle-xdl-*`), so a reactions module that keeps the prefix is rewritten to the distribution 
  version, and admitted by the embedded repository's filter, with no rule change.
* **The repository payload — the actual tweak.** The embedded repository must additionally *serve* the module: the publication set behind `gradlebuild.distribution-repository` 
  grows by each published reactions module, POM + GMM like the schema libs.
* **Class identity — the facades' story again.** `org.gradle.*` resolves parent-first from the distribution, so the pinned artifact and the classes actually loaded stay 
  version-coherent; the deferred empty-runtime-variant hardening above would cover a reactions module unchanged.

What is *not* free is publishability. A carrier depends on projects of this build that the externally-available gate forbids on a published library ("Module shape — a published lib plus a distribution-only carrier"). 
A publishable reaction has to sit on public Gradle API only — the same constraint that keeps a build model 
in the lib — so this likely splits the reaction layer rather than publishing carriers wholesale: a published public-API-only reactions module per ecosystem, with the carrier 
keeping the descriptor and whatever genuinely needs the internal dependencies. Which reactions are worth that move — and whether the reusable surface is the reaction classes 
themselves or extracted wiring helpers — is unexplored.

## Known limitations

### A built-in ecosystem applied from a settings script in another language

Core plugin resolution reads the companion modules of a distribution plugin whatever the language of the settings script, and adds them to its classpath at the version of the
running distribution (`CorePluginResolver`). The embedded repository that serves them and the version pin are the XDL provider's, and only a `settings.gradle.xdl` gets them
(`XdlApply.configureBuiltinEcosystemResolution`). A `settings.gradle` or `settings.gradle.kts` that applies `declarative-plugins` then requests
`org.gradle:gradle-xdl-plugin-development` at the version of the distribution from the repositories that resolve its plugins: those of its `buildscript`, and those of
`pluginManagement` or, with none declared there, the Gradle Plugin Portal. Its settings classpath resolves only where one of them serves that version, and no pin keeps a newer
version that another plugin requests from winning. The plugin binds nothing in such a build: the `apply` of its carrier is empty, and only the XDL provider dispatches reactions.
No test covers such a build. Whether core plugin resolution adds the companions only for a settings script in XDL, or the repository and the pin apply to every settings script,
is open.

### Dependency verification

The libraries that the embedded repository serves resolve through ordinary dependency resolution, so a consumer build with dependency verification enabled verifies them, and fails
on them unless its verification metadata covers them. The distribution gives no `trusted-artifacts` entry for them, and Gradle core does not exempt a repository inside the
running Gradle installation. Which of the two remedies to take is open. The exemption is the preferred one: those artifacts are trusted at the level of `lib/*.jar`, which the
wrapper's distribution checksum covers.

## Technical problems

Dogfooding the ecosystems inside the Gradle build, rather than as external plugins, meets several frictions of build integration.
Most have a workaround in place; several point at gaps worth closing upstream.

* Kotlin DSL plugin accessors for `PluginDependenciesSpec` generated by `gradleApiKotlinExtensions` accessor (into `org.gradle.kotlin.dsl.BuiltinPluginIdExtensionsKt`) are public API.
  For *every* plugin id in `gradle-*` distribution jar's `META-INF/gradle-plugins/`, an accessor is generated with no way to exclude one.
  So any plugin that the distribution bundles becomes public Kotlin DSL API, and the binary-compatibility check reports its id as new API.

  Workaround: filter the generator's input classpath in `gradlebuild.distributions.gradle.kts` to drop the jars carrying the `META-INF/gradle/no-kotlin-dsl-extensions.marker` opt-out.
  Gradle has no supported way to ship a plugin in the distribution while keeping it off the public DSL surface; this wants a first-class mechanism.

* Unused-dependency false positives.
  The build's project-health (dependency-analysis) check reads compiled bytecode and is blind to `.xdls` schema `import`s,
  so a schema module another module uses *only* through a schema import reads as an unused dependency.
  Workaround: a placeholder class carrying a real bytecode reference, such as a facade-typed constructor parameter whose only purpose is to mark the
  schema module used.
  No module of the build needs it, since each schema importer also references its dependency's Java types, but a schema-only dependency meets this.

* Public-API governance of `org.gradle.api.xdl`.
  The reaction SPI and facade base types live under `org.gradle.api.**`, so once shipped they fall under Gradle's architecture and binary-compatibility rules.
  The API conforms to them rather than being exempt: `@NullMarked` on the package (JSpecify is a `compileOnly` dependency of `xdl-api`, whose one other dependency is the project `:stdlib-java-extensions`),
  and a first-class `NodeMapper<T>` replacing `java.util.function.Function` in `ConfigurationNode.asList`/`asMap` — public API forbids `java.util.function`,
  and the module can't take `org.gradle.api.Transformer`, of `:base-services`, without depending on more of Gradle than `:stdlib-java-extensions`.
  `@NullMarked` also reinterprets the interfaces' unbounded generics as non-null, so the Kotlin implementations bound their type parameters to match (`<T : Any>`).

  * The types of the package are `@Incubating` since 9.10.0, and the package is among the default imports of a build script.

* No test authors a third-party plugin against a published ecosystem library and applies it beside the built-in one.
  The repository such a test needs is there: the distribution under test serves the libraries from `<gradleHome>/repo`, from which `XdlDistributionRepositoryIntegrationTest` resolves them.

## Deferred — collapse each ecosystem into one subproject

One subproject per ecosystem would split by *what needs internal deps* rather than by publishability: `main` carries the facades, schema and public-API-only model; a secondary source set carries the carrier, reactions and imperative helpers, bundled but never published. It's blocked on one thing — `gradlebuild.publish-public-libraries` publishes `from(components["java"])` and binds the externally-available gate to `main` via the project-wide `gradleModule.published` flag, so the published artifact must stay `main`. That works *iff* `xdlCodegen` can emit the carrier into a non-`main` source set while facades stay in `main` — a scoped, layout-agnostic codegen enhancement. Keeping the model in the lib is forward-compatible with the collapsed shape. Dedicated `gradle-*-schema` modules narrowing each closure are the other deferral — the `schemaModules` list already accommodates them; not worth it until a closure is actually too wide.
