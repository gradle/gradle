# Reactions — reading evaluated config and configuring Gradle

A plugin doesn't just declare schema; it **reacts** to the evaluated configuration. The runtime hands
each reaction a strongly-typed **facade** over an evaluated node plus the live Gradle **context**
(`Project` / `Settings`) to configure. This file is the full contract — you should not need the source
design docs to write a reaction (they are linked at the end for internals only).

## 1. The contract

The interface lives in `org.gradle.api.xdl`:

```java
package org.gradle.api.xdl;

public interface Reaction<T, C> {
    void on(T data, C context, ReactionScope scope);
}
```

- **`T` is the facade** — the *dispatch target* (what you react to). **It comes first.**
- **`C` is the context** — where the reaction is valid (`org.gradle.api.Project` or
  `org.gradle.api.initialization.Settings`). It comes second.
- `on(...)` receives: `data` (the typed facade over the node), `context` (the live Gradle object to
  configure), `scope` (navigation over the surrounding tree — §7).

> ⚠️ The type-parameter order is **facade-first, context-second** — `Reaction<GreetingApp, Project>`,
> not `Reaction<Project, GreetingApp>`. Getting it backwards is the single most common mistake.

## 2. Choosing the dispatch target (`T`)

`T` selects what the reaction fires for:

| `T` is a… | Fires for… |
|---|---|
| **root** facade (`GreetingApp`) | the root root of an evaluated `build.gradle.xdl` |
| **extension** facade (`Linting`) | each activated occurrence of that extension |
| **record** facade | every nested record value of that type |
| **trait** facade (`Documented`) | every root/extension/record declared `with` that trait |

```java
// Reacts to the greetingApp root, in Project context.
class GreetingReaction implements Reaction<GreetingApp, Project> { … }

// Reacts to the linting extension, in Project context.
class LintingReaction implements Reaction<Linting, Project> { … }
```

### The carrier/context split (non-obvious)

A plugin's carrier is always a **`Plugin<Settings>`** (that is what scopes reactions to an
applied plugin — §5). But the **context `C` is independent of the carrier**: a
`Reaction<GreetingApp, Project>` bound on a `Plugin<Settings>` carrier runs in **`Project`** context,
once per project whose `build.gradle.xdl` instantiates the root. The carrier decides *whether*
reactions are live (is the plugin applied?); `C` decides *where each one runs* (settings vs. each
project).

## 3. Reading the generated facade

`xdlCodegen` generates one file per declared type that generates one: a read-side **facade
interface** for a root, extension, record or trait; a Java **`record`** for a refinement; an
**`enum`** for a `Symbol` set refinement; a **`sealed interface`** for a union alias; and no file at
all for a transparent alias. You normally **read** these —
you rarely hand-write them. The shape, abridged (`examples/GreetingApp.java` is the real, unabridged
output — same signatures, plus the JEP 467 Markdown documentation comments (`///` lines) codegen
carries over from the schema's `///` docs; `javac` reads them as ordinary line comments at every
release, and the `javadoc` tool renders them from JDK 23 on). Your docs ARE markdown and are carried
over as such — a `#` heading, a `>` quote, `<b>`, `&amp;` and your own `\[` escapes all mean in the
facade what they mean in your editor. Only javadoc's additions to CommonMark are escaped:
`[Dependency]` when it names nothing (a Java reference link there, literal text in markdown — write
`\[Dependency]` and it is left alone either way), `{@code …}` and a line-leading `@param`. A
bracketed name that DOES name a declaration is instead **translated into a real javadoc link** — see
"Doc references" below. An **inline link is left alone** —
`[the docs](https://example.com)`, an `![alt](src)` image and an `<https://…>` autolink all mean the
same thing in both dialects, so link to any URL you like; only the reference forms (`[Foo]`,
`[text][Foo]`) are javadoc's. Inside a code span or fence nothing is
escaped at all, since javadoc reads no reference or tag there. Doc text also lands in a Java
source file, so codegen neutralizes what `javac` would read *through* the comment — carriage returns
are dropped and a `\u` escape is defused into `\u005cu…`, which `javac` hands back as the six
characters you wrote — and the plugin defaults your `compileJava` and `javadoc` to UTF-8, the
encoding codegen writes, so an em dash in a doc is not `unmappable character` under a POSIX locale
(noise from javac, a failed build from `javadoc`, which exits on it; set `options.encoding` yourself
and yours wins):

