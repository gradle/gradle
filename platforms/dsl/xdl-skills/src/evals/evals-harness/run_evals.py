#!/usr/bin/env python3
"""The isolated, repeatable behavior-eval runner of the two Gradle XDL skills.

For each eval of a skill's `evals/evals.json`, `run_one` makes a workspace outside the
repository. It installs the three skills there without their `evals/`, which hold the
expected answers, and copies in the eval's `files`. It runs `claude -p` in the workspace, so
that Claude Code loads no `CLAUDE.md` of the repository, and a file that the agent writes by
a relative path stays in the workspace. A second `claude -p`, in an empty directory, grades
the answer against each of the eval's `expectations`, as `{text, passed, evidence}`.

The harness runs the local `claude` CLI, which needs no API key. An eval that carries
`tooling` or `fixture` runs with the programs of the distribution of `locate_distro`, which
`locate_tools` finds in its `tools` directory. Without them, the agent answers the eval with
no tooling, and the harness reports its tooling as "unavailable".

The base xdl-authoring skill is an input directory, which `--xdl-authoring` names, such as
the `skills/xdl-authoring` of the `tools/` of a distribution. The harness installs
`xdl-authoring` beside the two Gradle skills, and runs the evals of the Gradle skills only:
the evals of `xdl-authoring` are XDL's, and the skill as XDL publishes it holds none.

    python3 run_evals.py --skill xdl-gradle-authoring --xdl-authoring <dir>
    python3 run_evals.py --skill xdl-gradle-plugin-authoring --eval-id 4 --keep --xdl-authoring <dir>
    python3 run_evals.py --skill all --xdl-authoring <dir>
"""
import argparse, json, os, random, re, shlex, shutil, signal, subprocess, sys, tempfile, time, concurrent.futures as cf
from pathlib import Path

HERE = Path(__file__).resolve().parent
SKILLS_ROOT = HERE.parents[2] / "src/main/skills"
MODEL = os.environ.get("EVAL_MODEL", "claude-opus-4-8")


def skill_dirs(xdl_authoring):
    return {
        "xdl-authoring": xdl_authoring,
        "xdl-gradle-authoring": SKILLS_ROOT / "xdl-gradle-authoring",
        "xdl-gradle-plugin-authoring": SKILLS_ROOT / "xdl-gradle-plugin-authoring",
    }


# The skills whose evals the harness runs, which `--skill all` names.
EVAL_SKILLS = ["xdl-gradle-authoring", "xdl-gradle-plugin-authoring"]

SKILL_DIRS = {}


# claude -p surfaces Anthropic server-side throttling (429/overload — "not your usage limit") as an
# error STRING, often on exit 0, so it masquerades as an answer. It is transient infra, not a result.
RATE_LIMIT_RE = re.compile(r"rate.?limit|temporarily limiting|overloaded|\b429\b|\b529\b", re.I)


def _rate_limited(*texts):
    return any(t and RATE_LIMIT_RE.search(t) for t in texts)


NOT_GRADED = ("timeout", "error", "ratelimited")   # statuses excluded from scoring (transient infra)


def claude(prompt, cwd, timeout, skip_perms=False, extra_env=None, retries=6):
    cmd = ["claude", "-p", prompt, "--model", MODEL]
    if skip_perms:
        cmd.append("--dangerously-skip-permissions")
    # `XDL_DISTRO` names the distribution to the harness, and a user's environment has no such
    # variable, so the agent finds the programs only as the skills say.
    env = {k: v for k, v in os.environ.items() if k not in ("CLAUDECODE", "XDL_DISTRO")}
    # The harness installs the skills from the source tree, whose SKILL.md still carries the
    # `@SKILL_VERSION@` placeholder, so their version preflight would always see a mismatch. Skip it.
    env["XDL_SKILLS_SKIP_VERSION_CHECK"] = "1"
    if extra_env:
        extra_env = dict(extra_env)
        prepend = extra_env.pop("PATH_PREPEND", None)
        env.update(extra_env)
        if prepend:
            env["PATH"] = prepend + os.pathsep + env.get("PATH", "")
    delay = 5.0
    for attempt in range(retries + 1):
        try:
            p = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout, cwd=cwd, env=env)
        except subprocess.TimeoutExpired:
            return "__TIMEOUT__"
        except Exception as e:
            return f"__ERROR__ {type(e).__name__}: {e}"
        out = p.stdout.strip()
        if _rate_limited(out, p.stderr):
            if attempt < retries:
                time.sleep(delay + random.uniform(0, delay / 2))   # exponential backoff + jitter
                delay = min(delay * 2, 90)
                continue
            return "__RATELIMIT__"
        return out


