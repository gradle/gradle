# Structured edits: `model` and `edit`

`xdl-lsp-client` can make a change to an existing `.xdl` (a `.gradle.xdl` included) for you. In a
Gradle build, pass `--root <build-dir>` (the directory with `settings.gradle.xdl`) to every verb. You
name the change as an op (JSON). The tool writes the text, then evaluates the result. It refuses if
the result does not evaluate or if anything besides the node you named would change. Use it as
`SKILL.md` step 5 says; `<tools>` is the path that its step 1 found.

## 1. Read the model

```
"<tools>/bin/xdl-lsp-client" model [--root <build-dir>] --dump [--node <id>] <file>
```

`--dump` prints one line per node of the document's effective value, including the values the file
does not write. Then it prints the presets and roots that the file can use. The first line is
`textSha <hash>`, the hash of the text that the model was built from, which `edit` can check. A node
line reads:

```
  port "HTTP port": Port  INHERITED  = 8443  (settings preset 'httpService')  [1..65535]
  id   display name type  state       value   source                           what values fit
```

- **id**: the node's path, which an op takes as its `node`: `port`, `resources.cpu`,
  `dependencies.implementation[1]`, `environment["TZ"]`, `loggingDestinations[:error]`. A list index
  is the element's position in the effective list (what the build sees), not in the file. `+name`
  marks an extension; its id is `name`.
- **state**: `SET_HERE` (this file writes it), `INHERITED` (from a default, a preset or the schema),
  `NOT_SET` (optional, no value), `MISSING` (required, no value), `AVAILABLE` (an extension you can
  turn on), `ACTIVE`, `REMOVED` (an inherited element this file removes), `INVALID`, `CONFLICT`.
- **source**: where the value comes from: `config`, `schema default`, `plugin default`,
  `settings default`, `… preset '<name>'`, `composed` (a list or map built from several places).
- `{seed removable}`, `{append removable}`: where a list element comes from, and that it can be
  removed. `~` lines are docs.

Without `--dump`, `model` prints the same as JSON. `--node <id>` limits it to one subtree.

## 2. Edit

One command plans the change, evaluates the result and writes it:

```
"<tools>/bin/xdl-lsp-client" edit [--root <build-dir>] [--dry-run] <file> [<textSha>] '[
  {"op": "set", "node": "port", "literal": "9090"},
  {"op": "reset", "node": "logLevel"}
]'
```

- One op, or a JSON array of ops planned in order. Op `k` is planned against the text that ops 1 to
  `k-1` produce. Either every op is written or none is. The result must evaluate. When it has an
  error that the file did not have, the ops are refused (exit 3) with the evaluator's message. The
  exception is a required field that a switch or a new element leaves empty. Such a result is
  written, and the field is listed under `needs`. When the request gives those values, set them in
  the same array. When it does not, ask the user for them.
