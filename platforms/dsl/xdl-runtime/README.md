# xdl-runtime

The runtime of the Gradle integration, written against Gradle's public API only. It turns the
plugin classpath of a build into the schemas of its registry, composes the build's schema universe,
ships the bootstrap schema, and dispatches the reactions of the applied plugins over an evaluated
definition. Other modules run it in a Gradle build: in the evaluation of `settings.gradle.xdl` and
`build.gradle.xdl`, in the codegen task of a plugin's build, and in the model builders that the
distribution registers for the sync. This README is for a maintainer of the module.

The public surface is in four packages, in `src/main/kotlin/`: `xdl.classpath`, the schemas of a
plugin classpath; `xdl.gradle`, the bootstrap schema, the universe composition and the registry
assembly; `xdl.gradle.defaults`, the defaults contribution of a plugin; and `xdl.gradle.reaction`,
the reaction dispatch. The bootstrap schema is a resource,
`src/main/resources/xdl-bootstrap/settings-bootstrap.xdls`.

Production dependencies: `:xdl-api`, whose `ConfigurationNode` and `UniverseComposition`
the module implements and whose reaction SPI it dispatches; `:xdl-eval`, whose registry it builds
and whose effective tree it reads; `:xdl-text`, whose `SourceMap` locates the errors of a failed
registry build; `:core-api`, the Gradle API that the module is written against; all four `api`; and
`:xdl-conventions` and `:base-services`, `implementation`. What the module takes from
`:xdl-conventions` and from `:xdl-text` is in the comments of `build.gradle.kts`. Its jar,
`gradle-xdl-runtime`, ships in the distribution's `lib/`. It is not published, and the API stubs of
Gradle hold none of its classes (`publicApiStubs = false`).

## Where the facts are

Each declaration's role, its interactions and the reasons for its shape are in its doc comment.

| Fact | Home |
|---|---|
| The schemas of a plugin classpath as a resolved input, the registration of the transform before the classpath resolves, and the jars that hold the packed descriptors | `SchemaArtifacts`; `platforms/dsl/docs/xdl/gradle-scripting-language.md` §6 |
| The transform of a jar into the directory of its schemas, why it only extracts, and why its input is keyed by name and content | `SchemaExtractionTransform` |
| The path under which a jar packs its schemas and descriptors, and why it is in this module | `PACKED_ROOT` |
| The document name of a schema or a packed descriptor, and its disambiguation between jars of one name | `ClasspathSchemaLoader` |
| The owning component of a classpath root | `SchemaRoot` and `ProjectOwner` |
| The plugin ids and the packed descriptors of a jar, read without the transform | `ClasspathSchemaLoader.allPluginIdsFromJars` and `ClasspathSchemaLoader.descriptorDocsFromJars`; `docs/specs/presets-spec.md` §15 and §15.1 |
| The schema of `settings.gradle.xdl` and of a plugin descriptor, documented for its users, and why five of its declarations are `closed` | `src/main/resources/xdl-bootstrap/settings-bootstrap.xdls` |
| What the two passes of the settings evaluation need of the bootstrap schema | `gradle-scripting-language.md` §4.4 |
| Why the bootstrap schema is a resource outside `META-INF/xdl`, and its package | `BootstrapSchemas` |
| The universe composition of a build, its copy into this module's classloader, and the hand-off that freezes it | `UniverseComposer` and `UniverseCompositionData`; `platforms/dsl/docs/xdl/builtin-ecosystem-schemas.md`, "The universe composition and the sync/LSP hand-off" |
| The defaults contribution of an applied plugin, and why it holds text | `PluginContribution` and `PluginContributions` |
| The registry of a settings evaluation: its schemas, their order, the parallel parse, and the warnings that a build does not report | `SettingsRegistryAssembler` |
| The reaction table: the bindings, statelessness, a reaction bound more than once, and the plugin of a reaction | `ReactionRegistry`; `gradle-scripting-language.md` §9.3 and §9.7 |
| The order of the plugin passes | `PluginPassOrder.of`; `docs/specs/reaction-dispatch-order.md` §5 |
| The dispatch: its points, its passes, the order of the reactions at a point, the coverage walk, the scope of a reaction and the pre-pass | `ReactionDispatcher`; `reaction-dispatch-order.md` §2 and §5, and `gradle-scripting-language.md` §9.5 and §9.6 |
| The facade class of a declaration, the projection of a node, and the caches of the reflective binder | `FacadeBinder` and `ReflectiveFacadeBinder`; `gradle-scripting-language.md` §9.3 |
| The implementation of `ConfigurationNode` over an evaluated value, and its refusal of a poison | `EffectiveValueNode`; the contract is `ConfigurationNode`, in `:xdl-api` |
| The rules of the dispatch order that the code does not meet today | the "Code status" note of `reaction-dispatch-order.md`, and the `TODO`s in `ReactionRegistry` |

The bootstrap schema is the user-facing schema of the integration (XDL's
`contributing/code-comments.md`, rule 23.1), whose XDL doc comments are written for the users of Gradle XDL.

## Build and test

`./gradlew :xdl-runtime:test` runs the tests, and `./gradlew :xdl-runtime:codeQuality` the checks
of the code. The tests are Kotest specs that need no Gradle installation. A test that needs a
`ProviderFactory` takes it from a project that `ProjectBuilder` builds, which loads its services
from the core distribution on the runtime classpath of the tests (the `because` in
`build.gradle.kts`). What each test class checks
is in its doc comment, in `src/test/kotlin/`. The facades that the tests project are written by
hand, in the shape of the generated ones, in `src/test/java/` and beside the tests.

`SchemaArtifacts`, `SchemaExtractionTransform` and `UniverseComposer.appliedBuildRefs` run only
inside a Gradle build. No test of this module runs them; the integration tests of the modules that
depend on it do.