```java
// Generated for `root GreetingApp with Documented & Defaults`
public interface GreetingApp extends RootFacade, Documented {
    Provider<String> recipient();
    Provider<String> greeting();
    Provider<String> for_();          // schema property `for` — see "Names Java cannot spell" below
    Provider<case_> letterCase();     // optional record-typed property, declared `case` in the schema
    Provider<List<String>> tags();    // optional list property — the COMPOSED value, see defaults.md

    static GreetingApp from(ConfigurationNode node$, ProviderFactory providers$) {
        return new GreetingApp.Impl$(node$, providers$);
    }

    final class Impl$ implements GreetingApp { … }   // last member, private constructor
}
```

The `$` names are the generator's own. Every variable inside a generated body — the `from`
parameters, the impl's private fields and locals, the element-extractor lambdas — carries a `$`,
a character an xdls identifier cannot contain, so a schema type named `node` or `dep` is never
taken for one of them. None of it is part of what you read or write: the accessors, the type names
and the data keys are unchanged.

Conventions:

- **Named exactly after the type** — `root GreetingApp` → `interface GreetingApp`. (The facade is
  named after the *type* `GreetingApp`, not the block name `greetingApp`.)
- **Super-interface by kind**: root → `extends RootFacade`; extension → `extends
  ExtensionFacade`; a **record**'s supers are its `with` **traits**, plus `Facade` itself *iff it
  carries no trait* (a trait facade conveys the marker, a union does not), plus every union it is a
  branch of that **permits** it. `with` traits are extra supers on a root/extension too
  (`… extends RootFacade, Documented`) — a trait facade is a plain
  `interface Documented extends Facade`, so trait intersections are just multiple `extends`. Union
  membership is `non-sealed … extends U` for a record facade (`non-sealed` is what re-opens a type a
  `sealed` union permits, so the generated `Impl$` can implement it); a refinement or `Symbol`-set enum
  branch is a Java record/enum, so it `implements U` instead and needs no `non-sealed`, both being
  implicitly final. A union permits a branch only when this codegen run generates it **into the
  union's own package**; every other named branch gains no union supertype at all and is carried by a
  wrapper record instead (see the union bullet below).
- **Leaf accessors are bare methods returning `Provider<T>`** — `greeting()`, not `getGreeting()`.
  Scalars/lists/maps are `Provider<String>` / `Provider<List<E>>` / `Provider<Map<K,V>>`.
- **A required RECORD-typed property is direct** (no `Provider` jacket) — the one direct accessor in
  the whole surface, and the shape you walk and pattern-match into. Everything else is a
  `Provider<…>`: an **optional** record, and a refinement or union-typed property required *or*
  optional. So every optional property answers absence the one way (`isPresent()` / `getOrNull()` /
  `getOrElse(…)`), and `java.util.Optional` appears in no facade.
