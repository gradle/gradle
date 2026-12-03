# XDL ⇄ Gradle integration

The `xdl-*` projects of `platforms/dsl/` register XDL as a Gradle scripting language
(`*.gradle.xdl`) and provide the surrounding tooling — read-side `Provider<T>` facades, reaction
dispatch, LSP schema-universe discovery, and the language server's extension for Gradle's `ClassRef`
slots. `xdl-skills` holds the agent skills of the Gradle domain, the plugin `xdl-gradle-lang` with its
marketplace, the harnesses of the skill evals, and the tests that hold them to the code.
`xdl-integ-tests` holds integration tests that run the distribution across the projects of the
integration, such as a sync read by the language server, and the coverage check of `@StableContract`
(`gradle-scripting-language.md` §8). See `gradle-scripting-language.md`, beside
this README, for the full design, and the table below for the projects.

| Project | What it holds | README |
|---|---|---|
| `xdl-api` | The public API, `org.gradle.api.xdl`: the reaction SPI, the facade base types, `ConfigurationNode`, `@PluginDefaults`, and the internal hand-off seam | [`xdl-api`](../../xdl-api/README.md) |
| `xdl-runtime` | The runtime: the schemas of a plugin classpath, the universe composition, the settings registry, the bootstrap schema and the reaction dispatch | [`xdl-runtime`](../../xdl-runtime/README.md) |
| `xdl-provider` | The provider of the `.gradle.xdl` scripts | [`xdl-provider`](../../xdl-provider/README.md) |
| `xdl-plugins` | The plugin `xdl-gradle-plugin`: the generator of the facades and of the carriers, and its task | [`xdl-plugins`](../../xdl-plugins/README.md) |
| `xdl-tooling-models`, `xdl-tooling-builders` | The models of the sync, and the two model builders that the distribution registers in each build | [`xdl-tooling-builders`](../../xdl-tooling-builders/README.md) |
| `xdl-sync` | The `xdl-gradle-sync` program, with the build action of the sync | [`xdl-sync`](../../xdl-sync/README.md) |
| `xdl-lsp-extension` | The server extension of the language server for Gradle builds, which the server of `tools/` carries, and which it announces as the feature `classRef` (`docs/specs/language-server.md` §7) | none; the doc comments of `xdl.lsp.gradle` |
| `xdl-benchmark` | The JMH benchmarks of the reaction dispatch | [`xdl-benchmark`](../../xdl-benchmark/README.md) |
| `xdl-skills` | The agent skills of `tools/skills`, the tests that hold them to the code, and their evals | [`xdl-skills`](../../xdl-skills/README.md) |
| `xdl-integ-tests` | Integration tests of the distribution, its `tools/` among them, and the coverage check of `@StableContract` | none; `gradle-scripting-language.md` §8 |
| `xdl-common-ecosystem`, `xdl-plugin-development`, `xdl-plugin-development-plugin` | The built-in ecosystem of plugin development | [`xdl-plugin-development-plugin`](../../xdl-plugin-development-plugin/README.md); `builtin-ecosystem-schemas.md` |

## The XDL repository

The XDL toolkit lives in the XDL repository, which the POMs of its published modules name
`gradle/xdcl`: the two languages, specified in its root `README.md`, the modules that this build takes as
the `org.gradle.xdl` libraries of `gradle/dependency-management/distribution.versions.toml`, the
language server and the specifications of the toolkit. How this build takes the libraries is
`gradle-scripting-language.md` §8, "The source of the `org.gradle.xdl` modules". These documents
and the comments of the XDL projects of this build point into that repository in these forms:

- A path that starts with `docs/specs/` is a specification of the XDL repository. This repository
  has no `docs/specs/`.
- A module written as a project path that this build does not have, such as `:xdl-eval`,
  `:xdl-defaults`, `:xdl-lsp` or `:xdl-lsp-manifest`, is a module of the XDL repository. This build
  takes it as the library `org.gradle.xdl:<name>`, such as `org.gradle.xdl:xdl-eval` for
  `:xdl-eval`.
- In a comment, `README.md` with the heading of a section of the languages, such as
  `README.md`, "Packages", is the root `README.md` of the XDL repository.