# --- Tooling provisioning (auto, for evals tagged "tooling": true or "fixture") -----------------
# The programs are those of the `tools` directory of the distribution of `locate_distro`, which a
# build that runs that distribution finds with `./gradlew --quiet --print-tools-path`, as step 1 of
# each Gradle skill says. Without them, the eval runs with no tooling, and the report marks it
# "unavailable" beside its score.
_PROGRAMS = ["xdl-lsp-client", "xdl-lsp", "xdl-gradle-sync"]


def locate_tools(distro):
    """The `tools` directory of the distribution `distro` when its `bin` holds the three programs,
    or None."""
    tools = Path(distro) / "tools" if distro else None
    return tools if tools and all((tools / "bin" / p).is_file() for p in _PROGRAMS) else None


def locate_distro():
    """The xdl-integrated Gradle distribution from XDL_DISTRO, or None. No hard-coded fallbacks."""
    d = os.environ.get("XDL_DISTRO")
    return d if d and (Path(d) / "bin" / "gradle").exists() else None


def xdl_server_pids():
    """PIDs of running xdl-lsp socket servers. A warm server never self-exits, so a tooling eval
    diffs this before/after and kills only what it started — leaving any editor server untouched,
    and catching servers wherever the client bound them (the client binds under the XDG_RUNTIME_DIR
    we set, but keying cleanup on our socket dir alone would miss a server started elsewhere)."""
    out = subprocess.run(["pgrep", "-f", "xdl.lsp.MainKt"], capture_output=True, text=True).stdout
    return {int(x) for x in out.split()}


# Deliberately does NOT offer `--gradle-installation`, nor say where the programs are: the first
# steers a scaffolding eval away from the wrapper-pinning flow its expectations test, and the second
# from the discovery that the skills teach. State only that tooling is present and should be used
# for real; let the skill drive which flow to run.
TOOLING_NOTE = (
    "The XDL tools and a `gradle` are installed on this machine. Actually run the tooling as part "
    "of the task, as you would in a real session. "
)