- **Unions** are `sealed interface U permits …` — no marker interface (`Facade` marks a reaction
  target, and a union is not one) — and dispatch on `node.resolvedBranch()` via the generated `from`.
  A **union-typed property is always `Provider<U>`**, required or optional, so you read it and then
  pattern-match: `switch (data.sink().get()) { case FileSink f -> …; case Sink.StringValue s -> …; }`.
  A branch Java cannot declare a subtype of the union becomes a nested wrapper **record** with a
  single `value()` component: a primitive branch is `U.IntValue(int value)` /
  `U.StringValue(String value)` / …, a **list** branch is `U.ListValue(List<E> value)` and a **map**
  branch is `U.MapValue(Map<K, V> value)` — the element types a `[E]` / `[K: V]` property would
  carry, so a record element still arrives as a facade. **A named branch this run does not generate
  into the union's own package is wrapped for the same reason** — one in another package of your own
  source set, and any branch coming from a library schema: a `sealed` interface may only permit
  subtypes in its own package, and a library's facade was compiled in the library's build, which has
  never heard of your union. (The test is *generated here*, not merely *same package*: a library
  schema may declare the union's package too, and its facade still lives in the other build.) So `type Choice = Local | lib.Remote` permits `Local` directly and
  carries `lib.Remote` in `Choice.RemoteValue(Remote value)`, holding the facade itself — read it
  with `.value()` and you have the `Remote` you would have had. The wrapper is named after the
  **branch label**, so a local alias names it: `type AP = lib.Port` gives `Choice.APValue(Port value)`
  beside the `"AP"` label. A union carries at most one list and one map branch,
  which is why the two names need no disambiguation — and its **named branches carry distinct
  labels by language rule**, so a `switch` over them needs no tie-break either. The
  `resolvedBranch()` labels are always **xdl**
  names, never Java ones: a **record** branch reports the record's own simple name, and an alias
  reached through does not change it (`type AR = R` reports `"R"`); a **refinement** branch reports
  the alias name it was *written as*, whatever Java shape it takes — `type Port = Int where …;
  type AP = Port` makes the branch `AP` report `"AP"`, not `"Port"`; a **primitive** reports its kind
  name (`"Int"`, `"String"`, `"Bool"`, `"Float"`, `"Symbol"`); a **container** reports its *shape*,
  `"[]"` or `"[:]"`, carrying no element types. A **union alias used as a branch is never a label** —
  it is flattened into its own leaf branches, so `type A = Int | String; type B = A | Bool` leaves `B`
  permitting three primitive wrappers of its own, with no `"A"` case to reach. A union is also a
  **set**: composing two unions that share a type gives one branch for it, and therefore one `case`
  arm, so `type U1 = R | S; type U2 = R | T; type U3 = U1 | U2` dispatches over exactly `R`, `S`, `T`.
- **Matching a wrapped branch.** A wrapper is a record with one component, so on Java 21 a record
  pattern reads straight through it:

  ```java
  switch (data.choice().get()) {
      case Local l                   -> useLocal(l);           // permitted branch: the facade itself
      case Choice.RemoteValue(Remote r) -> useRemote(r);       // wrapped branch: unwrap in the pattern
      case Choice.IntValue(int n)    -> usePort(n);
  }
  ```

  A branch's own `///` (the run above its `|` line) rides its **wrapper** when it has one; a branch
  the union permits is a top-level type with docs of its own, so the branch run has nowhere to land
  in the union file and is not emitted there. The editor shows it on the branch either way.

  On Java 17 the same thing is `if (c instanceof Choice.RemoteValue w) { useRemote(w.value()); }` —
  `value()` is the accessor, and what comes out is exactly the `Remote` facade you would have had if
  the branch had been permitted. Because `Choice` is `sealed`, javac checks that a `switch` over it
  covers every branch, so adding one to the schema turns into a compile error rather than a silent
  fall-through.
- **Refinements** (`type Port = Int where …`) become a Java **record**: `record Port(int value)`,
  with `double` / `boolean` / `String` components for the other bases (a `Symbol` refinement carries
  its **bare name** — `:info` → `"info"`, no colon) *unless* its predicate is a **set**, which is an
  enum instead — next bullet. So you read one as `data.port().get().value()`, and the record's own
  `equals` / `hashCode` / `toString` apply: two `Port`s are equal iff their values are, a `Port` never
  equals a `Timeout` however equal the number, and `toString` is `Port[value=8080]`. A `Float`
  refinement compares by `Double.compare`, so `NaN` equals `NaN` and `0.0` does not equal `-0.0`.
  Nothing re-validates the predicate — it is enforced when the configuration is validated, so
  `new Port(-1)` compiles and is simply not something a build can hand you. A union's wrapper records
  work the same way, containers included: `U.ListValue` over equal lists compares equal. Facades
  (root / extension / record) are **identity**-equal — compare the values you read, not the
  facades.
- **A `Symbol` SET refinement is a Java `enum`, not a facade.**
  `type LogLevel = Symbol where it in [:trace, :debug, :for]` generates:

  ```java
  public enum LogLevel {
      trace,
      debug,
      /// xdl symbol `for`.
      for_;

      /// The xdl symbol this constant stands for, as a configuration writes it (without the leading `:`).
      @Override public String toString() { … }   // "trace" / "debug" / "for"

      public static LogLevel from(ConfigurationNode node$) { … }  // note: the node ALONE
  }
  ```

  A closed set of admissible symbols *is* an enumeration, so you get a constant and a javac-checked
  `switch` instead of a bare string. Reading one in a reaction:

  ```java
  LogLevel level = data.level().get();          // a leaf: Provider<LogLevel>, required or optional
  String written = level.toString();            // "for" — the symbol as the config writes it
  switch (level) {                              // exhaustive, no default needed
      case trace -> …;
      case debug -> …;
      case for_  -> …;                          // `:for` escapes like any reserved name
  }
  ```

  Details worth knowing: constants are the set's members in declaration order, `_`-escaped like every
  other name (`for_.name()` is `"for_"`, `for_.toString()` is `"for"`); an enum is a **value**, so a
  property typed by one is a leaf — `Provider<R>` required *or* optional, `Provider<List<R>>` /
  `Provider<Map<K, R>>` in a container — and equality is `java.lang.Enum`'s identity, which is what
  constants want; as a **union branch** it is `implements U` and dispatches on the alias's own xdl
  name (`case "LogLevel" -> LogLevel.from(node$);`); and the two characters an XDL `Symbol` has that
  a Java identifier does not are **mapped**, not refused — `-` drops and camel-cases the letter after
  it (`:reject-all` → `rejectAll`, `:for-each` → `forEach`) and `.` becomes `_` (`:a.b` → `a_b`),
  with the `_`-escape running over the result. `toString()` still gives you the symbol you wrote, so
  nothing is lost; the only thing that **fails `xdlCodegen`** is two *different* members colliding
  on one constant (`[:a.b, :a_b]`, `[:reject-all, :rejectAll]`), located at the later member. Every
  *other* refinement takes the **`record`** shape of the previous bullet.
- **Only a *constructible* facade — root, extension, record — ships a `static from(…)`.** The
  runtime calls it for you during dispatch; you call it only when hand-reading a sub-node. A **trait**
  facade declares no factory at all: it is a pure supertype, and the dispatch point that fires is
  always built through the carrying type's own `from`.
- **`from` arity is a separate rule**, decided by what the generated type's contents *reach*. A type
  reaching no xdl record mints nothing lazy, so its `from` takes the node alone
  (`static Port from(ConfigurationNode)`) — which is also what makes it usable as a method ref,
  `Port::from`. A refinement record, a generated enum, a wrapper over primitives and a union of those
  are one-argument for that reason; a wrapper over records (`U.ListValue` of `[Dep]`), a union with a
  record branch, and every constructible facade keep `(ConfigurationNode, ProviderFactory)`.
- **The implementation nests**: the `final class Impl$` is the interface's **last**
  member and has a **private** constructor, so the sibling `from` is the only way to build one. You
  never name it — nesting is what makes a clash with a user-declared type (a `record GreetingAppImpl`)
  structurally impossible, and the `$` is the generator's own (see the `$` note below), so a schema
  type named `Impl` is an ordinary one. Only a constructible facade carries one: a **trait** has none, and a
  **value** needs none — a refinement, a generated enum and a union's nested wrapper (`U.IntValue`,
  `U.ListValue`, `U.MapValue`) each ARE the type.

