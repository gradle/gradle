# xdl-plugins

The module builds the Gradle plugin `xdl-gradle-plugin`, which generates Java from the XDL sources
of a Gradle plugin's project. From the schemas (`.xdls`), it generates typed, read-only Java types,
through which the plugin's reactions read an evaluated configuration. From each plugin descriptor
(`<plugin-id>.xdl`), it registers the plugin in the `gradlePlugin` extension and generates a
carrier class. The carrier ships the plugin's reactions, defaults and presets to each build that
applies the plugin. This README is the plugin's user documentation, for the author of a Gradle
plugin. The reaction model, which reads the generated types, is in
[`platforms/dsl/docs/xdl/gradle-scripting-language.md`](../docs/xdl/gradle-scripting-language.md) §9.

## Applying the plugin

The plugin ships in the XDL-integrated Gradle distribution, in its `lib/plugins/`, as a core
plugin of Gradle does. A build applies it by its id, with no version and no repository. A plugin's
project applies it beside `java-gradle-plugin`:

```kotlin
plugins {
    id("java-gradle-plugin")
    id("xdl-gradle-plugin")
}
```

With these two plugins, the generated types compile into the plugin's jar, the schemas ship in it,
and each plugin descriptor registers its plugin. A library of schemas that other projects import,
with no plugin of its own, applies `java-library` in place of `java-gradle-plugin`. The
distribution also offers a setup with a `build.gradle.xdl` in place of a Kotlin or Groovy build
script. Its `declarative-plugins` settings plugin contributes the `declarativePlugins` project
type, which applies `java-library`, `java-gradle-plugin` and this plugin.

The plugin registers the task `xdlCodegen` on every project that applies it. When the project
applies the `java` plugin, as `java-library` and `java-gradle-plugin` do, the plugin also:

- adds the `java/` subdirectory of the task's output to the `main` source set as a source
  directory, and its `resources/` subdirectory as a resource directory. Gradle runs `xdlCodegen`
  before a task that reads the source set, such as `compileJava`;
- adds `gradleApi()` to `compileOnly`. The generated Java references
  `org.gradle.api.provider.Provider` and the types of `org.gradle.api.xdl`, which the Gradle API
  of the XDL-integrated distribution holds. The project declares no dependency on
  `xdl-api`;
- gives `xdlCodegen` the schemas and the plugin descriptors of the jars on the runtime classpath
  (see "Schemas from other projects");
- sets the `options.encoding` of `compileJava` and of `javadoc` to UTF-8, the charset of the
  generated files, when the build sets none. A build that sets an encoding keeps it.

When the project applies `java-gradle-plugin`, each plugin descriptor also registers its plugin
(see "Registration"). A project without the `java` plugin gets the task and none of the rest.

The generated Java uses records, sealed interfaces and `switch` expressions, so it compiles with
Java 17 or later.

## The `xdlCodegen` task

### Inputs

Put the schemas and the plugin descriptors directly in `src/main/xdl/`. The task reads only the
files directly in that directory, and no subdirectory. Each `*.xdls` file is a schema, and each
`*.xdl` file is a plugin descriptor.

You can apply the plugin before you create `src/main/xdl/`. If the directory is missing or
contains no files, Gradle skips code generation. On a clean build, `xdlCodegen` reports
`NO-SOURCE`. Run `./gradlew xdlCodegen --info` to see why Gradle skipped generation or
cleaned up previous output.

A build script configures the task by its type, `xdl.gradleplugin.XdlCodegenTask`:

```kotlin
tasks.named<xdl.gradleplugin.XdlCodegenTask>("xdlCodegen") {
    importedSchemasDir.set(layout.projectDirectory.dir("src/main/xdl-imports"))
}
```

| Property | Default | Meaning |
|---|---|---|
| `schemasDir` | `src/main/xdl` | The schemas and the plugin descriptors to generate from. The task reads only the files directly in it. |
| `outputDir` | `build/generated/xdl` | The directory that the task writes (see "Output"). |
| `importedSchemasDir` | none | An optional directory of library schemas, which resolve references and generate nothing. The task reads only the `.xdls` files directly in it. |
| `importedSchemaDirectories` | in a Java project, the schemas of the jars on the runtime classpath | Library schemas from jars, which resolve references and generate nothing. |
| `dependencyClasspath` | in a Java project, the runtime classpath | The jars against which the task checks the `plugins` and the preset references of each plugin descriptor. |

In a project that applies `java-gradle-plugin`, keep the plugin descriptors in `src/main/xdl/`.
The plugin reads the registrations when the project has applied both plugins, which a `plugins`
block does before the body of the build script runs. A `schemasDir` that the build script sets
then applies to the task, and so to the carriers, but not to the registrations.

### Output

The task writes two subdirectories of `outputDir`:

- `java/`, the generated Java. It holds a file for each type that the schemas declare, a
  transparent alias excepted, in the directory of its package (see "The generated Java"). It also
  holds a carrier for each plugin descriptor, in a package derived from its plugin id (see "The
  carrier").
- `resources/META-INF/xdl/`, the schemas and the plugin descriptors of `schemasDir`, copied as they
  are. A build whose settings classpath holds the plugin's jar reads its schemas there. The
  `xdlCodegen` task of a project that depends on the jar reads its schemas and its plugin
  descriptors there.

A run that finds a schema or a plugin descriptor deletes both subdirectories and writes them
again. A type removed from a schema then disappears from the output. In a Java project with the
default `outputDir`, Gradle cleans up the previous output when you remove the last file from
`schemasDir` or delete the directory.

If other files remain, such as a `.gitkeep`, the task still runs. When it finds neither a schema
nor a plugin descriptor, it logs `No .xdls schemas or .xdl configs found under <dir>; nothing to generate.`
and keeps the previous output. Run `clean` to keep that output out of the jar.

An error in a schema or a plugin descriptor fails the task before it changes the output (see
"Errors"). A successful run logs one line, such as:

```
xdlCodegen: wrote 3 Java files (2 facades); packed 2 files
```

The first count includes the carriers. The second is the number of types generated from the
schemas, unions and values included, without the carriers. The third is the number of files
copied to `resources/META-INF/xdl/`.

The task logs each warning at the WARN level, and a warning never fails it (see "Warnings"). The
task is cacheable and compatible with the configuration cache. A run that Gradle finds up to date,
or takes from the build cache, logs no warning.

### Schemas from other projects

A schema can import a package that a dependency of the project declares. The dependency's jar must
pack its schemas, as a jar built with this plugin does. In a Java project, the plugin extracts
the schemas of each jar on the runtime classpath, and the task resolves references against them.
Here `:base` applies `xdl-gradle-plugin` too:

```kotlin
plugins {
    id("java-library")
    id("xdl-gradle-plugin")
}

dependencies {
    api(project(":base"))
}
```

A schema of this project can then import a package of `:base`, and carry one of its traits. The
schemas of a dependency generate nothing in this project. Their types are compiled in the
dependency's jar. The generated Java imports them, or writes a type by its qualified name when its
simple name is taken.

The plugin takes the schemas from the runtime classpath, and not from the compile classpath. A
schema of a dependency can import the schemas of the dependency's own dependencies,
`implementation` ones included. The settings classpath of a consuming build holds them too. javac,
however, compiles the generated Java against the compile classpath, which must hold each type that
the Java references, and its supertypes. So declare with `api` a dependency whose types the
project's schemas use. A project that depends on this one then compiles its own generated Java.

For schemas that travel in no jar, set `importedSchemasDir` (see "Inputs"). Its schemas resolve
references and generate nothing, as those of a jar do. The project puts their compiled types on
its compile classpath with an ordinary dependency.

Each run also resolves against the bootstrap schema of the Gradle integration, whose package is
`xdl.gradle.bootstrap`, and which generates nothing. A schema can import that package and extend
the `Settings` root, such as with `extension Greeting for Settings { … }`.

## Plugin descriptors

A plugin descriptor is a configuration file of `schemasDir` named `<plugin-id>.xdl`, whose file
name gives the id of its plugin. A project holds one descriptor for each plugin it ships, and may
hold descriptors and no schema, when its types all come from dependencies. A descriptor is a body
of the bootstrap root `PluginDescriptor`, written `plugin { … }`:

```configuration
plugin {
  displayName "Greeting"
  description "Adds a greeting to your build."
  tags ["greeting"]
  reactions [:com.example.greeting.GreetingReaction]
  plugins ["com.example.base"]
  defaults [
    app { version 1 }
  ]
  presets [
    pinned: app { version 2 }
  ]
}
```

Its rules name `app`, the root of the example schema of "Facades".

| Field | Type | Meaning |
|---|---|---|
| `implementationClass` | `PluginClassRef?` | The class of the plugin, when it is not the carrier (see "The carrier"). |
| `displayName` | `String?` | The display name of the plugin in the `gradlePlugin` extension. |
| `description` | `String?` | The description of the plugin in the `gradlePlugin` extension. |
| `tags` | `[String]?` | The tags of the plugin in the `gradlePlugin` extension. |
| `reactions` | `[ReactionClassRef]?` | The reaction classes that the carrier binds. |
| `plugins` | `[String]?` | The ids of the plugins that this plugin depends on. |
| `defaults` | `[default]?` | The defaults rules of the plugin. |
| `presets` | `[String: default]?` | The presets of the plugin, defaults rules by name. |

The editor shows each field's documentation, from the bootstrap schema. The design of the
descriptors and their carriers, with its reasons, is in
[`platforms/dsl/docs/xdl/gradle-scripting-language.md`](../docs/xdl/gradle-scripting-language.md)
§9.3c. A plugin that `plugins` lists:

- is applied with this plugin by each build that applies this plugin;
- has defaults that the defaults of this plugin override where the two conflict, unless a cycle
  of `plugins` lists joins the two plugins;
- has presets that the rules of this plugin may reference;
- fires its reactions before those of this plugin, unless a cycle of `plugins` lists joins them.

The heads of the rules in `defaults` and `presets` resolve against every schema of the run, the
libraries and the bootstrap schema included. Each consuming build resolves them again, against its
own schemas. There, a bare head is ambiguous when another declaration of that build matches it
too. A head in which the declared name is written with its package, such as
`com.example.greeting.App { … }`, names one declaration in every build
(`docs/specs/defaults-as-typed-data.md` §3.1).

When a schema on the classpath declares another root with the block name `plugin`, the bare head
`plugin { … }` is ambiguous, and the task reports it. Write the qualified head
`xdl.gradle.bootstrap.plugin { … }` instead. The task reads a dependency's descriptor as a
descriptor whatever its head, so its rules still count.

### Registration

When the project applies `java-gradle-plugin`, each descriptor in `src/main/xdl/` declares its
plugin in the `gradlePlugin` extension, in the order of the file names. The declaration takes the
plugin id from the file name, and `displayName`, `description` and `tags` from the descriptor. A
plugin's author declares each plugin once, in its descriptor. `java-gradle-plugin` then writes the
Gradle plugin descriptor, `META-INF/gradle-plugins/<plugin-id>.properties`, into the jar. Its
implementation class is the descriptor's `implementationClass`, else the carrier.

A descriptor that does not parse declares no plugin, and `xdlCodegen` reports its error. A
descriptor with no body declares no plugin either.

The plugin reads the registrations through a `ValueSource`, which the configuration cache tracks
by its value, and not by the descriptor files. A descriptor edit that changes no registration,
such as an edit of its `defaults`, reuses the configuration cache. An edit of its `displayName`
configures the build again.

### The carrier

For each descriptor, `xdlCodegen` generates a carrier class, a `Plugin<Settings>` whose `apply`
does nothing. Its annotations hold what a consuming build reads of the plugin. The descriptor
above, `com.example.greeting.xdl`, gives:

```java
package com.example.greeting.xdl;

@org.gradle.api.xdl.PluginDefaults(
    pluginId = "com.example.greeting",
    defaults = "defaults [\n    app { version 1 }\n  ]",
    presets = "presets [\n    pinned: app { version 2 }\n  ]",
    dependsOn = {"com.example.base"}
)
@org.gradle.api.xdl.BindReaction(com.example.greeting.GreetingReaction.class)
public class GreetingPlugin implements org.gradle.api.Plugin<org.gradle.api.initialization.Settings> {
    @Override
    public void apply(org.gradle.api.initialization.Settings settings) {}
}
```

The `@PluginDefaults` holds the text of the `defaults` and `presets` fields, and the ids of
`plugins`, sorted, when there are some. Each element of `reactions` is a `@BindReaction`. A
consuming build reads them only from a carrier that it applies. The Javadoc of `PluginDefaults`
and `BindReaction`, in `org.gradle.api.xdl`, states what it does with them.

The carrier's package comes from its plugin id, and its class is the id's last segment, PascalCased,
plus `Plugin`. The generator takes the id's `.`-segments, escapes each to a legal Java identifier,
and adds a trailing `xdl` segment. So `com.example.greeting` gives
`com.example.greeting.xdl.GreetingPlugin`. The package escaping is injective — `-` becomes `$h$`, a
Java-keyword segment is prefixed `$k$`, a leading-digit segment `$n$`, and `_` is left as is — so
`a-b` and `a_b` give the distinct `a$h$b.xdl.ABPlugin` and `a_b.xdl.ABPlugin`, and no two ids share a
carrier class, even where the simple names coincide. (A last segment that starts with a digit would
start the class name with a digit, which Java forbids, so it is prefixed with `_`.)

Without `implementationClass`, the carrier is the class of the plugin, and the registration names
it. With `implementationClass`, the registration names that class, a top-level class that
implements `Plugin<Settings>`. That class must apply the carrier. Otherwise a consuming build never
reads the reactions, the defaults and the presets of the descriptor, and reports no error:

```java
public class GreetingPlugin implements Plugin<Settings> {
    @Override
    public void apply(Settings settings) {
        settings.getPluginManager().apply(com.example.greeting.xdl.GreetingPlugin.class);
        // The plugin's own setup.
    }
}
```

The carrier naming is injective, and two descriptors of one project have distinct ids (their file
names differ), so distinct plugins never share a carrier class — within a project or across the
plugins on the classpath.

A carrier's package is derived from its plugin id, so each plugin's carriers sit under their own id.
A schema may declare a type there, unless the type's file would have the path of a carrier (see
"Errors").

