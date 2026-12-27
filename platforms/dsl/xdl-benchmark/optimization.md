# Reaction-dispatch performance: JFR profile + optimization plan

Source: `:xdl-benchmark` (`ReactionDispatchBenchmark`, `ProfileDriver`, `highres.jfc`),
2026-06-09. Scenario: a balanced tree (recursive `Item` records, branching 3) rooted at a `Root`
root where the root **and every node** activate the `Audit` extension — one dispatch walk fires a
dispatch point at each node. Depth 4 = 122 dispatch points.

> **Scenario evolved (2026-06-23).** Records became reaction dispatch points, and the scenario gained
> an `Item` facade (`with Hooked`) so its record nodes actually fire — see
> [Round 3](#round-3--records-as-dispatch-points-2026-06-23). Depth 4 is now **242** dispatch points
> (122 activations + 120 `Item` records). Findings 1–2, the optimization plan, Results, and Round 2
> below predate that and measure the activations-only walk — kept as the historical record of the
> binder-optimization arc; the per-dispatch-point *cost* they characterize is unchanged (a record is
> the same facade-lookup + projection + fire as an activation).

## How it was measured

- **JMH** (`ReactionDispatchBenchmark`): `dispatch` over `@Param binder` {`reflective`, `direct`,
  `none`} × `@Param depth` {2,3,4 → 12/39/120 item nodes}. `reflective − direct` isolated reflection
  overhead; `direct − none` isolated facade projection + reaction; `none` was the bare tree walk.
- **JFR** (`ProfileDriver` + `highres.jfc`): the dispatch hot path looped tight (no JMH infra) under
  1 ms execution/native sampling. JFR clamps the period (~13 ms effective), but the **native:Java
  sample ratio** and the **14,757-sample direct profile** are robust signals. Reproduce:

  ```
  ./gradlew :xdl-benchmark:jmhJar
  java -XX:StartFlightRecording=settings=platforms/dsl/xdl-benchmark/highres.jfc,\
  filename=/tmp/drive.jfr,dumponexit=true \
       --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/java.util=ALL-UNNAMED \
       -cp "$(ls platforms/dsl/xdl-benchmark/build/libs/gradle-xdl-benchmark-*-jmh.jar)" \
       xdl.gradle.benchmark.ProfileDriver reflective 4 20
  jfr print --events jdk.NativeMethodSample,jdk.ExecutionSample /tmp/drive.jfr
  ```

## JMH headline (depth 3, 41 dispatch points)

| binder | µs/op | per dispatch point |
|---|---|---|
| `none` (walk only) | 1.59 ± 0.01 | ~39 ns |
| `direct` | 8.38 ± 0.08 | ~204 ns |
| `reflective` | 12.45 ± 0.36 | ~303 ns |

Linear in node count (12→39→120 scales proportionally; no quadratic). Reflective ≈ 1.5× direct.

## Finding 1 — the reflective binder is ~89% `Class.forName`

The reflective recording is **~93% native samples**; of those, **1849/1907 (97%) are
`java.lang.Class.forName0` ← `Class.forName` ← `ReflectiveFacadeBinder.facadeClassFor`**.

`Class.forName0` is a full native class lookup (security + classloader walk) run **per node, every
dispatch**, even for an already-loaded class — *not* the cheap hashtable hit one assumes. It is
**~89% of the entire reflective dispatch**. The direct binder had **44 native samples total** (vs
1907) — the native time vanishes without `Class.forName`, and it ran 775k ops/20s vs reflective's
509k (the 1.5×, confirmed independently). Secondary tell: `AccessibleObject.verifyAccess` shows the
cached `Method.invoke` still does a per-call access check.

## Finding 2 — the inherent (reflection-free) cost is *strings + maps*, not facades

Direct-binder self-time, 14,757 high-res samples:

| share | what | top methods (sample counts) |
|---|---|---|
| **~32%** | **`QName.toString()` string round-trip**, rebuilt *per fire* for the binder map key | `joinTo` 1962, `joinToString` 482, `String.length` 603, `StringLatin1.hashCode` 501, `putStringAt` 495, `Arrays.copyOf` 706 |
| **~22%** | **HashMap ops** — registry's per-fire context-map iteration + binder lookup | `HashIterator.nextNode` 1561 (*all* `ReactionRegistry.reactionsFor`), `HashMap.getNode` 1588 |
| ~16% | `fire()` orchestration | `ReactionDispatcher.fire` 2337 |
| ~12% | the tree walk | `walkChildren` 910, `walkValue` 725, `qnameOf` 150 |
| **~6%** | **facade projection** (`from` + field reads + Provider creation) | `Audit.from` 828, `project` 73 |

The surprise: **facade construction — the eager-extract + Provider-wrapping we sweated over for
config-cache — is only ~6%.** The real costs are string handling and map plumbing *around* dispatch.

## Optimization plan (prioritized; all in `xdl.gradle.reaction`, internals-free)

1. **Cache `QName → Class` in `ReflectiveFacadeBinder`.** Eliminates the per-node `Class.forName0` —
   **~89% of the reflective path** — dropping reflective ≈ direct. Trivial: a `ConcurrentHashMap`,
   same pattern as the existing `from`-handle cache. *Highest impact by far.* (Optionally
   `setAccessible(true)` on the cached `Method`, or a `MethodHandle`, to drop the per-invoke
   `verifyAccess`.)
2. **Stop rebuilding `QName.toString()` per fire** (~32% of even the *direct* path). Either cache
   `toString()` on `QName` (a lazy `val` in `:xdl-eval`, helps every caller) or key the
   binder/caches by the `QName` object so no string is built.
3. **Hoist context resolution out of `ReactionRegistry.reactionsFor`** (~11%). The context is fixed
   for a whole `dispatch()`, so resolve the `facade → reactions` sub-map once per dispatch instead of
   iterating `byContext` per fire.
4. **Leave the walk (~12%) and projection (~6%) alone** — inherent and cheap.

## Perspective

At ~300 ns/node even on the reflective path, dispatch is unlikely to be a real bottleneck against
parse + eval + actual build-configuration work. So #1 is the clear, cheap win (removes a
syscall-like native cost); #2/#3 are worth doing only if dispatch ever shows up hot in a whole-build
profile.

