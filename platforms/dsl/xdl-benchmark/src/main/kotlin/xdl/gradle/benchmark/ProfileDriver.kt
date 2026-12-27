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

import xdl.gradle.reaction.ReactionRegistry

/**
 * The program that dispatches the tree of [ReactionScenario] in a loop, so that a JFR recording profiles the dispatch.
 * After a warm-up, it dispatches for a number of seconds, and prints the number of dispatches.
 *
 * Its arguments are `[binder] [depth] [seconds] [reactions]`, by default `reflective 4 20 direct`. `binder` and
 * `reactions` take the values of [ReactionScenario.binder] and of [ReactionScenario.reactions]. In this example, the
 * recording takes the settings of `platforms/dsl/xdl-benchmark/highres.jfc`:
 *
 * ```shell
 * java -XX:StartFlightRecording=settings=highres.jfc,filename=drive.jfr,dumponexit=true \
 *      --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/java.util=ALL-UNNAMED \
 *      -cp gradle-xdl-benchmark-<version>-jmh.jar xdl.gradle.benchmark.ProfileDriver reflective 4 20 trait
 * ```
 *
 * Deliberate: it dispatches in its own JVM, and not as a benchmark of JMH. The recording that its command line starts
 * is then of the JVM that dispatches. Under JMH, a forked JVM dispatches, and the samples hold the frames of JMH too.
 */
object ProfileDriver {
    @JvmStatic
    fun main(args: Array<String>) {
        val binder = args.getOrNull(0) ?: "reflective"
        val depth = (args.getOrNull(1) ?: "4").toInt()
        val seconds = (args.getOrNull(2) ?: "20").toLong()
        val reactions = args.getOrNull(3) ?: "direct"

        val providers = ReactionScenario.providers()
        val definition = ReactionScenario.definition(depth)
        val registry = ReactionRegistry.scan(ReactionScenario.reactions(reactions))
        val dispatcher = ReactionScenario.dispatcher(registry, ReactionScenario.binder(binder, providers))

        // A warm-up for the just-in-time compiler, before the timed loop. Each dispatch of the warm-up reads `acc`, as
        // the timed loop does (see `BenchContext.acc`).
        repeat(100_000) { val c = BenchContext(); dispatcher.dispatch(c, definition); if (c.acc == Long.MIN_VALUE) error("unreachable") }

        val end = System.nanoTime() + seconds * 1_000_000_000L
        var sink = 0L
        var ops = 0L
        while (System.nanoTime() < end) {
            val c = BenchContext()
            dispatcher.dispatch(c, definition)
            sink += c.acc
            ops++
        }
        println("binder=$binder depth=$depth reactions=$reactions ops=$ops sink=$sink")
    }
}