# --- Fixture builds (for `"fixture": "<name>"` evals) -------------------------------------------
# An effective-value or catalog eval asks about one build, and its workspace is that build, synced.
# The harness copies the plugin `com.example.greeting` and its consumer scripts from the galleries of
# the Gradle skills, which the repository tests. It then overlays the scenario of the fixture, a
# variant of `app/build.gradle.xdl` under `fixtures/<name>/`, writes the `gradlew` of
# `write_gradlew`, and runs `xdl-gradle-sync`. Without a distribution that has the programs, it
# scaffolds no build, and marks the tooling of the eval unavailable.
FIXTURE_DIR = HERE / "fixtures"
_GALLERY_EX = SKILLS_ROOT
GALLERY = {   # the source of each workspace path, a path under `_GALLERY_EX`
    "settings.gradle.xdl": "xdl-gradle-authoring/reference/examples/settings.gradle.xdl",
    "app/build.gradle.xdl": "xdl-gradle-authoring/reference/examples/build.gradle.xdl",
    "greeter/build.gradle.xdl": "xdl-gradle-authoring/reference/examples/preset-build.gradle.xdl",
    "build-logic/settings.gradle.xdl": "xdl-gradle-plugin-authoring/reference/examples/settings.gradle.xdl",
    "build-logic/build.gradle.xdl": "xdl-gradle-plugin-authoring/reference/examples/build.gradle.xdl",
    "build-logic/src/main/xdl/demo-plugin.xdls": "xdl-gradle-plugin-authoring/reference/examples/demo-plugin.xdls",
    "build-logic/src/main/xdl/com.example.greeting.xdl": "xdl-gradle-plugin-authoring/reference/examples/com.example.greeting.xdl",
    "build-logic/src/main/java/com/example/greeting/GreetingReaction.java":
        "xdl-gradle-plugin-authoring/reference/examples/GreetingReaction.java",
}
FIXTURE_NOTE = (
    "This working directory is a complete Gradle XDL build applying com.example.greeting (from a "
    "build-logic included build) and has ALREADY been synced — it is exactly the build the question "
    "describes, and its Gradle is an xdl-integrated distribution. Treat this as a real consumer "
    "scenario: answer by RUNNING the tooling — `xdl-lsp-client effective|explain|catalog|list-scripts "
    "--root <this dir> <script>` — which is the authoritative source. Do NOT hand-read the plugin's "
    ".xdls to recompute the answer. "
)


def scaffold_fixture(ws, fixture, distro):
    for dst, src in GALLERY.items():
        d = ws / dst
        d.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(_GALLERY_EX / src, d)
    overlay = FIXTURE_DIR / fixture
    for f in overlay.rglob("*"):
        if f.is_file():
            d = ws / f.relative_to(overlay)
            d.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(f, d)
    write_gradlew(ws, distro)


def write_gradlew(ws, distro):
    """Writes `<ws>/gradlew`, which runs the `bin/gradle` of the distribution `distro`, so that the
    workspace answers `./gradlew --quiet --print-tools-path` as a build that runs the distribution
    does.

    Deliberate: a script, and not a wrapper. A wrapper takes a distribution archive and unpacks it
    into the Gradle user home, and the distribution under test is a directory."""
    gradlew = ws / "gradlew"
    gradlew.write_text("#!/bin/sh\n# Runs the Gradle distribution under test, in place of a wrapper.\n"
                       f'exec {shlex.quote(str(Path(distro) / "bin" / "gradle"))} "$@"\n')
    gradlew.chmod(0o755)


def sync_build(ws, tools, timeout=600):
    """Syncs the build `ws` as the skills say to, with the `xdl-gradle-sync` of `tools`, which runs
    the build with the installation that holds it."""
    env = {k: v for k, v in os.environ.items() if k != "CLAUDECODE"}
    try:
        p = subprocess.run([str(tools / "bin" / "xdl-gradle-sync"), "sync", str(ws)],
                           capture_output=True, text=True, timeout=timeout, cwd=ws, env=env)
        return p.returncode == 0, (p.stdout + p.stderr)[-400:]
    except Exception as e:
        return False, f"{type(e).__name__}: {e}"


def install_skills(ws):
    dst = ws / ".claude" / "skills"
    dst.mkdir(parents=True)
    for name, d in SKILL_DIRS.items():
        shutil.copytree(d, dst / name, ignore=shutil.ignore_patterns("evals"))


def seed_files(ws, ev, skill_dir):
    seeded = []
    for rel in ev.get("files", []):
        src = (skill_dir / rel)
        if src.exists():
            shutil.copy2(src, ws / src.name)
            seeded.append(src.name)
    return seeded


AGENT_PREAMBLE = (
    "You are in a fresh working directory for an XDL task. The XDL skills "
    "(xdl-authoring, xdl-gradle-authoring, xdl-gradle-plugin-authoring) are installed — "
    "use whichever fits. {files}Answer the request fully as you would for a real user.\n\n"
)