Read a value inside a reaction by calling the accessor and resolving the `Provider`:

```java
String who  = data.recipient().get();   // Provider<String> → String
String word = data.greeting().get();
String what = data.for_().get();        // escaped accessor, same Provider
boolean shout = data.letterCase().map(c -> c.upper().get()).getOrElse(false);   // Provider<case_>
List<String> tags = data.tags().getOrElse(List.of());   // optional list → fallback; composed across layers
```

Reading a union means matching its branches — a permitted one by its own type, a wrapped one by the
wrapper, whose `value()` gives you what it carries. On Java 21+ a record pattern destructures the
wrapper in place; on the Java 17 floor, match the type and call `value()`:

```java
// Java 21+
switch (data.choice().get()) {
    case Local local               -> useLocal(local);   // same package: permitted directly
    case Choice.RemoteValue(var r) -> useRemote(r);      // another package: wrapped
    case Choice.IntValue(int n)    -> useCount(n);
}

// Java 17
Choice choice = data.choice().get();
if (choice instanceof Local local) useLocal(local);
else if (choice instanceof Choice.RemoteValue w) useRemote(w.value());
else if (choice instanceof Choice.IntValue w) useCount(w.value());
```

### Doc references

A `///` doc in your schema can name another declaration, and codegen turns it into a real javadoc
link — under the *Java* name, with your own text left intact:

| you write in the schema | the facade carries |
|---|---|
| `[Decl]` — root, record, extension, trait, union, refinement | `[Decl][Decl]`, or `[Decl][a.b.Decl]` when it lives in another package (no `import` is added for a doc) |
| `[prop]` inside `Decl`, or `[Decl.prop]` in `Decl`'s own docs | `[prop][#prop()]` |
| `[Decl.prop]` elsewhere | `[Decl.prop][Decl#prop()]` — a trait-supplied property resolves through inheritance, as any inherited method does |
| `[Union.Int]` (a primitive branch) | `[Union.Int][Union.IntValue]` — the nested wrapper |
| `[Union.Rec]`, `[Union.Ref]` — a branch the union **permits** (same package) | `[Union.Rec][Rec]` — Java has no element for a branch, so the link lands on that type's own generated type: a record's facade interface, a refinement's `record` or `enum`. A branch reached through a transparent alias links what that alias resolves to (`type AP = Port` → `[Union.AP][Port]`) |
| `[Union.Rec]` — a branch from **another package**, so it is wrapped | `[Union.Rec][Union.RecValue]` — the wrapper IS that branch, so the link is exact |
| `[Union.[]]`, `[Union.[:]]` (the list / map branch, named by shape) | `[Union.[]][Union.ListValue]`, `[Union.[:]][Union.MapValue]` — the container wrappers |
| `[root:greetingApp]`, `[extension:shouting]` | `[greetingApp][GreetingApp]` — the kind prefix is how you reach a **block name**, and it never shows in the rendered text |
| `[text][Name]` | `[text][<target>]` — your display text is always kept |
| `[defaults]`, `[Decl.presets]` — a `defaults` / `presets` slot | `_defaults (schema only)_` — *italic*, no link: no accessor is generated, so there is nothing to point at |

Only the target half is `_`-escaped, so `[for]` reads "for" in the rendered docs and links to
`for_`. Two things resolve in the schema but have no Java element to link to. A `defaults`/`presets`
slot (no accessor is generated) renders its display name in *italics*, with the reason inside them —
`_defaults (schema only)_`, no link and no warning; in the **editor** it is still an ordinary
property reference that hovers, navigates and renames. A **transparent alias** (`type Deps = [String]` — no facade is generated) stays literal
text. A name that resolves to nothing stays literal text too and `xdlCodegen` logs a warning at its
`file:line:column`; a doc reference never fails your build.

### Names Java cannot spell

XDLS's structural keywords are **contextual** — `record`, `for`, `type`, `with`, `extension`, … are
legal xdls names — and Java's are not. So every xdls name that becomes a **Java identifier** routes
through one rule: **append `_` iff the name is reserved or already ends with `_`** (escaping the
escape is what keeps the mapping injective — no collision detection anywhere).

| xdls | Java |
|---|---|
| `for: String` | `Provider<String> for_()` |
| `for_: String` | `Provider<String> for__()` |
| `record case { … }` | `public interface case_`, in `case_.java` |
| `greeting: String` | `Provider<String> greeting()` — untouched |

These are **live in the gallery**, not hypothetical: `examples/demo-plugin.xdls` declares
`for: String` and `record case`, `examples/GreetingApp.java` + `examples/case_.java` are the
generated bytes, and `examples/GreetingReaction.java` / `.kt` read them — so the escape is exercised
by real codegen, a real compile and a real reaction dispatch rather than described here only.

