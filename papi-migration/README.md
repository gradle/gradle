# Provider API migration targets

[targets.json](targets.json) lists the eager properties of the public Gradle API that are to be replaced by lazy ones, such as `Property<String>` instead of `String`.
Use it to find what to change, and which type each new property should have.

The list is a snapshot of `master` at the commit in `baseCommit`.
Gradle 10.0.0 is still in progress there, so properties can be added or removed later.

The maintainer of this branch generates the file again after each rebase.
Do not edit it by hand.

## Format

An example entry:

```json
{
  "containingType": "org.gradle.api.tasks.wrapper.Wrapper",
  "propertyName": "jarFile",
  "currentType": "java.io.File",
  "currentTypeDisplay": "File",
  "targetType": "org.gradle.api.file.RegularFileProperty",
  "targetTypeDisplay": "RegularFileProperty",
  "accessors": [
    { "name": "getJarFile", "descriptor": "()Ljava/io/File;" },
    { "name": "setJarFile", "descriptor": "(Ljava/io/File;)V" },
    { "name": "setJarFile", "descriptor": "(Ljava/lang/Object;)V" }
  ],
  "alsoDeclaredIn": []
}
```

`containingType` and `propertyName` together identify an entry.

| Field | Meaning |
|---|---|
| `baseCommit` | The commit on `master` that the whole list was generated from |
| `containingType` | The topmost public type that declares the property |
| `propertyName` | The accessor name without `get`, `is` or `set`, and with a lower-case first letter: `getJFlags` becomes `jFlags` |
| `currentType` | The type of the getter, or of the setter's parameter when there is no getter |
| `currentTypeDisplay` | `currentType` with short names, for people to read. Tools should not use it |
| `targetType` | The lazy type of the new property, or `null` when none has been decided |
| `targetTypeDisplay` | `targetType` with short names, for people to read. Tools should not use it |
| `accessors` | All public and protected getters and setters, with their JVM descriptors. An accessor with `declaredIn` exists only on that subtype |
| `alsoDeclaredIn` | Public subtypes that declare accessors of the property again |
| `sameValueAs` | Optional. The `propertyName` of the main entry, when the value has two names |
| `note` | Optional. Something the other fields do not show |

Nested types are written as in source code, `Wrapper.PathBase`, except in descriptors.

## Making a change

- Add one new lazy property per entry, on `containingType`, with the type in `targetType`. The types in `alsoDeclaredIn` share it.
- Keep the value in the new property only. The old accessors stay, with the same signatures, and delegate to it.
- Check the other methods that use the same value. Builder methods such as `args(Object...)`, and implementations in internal types, are not listed.
- When `targetType` is `null`, a type has to be decided first.

The new property needs a new name, because the old accessors keep the old one.
New names are not part of this list.
A branch that introduces them has a separate file in this directory, where `containingType` and `propertyName` identify the property as well.

## Special cases

- **Two names for one value:** `TaskReportTask.showDetail` is the setter for `TaskReportTask.detail`, and `Test.testFrameworkProperty` is the lazy form of `Test.testFramework`. Such a pair gets one new property. `sameValueAs` is on the second name and has the main one.
- **Read-only targets:** a `targetType` of `Provider<...>` means that the value of the new property cannot be set. `BaseExecSpec.commandLine` and `JavaForkOptions.allJvmArgs` have old setters nevertheless. These set the other properties that the value is computed from.
- **Reports:** `AbstractDependencyReportTask.renderer`, `PropertyReportTask.renderer` and `TaskReportTask.renderer` are separate values, but override the same protected getter of `ConventionReportTask`. They need the same new name.
- **Not properties:** the getters of `TestNGOptions.suites` and `SignatureTypeProvider.typeForExtension` have a parameter. They are listed because they are annotated.

## Where the data comes from

- **Entries:** every accessor on `master` with the annotation `@ToBeReplacedByLazyProperty` is covered, with the other getters and setters of the same property. Four entries have no annotation, but belong to the same migration: `PublicationArtifact.file`, `TaskReportTask.showDetail`, `Test.testFrameworkProperty` and `TestNGOptions.suiteXml`.
- **Target types:** taken from the branch `gradle10/provider-api-migration` at `018f16a`, where the properties were replaced under their old names. `null` means that the property is still eager there.
- **Everything else:** read from the compiled API of `baseCommit`.
