# Behavior-eval harness for the XDL skills

Runs each skill's `evals/evals.json` cases and grades the answers against their `expectations`.
It fixes two problems with the earlier ad-hoc runs:

1. **Isolation.** The old runs happened inside the repo, so the test agent could read the repo's
   `CLAUDE.md` (which gives away answers), and file-creating evals changed committed files under
   `evals/files/`. This harness runs every eval in a temporary directory outside the repo. The agent
   sees only the installed skill and the files the eval provides, and anything it writes stays in that
   directory.
2. **Grading.** The old runs were graded by hand and scored too high. Here a second, separate
   `claude -p` call grades each expectation and returns `{text, passed, evidence}`.

This is the full copy of the harness. XDL keeps a smaller copy in its `agents/skills/evals-harness/`,
which installs and runs `xdl-authoring` alone, with no tooling and no fixture. This copy installs the
three skills and runs the evals of the two Gradle skills.

## Usage

```bash
python3 run_evals.py --skill all --xdl-authoring <dir>                           # both Gradle skills
python3 run_evals.py --skill xdl-gradle-authoring --xdl-authoring <dir>          # one skill
python3 run_evals.py --skill xdl-gradle-plugin-authoring --eval-id 4 --xdl-authoring <dir>   # one eval
python3 run_evals.py --skill xdl-gradle-authoring --jobs 4 --keep --xdl-authoring <dir>      # keep the workspaces
EVAL_MODEL=claude-sonnet-5 python3 run_evals.py --skill all --xdl-authoring <dir>  # use a different model
```

`xdl-authoring` is the base skill, which the harness reads as an input directory: `--xdl-authoring`
names it, such as `tools/skills/xdl-authoring` of a distribution. The two Gradle skills are read
directly from `src/main/skills/` of the project.

Needs the `claude` CLI on PATH; no API key. Per-eval detail is written to
`$TMPDIR/xdl_evals_<skill>.json`.

The exit code reports harness errors only: non-zero if `claude` is not on PATH, or if no eval could
be graded at all (for example, the API throttled every call). It is exit 0 whatever the scores,
because the scores vary between runs. This lets a Gradle task run it without failing the build on a
low score.

### --nudge

`--nudge` tells the agent to read the skill's reference files before answering. Compare a normal run
with a `--nudge` run to find out why an eval failed:
- If `--nudge` fixes it, the fact is in the reference but the agent did not read it on its own. The
  fix is to move that fact into SKILL.md.
- If `--nudge` does not fix it, the reference is missing the fact, or the expectation is too strict.

### Running from Gradle

`:xdl-skills` has a manual task. It is **not** part of `check`, because it calls
`claude` and costs time and usage:

```bash
./gradlew :xdl-skills:skillEvals      # behavior + routing
./gradlew :xdl-skills:behaviorEvals
./gradlew :xdl-skills:routeEvals
```

The tasks pass `--xdl-authoring` with the base `xdl-authoring` skill assembled from the XDL archive
into the distribution's flat `tools/skills/`. `behaviorEvals` passes `XDL_DISTRO`, the distribution under
test, whose `tools/bin` holds the CLIs, so the tooling and fixture evals can run for real. `claude` and
`python3` must be on the Gradle daemon's PATH.

## What one run does

1. Make a temporary workspace outside the repo.
2. Copy all three skills into `<ws>/.claude/skills/`, but not their `evals/` folders, so the agent
   cannot see the expected answers. All three are copied because the Gradle skills rely on the base
   skill — that is the real installed set.
3. Copy the eval's `files` into the workspace (unless it uses a fixture — see below).
4. Run `claude -p` with the workspace as the working directory. The skill loads the way it would in a
   real session, and any files the agent writes stay in the workspace.
5. Grade the answer with a second `claude -p` call in an empty directory, so the grader sees only the
   answer text.
6. Delete the workspace (unless `--keep`).

## Evals that need the real tools

Some evals can only be answered by running the XDL tools, so the harness sets those up. Both kinds
need a distribution (`XDL_DISTRO`) whose `tools/bin` holds the programs. If it is missing, the eval
runs without them and is marked `unavailable`; it is not counted as a skill failure. The agent does
not get `XDL_DISTRO`, and is not told where the programs are: the skills teach it to ask the build's
Gradle (`./gradlew --quiet --print-tools-path`).

- **`"tooling": true`** — the eval builds its own project (for example, "set up a new plugin
  project"). The harness puts the distribution's `tools/bin` and `bin` on PATH and lets the agent
  run the real wrapper → sync → validate steps. The wrapper the agent writes runs the distribution
  that the downloads page names; while that one ships no XDL tools, the skills fall back to the
  programs on PATH.
- **`"fixture": "<name>"`** — the eval asks about an existing build (for example, "what does
  `greeting` resolve to?"). The harness builds the gallery `com.example.greeting` project, copies the
  scenario files from `fixtures/<name>/` over it, writes a `gradlew` that runs the distribution in
  place of a wrapper, runs the distribution's `xdl-gradle-sync`, then lets the agent answer by
  running the tools against that synced build. Nothing of the distribution is on the agent's PATH,
  so the agent finds the programs only through `./gradlew`, as in a user's build.

For standalone use, build a distribution once with `./gradlew :distributions-full:binInstallation`
and pass its directory in `XDL_DISTRO`. Run the harness with none of the programs on PATH: the
agents inherit it, and a program there would hide a skill that fails to teach the discovery. The
runner warns when one is.

The `xdl-lsp` server keeps running after a client call, by design. A tooling or fixture eval records
which server processes are running before it starts, and stops only the ones it started, so it leaves
nothing behind and does not stop an editor's server.

## Reading the numbers

This harness grades more strictly than the earlier by-hand pass: an independent grader over a normal
(not coached) interaction, so pass rates are lower. That gap is useful — it shows where a skill's
guidance does not come through in a normal answer. Fix the SKILL.md or reference, not the grader.

Two things it does not measure well:
- An eval that describes a build with no matching fixture is graded on reasoning only. There is no
  synced build to check against, so "run the tool and read the result" expectations can fail even when
  the answer is correct. The authoritative end-to-end check for the gallery is
  `:xdl-skills`'s `GalleryEndToEndSpec`.
- `files` are copied by base name into the workspace root, so an eval that needs a nested layout (like
  `app/build.gradle.xdl`) needs a fixture instead, which scaffolds a full build.
