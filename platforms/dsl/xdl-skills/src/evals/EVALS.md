# Evaluating the XDL skills with the Gradle skills

There are three ways to check the Gradle skills of `xdl-gradle-lang` in `src/main/skills/`, together
with the base skill `xdl-authoring` of the plugin `xdl-lang`, which they layer on. Two
run the `claude` CLI, so they cost time and usage and give slightly different results each run; you
run these by hand. The third is a plain consistency check that runs as part of `check`.

| Check | What it tests | Where | How it runs |
|---|---|---|---|
| **Routing** (`route_eval.py`) | which of the three skills the model picks for a request | `trigger-evals/` | `./gradlew :xdl-skills:routeEvals` (runs `claude`, manual) |
| **Behavior** (`run_evals.py`) | answer quality per Gradle skill, graded against `evals/evals.json` expectations | `evals-harness/` | `./gradlew :xdl-skills:behaviorEvals` (runs `claude`, manual) |
| **Trigger-eval drift** (`generate.py --check`) | the generated `trigger-eval.json` still match `routing-matrix.json` | `trigger-evals/` | part of `check`; no `claude` needed |

The two harnesses read the plugin `xdl-lang` as an input directory, which `--xdl-lang` names; the
Gradle tasks pass the plugin unpacked from the archive of XDL that the distribution ships in
`tools/skills/`. That archive holds no `evals/`, so the behavior harness runs the evals of the two
Gradle skills only. XDL keeps a smaller copy of the behavior harness in its repository, in
`agents/skills/evals-harness/`, which runs `xdl-authoring` alone, and the edit planner eval in
`agents/edit-planner-eval/`; its `agents/skills/EVALS.md` describes them.

## Running the LLM evals

```bash
# everything (behavior for the two Gradle skills + routing); the behavior evals run with the
# distribution under test, so the tooling/fixture evals run for real:
./gradlew :xdl-skills:skillEvals
```

`skillEvals` (and its `behaviorEvals` / `routeEvals` parts) is a **manual** lifecycle task,
deliberately **NOT a `check` dependency** — it makes many nested `claude` calls and the
scores vary between runs (neither measured in a recorded run). Exit is **non-zero on harness errors only** (claude not on PATH,
or nothing could be graded — e.g. sustained API throttling), never on eval scores, so it can't flake a
build. `claude` and `python3` must be on the Gradle daemon's PATH. Each harness also runs standalone
(`python3 run_evals.py --skill all --xdl-lang <dir>`, `python3 route_eval.py --xdl-lang <dir>`) — see the READMEs in each dir for flags,
the `--nudge` A/B, and the `tooling:`/`fixture:` eval mechanisms.

## What is and isn't auto-guarded

- **Guarded by `check`** (deterministic, in `:xdl-skills`): the gallery files and the
  fixture builds of the behavior evals (`GalleryValiditySpec`, `GalleryCodegenSpec`, and
  `GalleryEndToEndSpec`, an integration test on the distribution under test), the schema fences of the skills
  (`SkillSchemaFenceSpec`, which compares no declaration today) and trigger-eval generation
  (`checkTriggerEvals`).
- **NOT auto-guarded**: skill **answer quality** (behavior) and **routing** — those only run when you
  invoke `skillEvals`, because LLM-in-CI is expensive and non-deterministic. So a SKILL.md edit that
  worsens answers will pass `check`; run `skillEvals` after substantive skill changes.

## When editing

- Trigger queries live in `trigger-evals/routing-matrix.json` (the source of truth). Edit there and
  run `python3 trigger-evals/generate.py`; the three `trigger-eval.json` are generated (that of
  `xdl-authoring` is `trigger-evals/xdl-authoring.trigger-eval.json`) and `checkTriggerEvals` fails
  if they drift.
- Skill/behavior changes: measure, then change, then measure again. Run `run_evals.py` before and
  after any SKILL.md edit, and keep the change only if the score improves and nothing new breaks. Use
  the `--nudge` option to tell whether a failure is because the agent did not read the reference, or
  because the guidance is actually missing.