Reserved = Java keywords and literals (`for`, `class`, `new`, `true`, `null`, `_`, …), the restricted
type identifiers (`var`, `yield`, `record`, `sealed`, `permits`), `Object`'s zero-arg methods
(`hashCode`, `toString`, `getClass`, `wait`, `clone`, …), and the seven fixed wrapper records a union
**nests** — `BoolValue`, `IntValue`, `FloatValue`, `StringValue`, `SymbolValue`, `ListValue`,
`MapValue` — so a `record IntValue` of your own declares `interface IntValue_` and cannot shadow a
union's own wrapper. A facade's implementation class is **not** in that set: it is `Impl$`, a name
carrying the generator's `$`, so a `record Impl` of your own keeps its name.
**One set at every position**: accessor, interface name, impl field, enum constant. The file is named for the escaped interface (a public Java type's file
name must match it), and an escaped accessor/interface carries a `///` doc line naming what it stands
for (``/// xdl property `for`.``).

- **Data keys stay xdl.** Only the Java identifier changes: the node key is verbatim
  (`node$.field("for")`) and a union's dispatch label is the xdl branch name (`case "record" ->`).
  Nothing about the schema, the config a build writes, or reading an evaluated definition changes.
- **The generator's own variables end in `$`** — `node$`, `providers$`, an impl field `for_$`. An
  xdls name cannot contain a `$`, so a schema type named `node` or `dep` can never be mistaken for
  one of them inside a generated body. You never write or read those names: the accessors, the type
  names and the data keys are what you see. A nested TYPE takes the suffix for the same reason when
  it is not API — a facade's implementation class is `Impl$` — while the union wrapper records, which
  you do match on, keep their plain names. The one exception is a value record's component, which
  keeps the plain name `value` because `value()` is the accessor you call — and a schema type of
  your own named `value` costs you nothing either: the one expression that would be shadowed by the
  component is generated onto the enclosing union instead, so there is nothing to work around.
- **Kotlin keywords are *not* escaped** — `is`, `in`, `fun`, `val`, `object`, `when`, `as` generate
  plain accessors; a Kotlin reaction spells them with backticks (``data.`in`().get()``).
- **Packages are validated, never escaped.** A schema whose `package` has a keyword/literal segment
  (`package for.type`) fails `xdlCodegen` with a located error — silently renaming the author's
  package would be worse than refusing to generate. Restricted type identifiers are ordinary package
  segments, so `package var.record.sealed` passes. Referencing an imported library type declared
  under an unspellable package is rejected too, located at the referencing property.
- **A package segment that is also a type name in scope is refused.** When the generator has to spell
  a type fully qualified, Java reads the first segment as the type of that name if one is in scope
  and never as the package — so a schema type named `org` beside the inline
  `org.gradle.api.provider.Provider`, or a package whose first segment matches one of the union
  wrapper records a branch inherits, is a located error naming the captor and what you can rename.
  (`package Impl` is fine: the implementation class is `Impl$` and holds no name in scope.)
  This is rare and always fixable by renaming one of the two; the point is that codegen refuses
  rather than emitting Java that binds to the wrong thing.
- **Two wrapper-name refusals, for the same reason.** A union whose wrapper record would repeat the
  union's own name (`type RecValue = Rec | Int`, where the `Rec` branch wants `RecValue`) is refused
  — Java forbids a member type from repeating its enclosing type's name. And a type in the **default
  package** that a generated nested type shadows is refused, because there is no qualified name to
  reach past the shadow with: put it in a named package.
- **A carrier's path is reserved.** Each `<plugin-id>.xdl` descriptor's generated carrier is written
  to `<plugin-id>.xdl.<LastSegment>Plugin` (the package derived from the id), and that is a function of
  the id, so it cannot move. Declaring a schema type whose facade would land on the same path is a
  located error at your
  declaration — declare it in another package. Unrelated types in that package are fine.

## 4. `ConfigurationNode` — the read API

Facades project off `org.gradle.api.xdl.ConfigurationNode`, the read-only accessor interface that
keeps the evaluator's internals out of the Gradle API. The `org.gradle.api.xdl` package is
`@NullMarked` (JSpecify), so every type in these signatures reads as non-null; in Kotlin,
implementing one of the API's generic interfaces takes `Any`-bounded type parameters (`<T : Any>`).
You touch it directly only when hand-reading a node or hand-writing a facade (e.g. in tests):

- `field(name)` / `findField(name)` — a required child node / an `Optional<ConfigurationNode>` for an
  optional one.
- `asInt()` / `asBool()` / `asString()` / `asFloat()` — read a scalar leaf (a `Symbol` reads as
  `String`).
- `asList(elementReader)` / `asMap(keyReader, valueReader)` — read a list/map, e.g.
  `node.asList(ConfigurationNode::asString)` or
  `node.asMap(ConfigurationNode::asString, ConfigurationNode::asInt)` (a map takes **two** readers —
  one for the key, one for the value). A map's **key type is a primitive or a refinement of one**
  (`Bool`, `Int`, `Float`, `String`, `Symbol`, or a refinement/`Symbol`-set enum over one) — the
  schema language refuses a record, list, map or union at key position — so a key reader is always a
  scalar read or a generated type's one-argument `from`, never a two-argument lambda.
  A reader is a `NodeMapper<T>` (`org.gradle.api.xdl.NodeMapper`) — XDL's own single-method
  functional interface, not `java.util.function.Function` (Gradle's public API forbids
  `java.util.function` types) — so method refs and lambdas work as shown, but a reader stored in
  an explicitly-typed variable must be declared as a `NodeMapper`.
- `resolvedBranch()` — the chosen union branch's label (for a sealed union `from`), always an xdl
  name: a record branch's own simple name, a refinement branch's alias name *as written*, a
  primitive's kind name (`"Int"`), and a list or map branch's *shape*, `"[]"` / `"[:]"` — never
  element types, and never a union alias, which flattens into its own branches (§3).

## 5. Binding a reaction to its plugin

A reaction is live **only while its carrier plugin is applied** — that is what scopes reactions to
applied build logic. **Prefer the generated carrier (Path A)**; reach for a hand-written carrier
(Path B) only when you already maintain a custom `Plugin<Settings>` for imperative setup.

### Path A — descriptor `reactions` list (generated carrier, default)

List the reaction in the `<plugin-id>.xdl` descriptor; codegen emits `@BindReaction` on the
**generated carrier**:

```configuration
plugin {
  displayName "Greeting"
  reactions [:com.example.greeting.GreetingReaction]
}
```

Use this **when you have no custom `implementationClass`** — then the generated carrier *is* the
applied plugin, so the binding takes effect. Lowest ceremony.

Each entry is a **`ClassRef`**: the reaction class's fully-qualified name **as written in Java
source**, never a `$` binary name. Codegen maps it straight into `@BindReaction(<ref>.class)` — it
never searches for the class — so a **nested** reaction class binds fine here (`javac` resolves
`:com.example.Outer.Inner`), even though the same spelling would not load as an
`implementationClass` and does not navigate in the editor. A name Java cannot spell (`:my-plugin.Foo`,
`:for.Foo`) is a located `xdlCodegen` error and an editor diagnostic, not an uncompilable generated
carrier. For a **Kotlin** reaction, editor navigation assumes the file is named after the class
(`FooReaction.kt`) — Kotlin does not require that, and the binding works either way.

### Path B — self-annotate a hand-written carrier (fallback)

Put `@BindReaction` directly on your own `Plugin<Settings>` — only when you already have one:

```java
package com.example.greeting;

import org.gradle.api.Plugin;
import org.gradle.api.initialization.Settings;

@org.gradle.api.xdl.BindReaction(GreetingReaction.class)   // Reaction<GreetingApp, Project>
@org.gradle.api.xdl.BindReaction(SiteInfoReaction.class)   // Reaction<SiteInfo, Settings>, reacting to
public class GreetingPlugin implements Plugin<Settings> {   //   the `siteInfo` settings extension (schema.md).
    @Override public void apply(Settings settings) { /* your imperative setup, if any */ } // @BindReaction is repeatable.
}
```

One carrier can bind several reactions across contexts — here a `Project` reaction and a `Settings`
reaction. Reserve this for when you **already** maintain a custom `Plugin<Settings>` for imperative
setup; otherwise Path A's generated carrier is less to maintain. (A custom `implementationClass` is
**not** by itself a reason to reach for Path B — see the trap below.)

