# Design spec: Replacing extension types to adopt lazy properties

**Status:** Draft. API names are placeholders, and statements about Gradle's behavior haven't been verified against the codebase, except in [Access attribution](#access-attribution), which is based on reading the code, not on a running prototype.

## Problem

Plugins want to expose `Property<T>` instead of eager getters and setters. Changing a property's type in place breaks compiled callers and source-level reads, sometimes silently in Groovy. Plugin authors need a way to migrate that doesn't break existing builds.

## Goals

- Existing scripts and compiled plugins keep working during the deprecation period.
- Old and new APIs can be used in the same build.
- Any plugin can use the pattern. Adopting it raises the plugin's minimum Gradle version to the one that introduces this feature.
- Users are told what to migrate to, and whether a script or a plugin is responsible.
- Gradle handles the difficult parts. Plugin authors declare the new type and link the old one to it. They don't write delegation or synchronization code.

## Non-goals

- Migrating task types.
- Letting one extension name switch between types.
- Rewriting callers' bytecode.
- Supporting the pattern on Gradle versions older than the one that introduces this feature.

## Design

The plugin adds a **new extension type under a new name**. The old type keeps its API, but becomes an abstract type that Gradle implements at runtime by delegating to the new one. This extends how Gradle already implements managed properties.

```java
public abstract class PublicationSpec {
    public abstract Property<String> getChannel();
}

@Deprecated
@ReplacedByType(value = PublicationSpec.class, removedIn = "3.0")
public abstract class PublishingExtension {
    public abstract String getChannel();
    public abstract void setChannel(String value);
}
```

```java
var spec = extensions.create("publication", PublicationSpec.class);
extensions.create("publishing", PublishingExtension.class, spec);
```

Types without `@ReplacedByType` behave as they do today.

A prototype in the class generator implements this for `Property<T>`, list, set, map, and file properties, nested types, and containers, for abstract classes and interfaces. `ReplacedExtensionIntegrationTest` shows it working from Groovy and Kotlin scripts, and from a plugin compiled against the old concrete class.

The same test runs identical Groovy and Kotlin scripts against the old concrete class and the replaced type, and expects the same output. Two findings:

- **Setting `null`.** `Property.set(null)` restores the convention, but an eager property set to `null` must return `null`. The implemented setters therefore set the new property to an undefined provider.
- **Kotlin compiler warnings.** Deprecating the old type makes Kotlin scripts that use its accessors compile with warnings. Builds that set `org.gradle.kotlin.dsl.allWarningsAsErrors=true` fail until they migrate or turn the setting off.

### Requirements for the old type

1. It is an abstract class or interface, the same kind it was before, so compiled callers keep working.
2. It declares no instance fields or constructors, so it can't hold state that diverges from the new type.
3. Each old property is either abstract or fully implemented. Gradle implements a property only if its getter and setter are both abstract. An abstract property needs a getter, and its setter must accept the type the getter returns. A getter can narrow the return type of an inherited one.
4. Every abstract property has a match on the new type, with the same name and a compatible type.
5. The new type uses managed properties and is unrelated to the old type by inheritance.

Methods with bodies are allowed, and methods that aren't getters or setters must have one. The old type can implement `ExtensionAware` and have `@Inject` getters. `validatePlugins` reports violations when the plugin is built, and Gradle checks again when it first creates an instance of the type. A violation is an error: falling back to regular behavior would silently disconnect the two types.

### Who does what

| Requirement | Handled by |
|---|---|
| Old getters and setters delegate to the new type | Gradle, by implementing the abstract methods at runtime |
| Unset values are returned as `null`, or as the Java default (`false`, `0`) for primitive types, and mutable collections as write-through views | Gradle, in the implemented getters |
| Old and new containers stay in sync | Gradle, in the implemented getters |
| Builds that use only the new type stay lazy | Gradle, by creating old containers on first use |
| Warnings when the old type is used | Gradle, at runtime |
| Old properties are mapped to new ones with the same name | Gradle, when implementing the old type |
| The old type meets the [requirements](#requirements-for-the-old-type) | Gradle, in `validatePlugins` and when creating the extension |
| Designing and naming the new type, making the old type abstract, and bridging any renamed properties | Plugin author |
| Plugin logic and conventions use only the new type | Plugin author |
| While the old type exists, conventions can be read at configuration time, so aren't derived from task outputs | Plugin author. Gradle should explain the cause if reading an old getter fails |

Using the old type may eagerly realize items and query property values in the new type.

### Containers

If the old type exposes `NamedDomainObjectContainer<OldItem>`, the facade holds a second, real container, which Gradle creates and synchronizes when it implements the abstract getter. No public API is needed:

- Each old item is a stateless facade over the new item with the same name.
- Adding or removing an item in either container updates the other.
- The old container is created and synchronized when its getter is first called, so builds that don't use it pay nothing.

This is implemented in the class generator. `ReplacedExtensionContainerIntegrationTest` covers adding, removing, callbacks, and element identity when both containers are used.

- **First use realizes both containers.** From then on, items registered in either one are realized immediately.
- **Callback order.** Creating an item in the old container adds the new item first, so eager callbacks on the new container run before the old item's configuration block.
- **Adding existing objects.** `add` fails for an old item that the old container didn't create.
- **Configuration cache.** Task actions can use the old extension, its nested objects, and its containers. Synchronization isn't stored: the old extension creates its container again when needed, but an old container captured directly can't create elements after it is loaded.
- **Unsupported types.** Only `NamedDomainObjectContainer` is synchronized, not polymorphic containers or other domain object collections.

**Reusing names isn't a supported use case.** Synchronization makes no guarantees about removing an item and then adding another with the same name, and does nothing special to prevent it. [#15132](https://github.com/gradle/gradle/issues/15132) proposes forbidding this in all named containers.

Related bug, outside this design: if a container has an eager callback, `size()` and `names` still include a removed item that was added with `register`.

### `@ReplacedByType`

This is a new annotation for types. The existing `org.gradle.api.model.ReplacedBy` doesn't fit: it applies only to methods and fields, and names a replacement property on the same type.

- `value` is the replacement type. `removedIn` is the **plugin** version that removes the old type.
- It can be used on extension types and on types nested in them, such as container items. Gradle implements and validates nested types too. Usage warnings apply only to registered extensions, where Gradle sees the lookup.
- For extensions, Gradle reads it from the public type, for both `create` and `add`.
- `@Deprecated` alone doesn't trigger Gradle warnings.
- Older Gradle versions ignore it. Because the old type declares no constructor, they should reject the new instance passed to `create` ("Too many parameters provided") rather than silently disconnect the two types. The current version does this when the annotation is missing. Plugins must require a Gradle version that supports the annotation.

### Property mapping

Gradle maps old properties to new ones automatically, by property name and type. Because the new extension is a separate type, its properties can keep their old names.

| Old | New | Mapping |
|---|---|---|
| `String getChannel()` | `Property<String> getChannel()` | Same name |
| `boolean isSigned()` | `Property<Boolean> getSigned()` | Same property name |
| `List<T>`, `Set<T>`, `Map<K, V>` | `ListProperty<T>`, `SetProperty<T>`, `MapProperty<K, V>` | Write-through view |
| `File getOutput()` | `RegularFileProperty` or `DirectoryProperty`, chosen by the new type | File conversion |
| `FileCollection getClasspath()` | `ConfigurableFileCollection` | Reads return the new collection, writes call `setFrom` |
| `Set<File> getSources()` | `ConfigurableFileCollection` | Write-through view |
| `OldRepo`, or a container of it | `NewRepo`, or a container of it | Follows `@ReplacedByType` on `OldRepo` |
| Any type, without a setter | The same type | Returns the new value. Covers `getName()` and properties that were already lazy |

For nested types:

- **No setters.** Neither the old nor the new nested property can have one, because the old object is created once and keeps delegating to the same new object.
- **Configuration methods.** Methods such as `credentials(Action)` are written by the plugin author and call the abstract getter.
- **Late validation.** Gradle checks a nested type when it is first used, not when it creates the extension, so `validatePlugins` matters more here.

`ReplacedExtensionNestedIntegrationTest` runs the same scripts against both versions of an extension with nested types and a container.

For lists, sets, and maps:

- **In-place changes.** `tags.add("x")`, `tags << "x"`, `options["k"] = "v"`, removal, sorting, and iterators all write through to the new property.
- **Laziness.** Adding an element keeps the providers already in the new property. Other changes evaluate them and store the result.
- **`null` elements.** Eager collections accept them, but lazy collection properties fail when they are read.
- **Unsupported pairs.** The collection kind and element types must match, so `Set<T>` can't map to `ListProperty<T>`. Raw types such as `List` can't be mapped to typed properties.

`ReplacedExtensionCollectionsIntegrationTest` runs the same scripts against both versions of an extension with these properties.

For files:

- **Relative paths.** A relative `File` is returned unchanged by an old eager property, but is now resolved against the project directory.
- **`null` collections.** Setting a file collection or set to `null` empties it, and reading it returns an empty collection instead of `null`.
- **Self-references.** `classpath += files("x")`, `-=`, `filter`, and wrapping in `files(...)` work. `-=` needed a fix in `SubtractingFileCollection`, which used to overflow the stack (see [#8755](https://github.com/gradle/gradle/issues/8755)).
- **Removing from a set.** This resolves the collection and replaces its sources with the remaining files, so their task dependencies are lost.
- **Unsupported pairs.** `List<File>` can't map to `ConfigurableFileCollection`, which drops duplicates, but maps to `ListProperty<File>` like other lists. It doesn't map to `ListProperty<RegularFile>`. `Object` properties accepting any file notation need accessors written by hand over a `protected` bridge property.

`ReplacedExtensionFilesIntegrationTest` runs the same scripts against both versions of an extension with these properties.

Gradle doesn't guess renames, because a wrong guess would silently write to the wrong property. If an abstract property has no match, validation fails and may suggest a likely one. To bridge a rename, the old type declares the new name as a `protected` abstract property and calls it from the old methods:

```java
// Maps to PublicationSpec.repositoryUrl
protected abstract String getRepositoryUrl();
protected abstract void setRepositoryUrl(String value);

public String getUrl() { return getRepositoryUrl(); }
public void setUrl(String value) { setRepositoryUrl(value); }
```

If the old type is an interface, the bridge property has to be public.

### Gradle's behavior

When a script or plugin looks up an annotated extension, Gradle reports a deprecation, with the location in the script:

> The 'publishing' extension has been deprecated. This is scheduled to be removed in version 3.0 of plugin 'com.acme.publish'. Use the 'publication' extension instead.

- **Replacement name.** Gradle finds it by looking up the replacement type in the same container. If there are no matches or several, it names only the type.
- **Calling plugin.** If a plugin does the lookup, the message adds "The extension was accessed by plugin 'com.acme.caller'.", because the reported location can be a script that only applies that plugin.
- **No warning** for registering the extension, for lookups by the plugin that registered it, or for bulk reads such as `getAsMap`.
- **Summary.** By default, Gradle hides individual warnings and prints a summary that blames deprecated Gradle features. For plugin deprecations, it now says "Deprecated plugin features were used in this build, making it incompatible with future versions of those plugins."
- **Failing on warnings.** `--warning-mode=fail` also fails the build for these warnings.

`ReplacedExtensionDeprecationIntegrationTest` covers this.

### Access attribution

Gradle can usually tell which script or plugin looked up an extension, using existing infrastructure:

- **One interception point.** Groovy access, generated Kotlin accessors, and `ExtensionContainer` lookups all reach `ExtensionsStorage`.
- **Known caller.** `UserCodeApplicationContext.current()` identifies the running script or plugin. Project listeners and collection callbacks restore the context they were registered in.
- **Existing reporting.** Deprecation diagnostics already capture this source, plus file and line for scripts. Problem reports include the plugin ID when there is one.
- **Compile-time warnings in Kotlin.** Generated accessors already carry over deprecation from the extension type.

How it is implemented:

1. **Reporting.** `ExtensionsStorage` reports each lookup of a specific extension.
2. **Gradle's own lookups.** Kotlin accessor generation calls `getByName` on every accessible extension, so that lookup is wrapped in `DeprecationLogger.whileDisabled`. Suppression covers everything the thread runs inside the block, so only the lookup is wrapped.
3. **Owning plugin.** The extension records the plugin or script that was running when it was registered. Plugins are compared by class, so a plugin applied to several projects can use its own extension in any of them.

Limits:

- Another plugin from the same JAR isn't the owner, so it is warned about until it uses the new type.
- For `configure<T>` and `the<T>` in Kotlin scripts, the reported line number can be wrong.
- Only the lookup is seen, not later use of a stored reference.
- If a script calls a plugin method that performs the lookup, the script may be blamed.
- Code run outside a tracked context, such as on a plugin's own thread, has no known source. Callbacks that a plugin stores and runs itself may be attributed to that plugin.
- Plugins applied by class may have no ID, so the class name is the fallback.

### Tooling

`validatePlugins` checks the [requirements for the old type](#requirements-for-the-old-type):

- **Same rules as the runtime.** `ReplacedTypeInspector` decides how to implement a type. The class generator and `validatePlugins` both use it, so they can't disagree.
- **All problems at once.** `validatePlugins` reports every problem it finds, with suggested fixes. At runtime, Gradle fails with the first one.
- **Nested types.** Every public annotated class in the plugin is checked, so nested types and container items are covered without being used.
- **Severity.** Problems are errors, and link to "Invalid replaced type" in the user manual.

Limits:

- Annotated classes that aren't public are only checked at runtime, like other types that `validatePlugins` inspects.
- It doesn't check how the plugin registers the extensions, such as a missing instance of the new type.

`ValidatePluginsReplacedTypeIntegrationTest` covers this.

## Alternatives considered

| Alternative | Why not |
|---|---|
| Change property types in place | Breaks source-level reads |
| Add sibling lazy properties | Fully compatible, but needs a new name per property. Still reasonable for one or two properties |
| Separate `createDeprecated` method | Can't be analyzed statically |
| Generate facades when the plugin is built | Adds a second mechanism next to runtime generation, and containers would still need runtime support |
| Override the methods of existing concrete classes | Can't override `final` methods, skips logic in setters, and leaves fields stale |
| Register the old extension automatically | Hides the wiring and needs a link from the new type to the old one |

## Risks

- **New names** may be hard to choose, especially for Core extensions such as `java`.

## Open questions

1. Do Core extensions need a separate same-name solution?

## Trial

Before going further, we apply the design to real extensions to find gaps that types written for the prototype don't show. The trial doesn't need to be merged.

### Candidates

| Extension | Why | What it tests |
|---|---|---|
| `checkstyle` (`CheckstyleExtension` extends `CodeQualityExtension`) | Small, eager, and shared with `pmd` and `codenarc` through a common base class | Rewriting a concrete class with fields as a fieldless abstract class; a hierarchy of old types mapped to a hierarchy of new ones; `Collection<SourceSet>`, which isn't a `List` or `Set`; `File getReportsDir()` next to the already lazy `getReportsDirectory()`; `TextResource` and `Map<String, Object>` values; naming a Core extension |
| `pmd` (`PmdExtension`) | Same base class, more property kinds | `List<String>`, `FileCollection`, nullable `TextResource`; a mix of eager and already lazy properties |
| `idea` (`IdeaModel`), later | Nested types | `getModule()`, `getProject()` and `getWorkspace()` have setters, which nested properties can't have under the current rules |
| A third-party plugin | The design is for all plugins | To be chosen: an open-source plugin with an eager extension, that builds against the current Gradle version, and has its own tests |

Start with `checkstyle`. It is small, and fails early if the base class or the naming question is a blocker.

### Steps

For each extension:

1. **Write the new type** under a new name, with managed lazy properties. Keep property names unless there is a reason to rename.
2. **Turn the old type into a facade**: abstract, no fields, abstract getters and setters for mapped properties, `@ReplacedByType` naming the new type. Keep methods with bodies that the old API needs.
3. **Register both** in the plugin with `extensions.create`, passing the new instance to the old type. Move the plugin's own wiring, such as task conventions, to the new type.
4. **Run `validatePlugins`** (or the class generator for Core) and record every violation, whether fixed in the type or in Gradle.
5. **Run the existing tests** of the plugin unchanged. They exercise the old type.
6. **Run the same builds against the new type**, with the configuration cache, and check they stay lazy, for example by declaring a value derived from a task output.
7. **Check the warnings**: one deprecation per script or plugin that uses the old type, with the right location, and none for the plugin itself.

### Success criteria

- The plugin's existing tests pass with only the expected deprecation warnings.
- Builds that use only the new type don't realize anything eagerly and work with the configuration cache.
- The old type needs no hand-written code beyond what the spec describes: configuration methods, bridges for renames, and properties Gradle can't map.

### What to record

For each candidate, add a short note under this section with:

- Missing mappings, such as `Collection<T>`, and whether Gradle should support them.
- Rules that got in the way, such as nested setters, and whether they should be relaxed.
- The name chosen for the new extension, and how hard it was to choose (see [Risks](#risks)).
- The size of the change in the plugin, and anything a migration guide should say.

## Plan

1. **Add** `@ReplacedByType` as incubating, with runtime delegation for simple properties. Prototyped.
2. **Add** nested types and container synchronization. Prototyped.
3. **Add** usage warnings and validation. Prototyped.
4. **Validate** the result on one Core extension and one third-party plugin. See [Trial](#trial).
5. **Document** the migration.