- Pass the ops as one single-quoted argument, so that the shell does not change the JSON. The Bash
  tool's check refuses a heredoc. Write a `'` inside the JSON as `'\''`.
- `literal` is the value as `.xdl` text, so a string has its quotes inside the JSON string:
  `"literal": "\"org.example\""`. A symbol is `":debug"`, a number `"8080"` and a list
  `"[\"a\", \"b\"]"`.
- **Losses.** A step that drops or retypes something the file writes is still written. The answer's
  `lost` lists what was lost, with its old value (`street "Main Street 1"`). When the request implies
  that loss (the fields a requested switch cannot keep), say in your reply what was removed. When it
  does not, tell the user and offer to restore the file, or restore it and ask. Examples are a
  `retyped` value, a loss in a step the user did not ask for, and a request that left the switch
  unclear. `xdl-lsp-client undo [--root <build-dir>] <file> <resultSha>` puts back the text from
  before that `edit`, as long as nothing changed the file since.
- **`textSha`.** It is optional. Without it, the ops are planned against the file as it is now. With
  it, the tool first checks that the file is still the text that the hash was taken of (exit 4
  otherwise). Pass it when you have one with no extra call: the first line of `model --dump`, or the
  last answer's `resultSha`. It can come before or after the ops.
- `--dry-run` plans without writing, and the answer then includes the `edits`. It is rarely worth a
  call, because `edit` writes and `undo` puts the text back.
- **A record the file does not write.** Its properties cannot be set until the record is written.
  `add` the record first, in the same array (`{"op": "add", "node": "defaults[1].resources"}`, then
  the `set`). The refusal names the record to add.
- **The answer.** It is JSON, with `written`, `resultSha` (the hash of the written text), and per op
  (`steps`, for an array) its `label`, `select`, `dropped`, `retyped`, `added` and `now`. `select` is
  the node the change produced or touched, such as a new element's id. `dropped`, `retyped` and
  `added` are there when the step loses or leaves something. `now` is the node's id, state, value and
  source after the change. `changed` gives the lines the tool wrote, before and after. Text the tool
  did not touch is not in `changed`. A line that differs from what you read earlier and is outside
  `changed` is someone else's edit. `warnings` lists the warnings that the result has and the file
  did not. `checked` says that the result was evaluated. This evaluation is the check. A structured edit
  requires no `validate`, sync or `effective` run.

### Addressing what an earlier op produced

`"node": "$2"` is op 2's `select`; `"$2.version"` appends a path to it:

```json
[
  {"op": "addElement", "node": "dependencies.implementation", "branch": "Dependency"},
  {"op": "set", "node": "$1.on", "literal": "\"com.acme:invoices:2.1\""},
  {"op": "set", "node": "$1.because", "literal": "\"invoice PDFs\""}
]
```

### Guarding against a changed model

`"expect": {"value": "\"p\"", "state": "INHERITED"}` on an op refuses it when the node no longer has
that value or state (only the fields given are compared). Use it when you act on a value you read.

### Exit codes

| exit | meaning | next step |
|---|---|---|
| 0 | written (or, with `--dry-run`, planned) | report each step's `label` and `now`, and anything in `lost` or `needs` |
| 3 | refused; the reason on stderr, prefixed `op <k> (…)` in an array | change the op, or tell the user why it cannot be done |
| 4 | stale (the file is not the text that the `textSha` was taken of) | read it again (`model --dump`) and rebuild the ops |
| 2 | tooling failure, an invalid op, or no edit planner in this install (the reason on stderr) | fix the op; if the tool fails or has no planner, edit the text by hand and `validate` |

A structured edit requires no `validate` run, because the tool evaluated the result before writing it.

## 3. Ops

| op | arguments | what it does |
|---|---|---|
| `set` | `node`, `literal` | set a property, element or entry; writes the property, and the blocks around it, if the file does not |
| `reset` | `node` | delete what the file writes for it; the inherited or default value is used again |
| `override` | `node` | write the inherited value into the file, so that it no longer changes with its source |
| `add` | `node` | write an empty record, list or map (or `""`) for an unset property |
| `activate` / `deactivate` | `node` (an extension) | write `name {}` (`activate`), or delete the file's activation (`deactivate`) |
| `switchBranch` | `node`, `branch`, `literal`? | change a union value to another branch, keeping what fits; reports `dropped` and `added` |
| `switchRoot` | `root` (no `node`) | change the file's top-level head to another root, keeping what fits |
| `addElement` | `node` (a list), `literal`?, `branch`?, `at` (`"start"` or `"end"`) or `index`? | add an element; composes with inherited elements (an `append`, a `prepend`) |
| `addEntry` | `node` (a map), `key`, `literal`?, `branch`? | add or override an entry; a `put` when the map inherits entries |
| `removeElement` | `node` (an element or entry) | delete an element or entry the file writes; for an inherited one, write a `remove` |
| `restoreElement` | `node` (a `REMOVED` element) | undo the file's `remove` |
| `moveElement` | `node` (an element the file writes), `index` | move the element |
| `renameKey` | `node` (an entry the file writes, or a preset), `key` | rename the key |
| `own` | `node` (a list or map) | write `reset [<current content>]`, which keeps the value and makes it local to the file |
| `addRule` / `removeRule` / `moveRule` | `node` (a `defaults` slot or rule), `head`, `at` or `index` | defaults rules |
| `addPreset` / `removePreset` | `node` (a `presets` slot or preset), `key`, `head` | named presets |
| `setHead` | `node` (a rule or preset), `head` | change the head of a rule or preset, keeping what the new head declares |
| `addOp` / `removeOp` / `moveOp` | `node` (a container in a rule body), `opName` (`append`, `put`, …), `index` | the ops of a container inside a rule |
| `applyPreset` | `node` (`""` for the top-level head, a property, an extension), `preset` | use a preset there |
| `clearPreset` | `node` | stop using a preset, writing the values it gave as the file's own |

Inside a rule or preset body, a node id starts with the rule's id, such as `defaults[1].logLevel`.

## 4. What the tool does not do

The tool does not write new files, `.xdls` schemas, comments and `///` docs, or a restructure that no
op expresses. Edit those by hand and `validate` as `SKILL.md` step 6 says.
