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
 * The benchmark of a dispatch of the tree of [PluginPassScenario], whose reactions come from several plugins. Its
 * parameters:
 *
 * - `pluginCount`, the number of plugins of the ladder ([PluginPassScenario.ladder]);
 * - `distribution`, the sparse or the dense ladder;
 * - `binder`, `direct` ([DirectFacadeBinder]) or `none` ([NullFacadeBinder]).
 *
 * Under `direct`, the work of a dispatch grows linearly with `pluginCount`, since each plugin adds a pass
 * ([ReactionDispatcher]). `sparse` under `direct`, minus `none`, is the cost of one pass of the root for each plugin,
 * with its fire. `dense` minus `sparse`, under `direct`, is the cost of the walk below the root and of the fires
 * there, in each pass. Each of the two differences also holds a part of the pre-pass, the matching of the reactions,
 * which grows with `pluginCount`.
 *
 * Under `none`, no plugin takes a pass (see [NullFacadeBinder]), and the dispatch of either ladder is the pre-pass and
 * the coverage walk.
 *
 * The projections that the benchmark measures are those of the facades of `bench.reaction`, which project only their
 * node (see [bench.reaction.Item]).
 *
 * Its fork opens two of the packages that Gradle opens in the JVM of its daemon (`JpmsConfiguration`). See
 * [ReactionDispatchBenchmark] for why the class is `open`.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(value = 1, jvmArgsAppend = ["--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.util=ALL-UNNAMED"])
open class PluginPassBenchmark {

    @Param("1", "4", "8", "16", "32", "48")
    @JvmField
    var pluginCount: Int = 0

    @Param("sparse", "dense")
    @JvmField
    var distribution: String = ""

    @Param("direct", "none")
    @JvmField
    var binder: String = ""

    private lateinit var dispatcher: ReactionDispatcher
    private lateinit var definition: EffectiveDefinition

    @Setup(Level.Trial)
    open fun setUp() {
        val providers = ReactionScenario.providers()
        definition = PluginPassScenario.definition()
        val registry = ReactionRegistry.scan(*PluginPassScenario.ladder(distribution, pluginCount))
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