### What the task checks in a descriptor

The task checks each descriptor before it writes anything. A malformed descriptor then fails the
build of the plugin, and not a build that applies the plugin. The task checks:

- the descriptor, against every schema of the run, the libraries and the bootstrap schema
  included. An unknown field, a value of a wrong type, or a rule whose head names no declaration
  is an error;
- each id of `plugins`, which must be the id of a plugin on the dependency classpath, or of another
  descriptor of the project. A jar declares a plugin by a packed `META-INF/xdl/<plugin-id>.xdl`, or
  by a Gradle plugin descriptor, `META-INF/gradle-plugins/<plugin-id>.properties`. A descriptor
  cannot list its own plugin. When a jar and another descriptor of the project declare one id, the
  task reads the project's descriptor;
- each preset reference in the rules of the descriptor. It may name a preset of the plugin
  itself, or of a plugin that its own `plugins` lists. The presets of a plugin that only a listed
  plugin lists are not visible
  (`docs/specs/presets-spec.md` §15.1);
- `implementationClass` and each element of `reactions`, which must be Java class names (see
  "Class references");
- the defaults and the presets of the descriptor, composed with those of each plugin that its
  `plugins` list reaches, transitively. A consuming build composes them in the same way. An error
  of that composition is reported in the descriptor that holds it, a dependency's included.

The task parses every descriptor before it checks one, so a descriptor that does not parse fails
the task first. It then checks the descriptors in the order of their file names. It reports one
error of the first descriptor that has one, and stops. It reports no warning of the composition,
such as a conflict between the defaults of two plugins. A consuming build composes the descriptors
again, and reports the warnings of its composition.

### Class references

`implementationClass` and each element of `reactions` are class references (`ClassRef`). A class
reference is a symbol that holds the fully qualified name of a class as Java source writes it, such
as `:com.example.greeting.GreetingReaction`. The toolchain maps a reference to its class, and never
searches for it. An element of `reactions` becomes `@BindReaction(<name>.class)` on the carrier,
which javac resolves. A consuming build loads `implementationClass` with `Class.forName`. So a
nested class, `:com.example.Outer.Inner`, works in `reactions`. The task accepts it in
`implementationClass` too, where a consuming build then fails to load it. A binary name, with a
`$`, is not a class reference.

