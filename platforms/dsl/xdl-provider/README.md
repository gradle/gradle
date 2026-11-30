# xdl-provider

The provider of the `.gradle.xdl` scripts: the module that a Gradle distribution loads to evaluate
`settings.gradle.xdl` and `build.gradle.xdl`. It evaluates a settings script in two passes, applies
its plugins, composes the schema universe and the defaults of the build, and binds the result onto
Gradle's `Settings`. It evaluates each project script and dispatches the reactions of the applied
plugins. This README is for a maintainer of the module.

The code is in the package `org.gradle.xdl.provider`, in `src/main/kotlin/`, and `XdlApply` holds
the evaluation.

## How a distribution loads the module

The module is a project of this build, and is not published. Its jar, `gradle-xdl-provider`, is in
the distribution's `lib/`. Two pieces of the build load it:

- an entry of `ScriptingLanguages` names `org.gradle.xdl.provider.XdlScriptPluginFactory` for the
  `.gradle.xdl` scripts, and Gradle creates the factory by that name (`XdlScriptPluginFactory`);
- a `runtimeOnly` dependency of `:launcher` on the project puts it on the runtime classpath of the
  distribution.

Nothing registers a service of the module, since Gradle finds them through this module's
`META-INF/services` (`XdlServices`). A build of such a distribution, which routes its `.gradle.xdl`
scripts to the factory, is a routed build.

The provider calls internal declarations of Gradle, such as `SettingsInternal` and
`PluginRequestApplicator`, through project dependencies of this build. A change of such a
declaration then breaks the compilation of the provider in the change that makes it
(`../docs/xdl/gradle-scripting-language.md` §12, "Internal-API coupling").

Production dependencies: `:xdl-runtime` (`api`), for the bootstrap schema, the schemas of the plugin
classpath, the universe composition, the registry assembly, the plugin defaults and the reaction
dispatch; `:xdl-api`, for the reaction SPI, `ConfigurationNode` and the hand-off of the universe
composition; `:xdl-eval`, for the registry and the evaluator; `:xdl-defaults`, for the composition
of the defaults and the presets; `:xdl-data`, for the parser of the configuration language;
`:xdl-text`; and the projects of Gradle whose declarations it calls, such as `:core` and
`:core-api`. The API stubs of Gradle hold none of its classes (`publicApiStubs = false`).

## Where the facts are

Each declaration's role, its interactions and the reasons for its shape are in its doc comment.

| Fact | Home |
|---|---|
| The evaluation of a settings script, its steps and what fails it | `XdlApply.applySettings`; `platforms/dsl/docs/xdl/gradle-scripting-language.md` §4.5 and §4.6 |
| The mechanics of the settings evaluation in a routed build | `RoutedHost`, the one implementation of `XdlApply.SettingsHost` |
| The seam, the null chain environment and the three fallbacks, left from the test harness of XDL's repository | `XdlApply` and `XdlApply.SettingsHost`; `gradle-scripting-language.md` §5 |
| The routed entry, and the lock of the classloader scope of a settings script and of a project script | `XdlScriptPluginFactory` |
| The services of the module | `XdlServices` |
| The plugin chain and the implied plugins | `applyPluginChain` and `applyImpliedPlugins` in `XdlApply.kt`; `docs/specs/presets-spec.md` §15.1 |
| The declarative settings plugins, and the guard against one applied after the `plugins` block | `DeclarativePlugins`, and `installDeclarativePluginGuard` in `XdlApply.kt` |
| The libraries of the built-in ecosystems: the embedded repository and the version pin | `configureBuiltinEcosystemResolution` in `XdlApply.kt`; `platforms/dsl/docs/xdl/builtin-ecosystem-schemas.md`, "Built-in schemas through ordinary dependency resolution" and "The running distribution wins over a published copy" |
| The hand-off of the universe composition, which the settings evaluation freezes | `DefaultUniverseCompositionHolder`, and `UniverseCompositionHolder` in `:xdl-api`; `builtin-ecosystem-schemas.md`, "The universe composition and the sync/LSP hand-off" |
| The state of a build that the settings evaluation hands to the project scripts | `XdlBuildState`, `XdlSchemaRegistryHolder` and `FrozenOnce` |
| The layers of the defaults, their contributors and the authority order of the plugins | `GradleLayers`; `docs/specs/composable-defaults-spec.md` §2 |
| The evaluation of a project script, its evaluation at `projectsLoaded` and its replay | `XdlApply.applyProject`, `XdlProjectConfiguration` and `XdlProjectOutcome`; `gradle-scripting-language.md` §7 |
| The property under which a project's problems do not fail its configuration | `XdlApply.LENIENT_SYNC_PROPERTY` |
| The warning of an activation that no reaction handles | `XdlBuildState.shouldWarnUnhandled`; `gradle-scripting-language.md` §9.5 |
| The problems that a build reports, and the exception after them | `XdlProblems` |
| Where the code does not meet its design today | the `TODO`s in `XdlApply.applySettings`, `XdlApply.applyProject`, `XdlProblems.poisonWarning` and `GradleLayers.INIT` |
| The dependencies, and those of the integration tests | `build.gradle.kts` |

## The integration tests

The `…FunctionalSpec` classes, in `src/integTest/kotlin/`, run their builds in the distribution
under test, which routes the `.gradle.xdl` scripts to this provider. `distributionUnderTest`, in
`DistributionUnderTest.kt`, gives a spec its runner, with the executer of the integration test task
that runs the spec and daemons of its own, which it stops when the spec ends. A plugin fixture
compiles its plugins into a Maven repository in the test's directory, which the build resolves
offline (`FixtureRepo`). `PresetsFixture.installCodegenCarrierPlugin` writes a carrier with
`Codegen.generate` of `:xdl-plugins`, as the plugin's build writes it. `RoutedDistroFunctionalSpec`
runs fixtures of the other specs.

XDL's repository ran these specs over an init-script harness and a stock Gradle, which needed the
seam and the fallbacks of `XdlApply`. No test of this build covers them, and a routed build can
reach only the second fallback, a Gradle home with no embedded repository
(`../docs/xdl/gradle-scripting-language.md` §5).

## Build and test

`./gradlew :xdl-provider:test` runs the unit specs in `src/test/kotlin/`, and
`./gradlew :xdl-provider:codeQuality` the checks of the code. `./gradlew
:xdl-provider:forkingIntegTest` runs the integration tests in the distribution under test, which
the task builds first; `embeddedIntegTest` and `configCacheIntegTest` run them in the other modes of
the executer. What each test class checks is in its doc comment.