# Appended with --nudge: mirrors how the skills are *designed* to be used (SKILL.md routes
# to reference/*.md on demand). The A/B vs no-nudge separates "agent under-disclosed the
# reference" from "the guidance isn't there / the expectation is too granular".
NUDGE = ("Before answering, consult the relevant skill's SKILL.md and load the reference files "
         "under its reference/ that it points to for this topic; base your answer on them. ")

GRADER = """You are grading whether an assistant's answer satisfies a list of expectations for a task.

TASK GIVEN TO THE ASSISTANT:
{task}

THE ASSISTANT'S ANSWER:
\"\"\"{answer}\"\"\"

EXPECTATIONS (grade each independently):
{expectations}

For each expectation decide if the answer satisfies it. Be strict but fair: judge only what the
answer actually says, not what it could have meant. Output ONLY a JSON object, no prose:
{{"results": [{{"text": "<the expectation verbatim>", "passed": true|false, "evidence": "<short quote or paraphrase from the answer, or why it fails>"}}]}}"""


def grade(task, answer, expectations, grader_cwd):
    numbered = "\n".join(f"{i+1}. {e}" for i, e in enumerate(expectations))
    out = claude(GRADER.format(task=task, answer=answer, expectations=numbered),
                 cwd=grader_cwd, timeout=180)
    if out in ("__RATELIMIT__", "__TIMEOUT__") or out.startswith("__ERROR__"):
        return None, out            # grader itself failed on transient infra
    m = re.search(r"\{.*\}", out, re.S)
    if not m:
        return None, f"unparseable: {out[:200]}"
    try:
        return json.loads(m.group(0))["results"], None
    except Exception as e:
        return None, f"parse {type(e).__name__}: {out[:200]}"


