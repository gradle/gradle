# Version-specific XDL skills

## Problem

The XDL agent skills give guidance that is specific to one version of Gradle. A skill installed
for Gradle 9.9.0 describes the schemas, syntax and tooling of 9.9.0. When a project upgrades its
wrapper to, say, 10.0.0, the installed skill does not change with it: the agent keeps reading
9.9.0 guidance while the build now runs 10.0.0. The result is silent, incorrect advice — the skill
and the build have drifted apart, and nothing tells the user.

This document specifies a mechanism that (a) ties each installed skill to the Gradle version it
came from, (b) provides a command that (re)installs the skills that match a given Gradle
distribution, and (c) makes each skill detect, at load time, that it no longer matches the build's
wrapper and offer to realign itself.

The design goal is a single source of truth: **the skills a project uses are a function of the
Gradle version its wrapper runs.** Upgrading the wrapper is the trigger; the skill notices, and one
command brings the skills back in line.

## Model

Skills are shipped as **raw skill directories** inside the Gradle distribution, under the
distribution's tools directory (`tools/skills`). Each skill is a self-contained unit — a directory
with a `SKILL.md` and its reference files. The two **Gradle** skills additionally carry a **version
stamp** equal to the base Gradle version of the distribution that ships them; the base
`xdl-authoring` skill is the version-agnostic XDL language and is **not** stamped.

A new subcommand, `xdl-gradle-sync skills`, installs those raw skill directories into a project:

- it copies them into the project's `.agents/skills/`, and
- it creates, for each skill, a relative symbolic link from `.claude/skills/` into `.agents/skills/`
  so that a Claude-based harness discovers them.

Because `xdl-gradle-sync` ships inside the distribution, the skills it installs are, by default, the
ones that match that distribution — i.e. the project's wrapper. The skills therefore track the
wrapper version by construction.

At load time, each installed **Gradle** skill runs a **preflight version check**: it compares its
own stamp to the version the build's wrapper reports. On any difference it offers to resync. On
acceptance it runs `xdl-gradle-sync skills` against the wrapper distribution and asks the user to
reload. (The base `xdl-authoring` skill, having no stamp, runs no such check.)

```
  Wrapper distribution:  <install>/tools/skills/
    xdl-authoring/                  (base; NOT version-stamped)
    xdl-gradle-authoring/           (version-stamped)
    xdl-gradle-plugin-authoring/    (version-stamped)
                 |
                 |  xdl-gradle-sync skills <project-dir>   (copies ALL skills)
                 v
  <project-dir>/
    .agents/skills/<name>/          <- copied verbatim
    .claude/skills/<name>  ------->  ../../.agents/skills/<name>   (relative symlink)
                                          |
                                          |  harness loads a Gradle skill
                                          v
                              preflight: stamp vs `./gradlew --version`
                                  |                          |
                         equal -> proceed          differ -> offer resync
                                                             |
                                                   accept -> re-run
                                                   `xdl-gradle-sync skills`,
                                                   then STOP & reload --+
                                                                        |
            (loops back to the command at the top) <-------------------+
```

## Distribution layout

The distribution ships each skill as a flat, raw skill directory under `tools/skills`:

```
<install>/tools/skills/
  xdl-authoring/                 SKILL.md + reference files
  xdl-gradle-authoring/          SKILL.md + reference files
  xdl-gradle-plugin-authoring/   SKILL.md + reference files
```

Each `<name>/` is a complete skill: a `SKILL.md` with frontmatter and body, plus whatever reference
material that skill loads on demand. There is no packaging, grouping, or index layer around them —
`tools/skills` holds one directory per skill and nothing else that the installer treats as a skill.

Each Gradle skill's `SKILL.md` carries a **version stamp** (see [Version stamping](#version-stamping))
equal to the base version of the distribution; the base `xdl-authoring` skill is not stamped.

The tools directory is discoverable from a build without running it: `./gradlew --print-tools-path`
prints the absolute path of `<install>/tools` on one line and exits. `tools/skills` is that path
plus `/skills`; `tools/bin/xdl-gradle-sync` is the installer program.

## The `xdl-gradle-sync skills` command

### Synopsis

```
xdl-gradle-sync skills <project-dir> [--gradle-installation <dir>]
```

