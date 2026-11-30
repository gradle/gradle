#!/usr/bin/env python3
"""The generator of the `trigger-eval.json` of each skill from `routing-matrix.json`.

The matrix is the only file in which a query is written by hand, so that the three files
agree with it. It gives each query one `expected` skill, and in `negative_in` the skills for
which the query is a near-miss. Each file is a list of `{"query", "should_trigger"}`
objects, in the format of the trigger evals of the skill-creator plugin.

    python3 generate.py          # write the three trigger-eval.json files again
    python3 generate.py --check  # exit with 1 when a file differs from what the script writes
"""
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
PROJECT_DIR = HERE.parents[2]
SKILLS_ROOT = PROJECT_DIR / "src/main/skills"
MATRIX = HERE / "routing-matrix.json"

# The `trigger-eval.json` that the script writes for each skill, by the `name:` of the skill's `SKILL.md`.
#
# Deliberate: the file of `xdl-authoring` is beside this script, and not in the `evals/` of the skill. The plugin
# `xdl-lang`, which holds the skill, is an input of these evals, read from any directory that `--xdl-lang` of
# `route_eval.py` names.
TARGETS = {
    "xdl-authoring": HERE / "xdl-authoring.trigger-eval.json",
    "xdl-gradle-authoring":
        SKILLS_ROOT / "xdl-gradle-lang" / "skills" / "xdl-gradle-authoring" / "evals" / "trigger-eval.json",
    "xdl-gradle-plugin-authoring":
        SKILLS_ROOT / "xdl-gradle-lang" / "skills" / "xdl-gradle-plugin-authoring" / "evals" / "trigger-eval.json",
}


def build(matrix):
    skills = matrix["skills"]
    for q in matrix["queries"]:
        if q["expected"] != "none" and q["expected"] not in skills:
            raise SystemExit(f"query {q['id']}: unknown expected skill {q['expected']!r}")
        for s in q.get("negative_in", []):
            if s not in skills:
                raise SystemExit(f"query {q['id']}: unknown skill {s!r} in negative_in")
    out = {}
    for s in skills:
        # all positives (expected == s) first, in matrix order, then the negatives.
        pos = [q["query"] for q in matrix["queries"] if q["expected"] == s]
        neg = [q["query"] for q in matrix["queries"] if s in q.get("negative_in", [])]
        out[s] = ([{"query": q, "should_trigger": True} for q in pos]
                  + [{"query": q, "should_trigger": False} for q in neg])
    return out


def render(items):
    return json.dumps(items, indent=2, ensure_ascii=False) + "\n"


def main():
    check = "--check" in sys.argv
    matrix = json.loads(MATRIX.read_text())
    generated = build(matrix)
    stale = []
    for skill, items in generated.items():
        target = TARGETS[skill]
        text = render(items)
        pos = sum(1 for i in items if i["should_trigger"])
        neg = len(items) - pos
        if check:
            current = target.read_text() if target.exists() else ""
            if current != text:
                stale.append(target)
            print(f"{'STALE' if current != text else 'ok   '}  {skill}: {pos} positive / {neg} negative")
        else:
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(text)
            print(f"wrote {target.relative_to(PROJECT_DIR)}  ({pos} positive / {neg} negative)")
    if check and stale:
        print("\nout of date — run `python3 generate.py` and commit:", *[str(p) for p in stale], sep="\n  ")
        sys.exit(1)


if __name__ == "__main__":
    main()
