XDL schemas in the Gradle distribution. Shipping built-in ecosystem schemas (JVM, Native, plugin-dev, …), activating them only when a build opts in, and letting third parties build on them.

> Companion to [`gradle-scripting-language.md`](gradle-scripting-language.md) (the settings/project/init evaluation model and the §6 registry assembly this builds on) and its [§9.3a/§9.3b](gradle-scripting-language.md#93a-java-names-and-the-nested-implementation) (the read-side facade shape).
> The mechanism is built and shipped in the prototype, verified end to end. This is the single spec — design, the decisions taken, and the questions still open (facade ABI, per-fragment registry isolation, the declarative-settings consumer path).
>
> **Scope note:** the mechanism is general, and the distribution ships one ecosystem, **plugin development**. Its plugin id is `declarative-plugins`, and its schemas are `common.xdls`, with `Dependencies` and `HasDependencies`, and `plugin-development.xdls`, with the roots `DeclarativePlugins` and `DeclarativePluginsKotlin`. A JVM or Native ecosystem, and anything named `java-ecosystem` or `javaLibrary` below, illustrates the design and is not something a build can apply. User-facing docs and skills say only what ships.

## The problem

The JVM stack, the Native stack, Gradle-plugin development — these want to ship *in the distribution*, versioned with Gradle, no resolution or download. 
But a build must not see all of them. If every built-in schema were active in every build, project-file completion would fill with roots the build can't use — 
a Native application offered `javaLibrary { }`. 

So "shipped in the distribution" must not imply "active in this build".

XDL loads schemas from three places today, none of them the right home for this: 
* user-plugin jars (`META-INF/xdl/**/*.xdls`, discovered off the resolved plugin classpath), 
* the settings/init bootstrap roots (`xdl-bootstrap/`, deliberately outside the `META-INF/xdl/` prefix), and 
* the generated facades that ride alongside a schema in its author jar. 

A built-in ecosystem is richer than the four-property settings bootstrap and, unlike a user plugin's schema, is present without resolution.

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
a distribution plugin is *already* on the Gradle classpath and adds nothing to the configuration.

We can't simply widen discovery to the Gradle classpath — that would make everything active at once, the exact pollution we're avoiding. 

The built-in ecosystems need their own contribution channel, filtered by what's applied in the settings.

The scope is the whole build tree for now: one declared set of ecosystem plugins in the single `Scope.Build`-frozen registry gives uniform completion across all projects. 
We may later narrow it down to project-subtree scopes, if the plugin mechanism in general gets that capability.

## Built-in schemas through ordinary dependency resolution

Discovery is done over a resolved configuration, not a classloader scan: `SchemaArtifacts.schemaRoots` resolves an `artifactView` (triggering `SchemaExtractionTransform`) 
over the settings script handler's `CLASSPATH_CONFIGURATION`. An external plugin lands there. 

A core/distribution plugin resolves via `CorePluginResolver`, `SimplePluginResolution`, which inherits `PluginResolution`'s no-op `accept()` default and adds nothing — 
core plugins load from the core classloader, bypassing artifact resolution. So the classpath path does not get the built-in plugins by construction (no whole-distribution pollution to filter), 
but it is also blind to distribution schemas. 

The fix keeps the classpath path as the ONE channel: for each applied built-in ecosystem, the ecosystem's **published library** is injected into that same resolution, so its schemas arrive 
through the same transform as everything else and the universe is uniformly resolution-derived — for build evaluation and for the sync/LSP model alike. Three pieces:

1. **The companion declaration — carried by the plugin infrastructure itself.** Each carrier's standard plugin descriptor (`META-INF/gradle-plugins/<plugin-id>.properties`) declares 
   `distribution-companion-modules=org.gradle:<schema-module>` next to `implementation-class` (transitive schema libraries such as the common ecosystem arrive through the published metadata, so 
   only the ecosystem's own library is named). Core plugin resolution (`CorePluginResolver`, in gradle core) reads the descriptor beside the implementation class it just looked up and returns a 
   resolution that VISITS each companion as an ordinary plugin dependency at `GradleVersion.current()` — `DefaultPluginRequestApplicator` then adds it to the still-unresolved settings classpath 
   through the exact seam repository-resolved plugins use (`PluginResolutionVisitor.visitDependency` → `addScriptClassPathDependency`). No bespoke manifest scan, no hand-rolled loader lists, no 
   ordering subtleties: the declaration lives in the plugin infrastructure's own resource and is read at the infrastructure's own moment. The mechanism is general — any distribution plugin can 
   declare companion modules. A companion the repository cannot serve fails resolution loudly, naming the coordinates. (Libs and carriers also carry a purpose-named opt-out marker, 
   `META-INF/gradle/no-kotlin-dsl-extensions.marker` — empty, presence-only, distribution-BUILD metadata: the Kotlin DSL extensions generation excludes marker-bearing jars, keeping the 
   carriers' plugin ids and the libs' generated facades out of the generated public API. The runtime never reads it.)
2. **The embedded repository.** The distribution image carries a Maven repository at `<gradleHome>/repo`. It serves the `org.gradle:gradle-xdl-*` libraries, with their POM and their 
   Gradle Module Metadata, at the version of the distribution, so that they resolve offline, with no external repository. It serves nothing in the `org.gradle.xdl` group. The libraries take 
   the project `:xdl-api` `compileOnly` and name it in no published metadata, since the API ships in the distribution's `lib/` (the `gradlebuild.xdl-ecosystem-library` 
   convention).

   The `gradlebuild.distribution-repository` convention produces the repository, as a `Sync` over the outputs of the generation tasks of the publication, and the 
   distribution build merges it into the image. A `PublishToMavenRepository` task would declare itself incompatible with the configuration cache, and would cost every assembly of the 
   distribution that cache. The facility is generic. It is the intended home of any distribution component that takes part in dependency resolution, and not only in the module registry.

   The provider adds the repository to the repositories of the settings script handler when the Gradle home holds one (`XdlApply.addDistributionRepository`). It does not add it to 
   the `pluginManagement` repositories, so that the resolution of plugin markers does not change, and a `pluginManagement` with no repository still searches the Gradle Plugin Portal. The 
   content filter of the repository admits the `org.gradle:gradle-xdl-*` modules, and no module of the `org.gradle.xdl` group, for which the repository serves nothing.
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

Freeze discipline: composed early (feeding the concurrent registry assembly), completed with the carriers' contributions, and frozen **once, as soon as the universe inputs are complete** — after 
the registry joins and the carriers load, before `projectsLoaded` and any tooling model build, so freeze happens-before every read; a failure before that point leaves the holder unfrozen, while 
a later evaluation failure fails the apply with the holder already frozen (deliberate — evaluation errors don't change what the universe is made of, and a failed configuration serves no 
models, so the frozen value goes unread). The holder is 
tri-state on purpose: `composition()` is `null` until frozen, distinct from a frozen-but-lean composition ("applied, nothing resolved" is a real answer). The builders fall back to a best-effort 
composition — the SAME `UniverseComposer.compose` over live settings state — **only on `null`**, never on leanness; in a composite the fallback is the common path (every non-xdl editable build 
takes it). Built-in ecosystems need no fallback leg of their own: the injected library rides the classpath the fallback re-reads (and a non-routed build never had the injection — nor the 
routing that would evaluate the roots).

The service interface — and the composition's whole reachable graph — lives in `xdl-api` under `org.gradle.api.xdl.internal`, and that placement carries the design: a model builder 
can ride an **init-script classpath** that a tool injects into a build, where a class of an `xdl.*` package, which the Gradle API classloader does not export, is a *different* `Class` for it than for the distribution-loaded provider — a service keyed by it would 
be invisible across the boundary, and an `xdl.*` type in a shared signature would compile on both sides and then fail at the consumer's call site with a loader-constraint `LinkageError` 
(invisible to any single-loader test; `UniverseCompositionSeamSpec` pins the constraint mechanically). Only the Gradle-API-layer jar is resolved parent-first by every script/init classloader — 
the same reason the reaction SPI annotations live there, and why `PluginContributions` can read `@PluginDefaults` typed off distribution-loaded carriers. The composition interfaces are 
JDK-shaped (File/String/List getters, fielded — no sum type: Java `sealed` can't span jars, and `instanceof` dispatch would lose exhaustiveness). Text-carrying the bootstrap also fixes a 
version-skew hole: the LSP mirrors the *distribution's* bootstrap, not a copy bundled with the builders. The `internal` package keeps the seam out of the Gradle public API surface; evolution 
is additive-only (the consumer may be compiled against a different copy of the interface than the distribution registered), and the builders' reads degrade to the fallback on `LinkageError`. The builders of the sync ride no init-script classpath: the distribution registers them in each build (`UniverseBuilderServices` of `xdl-tooling-builders`, in `lib/plugins/`), and the sync injects nothing into the build (`xdl-gradle-sync.md` §5.2).

## Module shape — a published lib plus a distribution-only carrier

Each ecosystem is two subprojects:
* the ecosystem project is for the schemas (and the generated JVM facades), as well as public models. 
  It is published as a library, and third parties can depend on it individually (as opposed to `gradleApi()`);
* the plugin part is the reactions code and the plugin descriptor. It is only shipped in the distribution, not published as a library.
  * We may want to ship some of the reactions as reusable code for depending third-party plugins — see "Reactions are not consumable yet" below for what publishing them entails.

So the module containing the reactions pulls in real Gradle subprojects for the task types they register (`language-java`, `platform-jvm`, `testing-jvm`, `core`). 
Those are internal-project dependencies, which the externally-available gate of `gradlebuild.jvm-library` (`ExternallyAvailableLibraryAttribute`) forbids on a published library.

| ecosystem | lib (published) | carrier (distribution-only) |
|---|---|---|
| common | `:xdl-common-ecosystem` | — |
| JVM | `:xdl-jvm-ecosystem` | `:xdl-jvm-ecosystem-plugin` |
| plugin development | `:xdl-plugin-development` | `:xdl-plugin-development-plugin` |

The build of the distribution holds the common and the plugin-development modules only, and the JVM
row shows the shape of a further ecosystem (see the scope note above). Prototype pairs proved the
composition and fragmentation shapes: checkstyle and instrumentation, which extend the JVM ecosystem's
schema, and Groovy, a sibling that shares only the common fragment. The build holds none of them.

The plugin-development ecosystem carries two roots: `declarativePlugins { }` (Java reactions) and
`declarativePluginsKotlin { }` (Kotlin reactions). The Kotlin one needs a toolchain the distribution
does not ship, so the settings put one on the build classpath — `{ id "embedded-kotlin", apply false }`,
an XDL front-end **alias** the provider desugars exactly as the Kotlin DSL's accessor of the same
name does (full id `org.gradle.kotlin.embedded-kotlin`; the version defaults to the distribution's
`expectedKotlinDslPluginsVersion` only when omitted, an explicit one wins), or
`{ id "org.jetbrains.kotlin.jvm", version "…", apply false }` for a chosen Kotlin — and the reaction
applies whichever is present (apply-and-catch on `UnknownPluginException`; the provider locks the
project's classloader scope before dispatching reactions, so a registry miss fails cleanly, exactly
as it would from a build-script body — stock Gradle likewise locks the target scope inside
`PluginRequestApplicator` on every path before any user code runs).

The carrier is a *pure* carrier: only its `.xdl` and reactions, no local `.xdls`. 
It imports the schema from the lib it depends on, which the jar of the lib on its runtime classpath resolves (`gradlebuild.xdl-codegen`). 
Making this work needed the one change to the stock plugin — read the `.xdl` configs before the empty-schema guard so a module with no local `.xdls` still generates. 
That change is layout-agnostic. The plugin also gives the build of this repository the entry point `CodegenFiles.generate`, which reads the schemas of a dependency from its jar (`gradle-scripting-language.md` §8).

The runtime build model lives in the published lib, not the carrier: `JavaLibraryModel`/`JavaClasses` in `:xdl-jvm-ecosystem`, 
the shared `TestReports` in `:xdl-common-ecosystem`. It references only public Gradle API, so the `compileOnly` dependency on `:core-api` that `gradlebuild.xdl-codegen` adds covers it and the lib stays publishable. 

Carriers register builtin-grade through `PluginsManifest`, which derives the implementation plugins from the `gradle-<name>.jar` names of the plugins classpath of the distribution.

## Decisions on schema format, assembly, facades, ecosystem fragmentation (JVM, Native etc.)

Schema format and home — settled. `.xdls` source, parsed and compiled fresh at settings time; no pre-built form. 
Home is each ecosystem's published lib under `META-INF/xdl/`. 

Facades — the least settled. Today the generated facades live in the published lib under
`org.gradle.xdl.ecosystem.*`, generated by the codegen of `xdl-gradle-plugin`, which `gradlebuild.xdl-codegen` runs at the build time of this repository. The
mechanism does not fix their package. A move of the facades, the schema packages and the reaction
classes to another package needed no change to codegen or to the reflective binding.

Open: do they become Gradle public API (ABI-stable, `@since`/`@Incubating`, semver)?
"Always on the compile/IDE classpath regardless of activation" would reintroduce a JVM-level flavour of the completion problem.

It is possible to keep them out of the public API by publishing them as Gradle libraries, but this requires the consumers to depend on a versioned library, which
might be fine.

Fragmentation — realized on module boundaries. 
A shared `:xdl-common-ecosystem` (the `gradle-core-schema` idea — `Dependencies` + the `HasDependencies` trait), 
imported by the JVM and plugin-development schemas. Versioning is lockstep with the distribution. 
(Prototypes that the build no longer holds exercised both fragmentation directions: Groovy as a sibling importing only the common fragment, checkstyle/instrumentation depending on the JVM schema.) 
Repositories are deliberately NOT part of the ecosystem surface: they are declared once per build in the settings 
(`dependencyResolutionManagement { repositories [ … ] }`, bound to Gradle's dependencyResolutionManagement in its 
default `PREFER_PROJECT` mode), so the project types carry only the dependency surface.

## What's proven

The `:xdl-integ-tests` subproject, on the `xdcl/dev` branch, runs the mechanism end to end (`forkingIntegTest`), in a distribution 
built from source, which takes the toolkit as published modules (`gradle-scripting-language.md` §8).

The negative case (`DeclarativePluginsDistributionIntegrationTest`) proves the completion-scoping property directly: with no ecosystem applied, naming `declarativePlugins { }` 
— a top-level root owned by the unapplied plugin-development ecosystem, which *is* in the distribution — fails evaluation with the problem `Gradle:DSL Evaluation:XDL evaluation error`, 
because that root never reached the frozen registry. That's the property the whole design exists for. 
The distribution ships one ecosystem, so no test applies several ecosystems together. The checkstyle and instrumentation prototypes were applied together with a JVM 
ecosystem, each reaction firing, and the JVM and common schemas that they share resolved to one jar each.

## Consuming the published libs

A third party authoring a plugin against the published schema and applying it beside the built-ins lives in a standalone demo. 

Its plugin compiles against `org.gradle:gradle-xdl-jvm-ecosystem` from a repository, imports `org.gradle.xdl.ecosystem.java.dsl`, attaches a `report { }` extension to a JVM ecosystem trait 
(the demo predates the trim of `HasJavaSources`, whose members now live directly on the `JavaSource` record — a source-set-level extension host would need reintroducing), 
and publishes itself. Authoring is verified: `gradle -p plugin publishToMavenLocal` runs codegen against the published schema and publishes the plugin.
So a third party really can extend a built-in ecosystem through its published artifact alone.

### The running distribution wins over a published copy

A consuming build can end up requesting the same ecosystem twice: from the running distribution (it applies the ecosystem by id, so the provider injects the library at the distribution 
version) *and* from a published library version on its plugin classpath (a third-party plugin it also applies depends on `org.gradle:gradle-xdl-jvm-ecosystem` at whatever stamped version its 
author compiled against). The running distribution must win: its schema versions are the ones evaluated and its classes the ones loaded.

The property is expressed as **version coherence in ordinary conflict resolution**. The provider's `eachDependency` rule rewrites any requested `org.gradle:gradle-xdl-*` version to the 
version of the running distribution, so that resolution converges on the embedded repository's copy. The result is one schema root, at the version whose classes the distribution's 
parent-first classloading serves. The `org.gradle.xdl.ecosystem.*` facades pass the `org.gradle` prefix of the Gradle API filtering classloader, so the class copies of the classpath jar 
never load. The resolution result records `SELECTED_BY_RULE` with the reason "built-in XDL ecosystem libraries are pinned to the running Gradle distribution". `dependencyInsight` then 
explains why a pinned published version does not take effect. The sync and the language server need no rule of their own, since they materialize the universe from the composition 
that the pinned resolution produced. The plugin-authoring universe is not affected. A plugin compiles against the published ecosystem library that it resolves, and no distribution 
provider runs while a plugin is authored.

The alternative, dropping the schema root of the published copy when a marker identifies it and reporting a Problems advisory, is not taken. With the pin, the build keeps one 
root through ordinary conflict resolution, and the resolution result records why.

The pin leaves the `org.gradle.xdl` group alone. The libraries take the project `:xdl-api` `compileOnly` and name it in no published metadata, since the API ships in the distribution's `lib/`, 
on `gradleApi()`. A consuming build then resolves no module of the API for a library. The classes of `org.gradle.api.xdl` load parent-first from the distribution, so a plugin runs 
against the API of the running distribution, and the published metadata of the libraries holds no constraint on that API for a resolution to check.

> **Not done: empty runtime variants.** Publishing *empty* jars for the runtime variants of the ecosystem libraries, or a variant specific to the Gradle runtime with a real variant kept 
> for tests run outside it, would give a Gradle consumer that resolves a library no classes at all. With the pin, the resolved jar is already the distribution's version, so this is a 
> further guarantee and not a fix.

> **Not done: dependency verification.** The injected artifacts resolve through ordinary dependency resolution, so a consumer build with dependency verification enabled fails on them. 
> Before this ships beyond the prototype, either the documentation gives a `trusted-artifacts` entry or, preferably, Gradle core exempts the repositories located inside the running 
> Gradle installation. Those artifacts are trusted at the level of `lib/*.jar`, which the wrapper's distribution checksum covers.

### Reactions are not consumable yet — publishing them re-raises the version question

The published surface today is the schema layer only: the `.xdls` sources, the facades, and the public-API-only build models. The reactions live in the distribution-only carriers, 
so a third party can *extend* a built-in ecosystem's schema but cannot *reuse* its reaction code — subclassing or delegating to `JavaLibraryReaction`, or picking up an ecosystem's 
wiring helpers, has no artifact to compile against.

Publishing reaction code recreates the exact two-copies situation the schemas just solved: a plugin compiled against a published reactions artifact at its author's stamped version, 
applied in a build whose distribution carries another. The same "running distribution wins" treatment has to extend to it, and it mostly does so by construction:

* **The pin and the content filter — free.** Both match by name pattern (`org.gradle:gradle-xdl-*`), so a reactions module that keeps the prefix is rewritten to the distribution 
  version, and admitted by the embedded repository's filter, with no rule change.
* **The repository payload — the actual tweak.** The embedded repository must additionally *serve* the module: the publication set behind `gradlebuild.distribution-repository` 
  grows by each published reactions module, POM + GMM like the schema libs.
* **Class identity — the facades' story again.** `org.gradle.*` resolves parent-first from the distribution, so the pinned artifact and the classes actually loaded stay 
  version-coherent; the deferred empty-runtime-variant hardening above would cover a reactions module unchanged.

What is *not* free is publishability. Reactions register real task types, so the carriers depend on internal Gradle projects (`language-java`, `core`, …) that the 
externally-available gate of `gradlebuild.jvm-library` forbids on a published library. A publishable reaction has to sit on public Gradle API only — the same constraint that moved the build models 
into the libs — so this likely splits the reaction layer rather than publishing carriers wholesale: a published public-API-only reactions module per ecosystem, with the carrier 
keeping the descriptor and whatever genuinely needs the internal dependencies. Which reactions are worth that move — and whether the reusable surface is the reaction classes 
themselves or extracted wiring helpers — is unexplored.

## Technical problems

Dogfooding the ecosystems inside the Gradle build, rather than as external plugins, meets several frictions of build integration.
Each has a workaround in place; several point at gaps worth closing upstream.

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

* The absence of a test fixture providing the published libs as a Maven repository - blocks *automating* the consumer test, not the runtime pull.
  The distribution's normalized-local-repo machinery is built for self-contained shaded jars and collides on coordinates for a non-shaded inter-dependent set; the obvious path is blocked by
  having to publish non-timestamped libs to make it cacheable, which breaks publications, since one module would then publish two sets of Maven coordinates.

## Deferred — collapse each ecosystem into one subproject

One subproject per ecosystem would split by *what needs internal deps* rather than by publishability: `main` carries the facades, schema and public-API-only model; a secondary source set carries the carrier, reactions and imperative helpers, bundled but never published. It's blocked on one thing — `gradlebuild.publish-public-libraries` publishes `from(components["java"])` and binds the externally-available gate to `main` via the project-wide `gradleModule.published` flag, so the published artifact must stay `main`. That works *iff* `xdlCodegen` can emit the carrier into a non-`main` source set while facades stay in `main` — a scoped, layout-agnostic codegen enhancement. Keeping the model in the lib is forward-compatible with the collapsed shape. Dedicated `gradle-*-schema` modules narrowing each closure are the other deferral — the `schemaModules` list already accommodates them; not worth it until a closure is actually too wide.
