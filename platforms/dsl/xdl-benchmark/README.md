# xdl-benchmark

The JMH benchmarks of the dispatch of reactions over an evaluated definition, by the
`ReactionDispatcher` of `:xdl-runtime`. They dispatch under its `ReflectiveFacadeBinder` or under a
binder of this module. `ReactionDispatchBenchmark` dispatches the tree of `ReactionScenario`.
`PluginPassBenchmark` dispatches the tree of `PluginPassScenario`, whose reactions come from a
ladder of plugins. `ProfileDriver` dispatches the first tree in a loop, for a recording of the JDK
Flight Recorder. A maintainer of the dispatch runs them before and after a change to it, to compare
the two. This README is for a maintainer of the module.

`optimization.md`, beside this README, is the record of the measurements and the profiles that
shaped `ReflectiveFacadeBinder` and the dispatcher, each part with its date. Its readings are those
of their dates, and nothing keeps them current.

The benchmarks are in `src/jmh/kotlin/`, the source set of the `me.champeau.jmh` plugin. The
scenarios, their binders and reactions, and `ProfileDriver` are in `src/main/kotlin/`. The facades
of the schema of the scenarios, written by hand, are in `src/main/java/bench/reaction/`. Why the
scenarios and the facades are not in `src/jmh/` is the first comment of `build.gradle.kts`.

Dependencies: `:core-api`, `:xdl-api` and `:xdl-runtime` (`api`), `:model-core`, `:xdl-eval`,
`:xdl-data` and `:xdl-text` (`implementation`), and Kotest for the tests. What the module takes from
each is in the comments in `build.gradle.kts`. The module is an internal Kotlin project of this
build (`gradlebuild.internal.kotlin`), with the JMH convention `gradlebuild.jmh`. It uses one
internal class of Gradle, of `:model-core` (see `ReactionScenario.providers`). Nothing is published,
and no module depends on this one.

## Run the benchmarks

```bash
./gradlew :xdl-benchmark:jmh
```

The `jmh` task runs both benchmarks at every combination of the values of their parameters, and
writes the results to `platforms/dsl/xdl-benchmark/build/results/jmh/results.csv`, which
`./gradlew :xdl-benchmark:jmhReport` renders as HTML under `build/reports/jmh-html/`. To run some
of them, build the jar of the benchmarks and run it with the options of JMH:

```bash
./gradlew :xdl-benchmark:jmhJar
JAR=$(ls platforms/dsl/xdl-benchmark/build/libs/gradle-xdl-benchmark-*-jmh.jar)
java -jar $JAR -h                                   # every option of JMH
java -jar $JAR ReactionDispatchBenchmark -p depth=4 -p binder=reflective,direct
java -jar $JAR PluginPassBenchmark -p distribution=dense -p pluginCount=1,48
```

A name argument is a regular expression over the names of the benchmark methods. `-p` gives a
parameter a list of values, separated by commas, and JMH runs each of them. A benchmark that does
not declare the parameter ignores it. The parameters are:

- `ReactionDispatchBenchmark`: `binder`, `depth` and `reactions`;
- `PluginPassBenchmark`: `pluginCount`, `distribution` and `binder`.

Their values, and what the difference between the results at two values holds, are in the doc
comment of each benchmark. The annotations of each benchmark class set its forks, its warm-up, its
measurement and the arguments of its JVM. `-f`, `-wi` and `-i` replace the first three.

## Profile a dispatch

```bash
./gradlew :xdl-benchmark:jmhJar
java -XX:StartFlightRecording=settings=platforms/dsl/xdl-benchmark/highres.jfc,filename=drive.jfr,dumponexit=true \
     --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/java.util=ALL-UNNAMED \
     -cp "$(ls platforms/dsl/xdl-benchmark/build/libs/gradle-xdl-benchmark-*-jmh.jar)" \
     xdl.gradle.benchmark.ProfileDriver reflective 4 20 direct
jfr print --events jdk.ExecutionSample,jdk.NativeMethodSample drive.jfr
```

The recording takes the settings of `highres.jfc`, and the JVM opens the packages that each fork of
the benchmarks opens. The arguments of `ProfileDriver` are the binder, the depth of the tree, the
seconds of the timed loop and the reactions. Its doc comment gives their defaults, and why it runs
outside JMH. `jfr summary drive.jfr` gives the counts of the events of the recording.

## Test the scenarios

`./gradlew :xdl-benchmark:test` runs the tests. They dispatch each scenario, and check the
fires of a dispatch and the activations that it leaves unhandled. What each test class checks is
in its doc comment, in `src/test/kotlin/xdl/gradle/benchmark/`.

The tests do not compile `src/jmh/`. `./gradlew :xdl-benchmark:jmhClasses` compiles it, and
`./gradlew :xdl-benchmark:compileAll` compiles it with the other source sets. The `jmhJar` and `jmh` tasks also run the
bytecode generator of JMH over it. The generator rejects a benchmark class that it cannot use,
such as a final one (see `ReactionDispatchBenchmark`).

## Where the facts are

Each declaration's role, its interactions and the reasons for its shape are in its doc comment.

| Fact | Home |
|---|---|
| What the dispatch benchmark measures: its parameters, and what the difference between the results at two of their values holds | `ReactionDispatchBenchmark` |
| What the plugin-pass benchmark measures: its parameters, and what the difference between the results at two of their values holds | `PluginPassBenchmark` |
| The tree of the dispatch benchmark, its dispatch points, the count of its activations, the fires of a dispatch, and the same tree with no activation of `Audit` | `ReactionScenario`, with its `activationCount` and `expectedFires` |
| The ladders of plugins, the pass of each plugin, and the fires of a dispatch | `PluginPassScenario`, with its `ladder` and `expectedFires` |
| The three binders and the three sets of reactions | `ReactionScenario.binder`, `DirectFacadeBinder` and `NullFacadeBinder`; `ReactionScenario.reactions`, `BenchReactions`, `TraitBenchReactions` and `MixedBenchReactions` |
| The result of a dispatch, which the benchmarks consume | `BenchContext.acc` |
| The facades of `bench.reaction`, and what a plugin pass projects with them and with generated facades | `Audit` and `Item`, in `src/main/java/bench/reaction/` |
| The `ProviderFactory` of the scenarios, the module's only use of an internal package of Gradle, and why the factory does not come from `ProjectBuilder` | `ReactionScenario.providers` |
| The profiling program: its arguments, and why it runs outside JMH | `ProfileDriver` |
| The dispatch: its points, the pre-pass, the passes and their order, the pruning, and the coverage walk | `ReactionDispatcher` in `:xdl-runtime`; `docs/specs/reaction-dispatch-order.md` §5 and `platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.6 |
| Why each benchmark class is `open` | `ReactionDispatchBenchmark` |
| Why the scenarios are in `src/main/`, and what the module takes from each dependency | the comments in `build.gradle.kts` |
| The two `--add-opens` of each fork | the `@Fork` of each benchmark class |
| The measurements and the profiles that shaped `ReflectiveFacadeBinder` and the dispatcher, with their dates | `optimization.md` |
| What each test class checks | its doc comment, in `src/test/kotlin/xdl/gradle/benchmark/` |