- `<project-dir>` — the directory that receives the skills. The command creates and manages
  `<project-dir>/.agents/skills/` and `<project-dir>/.claude/skills/` under it. Required. The path
  is taken **literally**: skills land under exactly this directory. It is the user's responsibility
  to pass the directory their harness reads for skills — normally the build (repository) root, not a
  subproject. The command does not search upward for a build root.
- `--gradle-installation <dir>` — the distribution whose `tools/skills` is the **source**. When
  omitted, the source is the installation the running `xdl-gradle-sync` program itself ships in
  (the same default `sync` uses). Outside an installation, omitting it is a usage error.

The signature mirrors `sync`: a positional project directory plus the optional
`--gradle-installation` override. A skill invoking the installer always runs the wrapper's own
`tools/bin/xdl-gradle-sync`, so the default source is the wrapper distribution — the whole point.

### What it installs

The command installs **every** skill directory present in the source `tools/skills`. There is no
selection flag; a project gets exactly the set the distribution ships (today: `xdl-authoring`,
`xdl-gradle-authoring`, `xdl-gradle-plugin-authoring`). Whatever the distribution provides is what
the project receives.

### Algorithm

The command is **deterministic and idempotent by rewrite**: every run removes the skills it manages
and reinstalls them fresh, regardless of whether they appear already current. This self-heals a
partially-broken install and keeps the logic free of version comparisons. (The preflight only
invokes the command on a detected mismatch, so a no-change run is rare in practice.)

Let `S` be the set of skill directory names present in the source `tools/skills`.

1. **Validate the source.** If the source has no `skills` directory, or it is empty (no skill
   directories) — an older or non-XDL distribution — **fail with exit 1** and a clear message, e.g.
   `this Gradle installation ships no XDL skills (<path>/skills)`. Make **no** changes to the
   project: an empty or missing source must never be read as "remove everything."

   Also **reject an overlapping source**: if the source `tools/skills` resolves to the same real
   path as `<project-dir>/.agents/skills`, or either path contains the other, **fail with exit 1**
   before removing anything — a delete-then-copy from the same location would destroy the source.
   This cannot arise when the source is a genuine Gradle installation (its `tools/skills` lives
   inside the distribution, not the project), but the guard turns a silent, destructive case into an
   explicit error.

2. **Remove the managed skills.** For each name in `S`:
   - delete `<project-dir>/.agents/skills/<name>/` if it exists;
   - delete `<project-dir>/.claude/skills/<name>` if it exists.

   Removal is **scoped to the names the source ships**. Any other directory or link the user keeps
   in `.agents/skills` or `.claude/skills` is left untouched.

3. **Copy.** Create `<project-dir>/.agents/skills/` if absent and copy each source skill directory
   into it verbatim.

