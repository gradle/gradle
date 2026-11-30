# xdl-tooling-builders

The part of the sync of a Gradle build that the distribution runs in the build's Gradle daemon. It
computes the schema universes of each build of the build tree, as the models of two model
builders, which the distribution registers in each build. The build action of the sync composes
them with each other, and writes the universe files that the language server reads
(`platforms/dsl/docs/xdl/xdl-gradle-sync.md` §2 and §5). This README is for a maintainer of the
module, and of the two parts of the sync beside it.

The daemon side of the sync is in three projects, all in the package `xdl.gradle.model`:

- this module, `src/main/kotlin/xdl/gradle/model/`: the two model builders, the services that
  register them, the daemon-side implementations of the models and the members of a universe. Its
  jar, `gradle-xdl-tooling-builders`, is in the distribution's `lib/plugins/`;
- `:xdl-tooling-models`: the model interfaces that cross the Tooling API, in `UniverseModels.kt`,
  whose jar is in `lib/plugins/` and in `tools/lib/`;
- `:xdl-sync`: the build action `CollectMultiverse`, which requests the models, its result
  `SyncResult`, and `MultiverseAssembler`, the mapping of the models to the universes of the format.
  The daemon loads them from the classpath of the `xdl-gradle-sync` program
  (`../xdl-sync/README.md`).

Production dependencies: `:xdl-tooling-models`, `:xdl-runtime`, `:xdl-api`, `:xdl-eval` and projects
of Gradle's core, among them `:core-api` and `:core`, with `:xdl-lsp-manifest` `compileOnly`. What
the module takes from each of the first four and from `:xdl-lsp-manifest` is in the comments of
`build.gradle.kts`. The module is not published, and the API stubs of Gradle hold none of its
classes (`publicApiStubs = false`).

## Where the facts are

Each declaration's role, its interactions and the reasons for its shape are in its doc comment.

| Fact | Home |
|---|---|
| The design of the sync: the build action, the registration of the builders, what each universe holds, and the builds the sync covers | `platforms/dsl/docs/xdl/xdl-gradle-sync.md` §3, §5 and §7 |
| What a universe file holds, and where the code does not meet the format | `docs/specs/multiverse-manifest.md` |
| Why the models are interfaces, and the types their getters return | the file comment of `UniverseModels.kt`, in `:xdl-tooling-models` |
| Why the plugin-sources universe is a model of each project | `SchemaSourcesFragment`, in `:xdl-tooling-models` |
| The daemon-side implementations, which never leave the daemon | the file comment of `UniverseModelData.kt` |
| The result of the action, the one model that reaches the client, and why it declares no `serialVersionUID` | `SyncResult` and `SyncResultData`, in `:xdl-sync` |
| The registration of the builders in each build | `UniverseBuilderServices` |
| The builds and the projects the action requests, a build it skips, and why it writes the files in the daemon | `CollectMultiverse`, in `:xdl-sync` |
| The build-scripts universe, the frozen composition it reads, its fallback, and the failures it absorbs | `MultiverseFragmentBuilder`; the hand-off is `UniverseCompositionHolder` in `:xdl-api`, and `platforms/dsl/docs/xdl/builtin-ecosystem-schemas.md`, "The universe composition and the sync/LSP hand-off" |
| The plugin-sources universe, its selectors and its members, and the names it shares with `:xdl-plugins` | `SchemaSourcesModelBuilder` |
| The build path of a project | `buildPathOf` |
| The members of the bootstrap, of an external jar's schemas and of its descriptors, and their document names | `BootstrapMembers.kt` and `DerivedMembers.kt`, with the `TODO`s at `derivedMembers` |
| The mapping of the models to the format, the files of the text-carried members, and the composition of the universes of a build tree | `MultiverseAssembler`, in `:xdl-sync`, with the `TODO`s at `assemble` |

## Build and test

`./gradlew :xdl-tooling-builders:test` runs the tests of this module, and
`./gradlew :xdl-tooling-builders:codeQuality` the checks of its code. The tests are Kotest specs
that need no Gradle installation. They cover the build path and the members. The tests of the
assembler, `MultiverseAssemblerSpec`, are in `:xdl-sync`, beside its code. What each test class
checks is in its doc comment, in `src/test/kotlin/`.

The builders and the action run only inside a Gradle daemon. No unit test runs them; the
integration tests that run a sync in the distribution under test do: `SyncGoldenSpec` and
`LenientSyncGoldenSpec` of `:xdl-sync`, `XdlToolsIntegrationTest` of `:xdl-integ-tests` and
`GalleryEndToEndSpec` of `:xdl-skills`.
