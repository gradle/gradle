<meta property="og:image" content="https://gradle.org/assets/images/releases/gradle-default.png" />
<meta property="og:type"  content="article" />
<meta property="og:title" content="Gradle @version@ Release Notes" />
<meta property="og:site_name" content="Gradle Release Notes">
<meta property="og:description" content="We are excited to announce Gradle @version@.">
<meta name="twitter:card" content="summary_large_image">
<meta name="twitter:site" content="@gradle">
<meta name="twitter:creator" content="@gradle">
<meta name="twitter:title" content="Gradle @version@ Release Notes">
<meta name="twitter:description" content="We are excited to announce Gradle @version@.">
<meta name="twitter:image" content="https://gradle.org/assets/images/releases/gradle-default.png">

We are excited to announce Gradle @version@ (released [@releaseDate@](https://gradle.org/releases/)).

This release features [1](), [2](), ... [n](), and more.

We would like to thank the following community members for their contributions to this release of Gradle:

<!-- 
Include only their name, impactful features should be called out separately below.
 [Some person](https://github.com/some-person)

THIS LIST SHOULD BE ALPHABETIZED BY [PERSON NAME] - the docs:updateContributorsInReleaseNotes task will enforce this ordering, which is case-insensitive.
-->

Be sure to check out the [public roadmap](https://roadmap.gradle.org) for insight into what's planned for future releases.

## Upgrade instructions

Switch your build to use Gradle @version@ by updating the [wrapper](userguide/gradle_wrapper.html) in your project:

```text
./gradlew :wrapper --gradle-version=@version@ && ./gradlew :wrapper
```

See the [Gradle 9.x upgrade guide](userguide/upgrading_version_9.html#changes_@baseVersion@) to learn about deprecations, breaking changes, and other considerations when upgrading to Gradle @version@.

For Java, Groovy, Kotlin, and Android compatibility, see the [full compatibility notes](userguide/compatibility.html).   

## New features and usability improvements

<!-- ================== TEMPLATE =============================

Do not add breaking changes or deprecations here! Add them to the upgrade guide instead.

Find the best fitting section for your feature below, then, fill it in.

### SECTION TITLE

#### FILL-IN-FEATURE
> HIGHLIGHT the use case or existing problem the feature solves.
> EXPLAIN how the new release addresses that problem or use case.
> PROVIDE a screenshot or snippet illustrating the new feature, if applicable.
> LINK to the full documentation for more details.

To embed images, add the image to the `release-notes-assets` folder, then add the line below.
![image.png](release-notes-assets/image.png)

To embed videos, use the macros below. 
You can extract the URL from YouTube by clicking the "Share" button.
@youtube(Summary,6aRM8lAYyUA?si=qeXDSX8_8hpVmH01)@

================== END TEMPLATE ========================== -->


<!-- =========================================================
ADD RELEASE FEATURES BELOW
vvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvvv -->

### Declarative Gradle with XDL

A build script in Kotlin or Groovy is imperative code.
Without strong conventions, it can be hard for you, or a coding agent, to follow where values come from.

Gradle 9.10 introduces [XDL](https://declarative.gradle.org/), the eXtensible Data Language, as an experimental feature.
With XDL, plugin authors declare types in schemas, and build authors write only data in `settings.gradle.xdl` and `build.gradle.xdl` files.
Gradle validates each file against the schemas of its plugins.

This excerpt of the settings file of [Acme Store](https://declarative.gradle.org/get-started/sample-build/), a sample build, declares a plugin and three [defaults rules](https://declarative.gradle.org/glossary/#defaults-rule):

```xdl
settings {
  pluginManagement {
    includedBuilds ["build-logic"]
  }
  plugins [
    { id "local.jvm-ecosystem" },
  ]
  defaults [
    HasJavaTarget { javaVersion 17 },
    HasGroupAndVersion {
      group "com.acme.store"
      version "1.0.0"
    },
    Checkstyle { checkstyleVersion "10.21.1" },
  ]
}
```

This is the project file `shared/util/build.gradle.xdl`:

```xdl
javaLibrary {
  dependencies {
    api [
      "com.google.guava:guava:33.8.0-jre",
    ]
    implementation [
      "org.apache.commons:commons-text:1.15.0",
    ]
  }
  checkstyle {}
}
```

The project file holds no Java version, no group, no version and no Checkstyle version, because these values are defaults of the settings file.
Your editor shows the [provenance](https://declarative.gradle.org/glossary/#provenance) of each value, such as the defaults rule headed by `Checkstyle` for the Checkstyle version.
To get it, install the [XDL package for your editor of choice](https://declarative.gradle.org/tools/editors/features/).
Gradle does not ship a declarative plugin for Java projects yet, so `javaLibrary` comes from `local.jvm-ecosystem`, a plugin of Acme Store.

If you start using XDL today, be ready to update your build at each Gradle release.
The Groovy DSL and the Kotlin DSL stay supported.
Gradle 10.0.0 removes DCL, the Declarative Configuration Language.
If you used DCL, see [From DCL to XDL](https://declarative.gradle.org/resources/dcl-prototype/#from-dcl-to-xdl).

For feedback, join `#declarative-gradle` on the [Gradle community Slack](https://gradle.org/slack-invite), or [report a problem](https://declarative.gradle.org/resources/feedback/#issues).
See [declarative.gradle.org](https://declarative.gradle.org/) to get started.

### Isolated Projects
[Isolated Projects](userguide/isolated_projects.html) is an incubating performance feature that safely runs project configuration in parallel, significantly reducing configuration time in many scenarios, including IDE sync and CI builds.

### Configuration Cache improvements
Gradle provides a [Configuration Cache](userguide/configuration_cache.html) that improves build time by caching the result of the configuration phase and reusing it for subsequent builds.

#### Configuration Cache-compatible task lifecycle listeners

This release introduces [`TaskLifecycleListener`](javadoc/org/gradle/api/tasks/TaskLifecycleListener.html), a Configuration Cache-compatible replacement for `TaskExecutionListener`, `TaskActionListener`, and `gradle.taskGraph.beforeTask`/`afterTask`.
A [build service that implements `OperationCompletionListener`](userguide/build_services.html#operation_listener) already replaces these for observing task results, but some use cases need code that runs synchronously right before and after the task executes: enriching task failures with task-specific details, releasing resources even when the task fails, or vetoing a task before it runs.

A listener is a class registered by type, with a single task or with every task of a given type.
For example, when an `Exec` task fails, the failure names only the executable.
This listener prints the full command line and the working directory of every `Exec` task that fails:

```kotlin
abstract class ExecFailureDetails : TaskLifecycleListener<Exec> {
    override fun afterExecution(task: Exec, state: TaskState) {
        if (state.failure != null) {
            println("Command: ${task.commandLine.joinToString(" ")}")
            println("Working directory: ${task.workingDir}")
        }
    }
}

tasks.withType<Exec>().addLifecycleListener(ExecFailureDetails::class.java)
```

Unlike an `OperationCompletionListener`, which receives a description of the task, not the task itself, the listener receives the `Exec` task, and its logged output appears with the logged output of the failed task.

Listeners run synchronously as part of the task execution, for every task that Gradle tries to execute, including tasks that are up-to-date, skipped, or loaded from the build cache.
Gradle creates a new listener instance for each task execution and uses it for the whole execution, so instance fields can carry state from `beforeExecution` to `afterExecution`.
Unlike the legacy listeners, which were notified one task at a time, the listeners of tasks executing in parallel run at the same time.
Each listener instance is used by a single task execution, so its fields need no synchronization, but build services shared between listeners must be thread-safe.

See the [Replacing `taskGraph.beforeTask`, `TaskExecutionListener`, and `TaskActionListener` with a Task Lifecycle Listener](userguide/configuration_cache_requirements.html#config_cache:requirements:task_lifecycle_listeners) section in the Gradle User Manual for more details.

### Test reporting and execution
Gradle provides a [set of features and abstractions](userguide/java_testing.html) for testing JVM code, along with test reports to display results.

#### Build-wide test summary

Gradle now writes a [summary report for all test executions](userguide/java_testing.html#sec:aggregate_test_summary) of a build to `reports/aggregate-test-results/index.html` in the build directory of the root project.
When a build runs several test tasks, each writes its own test report, and you no longer have to open them one by one to find failures.

The summary report lists every test execution, including custom test tasks that use the [Test Event Reporting API](userguide/test_reporting_api.html), with test counts and a link to its HTML test report.
When a test execution fails, Gradle prints the link to this summary report at the end of the build:

```text
There were failing tests. See the report at: file:///path/to/project/build/reports/aggregate-test-results/index.html
```

Failed test tasks no longer print a link to their own report, so the build prints one link however many test tasks fail.

![Build-wide test summary with failed test executions](release-notes-assets/aggregate-test-summary.png)

See the [Build-wide test summary](userguide/java_testing.html#sec:aggregate_test_summary) section in the Gradle User Manual for more details.

#### Builds continue after failing tests

In this release, Gradle keeps executing tasks after a [verification failure](userguide/custom_tasks.html#sec:verification_failures), such as failing tests or code quality violations.
Previously, the first failing test task stopped the build, unless you ran it with `--continue`.
Tasks that consume the outputs of the failed task, such as reports, still run.
Tasks that depend on the outcome of the failed task through `dependsOn` do not run.
The build still fails, and reports every failure at the end:

```text
$ ./gradlew :test :integrationTest

> Task :test FAILED
> Task :integrationTest FAILED

FAILURE: Build completed with 2 failures.
```

Any other failure, such as a compilation error, still stops the build.
To stop at the first failing test, run the build with `--no-continue`.

See the [Task failures](userguide/controlling_task_execution.html#sec:task_failures) section in the Gradle User Manual for more details.

#### Custom entries in HTML test reports

You can now add your own entries to the HTML test report.
Each entry is shown as an extra tab for a test, next to built-in tabs like the standard output, and can show anything specific to your test system, such as screenshots, logs or links.

Each entry has a name, and a `TestReportEntryContributor` that provides its content.
Entries are registered on the reports of a `Test` task, or on a `TestReport` task:

```kotlin
tasks.test {
    reports {
        customHtmlReportEntries.register("owner", OwnerContributor::class.java) {
            team = "Team Testing"
        }
    }
}

tasks.register<TestReport>("testReport") {
    // ...
    customHtmlReportEntries.register("owner", OwnerContributor::class.java) {
        team = "Team Testing"
    }
}
```

To add custom entries to the report of a custom test task that uses the [Test Event Reporting API](userguide/test_reporting_api.html), the test task should declare a `CustomHtmlReportEntries` managed property and pass it to the spec of the reporter:

```java
@Nested
public abstract CustomHtmlReportEntries getCustomHtmlReportEntries();

@TaskAction
void runTests() {
    getTestEventReporterFactory().createTestEventReporter(
        "root",
        getLayout().getBuildDirectory().dir("test-results/custom-test").get(),
        getLayout().getBuildDirectory().dir("reports/tests/custom-test").get(),
        spec -> spec.getCustomHtmlReportEntries().set(getCustomHtmlReportEntries())
    );
    // ...
}
```

The contributor writes the HTML of the entry for each test:

```java
public abstract class OwnerContributor implements TestReportEntryContributor<OwnerContributor.Parameters> {
    public interface Parameters extends TestReportEntryContributorParameters {
        @Input
        Property<String> getTeam();
    }

    @Override
    public TestReportEntryContribution contributionFor(TestReportEntryContext context) {
        return TestReportEntryContribution.html(html ->
            html.append("<p>Owned by ")
                .append(getParameters().getTeam().get())
                .append("</p>")
        );
    }
}
```

The entry is shown as a tab on the page of each test:

![Test page with a custom owner entry](release-notes-assets/custom-test-report-entry.png)

See the [Writing custom entries for the HTML test report](userguide/test_reporting_api.html#sec:custom_test_report_entries) section in the Gradle User Manual for more details.

#### File attachments in custom test reports

Custom test tasks that use the [Test Event Reporting API](userguide/test_reporting_api.html) can now attach files, such as screenshots or logs, to a test or test group.
Previously, the API only accepted text key-value metadata.

```java
test.attachFile(Instant.now(), screenshot, "image/png");
test.attachFile(Instant.now(), logDirectory);
```

The HTML test report shows attachments with an `image/*` or `video/*` media type inline, and all others as links.

See the [`TestEventReporter`](javadoc/org/gradle/api/tasks/testing/TestEventReporter.html) API documentation for more details.

#### Built-in test retry

<!-- TODO: placeholder, replace with the final text for built-in test retry -->

The `Test` task can now [retry failed tests](userguide/java_testing.html#sec:test_retry) without the `org.gradle.test-retry` plugin.

See the [Retrying failed tests](userguide/java_testing.html#sec:test_retry) section in the Gradle User Manual for more details.

### CLI, logging, and problem reporting
Gradle provides an intuitive [command-line interface](userguide/command_line_interface.html), detailed [logs](userguide/logging.html), and a structured [problems report](userguide/reporting_problems.html#sec:generated_html_report) that helps developers quickly identify and resolve build issues.

#### Rich console improvements

In the [rich console](userguide/command_line_interface.html#sec:rich_console), the work in progress is shown on worker lines, below the progress bar.
In this release, worker lines cover more of the build and tell you more about each piece of work.

![Rich console of a build with a slow test class, Worker API work actions and a flow action](release-notes-assets/rich-console-improvements.gif)

Before, some work had no worker line of its own.
This work is now shown on worker lines:

* Before the tasks: the check of the configuration cache fingerprint, the `projectsLoaded`, `projectsEvaluated` and `taskGraph.whenReady` listeners, and the generation of [version catalog](userguide/version_catalogs.html) and project accessors.
* After the last task: [flow actions](userguide/dataflow_actions.html), the `close()` method of [build services](userguide/build_services.html), and the write operations for dependency locks and dependency verification metadata.
* During a task: the work actions of the task, such as the ones submitted with the [Worker API](userguide/worker_api.html). When a task has more than one work action, each work action in progress is shown on its own line. The number of completed work actions is shown on the line of the task, as for test tasks.

On most lines of an included build or of a `buildSrc` build, the path of the build is put before the work, as in `> :lib > Evaluating settings`.
Before, no build was shown for the settings, the loading of the projects and the init scripts of an included build or of a `buildSrc` build.

More information is also shown on each worker line:

* After 10 seconds of work on a line, the time since the start of this work is shown at the end of the line. For a test task, the time of the current test class is shown. With this time, you can see the difference between a blocked task and a new task.
* When a line is too long for the console, the middle of the line is cut. The task path at the start and the end of the line are kept. Before, the end of the line was cut, and the name of a test class was often lost:

```text
Before  > :services:payments:test > Executing test com.example.payments.retry.SlowNetwo
After   > :services:payments:test > ...retry.SlowNetworkRetryIntegrationTest  25s
```

On the Linux text console, the progress bar is now drawn with ASCII characters.
The fonts of this console do not have the partial block characters of the Unicode bar, so a replacement character was shown at the edge of the filled part.
With [`--console-unicode=enable`](userguide/command_line_interface.html#sec:command_line_customizing_log_format), the Unicode bar is still used.

See the [Rich console](userguide/command_line_interface.html#sec:rich_console) section in the Gradle User Manual for more details.

### Build authoring improvements
Gradle provides [rich APIs](userguide/getting_started_dev.html) for build engineers and plugin authors, enabling the creation of custom, reusable build logic and better maintainability.

#### `Settings.fileSystem` for configuring default file-system excludes

Gradle's [file operations](userguide/working_with_files.html#sec:file_trees) (copy, archive, file collections) automatically exclude common version-control directories and OS metadata files.

Until now, the only way to customize these patterns was to change the default excludes of Ant's [`DirectoryScanner`](https://javadoc.io/static/org.apache.ant/ant/1.10.17/org/apache/tools/ant/DirectoryScanner.html).
Given the [removal of the Ant integration](userguide/upgrading_version_9.html#deprecated_ant_builder) in Gradle 10, this release introduces a direct replacement, [`fileSystem`](javadoc/org/gradle/api/initialization/Settings.html#getFileSystem()) on [`Settings`](javadoc/org/gradle/api/initialization/Settings.html):

```kotlin
// settings.gradle.kts
fileSystem {
    disabledDefaultExcludePatterns.add("**/.gitignore")  // disable a built-in exclude
    excludedPatterns.add("**/node_modules/**")           // exclude more files by default
}
```

Mutating the Ant `DirectoryScanner` excludes is now deprecated, and all Ant types will be removed in Gradle 10.

See the [Working with Files](userguide/working_with_files.html#sec:change_default_excludes) section in the Gradle User Manual for more information.

### Dependency management enhancements
Gradle provides a flexible [dependency management](userguide/getting_started_dep_man.html) engine for declaring, resolving, and verifying the dependencies your build needs.

#### Nested `Gradle.settingsEvaluated` callbacks are honored

Gradle now honors nested [`Gradle.settingsEvaluated`](javadoc/org/gradle/api/invocation/Gradle.html#settingsEvaluated(org.gradle.api.Action)) callbacks.
Previously, a `settingsEvaluated` callback registered from within another `settingsEvaluated` callback was silently ignored.

Nested callbacks now run after all previously registered callbacks finish, within the same lifecycle phase, matching the behavior of nested [`Project.afterEvaluate`](javadoc/org/gradle/api/Project.html#afterEvaluate(org.gradle.api.Action)):

```kotlin
gradle.settingsEvaluated {
    // runs first
    gradle.settingsEvaluated {
        // runs after all outer callbacks finish, in the same phase
    }
}
```

See the [`settingsEvaluated`](userguide/build_lifecycle.html#settings_evaluated) section in the Gradle User Manual for more details.

#### Inspect the requested capabilities of a dependency

A consumer requests capabilities from a dependency with [`requireFeature`](javadoc/org/gradle/api/artifacts/ModuleDependencyCapabilitiesHandler.html#requireFeature(java.lang.String)), `requireCapability`, or wrapper APIs such as `testFixtures(project(":lib"))`.
`ModuleDependency.getCapabilitySelectors()` and `ComponentSelector.getCapabilitySelectors()` return these requests as `CapabilitySelector` instances.

The new [`FeatureCapabilitySelector`](javadoc/org/gradle/api/artifacts/capability/FeatureCapabilitySelector.html) and [`ModuleCapabilitySelector`](javadoc/org/gradle/api/artifacts/capability/ModuleCapabilitySelector.html) types tell you which kind of request each one is:

```kotlin
configurations.implementation.get().dependencies.forEach { dependency ->
    (dependency as? ModuleDependency)?.capabilitySelectors?.forEach { selector ->
        when (selector) {
            is FeatureCapabilitySelector -> println("feature ${selector.featureName}")
            is ModuleCapabilitySelector -> println("capability ${selector.group}:${selector.name}")
        }
    }
}
```

A `CapabilitySelector` can now also be used as a task input.

See the [`CapabilitySelector`](javadoc/org/gradle/api/artifacts/capability/CapabilitySelector.html) API documentation for more details.

#### Register a feature with the name that consumers require

A consumer may request a secondary feature of a dependency via [`requireFeature`](javadoc/org/gradle/api/artifacts/ModuleDependencyCapabilitiesHandler.html#requireFeature(java.lang.String)), by specifying that feature by name, like `requireFeature("my-feature")`.
Before, [`registerFeature`](javadoc/org/gradle/api/plugins/JavaPluginExtension.html#registerFeature(java.lang.String,org.gradle.api.Action)) rejected names with dashes, such as `my-feature`, and converted a name such as `myFeature` to kebab case internally.

In this release, `registerFeature` accepts names in kebab case.
The producer and the consumer can now use the same name:

```kotlin
// Producer
val myFeature by sourceSets.creating

java {
    registerFeature("my-feature") {
        usingSourceSet(myFeature)
    }
}

// Consumer
dependencies {
    implementation(project(":lib")) {
        capabilities {
            requireFeature("my-feature")
        }
    }
}
```

Names in camel case are still accepted by `registerFeature`, and converted to kebab case as before.

See the [Registering features](userguide/how_to_create_feature_variants_of_a_library.html#sec::declare_feature_variants) section in the Gradle User Manual for more details.

#### Substitute a dependency without losing its attributes and capabilities

A [dependency substitution](userguide/resolution_rules.html#sec:dependency-substitution-rules) rule that redirects a dependency with `useTarget` replaces the requested dependency entirely, including its attributes and requested capabilities.
Previously, substituting a `platform(...)` dependency dropped its attributes and substituting a `testFixtures(...)` dependency dropped its requested capabilities, so both resolved to the main variant.

The new `useModule` and `useProject` methods on [`DependencySubstitution`](javadoc/org/gradle/api/artifacts/DependencySubstitution.html) change which component a dependency resolves to while keeping its attributes and capabilities:

```kotlin
configurations.runtimeClasspath {
    resolutionStrategy.dependencySubstitution {
        all {
            requested.let {
                if (it is ModuleComponentSelector && it.group == "org.example") {
                    useModule("com.company.forks", it.module, it.versionConstraint)
                    because("We use our fork of org.example")
                }
            }
        }
    }
}
```

`useModule` accepts a version in dependency notation, such as `1.0!!`, an action that configures a rich version, or a version constraint, such as the one of the requested dependency.
The new `because` method sets the reason for the substitution.

See the [Changing the coordinates of a dependency](userguide/resolution_rules.html#sec:changing-coordinates) section in the Gradle User Manual for more details.

#### Plugins can add dependencies directly to resolvable and consumable configurations

Plugins can now add dependencies and dependency constraints directly to resolvable and consumable configurations via their [`dependencies`](javadoc/org/gradle/api/artifacts/Configuration.html#getDependencies()) and [`dependencyConstraints`](javadoc/org/gradle/api/artifacts/Configuration.html#getDependencyConstraints()) containers.
Previously, calling `add` and `addAll` was forbidden, while calling `addLater` and `addAllLater` was permitted.
Now all four methods accept dependencies for any configuration:

```kotlin
configurations.resolvable("toolClasspath") {
    dependencies.add(dependencyFactory.create("org.example:tool:1.0"))
}
```

The `dependencies` block continues to only permit dependency declarations for dependency scope configurations and for configurations with `isCanBeDeclared` enabled.
Plugin authors should continue to encourage users to declare their dependencies via the `dependencies` block by defining appropriate dependency scope configurations.
Adding dependencies directly to resolvable or consumable configurations should be restricted to scenarios where user configuration is limited.
See the [Adding dependencies to configurations](userguide/declaring_configurations.html#sec:adding-dependencies-to-configurations) section in the Gradle User Manual for more details.

### Platform and toolchain management
Gradle provides comprehensive support for [JVM languages](userguide/building_java_projects.html), featuring automated [Toolchains](userguide/toolchains.html) for seamless JDK management.

### Core plugin and plugin authoring enhancements
Gradle provides a comprehensive plugin system, including built-in [Core Plugins](userguide/plugin_reference.html) for standard tasks and powerful APIs for creating custom plugins.

#### Converted Maven builds keep using the mirrors from `settings.xml`

The [Build Init plugin](userguide/build_init_plugin.html) converts a Maven build to a Gradle build with the `init` task.
On a network that only allows downloads through an internal repository manager, you can re-use the mirrors of your Maven `settings.xml`, with the incubating [`org.gradle.mirror.maven.settings`](userguide/centralizing_repositories.html#sec:reusing-maven-mirror-settings) property:

```text
gradle init -Dorg.gradle.mirror.maven.settings=true
```

When you run the conversion with the property set, the `init` task now adds it to the generated `gradle.properties` file:

```properties
org.gradle.mirror.maven.settings=true
```

The converted build then resolves its dependencies through the same mirrors, so its first run works on the same network.

See [Converting without access to Maven Central](userguide/migrating_from_maven.html#migmvn:conversion_mirror) in the Gradle User Manual for more details.

#### Avoid fingerprinting the source of untracked `Zip` tasks

By default, a [`Zip`](dsl/org.gradle.api.tasks.bundling.Zip.html) task is skipped when its source contains no files and no directories.
To find that out, Gradle fingerprints all source files.
A task that [doesn't track its state](userguide/incremental_build.html#sec:disable-state-tracking) has no other use for the fingerprints, so new and changed files are read twice: once for this check, and once to create the archive.

If you know that the source is never empty, set the new `skipWhenSourceIsEmpty` property to `false` to avoid this overhead:

```kotlin
tasks.named<Zip>("myZip") {
    doNotTrackState("The archive is always rebuilt")
    skipWhenSourceIsEmpty = false
}
```

If the source is empty after all, the task creates an empty archive instead of being skipped.

See [Creating a ZIP from an empty source](userguide/working_with_files.html#sec:zip_task_empty_source) for details.

### Security and infrastructure
Gradle provides robust [security features and underlying infrastructure](userguide/security.html) to ensure that builds are secure, reproducible, and easy to maintain.

#### S3 repositories use the AWS SDK for Java 2.x

Gradle accesses [S3-backed repositories](userguide/supported_repository_protocols.html#sec:s3-repositories) with the AWS SDK for Java.
AWS has ended support for version 1 of the SDK, so it no longer receives security fixes.

Gradle now uses version 2 of the SDK.
Most builds need no changes.
If your build relies on the SDK's default credential lookup through the older system property or environment variable names, see the [upgrade guide](userguide/upgrading_version_9.html#aws_sdk_v2_for_s3_repositories).

Repositories that use `AwsImAuthentication` can now also get credentials from an AWS IAM Identity Center (AWS SSO) profile, after you sign in with `aws sso login`.
See [S3 credentials from the AWS default credential chain](userguide/supported_repository_protocols.html#sec:s3-default-credentials).

### Tooling and IDE integration
Gradle provides [Tooling APIs](userguide/third_party_integration.html) that facilitate deep integration with modern IDEs and CI/CD pipelines.

### Performance improvements
Gradle continuously improves [build performance](userguide/performance.html) through caching, parallelism, and reduced overhead across all phases of the build.

#### Faster compilation of Kotlin DSL scripts that apply core plugins

A `plugins {}` block that uses only [core plugin](userguide/plugin_reference.html) accessors, such as `` `java-library` `` or `` `maven-publish` ``, no longer needs its own Kotlin compiler run.
In a build with 60 subprojects, compiling all build scripts from a cold cache took about 13% less time.

#### Fewer Kotlin DSL accessor regenerations after build logic changes

Editing only the body of build logic no longer regenerates Kotlin DSL [type-safe accessors](userguide/kotlin_dsl.html#type-safe-accessors).
This applies to the accessors of [precompiled script plugins](userguide/implementing_gradle_plugins_precompiled.html), which Gradle no longer regenerates when only the code after a script's `plugins {}` block changes.
It also applies to the accessors of build scripts, which Gradle no longer regenerates when the build script classpath changes without an ABI change.

### General improvements
Gradle provides various incremental updates and performance optimizations to ensure the continued reliability of the build ecosystem.

<!-- ^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^
ADD RELEASE FEATURES ABOVE
========================================================== -->

## Promoted features

Promoted features are features that were incubating in previous versions of Gradle but are now supported and subject to backward compatibility.
See the User Manual section on the "[Feature Lifecycle](userguide/feature_lifecycle.html)" for more information.

The following are the features that have been promoted in this Gradle release.

<!--
### Example promoted
-->

## Documentation and training

<!--
Add new docs, training, and best practices here
-->

## Fixed issues

<!--
This section will be populated automatically
-->

## Known issues

Known issues are problems that were discovered post-release that are directly related to changes made in this release.

<!--
This section will be populated automatically
-->

## External contributions

We love getting contributions from the Gradle community. For information on contributing, please see [gradle.org/contribute](https://gradle.org/contribute).

## Reporting problems

If you find a problem with this release, please file a bug on [GitHub Issues](https://github.com/gradle/gradle/issues) adhering to our issue guidelines.
If you're not sure if you're encountering a bug, please use the [forum](https://discuss.gradle.org/c/help-discuss).

We hope you will build happiness with Gradle, and we look forward to your feedback via [Twitter](https://twitter.com/gradle) or on [GitHub](https://github.com/gradle).