- In these documents, any other path of the XDL repository follows "XDL's", such as XDL's
  `CLAUDE.md`, or a label that names the XDL repository, as in Appendix A of
  `gradle-scripting-language.md`.

## The tools of the distribution

The Gradle distribution holds a `tools/` directory beside `lib/`, which no Gradle
classloader reads. `tools/bin` holds the start scripts of `xdl-lsp`, `xdl-fmt`, `xdl-lsp-client`
and `xdl-gradle-sync`, `tools/lib` their jars, and `tools/skills` a Claude Code marketplace,
`xdl-gradle`, with the plugins `xdl-gradle-lang` and `xdl-lang`. `distributions-full` assembles it
(`distributionTools` in its build script, and `xdl-skills` for the skills).
`gradle --print-tools-path` prints the absolute path of `tools/` on one line and exits, with no
daemon (`PrintToolsPathAction` in `DefaultCommandLineActionFactory`). An editor or an agent runs
the programs from there, so that they are of the version of the Gradle that runs the build.

## Principles

These are hard constraints. Every change to the integration must uphold **all** of them; a feature
that cannot is not done.

### 1. The scripting-language integration is LSP-agnostic; LSP universe discovery is explicit and user-triggered

A Gradle user pays **nothing** for the editor/LSP integration unless they opt in by running the
discovery tool (`xdl-gradle-sync`) themselves. The Gradle daemon, the routed `.gradle.xdl`
provider, and the codegen plugin emit no LSP artifacts and do no LSP-only computation during a
normal build beyond one in-memory hand-off: the routed apply freezes the universe composition it
already computed for its own registry assembly into a Build-scoped holder, where the sync's model
builders can read it. The distribution registers those builders in every build, and they read
nothing until a client requests their models (`UniverseBuilderServices`). Universe discovery is a
separate, explicitly-invoked CLI — never a side effect of configuring or building.

### 2. Dependencies are kept to a minimum

Adding a third-party dependency is a design decision, not a convenience. Prefer focused code of this
repository or of the XDL toolkit (e.g. the JSON codec `:xdl-json`) over pulling a library. Besides
the toolkit, the **production** dependencies of the integration that are not projects of this build
are libraries that `lib/` already holds, the Kotlin standard library, `javax.inject` and Gson, and
two that only `tools/` holds: LSP4J, with its JSON-RPC, for the server extension
`xdl-lsp-extension`, and `slf4j-nop`, at the runtime of the `xdl-gradle-sync` client only. The
client drives a build with this build's Tooling API.

### 3. Projects are not configured unless strictly necessary

Discovery and tooling must not eagerly configure projects they do not need. In particular, do **not**
sweep `project.allprojects` / `subprojects` to find work — that configures every project in a build
from a *single* place (and is itself a cross-project access). When per-project information is required,
request it **per project** through the Tooling API. Note this still force-configures each *requested*
project (a model request configures its project first, and only a configured project shows whether
it contributes; see `CollectMultiverse`) — so the principle reads as *do not configure via cross-project
sweeps; configuring on demand, per project, is the sanctioned path*, and it is the only one that stays
Isolated-Projects-clean. Resolving a configuration is permitted only where the feature genuinely needs
the resolved result (e.g. a project's runtime classpath to discover its schema dependencies).

### 4. Every feature is fully compatible with Gradle Isolated Projects (and configuration-cache)

The build sets both `org.gradle.configuration-cache=true` and
`org.gradle.isolated-projects=true`; everything the integration does must run cleanly under
both, with **zero** problems reported. This forbids cross-project state access (a project, plugin, or
model builder touching another project's tasks / configurations / extensions) and requires
configuration-cache-serializable inputs. Tooling-API model building is split per isolated unit — a
per-build model requested individually per build root, and per-**project** schema models, which the
build action of the sync requests through `BuildController.run` in the daemon
(`xdl-gradle-sync.md` §5.1) — so each model is computed in isolation. The sync goldens of
`xdl-sync` (`SyncGoldenSpec`) run their scenario builds with Isolated Projects enabled (the
cross-project guard fails the suite on any regression), so the goldens are the live gate for this
principle.