The task refuses a name that Java cannot spell, located at the reference. Each segment must be an
ASCII Java identifier, and not a keyword, `true`, `false`, `null` or `_`. The last segment must
not be `var`, `yield`, `record`, `sealed` or `permits`. The editor reports the same error, in the
same words:

```
com.example.foo.xdl:2:23:class reference ':my-plugin.Foo' is not a valid Java class name: segment 'my-plugin' is not a Java identifier; a ClassRef is a class's fully-qualified name as written in Java source
```

## The generated Java

Each declaration of a schema that generates a type gives one Java file, in the Java package of
the schema's `package`. Its doc comment comes from the declaration's XDL doc comment (see "Doc
comments"). The design of these types, with its reasons, is in
[`platforms/dsl/docs/xdl/gradle-scripting-language.md`](../docs/xdl/gradle-scripting-language.md)
§9.3b.

| Declaration | Java |
|---|---|
| `trait C { … }` | `interface C extends Facade` |
| `root T with C { t { … } }` | `interface T extends RootFacade, C` |
| `extension E with C for X { e { … } }` | `interface E extends ExtensionFacade, C`. The `for` target is not a supertype. |
| `record R { … }` | `interface R extends Facade`, or the traits of its `with` clause when it has one. It also extends each union that permits it (see "Unions"). |
| `type P = Int where it in 1..65535`, a refinement | `record P(int value)` |
| `type L = Symbol where it in [:info, :warn]` | `enum L` (see "Enums") |
| `type U = A \| B`, a union | `sealed interface U` (see "Unions") |
| `type X = [String]`, any other alias | No file. A use of `X` is a use of `[String]`. |

The interfaces of roots, extensions, records and traits are facades. They carry the marker
`org.gradle.api.xdl.Facade`, the mark of a type that a reaction binds to. Refinements, enums and
the records nested in a union are values. A value carries no marker, and neither does a union.

### Facades

A facade has an accessor for each property, its own and those of its traits:

```schema
package com.example.greeting

trait HasName {
  name: String
}

record Dep {
  group: String
  version: String?
}

root App with HasName {
  app {
    version: Int
    deps: [Dep]
    main: Dep
    backup: Dep?
  }
}
```

gives, with its imports left out:

```java
public interface App extends RootFacade, HasName {
    Provider<Integer> version();

    Provider<List<Dep>> deps();

    Dep main();

    Provider<Dep> backup();

    static App from(ConfigurationNode node$, ProviderFactory providers$) {
        return new App.Impl$(node$, providers$);
    }

    final class Impl$ implements App {
        // The fields, a private constructor that reads them from the node, and the accessors.
    }
}
```

`name()` is in `HasName`, which `App` extends. A root, extension or record facade declares
`static X from(ConfigurationNode, ProviderFactory)`, which the Gradle runtime calls to build the
facade of an evaluated node. A reaction receives the facade that the runtime builds. The facade
nests its implementation, `Impl$`, whose constructor is private. A trait facade is only a
supertype, with no `from` and no implementation.

The implementation reads each value of the node when the runtime builds the facade, and keeps no
node. A `Provider` of a facade returns the value read then.

A property typed `[default]` or `[String: default]` holds rules, which the composition of defaults
reads. Its facade has no accessor for it. The bootstrap traits that hold such a property,
`Defaults` and `Presets`, are not supertypes of a facade. Write the list or map type on the
property itself. With a transparent alias, such as `defaults: Rules?` with `type Rules =
[default]`, the facade gets an accessor over a type `default_`, and javac fails. When the package
declares a type named `default`, the facade compiles, and its accessor reads the rules as that
type.

### Accessors

Every accessor returns a `Provider`, except that of a required property of a record type, which
returns the facade of the record:

| Property type | Accessor type |
|---|---|
| `Bool`, `Int`, `Float` | `Provider<Boolean>`, `Provider<Integer>`, `Provider<Double>` |
| `String`, `Symbol` | `Provider<String>`, a symbol without its leading `:` |
| a record `R`, required | `R` |
| a record `R`, optional | `Provider<R>` |
| a refinement `P`, an enum `L` or a union `U` | `Provider<P>`, `Provider<L>` or `Provider<U>` |
| `[E]` | `Provider<List<E'>>` |
| `[K: V]` | `Provider<Map<K', V'>>` |
| a transparent alias | the accessor of the type that it names |

In a list or a map, `E'`, `K'` and `V'` are the Java types of the elements, the keys and the
values. A primitive is boxed, as `Integer`, a `Symbol` is a `String`, and a record is its facade.
A refinement, an enum or a union is its generated type, and a list or a map is a `List` or a
`Map`. A map key is a primitive type or a refinement of one
(`docs/specs/map-key-types.md` §1).

An optional property has the accessor of a required one, except a record's. When the
configuration leaves it out, its provider has no value, so `isPresent()` returns false and
`getOrNull()` returns null. A property with a schema default always has a value, since the
evaluation applies the default. The generated Java holds no default.

### Refinements

A refinement is a Java `record` with one component, `value`:

```java
/// A TCP port.
public record Port(int value) {
    public static Port from(ConfigurationNode node$) {
        return new Port(node$.asInt());
    }
}
```

The component is an `int`, a `double` or a `boolean` for an `Int`, `Float` or `Bool` base. It is
a `String` for a `String` or `Symbol` base. A refinement of `Symbol` whose predicate is not a set,
such as `where it == :on`, is a record over a `String` too. The record does not check the
predicate, which the evaluation of the configuration checks, located at the value. So
`new Port(-1)` compiles.

### Enums

A refinement of `Symbol` by a set, `where it in [...]`, is a Java `enum`:

```schema
/// How chatty the build is.
type Level = Symbol where it in [:info, :warn, :for, :log-all]
```

gives:

```java
/// How chatty the build is.
public enum Level {
    info,
    warn,

    /// xdl symbol `for`.
    for_,

    /// xdl symbol `log-all`.
    logAll;

    /// The xdl symbol this constant stands for, as a configuration writes it (without the leading `:`).
    @Override public String toString() {
        return switch (this) {
            case info -> "info";
            case warn -> "warn";
            case for_ -> "for";
            case logAll -> "log-all";
        };
    }

    public static Level from(ConfigurationNode node$) {
        return switch (node$.asString()) {
            case "info" -> info;
            case "warn" -> warn;
            case "for" -> for_;
            case "log-all" -> logAll;
            default -> throw new IllegalStateException("unexpected Level symbol: " + node$.asString());
        };
    }
}
```

The constants follow the order of the set, and a member that the set repeats gives one constant.
`toString()` returns the symbol as it is written in a configuration, without its `:`. `name()`
returns the Java name, which differs for a mapped or an escaped constant (see "Java names").

### Unions

A union alias is a `sealed interface`, whose `static from` returns the branch that the evaluated
value resolved to. Each branch is a type that the union permits:

- A record branch is permitted directly when this run generates its facade in the union's
  package. The facade is declared `non-sealed` and extends the union.
- A refinement or enum branch is permitted directly when this run generates it in the union's
  package. It implements the union.
- A primitive branch is a record nested in the union, named after its kind: `BoolValue(boolean
  value)`, `IntValue(int value)`, `FloatValue(double value)`, `StringValue(String value)` or
  `SymbolValue(String value)`.
- A list branch is a nested `ListValue(List<E> value)`, and a map branch a nested
  `MapValue(Map<K, V> value)`. A union has at most one of each.
- A record, refinement or enum branch of another package, or of a library schema, is a nested
  record named after its label, `<Label>Value`. The record holds the branch's own type. Java lets a
  sealed interface permit only a subtype of its own package, and a type compiled in another build
  does not extend the union.

In this example, `Local` is in the union's package and `Remote` in another:

```schema
package org.a
import org.b

record Local {
  n: Int
}

type Choice = Local | Remote | Int
```

```java
public sealed interface Choice permits Local, Choice.RemoteValue, Choice.IntValue {
    record RemoteValue(Remote value) implements Choice {
        public static RemoteValue from(ConfigurationNode node$, ProviderFactory providers$) {
            return new RemoteValue(Remote.from(node$, providers$));
        }
    }

    record IntValue(int value) implements Choice {
        public static IntValue from(ConfigurationNode node$) {
            return new IntValue(node$.asInt());
        }
    }

    static Choice from(ConfigurationNode node$, ProviderFactory providers$) {
        return switch (node$.resolvedBranch()) {
            case "Local" -> Local.from(node$, providers$);
            case "Remote" -> Choice.RemoteValue.from(node$, providers$);
            case "Int" -> Choice.IntValue.from(node$);
            default -> throw new IllegalStateException("unexpected Choice branch: " + node$.resolvedBranch());
        };
    }
}
```

`Local` is declared `public non-sealed interface Local extends Facade, Choice`. `Remote` keeps its
own supertypes. On Java 21 or later, a reaction can match a `Choice` with a `switch` over the
permitted types, such as `case Choice.RemoteValue(Remote remote) -> …`.

The generated `from` switches on the label that `ConfigurationNode.resolvedBranch()` returns, and
that the Javadoc of that method states:

| Branch | Label |
|---|---|
| a record | its simple name, such as `"FileSink"`. An alias of the record does not change it. |
| a refinement or an enum | the name of the alias as it is written in the union. With `type AP = Port`, a branch `AP` has the label `"AP"`. |
| a primitive | its kind, such as `"Int"` |
| a list | `"[]"` |
| a map | `"[:]"` |

A union alias used as a branch adds its own branches, so `type A = Int | String` and
`type B = A | Bool` give `B` three nested records and no `A` branch. The labels of one union are
distinct, and a type that two composed unions share is one branch
(`docs/specs/union-branches.md` §1 and §2).

### Equality and `from`

A refinement record, and each record nested in a union, compares by its component, and its
`toString()` is that of a record, such as `Port[value=8080]`. Two values of different types are
never equal, whatever their components. A `Float` component compares as `Double.compare` does, so
`NaN` equals `NaN`, and `0.0` does not equal `-0.0`. An enum constant, and the implementation of a
facade, compare by identity.

The `from` of a value or a union takes only the node when nothing in it is a record, such as
`Port.from(node)`. Then `Port::from` reads the elements of a `[Port]`. The `from` of a facade, and
of a type that holds a record, such as a union with a record branch, takes a `ProviderFactory` too.

## Java names

The design of the names below, with its reasons, is in
`docs/specs/generated-java-names.md`. It gives
the escape in §2, the names that end in `$` in §3 and the enum constants in §4. It gives the
records of a union in §5 and the spelling of a reference in §6.

### Escaped names

A schema name that Java reserves, or that ends in `_`, takes one more `_` in Java. The rule is the
same for a type and its file, an accessor and an enum constant:

| Schema | Java |
|---|---|
| a property `for` | `for_()` |
| a property `for_` | `for__()` |
| a record `record` | `interface record_`, in `record_.java` |
| a property `hashCode` | `hashCode_()` |
| a record `IntValue` | `interface IntValue_` |
| a property `foo` | `foo()` |

The reserved names are the Java keywords and `_`, and `true`, `false` and `null`. They include the
restricted identifiers `var`, `yield`, `record`, `sealed` and `permits`, and the methods of
`java.lang.Object` that take no argument. They also include the names of the records that a union
nests: `BoolValue`, `IntValue`, `FloatValue`, `StringValue`, `SymbolValue`, `ListValue` and
`MapValue`. A Kotlin keyword is not escaped; a Kotlin caller writes it in backticks. The generated
doc comment of an escaped element names its schema name, such as ``/// xdl property `for`.``

The schema name is still written in a configuration, and the generated code reads the data by it,
such as `node$.field("for")`. The `case` labels of a union's `from` are schema names too. The class
of a facade is the escaped schema name in the schema's package, which the Gradle runtime computes
from the declaration's qualified name.

### Enum constants

A symbol may hold `.` and `-`, which a Java name may not. The name of an enum constant maps them:

- A `-` is dropped, and the letter after it uppercased. So `:reject-all` gives `rejectAll`, and
  `:a-1` gives `a1`.
- A `.` becomes `_`. So `:a.b` gives `a_b`.
- The result is then escaped as above. So `:for` gives `for_`, and `:a.` gives `a__`.

The generated doc comment of a constant whose name differs from its symbol names the symbol, such
as ``/// xdl symbol `reject-all`.`` Two members of one set that map to one constant are an error,
such as `[:a.b, :a_b]`.

### The records that a union nests

A union nests records with fixed names, `IntValue`, `ListValue` and the like (see "Unions"). A
branch of another package takes the record `<Label>Value`, escaped, so a branch `List` takes
`ListValue_`, and leaves `ListValue` to the list branch.

### Packages

A package is never escaped. A package segment that Java refuses is an error, in a schema's
`package` and in the package of a referenced type alike. Java refuses a keyword, `true`, `false`,
`null` and `_`. A restricted identifier is a valid segment, so `package var.record.sealed` is
valid.

### Names that end in `$`

The generated code names its own variables with a `$` at the end. They are `node$`,
`providers$`, the lambda parameters `n$`, `n1$` and so on, and the fields and locals of `Impl$`. A
record nested in a union may name a type `value` in its `from`. The union then holds that code in
a private method, such as `ListValue$extract`. No schema name holds a `$`, so these names never
take a schema name. Code outside a facade names none of them. `Impl$` is public, since Java makes
each member of an interface public, and is not API.

### Names shared with other types

The generated Java writes some Gradle and JDK types by their simple names: `Provider`,
`ProviderFactory`, `List`, `Map`, `ConfigurationNode`, `Facade`, `RootFacade` and
`ExtensionFacade`. A schema type with one of these names is written by its qualified name in the
other files. In its own file, the Gradle or JDK type is written by its qualified name. Two
referenced types of one simple name, from two packages, give an import of the first and the
qualified name of the second.

## Doc comments

An XDL doc comment of a schema (`///`) becomes a JEP 467 Markdown doc comment (`///` lines) of
the generated type or accessor. javac reads a `///` line as a comment at every Java release, and
javadoc renders it from JDK 23 on. A doc comment is Markdown, so the generator copies its text,
and escapes in prose only what javadoc reads beyond CommonMark:

| Written | Generated |
|---|---|
| a `[` that opens no doc reference that the generator translates, such as `[Nope]` or the list type `[T]` | `\[` |
| `{@`, which opens an inline tag | `{&#64;` |
| a `@` at the start of a line, which opens a block tag | `&#64;` |

The generator escapes nothing in a code span or a fenced code block. It copies an inline link,
`[Label](url)`, and an image, `![alt](src)`, unchanged, so a URL reaches javadoc as written. It also
copies, inside such a link, a `{@`, a reference form such as `[Name]` in its label, and a
line-leading `@` in its label. javadoc reads each of them as a tag or a reference, so keep them out
of a link. The rest of the Markdown reaches javadoc as it is written: headings, lists, tables, block
quotes, HTML, entities and the author's own escapes.

The doc comment of a branch of a union goes on the record that the union nests for it. A branch
that the union permits is a type declared elsewhere, with its own doc comment, so the generator
writes the branch's doc comment nowhere.

The generator drops each carriage return of a doc comment, and writes as `\u005cu` each `\u` that
javac would read as a Unicode escape. javac reads the six characters that the author wrote, in code
spans too, where a Unicode escape would otherwise change the text or end the comment. The generated
files are UTF-8, which the plugin sets as the encoding of `compileJava` and `javadoc` (see
"Applying the plugin").

The form of the generated doc comment, its escapes and its lexical pass, with their reasons, are in
`docs/specs/xdls-doc-references.md` §10.

### Doc references

A doc reference that resolves becomes a javadoc link in the two-part form `[display][target]`. The
display is the author's text, and the target is the Java element. The forms of a doc reference and
their resolution are in
`docs/specs/xdls-doc-references.md` §2 and §3.

| Written in the schema | Generated |
|---|---|
| `[Decl]`, a root, extension, record, trait, union or refinement | `[Decl][Decl]`, or `[Decl][a.b.Decl]` when `Decl` is in another package. The generator adds no import. |
| `[prop]` in the doc comment of `Decl` or of its properties, and `[Decl.prop]` there | `[prop][#prop()]`, `[Decl.prop][#prop()]` |
| `[Decl.prop]` elsewhere | `[Decl.prop][Decl#prop()]`, also for a property that `Decl` takes from a trait |
| `[Union.Int]`, a primitive branch | `[Union.Int][Union.IntValue]` |
| `[Union.[]]` and `[Union.[:]]`, the list and the map branch | `[Union.[]][Union.ListValue]` and `[Union.[:]][Union.MapValue]` |
| `[Union.Rec]`, a branch that the union permits | `[Union.Rec][Rec]`, the branch's own type |
| `[Union.Rec]`, a branch of another package | `[Union.Rec][Union.RecValue]` |
| `[root:javaLib]`, `[extension:hotReload]` | `[javaLib][JavaLibrary]`, `[hotReload][HotReload]`. The kind prefix is dropped. |
| `[text][Name]` | `[text][<target>]` |
| `[defaults]`, a property typed `[default]` or `[String: default]` | `_defaults (schema only)_`, in italics, with no link, since the facade has no accessor for it |

The target holds the escaped Java name, and the display the schema name, so `[for]` reads "for"
and links to `for_()`. A reference to a transparent alias, which generates no type, stays text. So
does a reference to a type of a package that Java cannot spell. An alias of a refinement or of a
union, such as `type AP = Port`, generates no type either. A reference to it is still linked, as
`[AP][AP]`, and `javadoc -Xdoclint` then reports `reference not found`.

A reference that resolves to nothing, or to several declarations, stays text, and the task logs a
warning. The generation never fails on a doc reference.

## Warnings

The task logs each warning as `<file>:<line>:<column>:<message>`, and never fails on one:

- a doc reference of a schema of `schemasDir` that resolves to nothing, or to several
  declarations, in the words that the editor uses:

  ```
  demo.xdls:5:19:unresolved doc reference 'Nope'
  ```

- a root of `schemasDir` whose block name another root of the schemas declares too. In a top-level
  body of a consuming build, the block name must then be written qualified by its package, as the
  warning says:

  ```
  schema.xdls:4:3:roots 'org.lib.LibraryOfJava' (at lib.xdls:4:3) and 'org.example.JavaLibrary' (at schema.xdls:4:3) both declare block name 'javaLib'; a top-level body must write it qualified, as 'org.example.javaLib' or 'org.lib.javaLib'
  ```

  The task warns at a root of `schemasDir` only, and never at a library's
  (`docs/specs/root-block-names.md` §4.1).

## Errors

The task reports one error and stops. The error is located as `<file>:<line>:<column>:<message>`.
Gradle shows it under `Execution failed for task ':xdlCodegen'`. Fix it and run the task again.

### Errors of the language

A schema that does not parse, or that the registry refuses, is an error of the language. The
editor reports it too, in the same words, and the language's rules say what to change:

```
demo.xdls:4:6:unresolved reference 'Strin'
schema.xdls:5:21:unexpected '|'; union types must be declared via 'type' alias
```

The registry refuses, for example:

- two declarations of one name;
- an unresolved reference;
- a union with two branches of one label or one shape;
- a map key that is not a primitive type or a refinement of one.

An error in a schema of a library, from a jar or from `importedSchemasDir`, is located in that
schema, such as `<jar>!META-INF/xdl/base.xdls`.

### Errors of a plugin descriptor

A descriptor that does not parse, or that fails a check (see "What the task checks in a
descriptor"):

| Message | What to do |
|---|---|
| `unknown property 'displayNam'; did you mean 'displayName'?` | Correct the field. |
| `unknown target 'ap' in a defaults rule; did you mean one of 'app', 'App', 'Dep'?` | Correct the head of the rule. |
| `plugin id 'com.example.bse' does not resolve on this plugin's dependency classpath or its sibling configs; did you mean 'com.example.base'?` | Correct the id, or add a dependency on the plugin's jar. |
| `plugin 'com.example.app' cannot declare itself` | Remove the plugin's own id from `plugins`. |
| `preset 'basePreset' is defined by plugin 'com.example.base', which this plugin does not declare; add it to plugins [ … ] to reference it` | Add the plugin to `plugins`. |
| `class reference ':my-plugin.Foo' is not a valid Java class name: …` | Write the class's name as Java source writes it (see "Class references"). |
| `ambiguous block name 'plugin': …; qualify it as 'dep.plugin' or 'xdl.gradle.bootstrap.plugin'` | Head the descriptor `xdl.gradle.bootstrap.plugin { … }`. |
| `plugin id 'a/b' has a character outside 'A-Z a-z 0-9 . _ -', or an empty segment; the carrier class derived from it would not be a legal Java name` | Rename the descriptor so its id (its file name without `.xdl`) is in the plugin-id grammar. |

### Refusals of the generator

The generator refuses some schemas that the language accepts. For each of the first six refusals
of the table, Java cannot express the code that the generator would write. The seventh keeps the
path of a carrier, and the last protects the builds that apply the plugin. Each refusal is located
in the schema:

| Refusal | What to do |
|---|---|
| `package segment 'for' is not a valid Java package name; facades cannot be generated under it` | Rename the package segment. |
| `type 'Foreign' is declared in package 'new.lib', whose segment 'new' is not a valid Java package name; facades cannot reference it` | Rename the library's package segment, or reference another type. |
| `'libp.Foo' cannot be spelled from 'T': its first segment 'libp' names the type 'app.libp' …` | The generated code must write a type by its qualified name, whose first segment another type in scope has. Rename the type or the package segment, as the message says. |
| `union 'RecValue' carries its branch 'Rec' in a nested record named 'RecValue', which repeats the union's own Java name; …` | Rename the union, or the type of the branch. |
| `'RecValue' is a branch of a union that generates a nested type of the same name, …` | A type in the default package that a nested record hides. Move it into a package, or rename it. |
| `symbol ':a_b' maps to the Java enum constant 'a_b', which ':a.b' already maps to; …` | Rename one of the two members (see "Enum constants"). |
| `the facade for 'MyPlugin' would be written to 'my/xdl/MyPlugin.java', where codegen generates a plugin carrier from a '<plugin-id>.xdl' descriptor; …` | Declare the type in another package. |
| `block name 'settings' is the Gradle bootstrap's ('xdl.gradle.bootstrap.Settings'); every consuming build writes it, so a plugin root must choose another block name` | Choose another block name for the root. A consuming build writes `settings { … }` and `plugin { … }` bare, where a second root of the block name would make the head ambiguous. |

### Generated Java that is wrong

Some schemas generate Java, in `build/generated/xdl/java`, that javac refuses or that binds a name
to the wrong type. The task reports no error for them:

- A schema type named `Integer`, `Boolean`, `Double`, `Override` or `IllegalStateException`, in
  the package of a generated file, or imported and referenced by it. The generated code writes these
  `java.lang` types by their simple names, and the schema type takes their place. Rename the
  type.
- A package whose first segment is the name of a `java.lang` type, such as `Math.util`. javac
  fails when the generated code writes a type of that package by its qualified name. Rename the
  package.
- In a schema with no `package`, a type `Dep` that the schema declares, beside a reference to
  `lib.Dep` of another package. Every reference to `Dep` then names `lib.Dep`, and javac reports
  nothing. Declare the schema in a package.
- A property typed `[default]` or `[String: default]` through a transparent alias (see
  "Facades"). javac fails, or the accessor reads the rules as a type named `default` of the
  package. Write the list or map type on the property.

The first three cases are those of
`docs/specs/generated-java-names.md` §8.

## For maintainers

The plugin's code is in `src/main/kotlin/xdl/gradleplugin/`. Each fact of its design is in the
doc comment of the declaration that makes it true, or in a spec that it cites:

| Fact | Home |
|---|---|
| The plugin, its wiring of a Java project and the registration of the plugin descriptors | `XdlGradlePlugin`, `PluginRegistrationsSource` |
| What a run reads, checks and writes | `CodegenFiles.generate`, and `XdlCodegenTask.run` for a plugin author |
| The run over files that the task calls, which `gradlebuild.xdl-codegen` of this repository also calls, in a worker, for the built-in ecosystems | `CodegenFiles` |
| The inputs of a generation, its refusals and the checks of a plugin descriptor | `Codegen.generate`, `Codegen.generateCarriers` |
| The shape of each generated type | `JavaGenerator`, `TypeRendering`, [`platforms/dsl/docs/xdl/gradle-scripting-language.md`](../docs/xdl/gradle-scripting-language.md) §9.3b |
| The Java names | `docs/specs/generated-java-names.md`, `JavaNames` in `:xdl-conventions` (`docs/specs/conventions-charter.md` §3.1) |
| The doc comments and the doc references | `formatDocComment`, `DocMarkdownEscaper`, `DocReferences`, `docs/specs/xdls-doc-references.md` §5 and §10 |
| The plugin descriptors and their carriers | `CarrierGenerator`, `CarrierNaming`, [`platforms/dsl/docs/xdl/gradle-scripting-language.md`](../docs/xdl/gradle-scripting-language.md) §9.3c |
| How the generator reads a plugin descriptor | `PluginDescriptor` |
| The production dependencies, with the reason for some of them | `build.gradle.kts` |

`./gradlew :xdl-plugins:test` runs the tests in `src/test/kotlin/`. The golden scenarios are
in `src/test/resources/codegen-scenarios/`, under `mapping/`, `docs/`, `errors/` and `realistic/`,
in the format of `ScenarioLoader`. `CodegenGoldenSpec` compares the generated text and each error
with them, and `GoldenCompileSpec` compiles the Java of each golden scenario with javac. Other test
classes, such as `FacadeCompileSpec` and `UnionBranchDispatchSpec`, compile generated Java and read
evaluated values through it. What each test class checks is in its doc comment.

To write the generator's output for each scenario under `build/regen/`, for a maintainer to copy
into the scenario, run (see `ScenarioLoader.regen`):

```
./gradlew :xdl-plugins:test -Dxdl.regen=true --tests "*CodegenGoldenSpec*"
```

The errors are tested where this table says:

| Error | Scenarios or test class |
|---|---|
| a schema that does not parse | `errors/parse-errors.yaml` |
| a refusal of the registry | `mapping/imported-schemas.yaml`, `errors/map-key-types.yaml` |
| a package that Java cannot spell | `errors/java-packages.yaml` |
| a captured first segment | `errors/package-capture.yaml`, `PackageCaptureSweepSpec` |
| a nested record that repeats its union's name, or hides a type of the default package | `errors/union-branches.yaml` |
| two enum members on one constant | `errors/enum-members.yaml` |
| a bootstrap block name | `errors/bootstrap-block-names.yaml` |
| a facade at a carrier's path | `DefaultsValidationSpec` |
| a plugin descriptor | `PresetValidationSpec`, `ClassRefValidationSpec`, `XdlCodegenTaskSpec` |
