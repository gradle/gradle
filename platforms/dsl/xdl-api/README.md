# xdl-api

The public API of the Gradle integration, package `org.gradle.api.xdl`: the reaction SPI a plugin
implements, the plugin-defaults annotation its generated carrier class carries, the base types of
the generated facades and the accessor interface the facades read through, plus the `internal`
package of the hand-off seam that has to live in this jar. Its types are Gradle API, `@Incubating`
since 9.10.0, and the package is among the default imports of a build script
(`../docs/xdl/gradle-scripting-language.md` §3); `build.gradle.kts` states why it is Java and has
no dependency on `:xdl-eval`.

Production dependencies: the project `:stdlib-java-extensions`, for `@Incubating` and for the
`@ServiceScope` of the internal seam, and jspecify `compileOnly`, for `@NullMarked` and `@Nullable`.
The reasons for each are in `build.gradle.kts`. The module applies `gradlebuild.distribution.api-java`,
and nothing publishes it.

## Role in the build

The other modules of the integration depend on it to implement `ConfigurationNode` and dispatch the
reactions, to hand a build's composition over through `UniverseCompositionHolder`, and to compile
facades against it. The facades, values and `@PluginDefaults` carriers that `:xdl-plugins`
generates reference these types as emitted text. A plugin author's build reaches the module, and the
`Provider<T>` of the generated facades, through the `gradleApi()` the plugin adds at `compileOnly`
(`XdlGradlePlugin`). That jar is generated from the distribution's `lib/`, so it also holds the
classes of the integration that ship there, none of them API: `org.gradle.xdl.provider` of
`:xdl-provider`, and `:xdl-runtime` and the XDL libraries under `org.gradle.internal.impldep.xdl`.
It holds no facade of the ecosystem libraries, which a plugin takes from the published
`org.gradle:gradle-xdl-*` libraries. The public API jar that `:public-api` builds is another jar: of
the integration it holds `org.gradle.api.xdl`, and stubs of those facades and of the carrier of
`:xdl-plugin-development-plugin`. Whether the facades are public API is an open question of
`../docs/xdl/builtin-ecosystem-schemas.md`, "Decisions on schema format, assembly, facades,
ecosystem fragmentation".

The module is a project of this build. Its jar, `gradle-xdl-api`, ships in the distribution's
`lib/`, as a dependency of `:xdl-provider`, which `:launcher` takes. The published
`org.gradle:gradle-xdl-*` ecosystem libraries, which the repository embedded in the distribution
image serves, take this module `compileOnly` and name it in no published metadata, so that
repository serves nothing for it; the repository's design is
`../docs/xdl/builtin-ecosystem-schemas.md`, "Built-in schemas through ordinary dependency resolution".

## Where the facts are

Each type's contract, its interactions and the reasons for its shape are in its doc comment, in
`src/main/java/org/gradle/api/xdl/`. The design document is
`../docs/xdl/gradle-scripting-language.md`; its §9 is the reaction model, and its §9.3b is the shape of
the generated types.

| Fact | Home |
|---|---|
| Why the module is Java and does not depend on `:xdl-eval`, and what it takes from its two dependencies | `build.gradle.kts` |
| The four parts of the public package | `package-info.java` |
| The reaction contract: the dispatch points, binding to a trait, statelessness, the lifecycle | `Reaction`; `gradle-scripting-language.md` §9.1, §9.5 and §9.7 |
| The binding of a reaction to its carrier plugin | `BindReaction` and `BindReactions`; §9.3 |
| The navigation over the enclosing configuration | `ReactionScope`; §9.5 |
| Which generated types carry `Facade`, which are values, and the `from` factory of each | `Facade`, `RootFacade`, `ExtensionFacade`; §9.3b and §9.4 |
| The accessor interface, its one absence channel and its implementation in `:xdl-runtime` | `ConfigurationNode`; §9.7 names the inversion |
| The branch labels a union facade's `from` switches on | `ConfigurationNode.resolvedBranch()` |
| Why `NodeMapper` is an interface of this API and not a `java.util.function.Function` | `NodeMapper`; `builtin-ecosystem-schemas.md`, "Technical problems" |
| The plugin-defaults wire annotation, its two rule slots and its dependency list | `PluginDefaults`; `docs/specs/defaults-as-typed-data.md` §4.2, `docs/specs/presets-spec.md` §5 and §9 |
| Why the hand-off seam is in this jar, when the composition is frozen, and the fallback on null | `UniverseCompositionHolder`; `builtin-ecosystem-schemas.md`, "The universe composition and the sync/LSP hand-off" |
| The contents of a composition and the signature rule of the seam | `UniverseComposition`; the same section |

## Build and test

`./gradlew :xdl-api:jar :xdl-api:codeQuality` builds the jar of the module and runs its checks. The
doc comments are the module's documentation, and Gradle's Javadoc renders them with the rest of
the public API (`:docs:javadocAll`).

The module has no tests: its sources are interfaces and annotations with no body. Its boundary is
pinned from `:xdl-runtime`: `UniverseCompositionSeamSpec` checks, by reflection, the signature rule
and the JDK-only object graph stated in the doc comment of `UniverseComposition`
(`./gradlew :xdl-runtime:test --tests "*UniverseCompositionSeamSpec*"`), since a violation compiles
and fails at a consumer's call with a `LinkageError`. Nothing checks the rule that the public
package references no Gradle type but the `@Incubating` of `:stdlib-java-extensions`.