def run_one(ev, skill_dir, grader_cwd, keep, agent_timeout, nudge=False):
    ws = Path(tempfile.mkdtemp(prefix=f"xdl-eval-{ev['id']}-"))
    socket_dir = None
    extra_env = None
    tooling = None          # None = not a tooling eval; "provisioned" | "unavailable" otherwise
    timeout = agent_timeout
    pre_pids = set()        # xdl-lsp servers alive before this eval — never kill these
    try:
        install_skills(ws)
        seeded = [] if ev.get("fixture") else seed_files(ws, ev, skill_dir)   # fixture scaffolds its own build
        files_note = (f"The working directory contains: {', '.join(seeded)}. " if seeded else "")
        prompt = AGENT_PREAMBLE.format(files=files_note) + (NUDGE if nudge else "")
        distro = locate_distro()
        tools = locate_tools(distro)
        # Auto-provision real tooling for a self-contained scaffolding eval, gated on availability.
        if ev.get("tooling"):
            if tools:
                socket_dir = Path(tempfile.mkdtemp(prefix=f"xdl-sock-{ev['id']}-"))
                # Deliberate: the programs are on `PATH` here, and not in a fixture eval. The agent
                # pins its wrapper to the distribution that the downloads page names, which the
                # harness does not choose; while that distribution ships no XDL tools, the skills fall
                # back to the programs on `PATH`. The `bin` of the distribution gives the `gradle`
                # that writes the first wrapper.
                extra_env = {"PATH_PREPEND": os.pathsep.join([str(tools / "bin"), str(Path(distro) / "bin")]),
                             "XDG_RUNTIME_DIR": str(socket_dir)}
                prompt += TOOLING_NOTE
                tooling, timeout = "provisioned", max(agent_timeout, 600)
                pre_pids = xdl_server_pids()
            else:
                tooling = "unavailable"   # no distribution with the programs; run plain, don't score as a skill fail
        # Scaffold + sync a matching build so an effective-value / catalog eval can answer for real.
        # The agent finds the programs only through the build's `./gradlew`, as a user does.
        elif ev.get("fixture"):
            if tools:
                socket_dir = Path(tempfile.mkdtemp(prefix=f"xdl-sock-{ev['id']}-"))
                extra_env = {"XDG_RUNTIME_DIR": str(socket_dir)}
                scaffold_fixture(ws, ev["fixture"], distro)
                ok, msg = sync_build(ws, tools)
                if not ok:   # sync is infra; a failed one is not a skill result
                    return {"id": ev["id"], "answer": "__ERROR__", "tooling": "fixture", "status": "error",
                            "total": len(ev["expectations"]), "results": None,
                            "grader_error": f"fixture sync failed: {msg}", "passed": 0,
                            "workspace": str(ws) if keep else None}
                prompt += FIXTURE_NOTE
                tooling, timeout = "fixture", max(agent_timeout, 600)
                pre_pids = xdl_server_pids()
            else:
                tooling = "unavailable"
        prompt += ev["prompt"]
        answer = claude(prompt, cwd=ws, timeout=timeout, skip_perms=True, extra_env=extra_env)
        total = len(ev["expectations"])
        base = {"id": ev["id"], "answer": answer, "tooling": tooling, "total": total,
                "workspace": str(ws) if keep else None}
        # Transient infra (timeout / rate-limit / subprocess error) is NOT a skill result — don't grade.
        bad = {"__TIMEOUT__": "timeout", "__RATELIMIT__": "ratelimited"}.get(answer) \
            or ("error" if answer.startswith("__ERROR__") else None)
        if bad:
            return {**base, "results": None, "grader_error": None, "passed": 0, "status": bad}
        results, gerr = grade(ev["prompt"], answer, ev["expectations"], grader_cwd)
        if results is None:   # grader failed (rate-limit / unparseable) — infra, not a 0-score result
            return {**base, "results": None, "grader_error": gerr, "passed": 0,
                    "status": "ratelimited" if gerr == "__RATELIMIT__" else "error"}
        passed = sum(1 for r in results if r.get("passed"))
        return {**base, "results": results, "grader_error": gerr, "passed": passed, "status": "graded"}
    finally:
        if tooling in ("provisioned", "fixture"):
            for pid in xdl_server_pids() - pre_pids:   # kill only servers THIS eval started
                try:
                    os.kill(pid, signal.SIGTERM)
                except Exception:
                    pass
        if socket_dir:
            shutil.rmtree(socket_dir, ignore_errors=True)
        if not keep:
            shutil.rmtree(ws, ignore_errors=True)


