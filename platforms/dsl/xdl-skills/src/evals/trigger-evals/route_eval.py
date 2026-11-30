#!/usr/bin/env python3
"""The routing eval of the three XDL skills, by a judge model over the queries of `routing-matrix.json`.

For each query, the judge reads the descriptions of the three skills at once, and picks the
skill that should handle the query, or `none`. Claude Code makes the same choice when the
three skills are installed. The script compares each pick with the query's `expected`, and
its confusion matrix shows the pairs of skills that the descriptions do not separate.

Deliberate: the script does not use `run_eval` of the skill-creator plugin, which models a
skill as a slash command and measures whether Claude invokes it. For these skills, Claude
handles the task itself and invokes no command. That measure then does not tell a good
description from a bad one (measurement not recorded).

The script runs the local `claude` CLI, which needs no API key. It asks the judge `RUNS`
times per query, and takes the most frequent pick. The plugin `xdl-lang`, which holds
`xdl-authoring`, is an input directory, which `--xdl-lang` names, such as the
`skills/xdl-lang` of the `tools/` of a distribution.

    python3 route_eval.py --xdl-lang <dir> [RUNS]   # default 3 runs/query
"""
import argparse, json, os, random, re, shutil, subprocess, sys, tempfile, time, concurrent.futures as cf
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
SKILLS_ROOT = HERE.parents[2] / "src/main/skills"
MATRIX = HERE / "routing-matrix.json"
OUT = Path(tempfile.gettempdir()) / "xdl_route_eval_results.json"
MODEL = os.environ.get("ROUTE_EVAL_MODEL", "claude-opus-4-8")
_ap = argparse.ArgumentParser(description="3-way routing eval of the XDL skills.")
_ap.add_argument("runs", nargs="?", type=int, default=3, metavar="RUNS", help="runs per query (default 3)")
_ap.add_argument("--xdl-lang", type=Path, required=True,
                 help="the directory of the plugin xdl-lang")
ARGS = _ap.parse_args()
RUNS = ARGS.runs
WORKERS = 4   # keep low to avoid API throttling
# claude -p surfaces Anthropic server-side throttling as an error string (often exit 0) — transient.
RATE_LIMIT_RE = re.compile(r"rate.?limit|temporarily limiting|overloaded|\b429\b|\b529\b", re.I)

SKILL_DIRS = {
    "xdl-authoring": ARGS.xdl_lang / "skills/xdl-authoring",
    "xdl-gradle-authoring": SKILLS_ROOT / "xdl-gradle-lang/skills/xdl-gradle-authoring",
    "xdl-gradle-plugin-authoring": SKILLS_ROOT / "xdl-gradle-lang/skills/xdl-gradle-plugin-authoring",
}
LABELS = list(SKILL_DIRS) + ["none"]
if not (SKILL_DIRS["xdl-authoring"] / "SKILL.md").is_file():
    sys.exit(f"route_eval: no skill xdl-authoring under {ARGS.xdl_lang} — name the plugin xdl-lang with "
             f"--xdl-lang <dir> (harness error)")


def description_of(skill_dir):
    fm = (skill_dir / "SKILL.md").read_text().split("---", 2)[1]
    m = re.search(r"(?ms)^description:\s*>-?\s*\n(.*?)(?=^\S|\Z)", fm)
    body = "\n".join(l.strip() for l in m.group(1).splitlines())
    return re.sub(r"\s+", " ", body).strip()


DESCS = {name: description_of(d) for name, d in SKILL_DIRS.items()}

PROMPT = """You are the skill router inside Claude Code. The user sent the request below. \
These are the ONLY skills installed; each has a description saying when to use it. Pick the single \
skill that should handle this request, or "none" if no skill fits and you would just handle it \
directly with ordinary tools.

Installed skills:

[xdl-authoring]
{d0}

[xdl-gradle-authoring]
{d1}

[xdl-gradle-plugin-authoring]
{d2}

User request:
\"\"\"{q}\"\"\"

Answer with ONLY one token on a single line, exactly one of:
xdl-authoring
xdl-gradle-authoring
xdl-gradle-plugin-authoring
none"""