4. **Link.** Create `<project-dir>/.claude/skills/` if absent and, for each name in `S`, create a
   **relative** symbolic link at `<project-dir>/.claude/skills/<name>`. The target is **computed as
   the relative path from the link's own parent directory to `<project-dir>/.agents/skills/<name>`**
   — it is derived, not a fixed string. For the standard layout, where both trees are siblings
   directly under `<project-dir>`, that target is `../../.agents/skills/<name>`; deriving it means a
   harness that nests `.claude/skills` differently still gets a correct link. The link **replaces
   whatever currently occupies that name** — a stale link, a foreign link pointing elsewhere, a real
   directory, or a regular file. See [Symlinks](#symlinks) for the cross-platform fallback and the
   destructive-replacement warning.

5. **Report.** Print the one-line summary (below) to stdout and exit 0.

Steps 2–4 proceed per skill; a failure on one skill is reported but does not abort the rest. If any
skill failed to install or link, the command exits 1 after attempting them all. A partial failure
leaves a mixed on-disk state, which is **self-healing**: the next preflight detects the version
mismatch (or the user re-runs the command) and the idempotent rewrite restores a consistent install.

### Symlinks

Links are always **relative** — the target is derived from the link's own parent directory (see
[Algorithm](#algorithm) step 4), e.g. `../../.agents/skills/<name>` for the standard sibling layout
— so the project tree is relocatable and the links read cleanly in diffs.

A link is created by **replacing** whatever sits at `.claude/skills/<name>`, with no exception for
real directories or user-created links. Because this can delete content the user placed there, the
command's `help` text and its runtime messages must state plainly that **running `skills` removes
the existing skill directories and links at the managed names** under `.claude/skills` (and
`.agents/skills`). The warning is part of the contract, not an afterthought.

On a platform or filesystem that does not support symbolic links (e.g. Windows without the
privilege), link creation fails. In that case the command does **not** error out: it installs the
skills into `.agents/skills` as normal, **warns and skips the links**, and instructs the user to
copy or move the skill directories into `.claude/skills` themselves if they want to use the skills
with a Claude-based harness. This fallback is a **one-shot the user must complete by hand**: a later
preflight compares versions, not link health, so it will not re-prompt merely because the links are
still missing.

### Output and exit codes

- **stdout, on success:** a single line naming the target version and the counts, e.g.
  `installed 3 skills for Gradle 9.10.0 into .agents/skills (3 linked in .claude/skills, 0 removed)`.
  `removed` counts the managed skill names that already existed and were deleted in step 2 before
  reinstalling — `0` on a first install, and equal to the install count on a steady-state resync
  (the rewrite removes each managed skill before copying it back). When links were skipped
  (unsupported platform), the line says so instead of reporting links.
- **stderr:** warnings (skipped links, replaced user content) and failure messages, one per line,
  in the program's existing `xdl-gradle-sync: <message>` form.
- **Exit codes**, consistent with the other verbs: `0` success · `1` failure (empty/absent source,
  or one or more skills failed to install) · `2` usage error (missing `<project-dir>`;
  `--gradle-installation` absent and no shipping installation).

## Version stamping

Each **Gradle** skill's `SKILL.md` records, **in its body**, the Gradle version it targets, on a
dedicated line the preflight reads. The committed source carries a placeholder token (e.g.
`@SKILL_VERSION@`); the build replaces it, when it assembles `tools/skills`, with the **base**
Gradle version.

- The base version is the three-component form from `version.txt` (e.g. `9.10.0`) with any
  `-<timestamp>` / `-rc-N` / `-milestone-N` qualifier stripped. Snapshot, RC and final of the same
  base are considered equal, so dev and CI builds do not raise spurious prompts.
- The stamp lives in the body (prose), not in frontmatter: it must survive on any harness that loads
  `SKILL.md`, and the model reads it directly as part of the preflight. No sidecar file is needed.
- **Only the two Gradle skills** (`xdl-gradle-authoring`, `xdl-gradle-plugin-authoring`) are stamped.
  The base `xdl-authoring` skill is the version-agnostic XDL language — it is **not** tied to a
  Gradle version, carries no stamp, and runs no preflight. It is still reinstalled by every resync
  (the command installs all skills), so it stays fresh without ever triggering a resync on its own.

## Skill preflight version check

Every installed **Gradle** skill begins its workflow with the same preflight (the base
`xdl-authoring` skill has none). It is a **hard gate**: it runs **first**, every time the skill
loads, before any other precondition the skill checks (including requiring the base skill) and
before **any** Gradle command or build action the task would run. Until the gate has run and any
mismatch has been reconciled with the user, no other guidance in the skill is followed.

**Nothing else substitutes for the gate, and the agent does not skip it.** In particular
`./gradlew --print-tools-path` and a `sync` are *not* version checks — the only Gradle command the
gate itself runs is `./gradlew --version`. The gate is not optional, not deferrable, and its result
is not assumed. The sole bypass is non-interactive automation: CI and the eval harness set
`XDL_SKILLS_SKIP_VERSION_CHECK` in the environment (the source skills they install carry the
unstamped `@SKILL_VERSION@` placeholder, which has no concrete version to compare). It is an
automation switch only — the agent never sets it and never reads it as license to skip the gate in
interactive use.

### Steps

1. **Read the build's Gradle version — the first Gradle the agent runs.** If the build root has
   **no wrapper** (no `./gradlew`), there is no intended version to check against: the gate finds no
   target and passes, so proceed (e.g. scaffolding a new build). Otherwise run the build's own
   `./gradlew --version` — **before any tools-path lookup, sync, or build** — parse the
   `Gradle X.Y.Z` line, and strip any qualifier to the three-component base.

2. **Compare** the wrapper base to the skill's stamped base.

   - **Equal** → the gate passes; proceed with the task.
   - **Any difference** (wrapper newer *or* older than the stamp) → **stop; do not proceed and do not
     run anything else first.** The skill and the build have drifted. Tell the user the installed
     skill targets `<stamp>` but the wrapper is `<wrapper>`, and get their decision (below) before
     doing anything else.
   - **Wrapper present but version undeterminable** (`./gradlew --version` fails or cannot be
     parsed) → the version is not verified, so do **not** silently continue: tell the user it could
     not be verified and ask whether to proceed.

### On the mismatch

- **Resync** → the skill resolves the wrapper's tools path via `./gradlew --print-tools-path` (now
  allowed, because it is the reconciliation the user chose — not task work), runs
  `"<tools>/bin/xdl-gradle-sync" skills <project-dir>` (letting `--gradle-installation` default to
  the wrapper the program ships in), then **stops** and tells the user to **restart or reload** —
  as appropriate for their harness — so the freshly installed skill files load. The currently
  loaded skill cannot hot-reload mid-session, so continuing would still act on the stale guidance.
  If `--print-tools-path` or the installer itself fails (a distribution without the XDL tools, or a
  non-zero exit — this `gradlew` invocation can fail even though the step‑1 `--version` succeeded),
  the skill **reports the failure and prints the exact command for the user to run by hand** rather
  than proceeding silently. It still stops; it does not continue on stale guidance.
- **Proceed anyway** → only when the user explicitly chooses to; then proceed with the task, but
  state **explicitly** that the guidance may not match the build's Gradle version.

A **pre-stated follow-up is not** a "proceed anyway" choice. The user naming a target Gradle version,
or asking up front for commands that use it (e.g. "upgrade the wrapper to `<V>`, then …"), is the
*task* — not consent to run on a mismatched skill. When the check (or the re-gate below) finds a
mismatch, the agent still stops and asks the user to choose resync or proceed, and does not run the
requested follow-up commands until they choose.

Because the resync reinstalls the **entire** skill set (including the unstamped `xdl-authoring`), a
single acceptance realigns everything at once; after the reload, every stamped skill's preflight
sees an equal version and stays silent.

### Re-gate after a wrapper change

The gate is not only a load-time check: the installed skills can also go stale **during** a session,
because the agent itself can change the build's Gradle version — running `gradle wrapper
--gradle-version <V>`, editing `gradle-wrapper.properties` or the distribution URL, or scaffolding a
new build pinned to a version other than the skill's stamp. The load-time preflight ran against the
*old* version and cannot catch this. So the skills instruct the agent to treat a wrapper version
change like a fresh mismatch: re-run the check against the new version and reconcile it (resync +
reload) before continuing to rely on the skill, rather than trusting the load-time result for the
rest of the session.

Each Gradle skill's preflight is **independent**, so when both Gradle skills load in one session
they may each raise the offer. This is harmless: the first acceptance resyncs the whole set and
stops for a reload, so no other prompt in that session matters (the already-loaded skills keep their
old stamps on disk until the reload, which is exactly why the session must stop). If the user
chooses to proceed anyway, each loaded Gradle skill may surface its caveat once.

## First install (bootstrap)

The preflight keeps an already-installed skill current, but it cannot install the first one — there
is nothing loaded to run it. The initial install is therefore a **documented manual step**: a user
runs `xdl-gradle-sync skills <project-dir>` once (the program is at `<tools>/bin/xdl-gradle-sync`,
found via `./gradlew --print-tools-path`). This is documented in the XDL docs, and the `skills` verb
appears in `xdl-gradle-sync help`. No automatic first-time injection is specified.

## Git tracking

Whether a project commits its synced `.agents/skills` directories and `.claude/skills` links, or
ignores them, is **left to the project**. The spec documents the trade-off rather than mandating a
choice:

- **Ignore them** (add `.agents/skills` and the `.claude/skills` links to `.gitignore`): treats the
  skills as generated artifacts tied to the wrapper version. Each developer runs the command (or is
  prompted by the preflight). Avoids churn and cross-platform symlink diffs.
- **Commit them**: teammates get the skills without running anything, but the committed skills go
  stale against the wrapper for everyone until re-synced, and committed symlinks are fragile across
  operating systems.

## Non-goals and notes

- This document specifies only the version-specific installation and staleness-detection mechanism.
  It does not cover the content of the skills themselves.
- The command does not modify `.gitignore` or make any VCS decision on the user's behalf.
- The preflight is model-driven: it is instructions in each `SKILL.md`, not a separate program.
  The only executable surface added is the `xdl-gradle-sync skills` subcommand.
- `help`, usage errors, and the `xdl-gradle-sync: <message>` output conventions extend unchanged to
  the new subcommand.
- When this mechanism is implemented, sibling docs that describe the contents of `tools/skills`
  (e.g. the XDL `README.md`) must be updated to match the flat raw-skill layout specified here.
```