### ⚠️ The `implementationClass` trap

If you set `implementationClass :com.example.greeting.GreetingPlugin` in the descriptor, **your**
class becomes the applied plugin — the generated carrier (which is where the descriptor's
`@BindReaction`s **and** its `@PluginDefaults` live) is **not applied**. So a descriptor `reactions`
list **alone will silently never fire** when you also supply a custom `implementationClass`.

**The fix: apply the generated carrier from your class.** That is the contract of the
`implementationClass` field — a custom entry point *must* apply the generated carrier — and it is the
only fix that keeps everything the carrier carries:

```java
public class GreetingPlugin implements Plugin<Settings> {
    @Override public void apply(Settings settings) {
        settings.getPluginManager().apply(com.example.greeting.xdl.GreetingPlugin.class);
        // … your imperative setup
    }
}
```

The carrier's name is deterministic — `<plugin-id>.xdl.<LastSegment>Plugin`, the id's package plus an
`xdl` marker and the last segment PascalCased (`com.example.greeting` →
`com.example.greeting.xdl.GreetingPlugin`) — and it compiles in from `build/generated/xdl/java/`.

Self-annotating `@BindReaction` on your own class (Path B) **also** makes the reactions fire — but it
fixes *only* reactions. The descriptor's `defaults [ … ]` and `presets [ … ]` ride the generated
carrier's `@PluginDefaults` annotation, which the consuming build reads reflectively from **applied**
carriers only; with the carrier unapplied they are **silently dropped** — no error, the defaults and
presets simply never apply. Self-annotation alone is safe only for a plugin that ships neither.

Rule of thumb: **no custom `implementationClass` → use the descriptor `reactions` list; custom
`implementationClass` → apply the generated carrier from it.**

## 6. Dispatch & activation semantics

Reactions fire **one plugin at a time**. Plugins are ordered by their dependency graph — a plugin's
dependencies go first, and plugins with no dependency relation (and the members of a dependency
cycle) are ordered by plugin id. Each plugin walks the whole evaluated definition and fires only its
own reactions before the next plugin starts, so when your reaction runs every plugin you depend on
has already finished across the entire definition.

Within your plugin's pass the walk is depth-first and visits a node before its children, descending
into a node's **activated extensions before its nested-record properties** — so a reaction on an
enclosing scope runs before reactions on anything nested inside it.