def judge(query):
    prompt = PROMPT.format(d0=DESCS["xdl-authoring"], d1=DESCS["xdl-gradle-authoring"],
                           d2=DESCS["xdl-gradle-plugin-authoring"], q=query)
    env = {k: v for k, v in os.environ.items() if k != "CLAUDECODE"}
    delay = 5.0
    for attempt in range(7):
        try:
            p = subprocess.run(["claude", "-p", prompt, "--model", MODEL],
                               capture_output=True, text=True, timeout=120, env=env)
        except Exception as e:
            return ("error", type(e).__name__)
        out = p.stdout.strip()
        if RATE_LIMIT_RE.search(out) or (p.stderr and RATE_LIMIT_RE.search(p.stderr)):
            if attempt < 6:
                time.sleep(delay + random.uniform(0, delay / 2))   # backoff + jitter
                delay = min(delay * 2, 90)
                continue
            return ("ratelimited", out[:200])
        found = [lab for line in out.splitlines() for lab in LABELS if line.strip() == lab]
        if not found:
            found = [lab for lab in LABELS if re.search(rf"\b{re.escape(lab)}\b", out)]
        return (found[-1] if found else "unparsed", out[:200])


def main():
    # Harness-error preflight: the judge is the local `claude` CLI.
    if shutil.which("claude") is None:
        sys.exit("route_eval: `claude` CLI not on PATH — cannot run routing evals (harness error)")
    queries = json.loads(MATRIX.read_text())["queries"]
    jobs = [(i, r) for i in range(len(queries)) for r in range(RUNS)]
    votes = {i: [] for i in range(len(queries))}
    with cf.ThreadPoolExecutor(max_workers=WORKERS) as ex:
        futs = {ex.submit(judge, queries[i]["query"]): i for (i, _) in jobs}
        for fut in cf.as_completed(futs):
            votes[futs[fut]].append(fut.result()[0])

    rows, confusion, correct = [], Counter(), 0
    for i, q in enumerate(queries):
        tally = Counter(votes[i])
        pick, n = tally.most_common(1)[0]
        ok = pick == q["expected"]
        correct += ok
        confusion[(q["expected"], pick)] += 1
        rows.append({"id": q["id"], "expected": q["expected"], "picked": pick,
                     "agreement": f"{n}/{RUNS}", "votes": dict(tally), "ok": ok, "query": q["query"]})

    OUT.write_text(json.dumps({"model": MODEL, "runs_per_query": RUNS, "rows": rows}, indent=2, ensure_ascii=False))
    print(f"\nModel {MODEL} · {RUNS} runs/query · {len(queries)} queries")
    print(f"Routing accuracy: {correct}/{len(queries)} ({100*correct//len(queries)}%)\n")
    print("MISROUTES (expected -> picked):")
    misses = [r for r in rows if not r["ok"]]
    for r in misses:
        print(f"  {r['id']:>3}  {r['expected']:<28} -> {r['picked']:<28} [{r['agreement']}]  {r['query'][:70]}")
    if not misses:
        print("  (none)")
    short = {l: ("none" if l == "none" else l.replace("xdl-", "").replace("-authoring", "")) for l in LABELS}
    print("\nConfusion matrix (expected rows x picked cols):")
    print("    " + "  ".join(f"{short[l]:>9}" for l in LABELS) + "   | expected")
    for exp in LABELS:
        cells = [confusion.get((exp, pk), 0) for pk in LABELS]
        if sum(cells):
            print("    " + "  ".join(f"{c:>9}" for c in cells) + f"   | {short[exp]}")
    shaky = [r for r in rows if int(r["agreement"].split("/")[0]) < RUNS and RUNS > 1]
    if shaky:
        print("\nUnstable (<full agreement): " + ", ".join(f"{r['id']}({r['agreement']})" for r in shaky))
    print(f"\nPer-query JSON: {OUT}")

    # Harness-error exit ONLY (never on routing accuracy): if every judge call failed to produce a
    # usable label, the judge backend is broken (auth, model, parsing) — not a description result.
    if rows and all(r["picked"] in ("error", "unparsed", "ratelimited") for r in rows):
        sys.exit("route_eval: every judge call errored/rate-limited/unparsed — harness/auth failure, not a routing result")


if __name__ == "__main__":
    main()