## Results (implemented 2026-06-09)

Items 1–3 are implemented, all in `xdl.gradle.reaction` (+ the benchmark's `DirectFacadeBinder`):

1. `ReflectiveFacadeBinder` caches `QName → Class` in a `ConcurrentHashMap` (hits *and* misses —
   misses recur on every dispatch of a non-facade-bearing decl; `Void.TYPE` stands in for null,
   which CHM can't hold), plus `setAccessible(true)` on the cached `from` Method
   (`trySetAccessible()` until the module compiled for JDK 8) to drop the per-invoke `verifyAccess`.
2. Resolved as the "key by the `QName` object" alternative: the binder's class cache keys on `QName`
   (cached murmur-finalized hash, value equality), and its `from` cache on the facade class, so no
   string is built per fire anywhere. The
   lazy-`toString`-on-`QName` option was rejected — it would add mutable lazy state to `:xdl-eval`,
   which the eval-hot-path invariant forbids (XDL's `CLAUDE.md`: no caches/memoization on the eval hot
   path). The benchmark's `DirectFacadeBinder` was re-keyed the same way so `direct` stays the pure
   no-reflection baseline.
3. `ReactionRegistry.reactionsFor(context, facadeType)` (per-fire scan of every context type) is
   replaced by `reactionsByFacadeFor(context)`: `ReactionDispatcher.dispatch` resolves the
   facade→reactions view once per dispatch (the prebuilt sub-map is returned uncopied when exactly one
   context type matches) and no fire scans the context types.

JMH after (same machine/day as the baselines above; depth 3, 41 dispatch points):

| binder | before µs/op | after µs/op | Δ |
|---|---|---|---|
| `none` (walk only) | 1.59 ± 0.01 | 1.64 ± 0.03 | ~flat (walk untouched) |
| `direct` | 8.38 ± 0.08 | 4.65 ± 0.13 | **−44%** |
| `reflective` | 12.45 ± 0.36 | 4.78 ± 0.15 | **−62%** |

Reflective ≈ direct (the reflection overhead is gone, as Finding 1 predicted; at depth 4 the
reflective binder's `ConcurrentHashMap` + accessible-`Method.invoke` path even edges out the
benchmark's precomputed-`mapOf` + lambda baseline: 15.03 vs 17.21 µs/op). ~117 ns per dispatch
point, down from ~303 ns. A confirming JFR re-profile of the reflective path (`ProfileDriver
reflective 4 15`) shows the `Class.forName0` native tower eliminated outright: **0** samples (was
1,849 — 97% of all native samples), 58 native samples total (was 1,907 over a 20 s run), and
driver throughput up 2.4× (25.5k → 61.5k ops/s).

A follow-up cleanup pass (dispatcher walk state moved into a per-dispatch `Walk` inner class;
empty-view fires skipped the binder) re-measured equivalent: repeated depth-3 runs of identical final
bits spanned 4.9–5.5 µs reflective / 1.74–1.80 µs `none` (±8% run-to-run machine variance, which
brackets the table above), with reflective ≈ direct holding in every run.

## Round 2 — trait-based dispatch (2026-06-11)

The dispatcher gained supertype-closure matching (a reaction bound to a trait facade fires for
every root/extension `with` that trait), memoized per walk per facade class. The benchmark
gained the `reactions` axis (`direct` / `trait` / `mixed`) to price it.

JMH, `binder=reflective` (run-to-run variance on this box ±10% — compare within a run, not across):

| depth | `direct` | `trait` | `mixed` (2 firings/point) |
|---|---|---|---|
| 3 | 4.11 ± 0.08 | 4.11 ± 0.03 | 4.64 ± 0.19 |
| 4 | 11.09 ± 0.25 | 10.76 ± 0.17 | 15.78 ± 0.55 |

**Trait matching is free**: `trait ≈ direct` at every depth — the per-walk closure memo means a
repeat fire walks no supertypes. `mixed`'s delta is the second reaction invocation itself (its JFR
profile is dominated by `Provider.get()`'s `EvaluationContext` bookkeeping — `HashMap.put` 20.5% +
fastutil `ReferenceArrayList.add` 12.5% — Gradle-internal, not dispatch).

High-res JFR (`ProfileDriver reflective 4 20 {direct,trait,mixed}`) top frames: binder
`ConcurrentHashMap.get` ~23%, reflective `Method.invoke` machinery ~14%, the walk ~25%,
`EffectiveValueNode.findField` linear scan 8–11%, per-fire scope snapshot ~6–8%.

Candidates tried and rejected (NO-GO, reverted):

1. **Per-walk `QName → FirePlan` memo** (fold the binder class lookup + closure memo into one map
   hit per fire): measured at-or-worse than the two-lookup form across two sessions
   (14.1 vs 12.3 µs depth-4 `direct` in back-to-back runs); inside machine variance at best, so the
   smaller diff wins.
2. **Lazy ancestor snapshot in `snapshotScope()`** (defer the deque copy to first navigation): measurably
   helps the no-navigation case but silently breaks a `ReactionScope` that escapes `on()` into a
   deferred Gradle callback — the deque mutates as the walk moves on, and §9.5's design pins the
   eager copy. Rejected on correctness, not cost.

Left on the table, documented: `LambdaMetafactory` for the `from` invoke (~14% ceiling; spinning
lambdas against facade classes from child classloaders is fragile, and reflective ≈ direct already);
a name→property map in `EffectiveValueNode.findField` (scale-dependent — small records dominate
real configs; the same shape as the evaluator's rejected Candidate A).

## Round 3 — records as dispatch points (2026-06-23)

Records became reaction dispatch points: a nested `Reaction<RecordFacade, C>` (and `Reaction<Trait, C>`
for any trait the record carries `with`) now fires at every record value, reached through the same
supertype-closure match as roots/extensions — the one asymmetry being coverage (#6: an unmatched
record is silent, not an unhandled-activation warning). The benchmark gained a hand-written `Item`
facade (`with Hooked`) + an `ItemReaction`, so its record nodes actually dispatch instead of resolving
to no facade. Each tree node is now **two** dispatch points — the `Item` record and its `Audit`
activation — so the dispatch-point count roughly doubled: **depth 3 = 80** (41 activations + 39
records), **depth 4 = 242** (122 + 120).

JMH, same box/run (`-p depth=3,4 -p binder=… -p reactions=…`, 3 warmup + 5 measure × 1 s; compare
within the run — ±~10% box variance):

| depth | binder | `direct` µs/op | `trait` µs/op | `mixed` µs/op | ns/point (`direct`) |
|---|---|---|---|---|---|
| 3 (80 pts) | `none` | 1.92 ± 0.03 | 1.94 ± 0.12 | 1.93 ± 0.03 | ~24 (walk only) |
| 3 | `direct` | 8.21 ± 0.26 | 8.38 ± 0.43 | 9.50 ± 0.16 | ~103 |
| 3 | `reflective` | 7.07 ± 0.29 | 7.03 ± 0.60 | 8.55 ± 0.27 | **~88** |
| 4 (242 pts) | `none` | 6.74 ± 0.28 | 6.78 ± 0.25 | 6.80 ± 0.42 | ~28 |
| 4 | `direct` | 24.14 ± 0.70 | 24.42 ± 0.78 | 27.76 ± 0.59 | ~100 |
| 4 | `reflective` | 21.39 ± 1.10 | 20.99 ± 0.47 | 24.31 ± 1.38 | **~88** |

Takeaways:

- **A record costs exactly what an activation does, and scaling stays linear.** Reflective is ~88 ns
  per dispatch point at *both* depths (7.07/80 = 21.39/242 = 88 ns); going depth 3→4 is 80→242 points
  (3.03×) and reflective `direct` is 7.07→21.39 µs (3.03×). No quadratic — the `Item` facade reads its
  scalar leaves and walks `children` through the definition (each child its own dispatch point) rather
  than deep-projecting, so projecting one record stays O(1). Doubling the dispatch points (records added)
  simply doubled the per-build dispatch work.
- **Trait matching is still free** with records in the mix: `trait ≈ direct` at every depth — the
  per-walk supertype-closure memo absorbs each record's `Item → Hooked` match — and `reflective ≈ direct`
  (edging it out at both depths), exactly as Rounds 1–2 left it.
- **`mixed`** adds the second fire per point (each `Item` also matches `Hooked`): ~+18 ns/point at
  depth 3, ~+12 ns at depth 4 — the reaction invocation itself, not dispatch plumbing.
- **The `none` bare walk** now also *probes* every record (`facadeClassOf → facadeClassFor`,
  resolving to null) on top of the navigation it already did, so the walk does ~`itemCount` extra
  null-binder lookups — still ~24–28 ns/point, negligible against projection.

Net: making records dispatch points doubled the per-build work (twice the dispatch points) at the same
~90 ns/point, and every binder/closure optimization from Rounds 1–2 carried over unchanged. Dispatch
stays far below parse + eval + build-configuration cost.
