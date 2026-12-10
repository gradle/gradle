# xdl-skills

The Gradle skills, as flat raw skill directories, with the tests that hold them to the code of this
repository and the tooling of their evals. The skills are in `src/main/skills/`, one directory per
skill. The tests check their XDL files and those of the fixture builds of the behavior evals, their
generated Java, the schema text their markdown restates, and the flat layout of the skills the
distribution ships. The skills are files outside every source set of the project, and its tests are
what fail the build when the skills drift from the code. The project also assembles the skills of
the distribution, `tools/skills`. This README is for a maintainer of the project.

The project is the Gradle project `:xdl-skills`, in the directory `platforms/dsl/xdl-skills`. It
has no main code, and it is not published. Its test dependencies are the toolkit's `:xdl-schema`,
`:xdl-data`, `:xdl-eval` and `:xdl-text`, `:xdl-runtime`, `:xdl-plugins` and kotest, and its
integration tests take `:xdl-lsp-manifest` and the distribution under test. What the tests take from
each project is in the comments of `build.gradle.kts`.

The base skill, `xdl-authoring`, is XDL's. The project takes it from the archive
`org.gradle.xdl:xdl-lang` that XDL publishes, and XDL's `:agent-skills-tests` tests it, which also
runs XDL's copy of the behavior harness for `xdl-authoring` alone.

## The skills of the distribution

`assembleDistributionSkills` assembles `tools/skills` as flat raw skill directories: the two Gradle
skills of `src/main/skills/`, without the `evals/` of each, and the base `xdl-authoring` skill lifted
from the `xdl-lang` archive (its `xdl-lang/skills/xdl-authoring/` stripped to a flat `xdl-authoring/`).
There is no marketplace or plugin manifest. A build-time guard fails the assembly if the archive no
longer carries the base skill at the expected path. `distributions-full` takes the directory through
the variant `distributionSkillsElements` (`distributionSkillsOnly` in its build script).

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
| The flat layout of the skills `tools/skills` ships — exactly the three skills, each with a `SKILL.md`, and no manifests — and why the spec reads the assembled directory | `DistributionSkillsLayoutSpec`; the comment at `DistributionSkillsDirectory` in `build.gradle.kts` |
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
the base skill and the two Gradle skills. The eval tasks pass the harnesses the base `xdl-authoring`
skill of `tools/skills` with `--xdl-authoring`.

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
