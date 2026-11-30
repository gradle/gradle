# xdl-skills

The Gradle skills, the Claude Code plugin `xdl-gradle-lang`, with the tests that hold them to the
code of this repository and the tooling of their evals. The plugin is in `src/main/skills/`, a
marketplace root. The tests check its XDL files and those of the fixture builds of the behavior
evals, its generated Java, the schema text its markdown restates and the manifests of the plugins
of the distribution. The skills are files outside every source set of the project, and its tests
are what fail the build when the skills drift from the code. The project also assembles the skills
of the distribution, `tools/skills`. This README is for a maintainer of the project.

The project is the Gradle project `:xdl-skills`, in the directory `platforms/dsl/xdl-skills`. It
has no main code, and it is not published. Its test dependencies are the toolkit's `:xdl-schema`,
`:xdl-data`, `:xdl-eval` and `:xdl-text`, `:xdl-runtime`, `:xdl-plugins`, Gson and kotest, and its
integration tests take `:xdl-lsp-manifest` and the distribution under test. What the tests take from
each project is in the comments of `build.gradle.kts`.

The base plugin, `xdl-lang`, is XDL's. The project takes it as the archive `org.gradle.xdl:xdl-lang`
that XDL publishes, and XDL's `:agent-skills-tests` tests it, which also runs XDL's copy of the
behavior harness for `xdl-authoring` alone.

## The skills of the distribution

`assembleDistributionSkills` assembles `tools/skills`: the marketplace file and `xdl-gradle-lang` of
`src/main/skills/`, without the `evals/` of each skill, and `xdl-lang` unpacked from its archive.
The marketplace file, `src/main/skills/.claude-plugin/marketplace.json`, is the one that the
distribution ships, and lists both plugins, so `xdl-gradle-lang` resolves its dependency on
`xdl-lang` in its own marketplace. It names `./xdl-lang`, which exists only in the assembled
directory. `distributions-full` takes the directory through the variant
`distributionSkillsElements` (`distributionSkillsOnly` in its build script).

## Where the facts are

The unit tests are in `src/test/kotlin/xdl/gradle/skills/`, the integration test in
`src/integTest/kotlin/xdl/gradle/skills/`, and the locations of the files that both read in
`src/testFixtures/kotlin/xdl/gradle/skills/`. What each spec checks is its class doc.

| Fact | Home |
|---|---|
| The galleries the specs read, how their roots are derived from the tree, and the label of a file in a test | `Galleries`, in `GalleryPaths.kt` |
| The validity of the skills' XDL files | `GalleryValiditySpec` |
| The byte equality of the plugin gallery's generated facades with the output of the generator | `GalleryCodegenSpec` |
| The run of both Gradle galleries end to end, in the distribution under test | `GalleryEndToEndSpec`, its numbered steps, and `run` and `killServersUnder` |
| The Gradle and the user home of that run | `DistributionUnderTest`, in `src/integTest/kotlin/` |
| The two manifests of each plugin that the marketplace of `tools/skills` lists, against the Agent Plugins 1.0.0 standard and against each other, and why the spec reads the assembled directory | `AgentPluginManifestSpec`; the comment at `DistributionSkillsDirectory` in `build.gradle.kts` |
| The ` ```schema ` fences of the Gradle skills' markdown, how a fence is lifted, and what a mirror of the bootstrap schema must match | `SkillSchemaFenceSpec`, `SchemaFence` and `ParsedSchema`, in `SkillSchemaFenceSpec.kt` |
| Which fences the fence spec checks | `SchemaFence.isDeclarationFence` |
| Why the skills and the evals are inputs of the test tasks | the comment at `SkillTreeDirectories` in `build.gradle.kts` |
| The skills of the distribution | the region "The skills of the distribution" of `build.gradle.kts` |
| The skill evals, why `check` does not run them, and when they fail | the region "Skill evals" of `build.gradle.kts`; `src/evals/EVALS.md` |
| The check of the trigger evals, and why `check` runs it | the region "Trigger-eval drift guard" of `build.gradle.kts` |

The fence spec compares no declaration today: it skips the two fences that mirror the bootstrap
schema, and its only assertions are those of its inventory test. The `TODO` at
`SchemaFence.isDeclarationFence` states why, and the work.

The skill evals and the check of the trigger evals run the harnesses under `src/evals/`, which span
the base skill and the two Gradle skills. The eval tasks pass the harnesses the plugin `xdl-lang`
of `tools/skills` with `--xdl-lang`.

## Build and test

```sh
./gradlew :xdl-skills:test
./gradlew :xdl-skills:forkingIntegTest
./gradlew :xdl-skills:check     # also runs checkTriggerEvals
```

`checkTriggerEvals` runs `python3` from the `PATH` of the Gradle daemon.

`GalleryEndToEndSpec` runs the Gradle and the programs of `tools/bin` of the distribution under
test, which the integration test task builds first. It skips on Windows, and its test of the
Kotlin variant skips on a JDK that the Kotlin compiler does not support.

The skill evals are manual tasks, which `check` does not run: `skillEvals`, and its two parts
`behaviorEvals` and `routeEvals`. They run `claude` and `python3` from the `PATH` of the Gradle
daemon, and cost model usage and time. `behaviorEvals` passes the harness the distribution under
test, whose `tools/bin` holds the programs; which evals need them is in the README of
`src/evals/evals-harness/`. `src/evals/EVALS.md` describes the evals and their harnesses.
