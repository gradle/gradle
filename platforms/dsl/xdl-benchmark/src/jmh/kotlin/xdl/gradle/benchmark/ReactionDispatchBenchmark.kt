/*
 * Copyright 2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package xdl.gradle.benchmark

import org.openjdk.jmh.annotations.Benchmark
import org.openjdk.jmh.annotations.BenchmarkMode
import org.openjdk.jmh.annotations.Fork
import org.openjdk.jmh.annotations.Level
import org.openjdk.jmh.annotations.Measurement
import org.openjdk.jmh.annotations.Mode
import org.openjdk.jmh.annotations.OutputTimeUnit
import org.openjdk.jmh.annotations.Param
import org.openjdk.jmh.annotations.Scope
import org.openjdk.jmh.annotations.Setup
import org.openjdk.jmh.annotations.State
import org.openjdk.jmh.annotations.Warmup
import org.openjdk.jmh.infra.Blackhole
import xdl.eval.EffectiveDefinition
import xdl.gradle.reaction.ReactionDispatcher
import xdl.gradle.reaction.ReactionRegistry
import java.util.concurrent.TimeUnit

/**
 * The benchmark of a dispatch ([ReactionDispatcher]) of the tree of [ReactionScenario]. Its parameters:
 *
 * - `binder`, the binder of [ReactionScenario.binder]: `reflective`, the `ReflectiveFacadeBinder` of a Gradle build,
 *   `direct` ([DirectFacadeBinder]) or `none` ([NullFacadeBinder]);
 * - `depth`, the depth of the tree, which has 12, 39 or 120 `Item` records;
 * - `reactions`, the reactions of [ReactionScenario.reactions], bound to the facade classes of the dispatch points
 *   (`direct`), to their trait facades (`trait`), or to both (`mixed`).
 *
 * Among the values of `binder`, `reflective` minus `direct` is the cost of reflection with warm caches, since `setUp`
 * builds one binder for each trial. `direct` minus `none` is the cost of the pass, with its projections and fires,
 * and of the matching of the reactions in the pre-pass. `none` is the cost of the pre-pass and of the coverage walk,
 * with no pass (see [NullFacadeBinder]).
 *
 * Among the values of `reactions`, `trait` minus `direct` compares a match through a supertype with a match at the
 * facade class. The pre-pass walks the same supertypes of each facade class of the tree under both
 * (`matchedReactionsFor` in `ReactionDispatcher.kt`). `mixed` minus `direct` is the cost of a second fire at each
 * dispatch point.
 *
 * The projections that the benchmark measures are those of the facades of `bench.reaction`, which project only their
 * node, unlike generated facades (see [bench.reaction.Item]).
 *
 * Its fork opens two of the packages that Gradle opens in the JVM of its daemon (`JpmsConfiguration`).
 *
 * Deliberate: the class is `open` in its source, and not opened by the kotlin-allopen plugin, which would add a plugin
 * to the build. JMH's bytecode generator rejects a final class.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(value = 1, jvmArgsAppend = ["--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.util=ALL-UNNAMED"])
open class ReactionDispatchBenchmark {

    @Param("reflective", "direct", "none")
    @JvmField
    var binder: String = ""

    @Param("2", "3", "4")
    @JvmField
    var depth: Int = 0

    @Param("direct", "trait", "mixed")
    @JvmField
    var reactions: String = ""

    private lateinit var dispatcher: ReactionDispatcher
    private lateinit var definition: EffectiveDefinition

    @Setup(Level.Trial)
    open fun setUp() {
        val providers = ReactionScenario.providers()
        definition = ReactionScenario.definition(depth)
        val registry = ReactionRegistry.scan(ReactionScenario.reactions(reactions))
        val facadeBinder = ReactionScenario.binder(binder, providers)
        dispatcher = ReactionScenario.dispatcher(registry, facadeBinder)
    }

    @Benchmark
    open fun dispatch(blackhole: Blackhole) {
        val ctx = BenchContext()
        dispatcher.dispatch(ctx, definition)
        blackhole.consume(ctx.acc)
    }
}