- The **root root** is a dispatch point — its reactions fire (activation).
- An **extension** is a dispatch point **only when its block is activated** in the config. An
  unactivated extension never fires.
- **Every nested record value** is also a dispatch point (and matches trait reactions for traits it
  carries).
- A dispatch point matches reactions bound to its facade type **or any supertype** — so a trait
  reaction fires for every type carrying that trait. At one dispatch point, reactions bound to a
  supertype (a trait, or a facade base) fire **before** ones bound to the concrete type, which fire
  last.

**Coverage warning**: an *activated* root/extension that **no** plugin handles is logged once per
`(qname, context)` per build. A **record** that matches nothing is **silent** — records are
pervasive config data, not user-toggled activations. (Multiple reactions at one point all fire;
reactions bound to the same facade keep their binding order.)

## 7. `ReactionScope` — navigating the tree

`on(...)`'s third parameter navigates outward from the reaction's position:

```java
public interface ReactionScope {
    <A> Optional<A> ancestor(Class<A> facadeType);  // nearest enclosing facade assignable to A
    List<?> ancestors();                            // all enclosing facades, nearest → root
}
```

Both return **facade instances** (the same projected types your reactions receive as `data`):
`ancestor(Class<A>)` gives a typed `Optional<A>`, while `ancestors()` is untyped (`List<?>`) — you
match its elements with `instanceof`/`switch`. From a reaction on a nested record or extension,
`scope.ancestor(GreetingApp.class)` walks up to the enclosing root and projects it as a facade. A
root-root reaction has no ancestors.

## 8. Statelessness (enforced)

A reaction **must be stateless**: it may declare **no instance fields anywhere in its class hierarchy**
— field *presence*, not mutability (a `final` field of mutable type still counts; synthetic capture
fields count; enums are rejected outright). This is enforced when the carrier is registered
(plugin-apply): a violation fails loudly with carrier + field attribution.

The runtime makes **no guarantees** about instance identity, reuse, construction count, or timing —
it may create one instance or many, and may invoke a reaction concurrently for different projects.
Everything a reaction needs arrives through `on(...)`'s parameters.

## 9. Worked examples

### Java — react to the root in `Project` context

```java
package com.example.greeting;

import org.gradle.api.Project;
import org.gradle.api.xdl.Reaction;
import org.gradle.api.xdl.ReactionScope;

public class GreetingReaction implements Reaction<GreetingApp, Project> {
    @Override
    public void on(GreetingApp data, Project context, ReactionScope scope) {
        context.getTasks().register("greet", task -> {
            task.doLast(t -> System.out.println(
                data.greeting().get() + ", " + data.recipient().get() + "!"));
        });
    }
}
```

### Kotlin — same reaction

```kotlin
package com.example.greeting

import org.gradle.api.Project
import org.gradle.api.xdl.Reaction
import org.gradle.api.xdl.ReactionScope

class GreetingReaction : Reaction<GreetingApp, Project> {
    override fun on(data: GreetingApp, context: Project, scope: ReactionScope) {
        context.tasks.register("greet") { task ->
            task.doLast { println("${data.greeting().get()}, ${data.recipient().get()}!") }
        }
    }
}
```

Remember a Kotlin plugin project needs the `embedded-kotlin` toolchain alias and a build-wide
`dependencyResolutionManagement { repositories [:mavenCentral] }`, both declared in the SETTINGS file
(`reference/plugin-project.md`).

### Reacting to an extension

```java
// Fires only when a build activates the `linting` block inside the root.
public class LintingReaction implements Reaction<Linting, Project> {
    @Override
    public void on(Linting data, Project context, ReactionScope scope) {
        boolean strict = data.strict().get();
        // configure a lint task on `context` accordingly …
    }
}
```

## For internals (optional)

You should not need these to author reactions; they document the runtime, not the authoring surface,
and they do not ship with this skill. Both are documents of the Gradle integration's source, in
Gradle's source repository:
- the design of XDL as a Gradle scripting language, §9 "The reaction model", at
  `platforms/dsl/docs/xdl/gradle-scripting-language.md` — the reaction model
  (contract, registration, dispatch walk, coverage).
- the README of the code generator `xdl-gradle-plugin`, "The generated Java", at
  `platforms/dsl/xdl-plugins/README.md` — the generated-facade
  data-access shape (which xdl construct becomes which Java accessor), which §3 of this file gives
  as an author needs it.