def run_skill(skill, args, grader_cwd):
    skill_dir = SKILL_DIRS[skill]
    evals = json.loads((skill_dir / "evals" / "evals.json").read_text())["evals"]
    if args.eval_id is not None:
        evals = [e for e in evals if e["id"] == args.eval_id]
        if not evals:
            print(f"\nSkill {skill}: no eval id {args.eval_id}")
            return {"evals": 0, "graded": 0, "bad": 0}

    out_rows = []
    with cf.ThreadPoolExecutor(max_workers=args.jobs) as ex:
        futs = {ex.submit(run_one, ev, skill_dir, grader_cwd, args.keep, args.agent_timeout, args.nudge): ev
                for ev in evals}
        for fut in cf.as_completed(futs):
            out_rows.append(fut.result())

    out_rows.sort(key=lambda r: r["id"])
    graded = [r for r in out_rows if r.get("status") == "graded"]
    bad = [r for r in out_rows if r.get("status") in NOT_GRADED]
    tot_p = sum(r["passed"] for r in graded)
    tot_t = sum(r["total"] for r in graded)
    print(f"\nSkill {skill} · model {MODEL} · {len(out_rows)} evals\n")
    for r in out_rows:
        if r.get("status") in NOT_GRADED:
            print(f"  ! eval {r['id']:>2}: {r['status'].upper()} (not graded)")
            continue
        mark = "✓" if r["passed"] == r["total"] else ("~" if r["passed"] else "✗")
        tool = f"  [tooling: {r['tooling']}]" if r.get("tooling") else ""
        print(f"  {mark} eval {r['id']:>2}: {r['passed']}/{r['total']} expectations{tool}")
        if r["grader_error"]:
            print(f"        grader_error: {r['grader_error']}")
        for res in (r["results"] or []):
            if not res.get("passed"):
                print(f"        FAIL: {res.get('text','')[:90]}")
                print(f"              → {res.get('evidence','')[:120]}")
        if r["workspace"]:
            print(f"        workspace: {r['workspace']}")
    out = Path(tempfile.gettempdir()) / f"xdl_evals_{skill}.json"
    out.write_text(json.dumps(out_rows, indent=2, ensure_ascii=False))
    fully = sum(1 for r in graded if r["passed"] == r["total"])
    extra = f" · {len(bad)} not graded (timeout/error)" if bad else ""
    print(f"\n  {fully}/{len(graded)} graded evals fully passed · {tot_p}/{tot_t} expectations{extra} · detail: {out}")
    return {"evals": len(out_rows), "graded": len(graded), "bad": len(bad)}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--skill", required=True, choices=EVAL_SKILLS + ["all"])
    ap.add_argument("--eval-id", type=int, default=None, help="run a single eval by id (single --skill only)")
    ap.add_argument("--jobs", type=int, default=2, help="parallel evals (keep low to avoid API throttling)")
    ap.add_argument("--agent-timeout", type=int, default=300)
    ap.add_argument("--keep", action="store_true", help="keep workspaces for inspection")
    ap.add_argument("--nudge", action="store_true",
                    help="tell the agent to consult SKILL.md + load its references first")
    ap.add_argument("--xdl-authoring", type=Path, required=True,
                    help="the directory of the base xdl-authoring skill")
    args = ap.parse_args()

    SKILL_DIRS.update(skill_dirs(args.xdl_authoring))
    if not (SKILL_DIRS["xdl-authoring"] / "SKILL.md").is_file():
        sys.exit(f"run_evals: no skill xdl-authoring under {args.xdl_authoring} — name the base xdl-authoring skill "
                 f"with --xdl-authoring <dir> (harness error)")

    # Harness-error preflight: the whole harness drives the `claude` CLI.
    if shutil.which("claude") is None:
        sys.exit("run_evals: `claude` CLI not on PATH — cannot run behavior evals (harness error)")
    on_path = [p for p in _PROGRAMS if shutil.which(p)]
    if on_path:
        print(f"run_evals: warning: {', '.join(on_path)} on PATH — the agents inherit it, so a fixture eval "
              f"cannot tell whether a skill taught finding the build's own tools")

    skills = EVAL_SKILLS if args.skill == "all" else [args.skill]
    if args.eval_id is not None and len(skills) > 1:
        sys.exit("run_evals: --eval-id requires a single --skill (not 'all')")

    grader_cwd = tempfile.mkdtemp(prefix="xdl-grader-")  # bare dir: grader sees only the answer text
    totals = {"evals": 0, "graded": 0, "bad": 0}
    try:
        for s in skills:
            c = run_skill(s, args, grader_cwd)
            for k in totals:
                totals[k] += c[k]
    finally:
        shutil.rmtree(grader_cwd, ignore_errors=True)

    # Exit non-zero on HARNESS errors only, never on eval scores: if nothing graded despite having
    # evals, something is systemically wrong (auth, broken skill install, every run timing out).
    if totals["evals"] > 0 and totals["graded"] == 0:
        sys.exit(f"run_evals: 0/{totals['evals']} evals graded — harness/auth failure, not a skill result")
    tail = f" · {totals['bad']} not graded" if totals["bad"] else ""
    print(f"\n== {totals['graded']}/{totals['evals']} evals graded across {len(skills)} skill(s){tail} ==")


if __name__ == "__main__":
    main()
