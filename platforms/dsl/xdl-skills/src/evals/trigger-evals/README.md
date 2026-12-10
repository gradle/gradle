# Routing evals for the XDL skills

These check that a request goes to the right skill. The behavior evals
(`<skill>/evals/evals.json`) do not check this — they assume the right skill has already run.

The three skills overlap on purpose:
- `xdl-authoring` — the base `.xdls`/`.xdl` language.
- `xdl-gradle-authoring` — using Gradle XDL from a build.
- `xdl-gradle-plugin-authoring` — writing a Gradle XDL plugin.

Because they overlap, the main risk is a request reaching the wrong one. So most queries here are
near-misses: a query that belongs to one skill but reads like another.

The eval lives beside the Gradle skills because its near-misses are between all three; with
`xdl-authoring` alone it would test nothing. It reads the base `xdl-authoring` skill as an input
directory: `route_eval.py --xdl-authoring <dir>` names it, such as `tools/skills/xdl-authoring` of a
distribution. The two Gradle skills are read directly from `src/main/skills/` of the project.

## Files

- `routing-matrix.json` — the source of truth. Each query names one `expected` skill (or `none`) and
  a `negative_in` list: the skills whose set should include it as a "should not trigger" case. Edit
  queries here.
- `generate.py` — writes each skill's `trigger-eval.json` from the matrix. It reads nothing from
  the `xdl-authoring` skill.
  - `python3 generate.py` — regenerate the three files.
  - `python3 generate.py --check` — fail if a generated file no longer matches the matrix. This runs
    inside `./gradlew check` (task `checkTriggerEvals` of `:xdl-skills`).
- `<skill>/evals/trigger-eval.json` of each Gradle skill, and `xdl-authoring.trigger-eval.json` here
  for `xdl-authoring` — the generated per-skill sets (9–10 positive, 10 negative each), in the format
  the `skill-creator` plugin expects. The set of `xdl-authoring` is here because the generator cannot
  write into the `xdl-authoring` skill, an input. `route_eval.py` does not read these; it reads the
  matrix directly.
- `route_eval.py` — the routing harness (below).

## route_eval.py

This is how we measure routing. It shows a judge model all three real `description:` texts at once
and asks which skill should handle each query. It compares the answer to `expected` and prints a
table of expected vs. chosen.

```bash
python3 route_eval.py --xdl-authoring <dir> [RUNS]             # default 3 runs per query, majority vote
ROUTE_EVAL_MODEL=claude-sonnet-5 python3 route_eval.py --xdl-authoring <dir>   # use a different judge model
```

It reads the descriptions live from each `SKILL.md`. The workflow is: run it, edit a description, run
it again, and keep the edit only if routing improves and nothing new breaks. Compare the change in
score, not the absolute number — with 3 runs per query, one or two boundary queries change answer
between runs. Needs the `claude` CLI on PATH; no API key.

### Why not skill-creator's own loop

`skill-creator` has `run_eval`/`run_loop`, but they do not work well here. They install a skill as a
slash command and check whether the model calls it on its own. For these tasks the model usually
answers directly without calling the command, so almost nothing triggers and the score cannot tell a
good description from a bad one. `route_eval.py` avoids this by asking the model to *choose* a skill,
not to call one.

## What the queries test

The negative queries are the important ones. These pairs sit on the line between two skills:

| Query | belongs to | reads like |
|---|---|---|
| `g9` "add a `siteInfo { … }` block a plugin gave me" | consumer | producer (`p4` adds `siteInfo` in a plugin's schema) |
| `g7` "build can't resolve greetingApp" | consumer | producer (`p9` edits the plugin's schema) |
| `b9` "learning xdls, no gradle, write a schema" | base | producer (`p1` writes a plugin's schema) |
| `g1`/`g5`/`g10` — editing a `.gradle.xdl` | consumer | base (base owns the language, not its Gradle use) |
| `n1`/`n2`/`n3` — `.gradle.kts`, `libs.versions.toml`, a plain Kotlin plugin | none | Gradle work with no XDL |

`g10` ("colon or no colon in a `settings.gradle.xdl` plugin request") is a language question asked
inside a Gradle file. It is labeled `xdl-gradle-authoring` because that skill claims any
`*.gradle.xdl` file. Change the label if you disagree.

## Limits of this method

One judge picks among the three descriptions. A real session can differ: the model decides on its own
whether to use any skill, and a simple task it can do directly may trigger no skill at all. So read
the results as a guide to which descriptions are unclear, not as an exact prediction. A query marked
`none` that still gets picked is the low-cost mistake — in a real session the chosen skill would read
its own SKILL.md and step aside.
