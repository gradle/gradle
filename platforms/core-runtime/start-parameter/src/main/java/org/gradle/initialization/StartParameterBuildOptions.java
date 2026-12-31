/*
 * Copyright 2017 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.gradle.initialization;

import com.google.common.base.Splitter;
import org.gradle.api.Transformer;
import org.gradle.api.artifacts.verification.DependencyVerificationMode;
import org.gradle.api.internal.StartParameterInternal;
import org.gradle.api.internal.file.BasicFileResolver;
import org.gradle.cli.OptionCategory;
import org.gradle.internal.buildoption.BooleanBuildOption;
import org.gradle.internal.buildoption.BooleanCommandLineOptionConfiguration;
import org.gradle.internal.buildoption.BuildOption;
import org.gradle.internal.buildoption.BuildOptionSet;
import org.gradle.internal.buildoption.CommandLineOptionConfiguration;
import org.gradle.internal.buildoption.DeprecatedAliasDisableWinsBooleanBuildOption;
import org.gradle.internal.buildoption.EnabledOnlyBooleanBuildOption;
import org.gradle.internal.buildoption.EnumBuildOption;
import org.gradle.internal.buildoption.IntegerBuildOption;
import org.gradle.internal.buildoption.ListBuildOption;
import org.gradle.internal.buildoption.Option;
import org.gradle.internal.buildoption.Origin;
import org.gradle.internal.buildoption.StringBuildOption;
import org.gradle.internal.watch.registry.WatchMode;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@NullMarked
public class StartParameterBuildOptions extends BuildOptionSet<StartParameterInternal> {

    private static final List<BuildOption<StartParameterInternal>> OPTIONS = Arrays.asList(
        new ProjectCacheDirOption(),
        new RerunTasksOption(),
        new ProfileOption(),
        new ContinueOption(),
        new OfflineOption(),
        new RefreshDependenciesOption(),
        new DryRunOption(),
        new ContinuousOption(),
        new ContinuousBuildQuietPeriodOption(),
        new NoProjectDependenciesRebuildOption(),
        new InitScriptOption(),
        new ExcludeTaskOption(),
        new IncludeBuildOption(),
        new ConfigureOnDemandOption(),
        new BuildCacheOption(),
        new BuildCacheDebugLoggingOption(),
        new SharedMavenMirrorSettingsOption(),
        new WatchFileSystemOption(),
        new VfsVerboseLoggingOption(),
        new BuildScanOption(),
        new DevelocityUrlOption(),
        new DevelocityPluginVersionOption(),
        new DependencyLockingWriteOption(),
        new DependencyVerificationWriteOption(),
        new DependencyVerificationModeOption(),
        new DependencyLockingUpdateOption(),
        new RefreshKeysOption(),
        new ExportKeysOption(),
        new ConfigurationCacheProblemsOption(),
        new ConfigurationCacheOption(),
        new ConfigurationCacheIgnoreInputsDuringStore(),
        new ConfigurationCacheIgnoreUnsupportedBuildEventsListeners(),
        new ConfigurationCacheSkipTaskLoggingListenersSerialization(),
        new ConfigurationCacheMaxProblemsOption(),
        new ConfigurationCacheIgnoredFileSystemCheckInputs(),
        new ConfigurationCacheDebugOption(),
        new ConfigurationCacheParallelOption(),
        new ConfigurationCacheReadOnlyOption(),
        new ConfigurationCacheRecreateOption(),
        new ConfigurationCacheQuietOption(),
        new ConfigurationCacheIntegrityCheckOption(),
        new ConfigurationCacheEntriesPerKeyOption(),
        new ConfigurationCacheHeapDumpDir(),
        new ConfigurationCacheFineGrainedPropertyTracking(),
        new IsolatedProjectsOption(),
        new IsolatedProjectsDiagnosticsOption(),
        new IsolatedProjectsDangerouslyIgnoreProblemsOption(),
        new ProblemReportGenerationOption(),
        new PropertyUpgradeReportOption(),
        new TaskGraphOption(),
        new ParallelToolingModelBuildingOption(),
        new AgentOption()
    );

    @Override
    public List<? extends BuildOption<? super StartParameterInternal>> getAllOptions() {
        return OPTIONS;
    }

    public static class ProjectCacheDirOption extends StringBuildOption<StartParameterInternal> {
        public static final String PROPERTY_NAME = "org.gradle.projectcachedir";

        public ProjectCacheDirOption() {
            super(PROPERTY_NAME, CommandLineOptionConfiguration.create("project-cache-dir", "Specifies the project-specific cache directory. Default is .gradle in the root project directory."));
        }

        @Override
        public void applyTo(String value, StartParameterInternal settings, Origin origin) {
            Transformer<File, String> resolver = new BasicFileResolver(settings.getCurrentDir());
            settings.setProjectCacheDir(resolver.transform(value));
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.CONFIGURATION;
        }
    }

    public static class RerunTasksOption extends EnabledOnlyBooleanBuildOption<StartParameterInternal> {
        public RerunTasksOption() {
            super(null, CommandLineOptionConfiguration.create("rerun-tasks", "Ignores previously cached task results."));
        }

        @Override
        public void applyTo(StartParameterInternal settings, Origin origin) {
            settings.setRerunTasks(true);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.EXECUTION;
        }
    }

    public static class ProfileOption extends EnabledOnlyBooleanBuildOption<StartParameterInternal> {
        public ProfileOption() {
            super(null, CommandLineOptionConfiguration.create("profile", "Profiles build execution time. Generates a report in the <build_dir>/reports/profile directory."));
        }

        @Override
        public void applyTo(StartParameterInternal settings, Origin origin) {
            settings.setProfile(true);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.DIAGNOSTICS;
        }
    }

    public static class ContinueOption extends BooleanBuildOption<StartParameterInternal> {
        public static final String LONG_OPTION = "continue";

        public static final String PROPERTY_NAME = "org.gradle.continue";

        public ContinueOption() {
            super(
                PROPERTY_NAME,
                BooleanCommandLineOptionConfiguration.create(
                    LONG_OPTION,
                    "Continues task execution after any task failure.",
                    "Stops task execution after any task failure, including failing tests."
                )
            );
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setContinueOnFailure(value);
            // An explicit --no-continue also stops on verification failures
            settings.setContinueOnVerificationFailure(value);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.EXECUTION;
        }
    }

    public static class OfflineOption extends EnabledOnlyBooleanBuildOption<StartParameterInternal> {
        public OfflineOption() {
            super(null, CommandLineOptionConfiguration.create("offline", "Runs the build without accessing network resources."));
        }

        @Override
        public void applyTo(StartParameterInternal settings, Origin origin) {
            settings.setOffline(true);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.CONFIGURATION;
        }
    }

    public static class RefreshDependenciesOption extends EnabledOnlyBooleanBuildOption<StartParameterInternal> {
        public RefreshDependenciesOption() {
            super(null, CommandLineOptionConfiguration.create("refresh-dependencies", "U", "Refreshes the state of dependencies."));
        }

        @Override
        public void applyTo(StartParameterInternal settings, Origin origin) {
            settings.setRefreshDependencies(true);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.CONFIGURATION;
        }
    }

    public static class DryRunOption extends EnabledOnlyBooleanBuildOption<StartParameterInternal> {
        public DryRunOption() {
            super(null, CommandLineOptionConfiguration.create("dry-run", "m", "Runs the build with all task actions disabled."));
        }

        @Override
        public void applyTo(StartParameterInternal settings, Origin origin) {
            settings.setDryRun(true);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.EXECUTION;
        }
    }

    public static class ContinuousOption extends EnabledOnlyBooleanBuildOption<StartParameterInternal> {
        public ContinuousOption() {
            super(null, CommandLineOptionConfiguration.create("continuous", "t", "Enables continuous build. Gradle does not exit and will re-execute tasks when task file inputs change."));
        }

        @Override
        public void applyTo(StartParameterInternal settings, Origin origin) {
            settings.setContinuous(true);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.EXECUTION;
        }
    }

    public static class ContinuousBuildQuietPeriodOption extends IntegerBuildOption<StartParameterInternal> {

        public static final String PROPERTY_NAME = "org.gradle.continuous.quietperiod";

        public ContinuousBuildQuietPeriodOption() {
            super(PROPERTY_NAME);
        }

        @Override
        public void applyTo(int quietPeriodMillis, StartParameterInternal startParameter, Origin origin) {
            startParameter.setContinuousBuildQuietPeriod(Duration.ofMillis(quietPeriodMillis));
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.PERFORMANCE;
        }
    }

    public static class NoProjectDependenciesRebuildOption extends EnabledOnlyBooleanBuildOption<StartParameterInternal> {
        private static final String LONG_OPTION = "no-rebuild";
        private static final String SHORT_OPTION = "a";

        public NoProjectDependenciesRebuildOption() {
            super(null, CommandLineOptionConfiguration.create(LONG_OPTION, SHORT_OPTION, "Disables rebuilding of project dependencies."));
        }

        @Override
        public void applyTo(StartParameterInternal settings, Origin origin) {
            settings.setBuildProjectDependencies(false);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.EXECUTION;
        }
    }

    public static class InitScriptOption extends ListBuildOption<StartParameterInternal> {
        public InitScriptOption() {
            super(null, CommandLineOptionConfiguration.create("init-script", "I", "Specifies an initialization script."));
        }

        @Override
        public void applyTo(List<String> values, StartParameterInternal settings, Origin origin) {
            Transformer<File, String> resolver = new BasicFileResolver(settings.getCurrentDir());

            for (String script : values) {
                settings.addInitScript(resolver.transform(script));
            }
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.CONFIGURATION;
        }
    }

    public static class ExcludeTaskOption extends ListBuildOption<StartParameterInternal> {
        public ExcludeTaskOption() {
            super(null, CommandLineOptionConfiguration.create("exclude-task", "x", "Specifies a task to exclude from execution."));
        }

        @Override
        public void applyTo(List<String> values, StartParameterInternal settings, Origin origin) {
            settings.setExcludedTaskNames(values);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.EXECUTION;
        }
    }

    public static class IncludeBuildOption extends ListBuildOption<StartParameterInternal> {
        public IncludeBuildOption() {
            super(null, CommandLineOptionConfiguration.create("include-build", "Includes the specified build in the composite."));
        }

        @Override
        public void applyTo(List<String> values, StartParameterInternal settings, Origin origin) {
            Transformer<File, String> resolver = new BasicFileResolver(settings.getCurrentDir());

            for (String includedBuild : values) {
                settings.includeBuild(resolver.transform(includedBuild));
            }
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.CONFIGURATION;
        }
    }

    public static class ConfigureOnDemandOption extends BooleanBuildOption<StartParameterInternal> {
        public static final String GRADLE_PROPERTY = "org.gradle.configureondemand";

        public ConfigureOnDemandOption() {
            super(GRADLE_PROPERTY, BooleanCommandLineOptionConfiguration.create("configure-on-demand", "Configures necessary projects only. Gradle will attempt to reduce configuration time for large multi-project builds.", "Disables the use of configuration on demand.").incubating());
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setConfigureOnDemand(value);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.PERFORMANCE;
        }
    }

    public static class BuildCacheOption extends BooleanBuildOption<StartParameterInternal> {
        public static final String GRADLE_PROPERTY = "org.gradle.caching";

        public BuildCacheOption() {
            super(GRADLE_PROPERTY, BooleanCommandLineOptionConfiguration.create("build-cache", "Enables the Gradle build cache. Gradle will try to reuse outputs from previous builds.", "Disables the Gradle build cache."));
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setBuildCacheEnabledInternal(value, false);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.PERFORMANCE;
        }
    }

    public static class BuildCacheDebugLoggingOption extends BooleanBuildOption<StartParameterInternal> {
        public static final String GRADLE_PROPERTY = "org.gradle.caching.debug";

        public BuildCacheDebugLoggingOption() {
            super(GRADLE_PROPERTY);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setBuildCacheDebugLogging(value);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.LOGGING;
        }
    }

    /**
     * Opts the build in to the mirrors and server entries declared in the local Maven settings.xml.
     */
    public static class SharedMavenMirrorSettingsOption extends BooleanBuildOption<StartParameterInternal> {
        public static final String GRADLE_PROPERTY = "org.gradle.mirror.maven.settings";

        public SharedMavenMirrorSettingsOption() {
            super(GRADLE_PROPERTY);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setSharedMavenMirrorSettings(value);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.CONFIGURATION;
        }
    }

    public static class WatchFileSystemOption extends BooleanBuildOption<StartParameterInternal> {
        public static final String LONG_OPTION = "watch-fs";
        public static final String GRADLE_PROPERTY = "org.gradle.vfs.watch";

        public WatchFileSystemOption() {
            super(GRADLE_PROPERTY, BooleanCommandLineOptionConfiguration.create(
                LONG_OPTION,
                "Enables file system watching. Reuses file system data for subsequent builds.",
                "Disables file system watching."
            ));
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal startParameter, Origin origin) {
            startParameter.setWatchFileSystemMode(value
                ? WatchMode.ENABLED
                : WatchMode.DISABLED
            );
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.PERFORMANCE;
        }
    }

    public static class VfsVerboseLoggingOption extends BooleanBuildOption<StartParameterInternal> {
        public static final String GRADLE_PROPERTY = "org.gradle.vfs.verbose";

        public VfsVerboseLoggingOption() {
            super(GRADLE_PROPERTY);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal startParameter, Origin origin) {
            startParameter.setVfsVerboseLogging(value);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.LOGGING;
        }
    }

    public static class BuildScanOption extends BooleanBuildOption<StartParameterInternal> {
        public static final String LONG_OPTION = "scan";

        public BuildScanOption() {
            super(null, BooleanCommandLineOptionConfiguration.create(LONG_OPTION,
                "Generates a Build Scan (powered by Develocity).",
                "Disables the creation of a Build Scan."));
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            if (value) {
                settings.setBuildScan(true);
            } else {
                settings.setNoBuildScan(true);
            }
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.DEVELOCITY;
        }
    }

    public static class DevelocityUrlOption extends StringBuildOption<StartParameterInternal> {
        public static final String LONG_OPTION = "develocity-url";
        public static final String GRADLE_PROPERTY = "com.gradle.develocity.url";
        public static final String ENVIRONMENT_VARIABLE = "COM_GRADLE_DEVELOCITY_URL";

        public DevelocityUrlOption() {
            super(GRADLE_PROPERTY, CommandLineOptionConfiguration.create(LONG_OPTION,
                "Default URL of the Develocity server to publish Build Scan to. Triggers auto-application of the Develocity plugin if not already applied.\n" +
                    "Has no effect if the Develocity plugin is already applied and a server URL is configured."));
        }

        @Override
        public void applyTo(String value, StartParameterInternal settings, Origin origin) {
            settings.setDevelocityUrl(value);
        }

        @Override
        public void applyFromEnvVar(Map<String, String> envVars, StartParameterInternal settings) {
            String develocityUrlEnvVar = envVars.get(ENVIRONMENT_VARIABLE);
            if (develocityUrlEnvVar != null) {
                settings.setDevelocityUrl(develocityUrlEnvVar);
            }
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.DEVELOCITY;
        }
    }

    public static class DevelocityPluginVersionOption extends StringBuildOption<StartParameterInternal> {
        public static final String LONG_OPTION = "develocity-plugin-version";
        public static final String GRADLE_PROPERTY = "com.gradle.develocity.plugin.version";
        public static final String ENVIRONMENT_VARIABLE = "COM_GRADLE_DEVELOCITY_PLUGIN_VERSION";

        public DevelocityPluginVersionOption() {
            super(GRADLE_PROPERTY, CommandLineOptionConfiguration.create(LONG_OPTION,
                "Version of the Develocity plugin to auto-apply, must be 4.4.0 or higher if Develocity URL is specified as well.\n" +
                    "Used only if --develocity-url or --scan triggers auto-application of the Develocity plugin."));
        }

        @Override
        public void applyTo(String value, StartParameterInternal settings, Origin origin) {
            settings.setDevelocityPluginVersion(value);
        }

        @Override
        public void applyFromEnvVar(Map<String, String> envVars, StartParameterInternal settings) {
            String develocityPluginVersionEnvVar = envVars.get(ENVIRONMENT_VARIABLE);
            if (develocityPluginVersionEnvVar != null) {
                settings.setDevelocityPluginVersion(develocityPluginVersionEnvVar);
            }
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.DEVELOCITY;
        }
    }

    public static class DependencyLockingWriteOption extends EnabledOnlyBooleanBuildOption<StartParameterInternal> {
        public static final String LONG_OPTION = "write-locks";

        public DependencyLockingWriteOption() {
            super(null, CommandLineOptionConfiguration.create(LONG_OPTION, "Persists dependency resolution for locked configurations. Ignores existing locking information if it exists."));
        }

        @Override
        public void applyTo(StartParameterInternal settings, Origin origin) {
            settings.setWriteDependencyLocks(true);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.SECURITY;
        }
    }

    public static class DependencyVerificationWriteOption extends StringBuildOption<StartParameterInternal> {
        public static final String SHORT_OPTION = "M";
        public static final String LONG_OPTION = "write-verification-metadata";

        DependencyVerificationWriteOption() {
            super(null, CommandLineOptionConfiguration.create(LONG_OPTION, SHORT_OPTION,
                "Generates checksums for dependencies used in the project. Accepts a comma-separated list."));
        }

        @Override
        public void applyTo(String value, StartParameterInternal settings, Origin origin) {
            List<String> checksums = Splitter.on(",")
                .omitEmptyStrings()
                .trimResults()
                .splitToList(value)
                .stream()
                .map(String::toLowerCase)
                .collect(Collectors.toList());
            settings.setWriteDependencyVerifications(checksums);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.SECURITY;
        }
    }

    public static class DependencyVerificationModeOption extends EnumBuildOption<DependencyVerificationMode, StartParameterInternal> {

        private static final String GRADLE_PROPERTY = "org.gradle.dependency.verification";
        private static final String LONG_OPTION = "dependency-verification";
        private static final String SHORT_OPTION = "F";

        public DependencyVerificationModeOption() {
            super(LONG_OPTION,
                DependencyVerificationMode.class,
                DependencyVerificationMode.values(),
                GRADLE_PROPERTY,
                CommandLineOptionConfiguration.create(
                    LONG_OPTION, SHORT_OPTION, "Configures the dependency verification mode. Supported values are 'strict', 'lenient', or 'off'.")
            );
        }

        @Override
        public void applyTo(DependencyVerificationMode value, StartParameterInternal settings, Origin origin) {
            settings.setDependencyVerificationMode(value);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.SECURITY;
        }
    }

    public static class DependencyLockingUpdateOption extends ListBuildOption<StartParameterInternal> {

        public DependencyLockingUpdateOption() {
            super(null, CommandLineOptionConfiguration.create("update-locks", "Performs a partial update of the dependency lock. Allows passed-in module notations to change version.").incubating());
        }

        @Override
        public void applyTo(List<String> modulesToUpdate, StartParameterInternal settings, Origin origin) {
            settings.setLockedDependenciesToUpdate(modulesToUpdate);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.SECURITY;
        }
    }

    public static class RefreshKeysOption extends EnabledOnlyBooleanBuildOption<StartParameterInternal> {

        private static final String LONG_OPTION = "refresh-keys";

        public RefreshKeysOption() {
            super(null,
                CommandLineOptionConfiguration.create(LONG_OPTION, "Refreshes the public keys used for dependency verification."));
        }

        @Override
        public void applyTo(StartParameterInternal settings, Origin origin) {
            settings.setRefreshKeys(true);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.SECURITY;
        }
    }

    public static class ExportKeysOption extends EnabledOnlyBooleanBuildOption<StartParameterInternal> {

        public static final String LONG_OPTION = "export-keys";

        public ExportKeysOption() {
            super(null,
                CommandLineOptionConfiguration.create(LONG_OPTION, "Exports the public keys used for dependency verification."));
        }

        @Override
        public void applyTo(StartParameterInternal settings, Origin origin) {
            settings.setExportKeys(true);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.SECURITY;
        }
    }

    public static class ConfigurationCacheOption extends BooleanBuildOption<StartParameterInternal> {

        public static final String PROPERTY_NAME = "org.gradle.configuration-cache";
        public static final String DEPRECATED_PROPERTY_NAME = "org.gradle.unsafe.configuration-cache";
        public static final String LONG_OPTION = "configuration-cache";

        public ConfigurationCacheOption() {
            super(
                PROPERTY_NAME,
                DEPRECATED_PROPERTY_NAME,
                BooleanCommandLineOptionConfiguration.create(
                    LONG_OPTION,
                    "Enables the configuration cache. Gradle will try to reuse the build configuration from previous builds.",
                    "Disables the configuration cache."
                )
            );
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCache(Option.Value.value(value));
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.PERFORMANCE;
        }
    }

    public static class IsolatedProjectsOption extends DeprecatedAliasDisableWinsBooleanBuildOption<StartParameterInternal> {
        public static final String PROPERTY_NAME = "org.gradle.isolated-projects";
        public static final String DEPRECATED_PROPERTY_NAME = "org.gradle.unsafe.isolated-projects";
        public static final String LONG_OPTION = "isolated-projects";

        public IsolatedProjectsOption() {
            super(
                PROPERTY_NAME,
                DEPRECATED_PROPERTY_NAME,
                BooleanCommandLineOptionConfiguration.create(
                    LONG_OPTION,
                    "Enables Isolated Projects. Projects are configured in parallel. Implies `--configuration-cache`.",
                    "Disables Isolated Projects."
                ).incubating()
            );
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setIsolatedProjects(Option.Value.value(value));
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.PERFORMANCE;
        }
    }

    public static class IsolatedProjectsDiagnosticsOption extends DeprecatedAliasDisableWinsBooleanBuildOption<StartParameterInternal> {
        public static final String PROPERTY_NAME = "org.gradle.isolated-projects.diagnostics";
        public static final String DEPRECATED_PROPERTY_NAME = "org.gradle.unsafe.isolated-projects.diagnostics";

        public IsolatedProjectsDiagnosticsOption() {
            super(PROPERTY_NAME, DEPRECATED_PROPERTY_NAME);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setIsolatedProjectsDiagnostics(value);
        }
    }

    public static class IsolatedProjectsDangerouslyIgnoreProblemsOption extends DeprecatedAliasDisableWinsBooleanBuildOption<StartParameterInternal> {
        public static final String PROPERTY_NAME = "org.gradle.isolated-projects.dangerously-ignore-problems";
        public static final String DEPRECATED_PROPERTY_NAME = "org.gradle.unsafe.isolated-projects.dangerously-ignore-problems";

        public IsolatedProjectsDangerouslyIgnoreProblemsOption() {
            super(PROPERTY_NAME, DEPRECATED_PROPERTY_NAME);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setIsolatedProjectsDangerouslyIgnoreProblems(value);
        }
    }

    public static class ConfigurationCacheProblemsOption extends EnumBuildOption<ConfigurationCacheProblemsOption.Value, StartParameterInternal> {
        public static final String PROPERTY_NAME = "org.gradle.configuration-cache.problems";
        public static final String DEPRECATED_PROPERTY_NAME = "org.gradle.unsafe.configuration-cache-problems";
        public static final String LONG_OPTION = "configuration-cache-problems";

        public enum Value {
            FAIL, WARN
        }

        public ConfigurationCacheProblemsOption() {
            super(
                LONG_OPTION,
                Value.class,
                Value.values(),
                PROPERTY_NAME,
                DEPRECATED_PROPERTY_NAME,
                CommandLineOptionConfiguration.create(
                    LONG_OPTION,
                    "Configures how the configuration cache handles problems (fail or warn). Supported values are 'warn', or 'fail' (default)."
                )
            );
        }

        @Override
        public void applyTo(Value value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheProblems(value);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.DIAGNOSTICS;
        }
    }

    /**
     * Restores the pre-8.4 behavior where configuration inputs read while the task graph is being serialized
     * are not tracked.
     *
     * <p>Deprecated since Gradle 9.9 and scheduled for removal in Gradle 11, see
     * <a href="https://github.com/gradle/gradle/issues/39168">gradle/gradle#39168</a>.
     */
    public static class ConfigurationCacheIgnoreInputsDuringStore extends BooleanBuildOption<StartParameterInternal> {

        public static final String PROPERTY_NAME = "org.gradle.configuration-cache.inputs.unsafe.ignore.in-serialization";

        public ConfigurationCacheIgnoreInputsDuringStore() {
            super(PROPERTY_NAME);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheIgnoreInputsDuringStore(Option.Value.value(value));
        }
    }

    /**
     * Suppresses Configuration Cache problems for unsupported listeners registered in {@code BuildEventsListenersRegistry}.
     *
     * <p>Deprecated since Gradle 9.9 and scheduled for removal in Gradle 11, see
     * <a href="https://github.com/gradle/gradle/issues/39169">gradle/gradle#39169</a>.
     *
     * @since 9.0.0
     */
    public static class ConfigurationCacheIgnoreUnsupportedBuildEventsListeners extends BooleanBuildOption<StartParameterInternal> {

        public static final String PROPERTY_NAME = "org.gradle.configuration-cache.unsafe.ignore.unsupported-build-events-listeners";

        public ConfigurationCacheIgnoreUnsupportedBuildEventsListeners() {
            super(PROPERTY_NAME);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheIgnoreUnsupportedBuildEventsListeners(Option.Value.value(value));
        }
    }

    /**
     * Skips serialization of the standard output/error listeners registered on a task's logging manager during
     * configuration. When enabled, these listeners are not stored in the Configuration Cache, restoring the previous
     * behavior where they were silently dropped on a cache hit, so unsupported listeners no longer cause problems.
     *
     * <p>Deprecated since Gradle 9.9 and scheduled for removal in Gradle 11, see
     * <a href="https://github.com/gradle/gradle/issues/39170">gradle/gradle#39170</a>.
     *
     * @since 9.8.0
     */
    public static class ConfigurationCacheSkipTaskLoggingListenersSerialization extends BooleanBuildOption<StartParameterInternal> {

        public static final String PROPERTY_NAME = "org.gradle.configuration-cache.unsafe.skip-task-logging-listeners-serialization";

        public ConfigurationCacheSkipTaskLoggingListenersSerialization() {
            super(PROPERTY_NAME);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheSkipTaskLoggingListenersSerialization(Option.Value.value(value));
        }
    }

    public static class ConfigurationCacheMaxProblemsOption extends IntegerBuildOption<StartParameterInternal> {

        public static final String PROPERTY_NAME = "org.gradle.configuration-cache.max-problems";

        public static final String DEPRECATED_PROPERTY_NAME = "org.gradle.unsafe.configuration-cache.max-problems";

        public ConfigurationCacheMaxProblemsOption() {
            super(PROPERTY_NAME, DEPRECATED_PROPERTY_NAME);
        }

        @Override
        public void applyTo(int value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheMaxProblems(value);
        }

    }

    /**
     * Excludes file system checks such as {@code File.exists()} on the listed paths from configuration input tracking.
     *
     * <p>Deprecated since Gradle 9.9 and scheduled for removal in Gradle 11, see
     * <a href="https://github.com/gradle/gradle/issues/39167">gradle/gradle#39167</a>.
     */
    public static class ConfigurationCacheIgnoredFileSystemCheckInputs extends StringBuildOption<StartParameterInternal> {

        public static final String PROPERTY_NAME = "org.gradle.configuration-cache.inputs.unsafe.ignore.file-system-checks";

        public ConfigurationCacheIgnoredFileSystemCheckInputs() {
            super(PROPERTY_NAME);
        }

        @Override
        public void applyTo(String value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheIgnoredFileSystemCheckInputs(value);
        }
    }

    public static class ConfigurationCacheDebugOption extends BooleanBuildOption<StartParameterInternal> {

        public static final String PROPERTY_NAME = "org.gradle.internal.configuration-cache.debug";
        public static final String DEPRECATED_PROPERTY_NAME = "org.gradle.unsafe.configuration-cache.debug";

        public ConfigurationCacheDebugOption() {
            super(PROPERTY_NAME, DEPRECATED_PROPERTY_NAME);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheDebug(value);
        }
    }

    public static class ConfigurationCacheParallelOption extends BooleanBuildOption<StartParameterInternal> {

        public static final String PROPERTY_NAME = "org.gradle.configuration-cache.parallel";

        public ConfigurationCacheParallelOption() {
            super(PROPERTY_NAME);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheParallel(value);
        }
    }

    public static class ConfigurationCacheReadOnlyOption extends BooleanBuildOption<StartParameterInternal> {

        public static final String PROPERTY_NAME = "org.gradle.configuration-cache.read-only";

        public ConfigurationCacheReadOnlyOption() {
            super(PROPERTY_NAME);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheReadOnly(value);
        }
    }

    public static class ConfigurationCacheEntriesPerKeyOption extends IntegerBuildOption<StartParameterInternal> {

        public static final String PROPERTY_NAME = "org.gradle.configuration-cache.entries-per-key";

        public ConfigurationCacheEntriesPerKeyOption() {
            super(PROPERTY_NAME);
        }

        @Override
        public void applyTo(int value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheEntriesPerKey(value);
        }
    }

    public static class ConfigurationCacheRecreateOption extends BooleanBuildOption<StartParameterInternal> {

        public static final String PROPERTY_NAME = "org.gradle.internal.configuration-cache.recreate-cache";
        public static final String DEPRECATED_PROPERTY_NAME = "org.gradle.unsafe.configuration-cache.recreate-cache";

        public ConfigurationCacheRecreateOption() {
            super(PROPERTY_NAME, DEPRECATED_PROPERTY_NAME);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheRecreateCache(value);
        }

    }

    public static class ConfigurationCacheQuietOption extends BooleanBuildOption<StartParameterInternal> {

        public static final String PROPERTY_NAME = "org.gradle.internal.configuration-cache.quiet";
        public static final String DEPRECATED_PROPERTY_NAME = "org.gradle.unsafe.configuration-cache.quiet";

        public ConfigurationCacheQuietOption() {
            super(PROPERTY_NAME, DEPRECATED_PROPERTY_NAME);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheQuiet(value);
        }
    }

    /**
     * Enables stricter integrity checks of the stored configuration cache entries, at the cost of potential performance penalty and significantly inflated entry size.
     * Can be useful when debugging store failures.
     */
    public static class ConfigurationCacheIntegrityCheckOption extends BooleanBuildOption<StartParameterInternal> {
        public static final String PROPERTY_NAME = "org.gradle.configuration-cache.integrity-check";

        public ConfigurationCacheIntegrityCheckOption() {
            super(PROPERTY_NAME);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheIntegrityCheckEnabled(value);
        }
    }

    /**
     * When set, tells Gradle to emit heap dumps in the given directory after loading the work graph on a Configuration Cache hit,
     * after storing and loading the work graph on a Configuration Cache miss.
     */
    public static class ConfigurationCacheHeapDumpDir extends StringBuildOption<StartParameterInternal> {
        public static final String PROPERTY_NAME = "org.gradle.configuration-cache.heap-dump-dir";

        public ConfigurationCacheHeapDumpDir() {
            super(PROPERTY_NAME);
        }

        @Override
        public void applyTo(String value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheHeapDumpDir(value);
        }
    }

    /**
     * Whether [project property accesses][org.gradle.api.internal.properties.GradleProperties] are tracked individually
     * to increase cache hit rates.
     *
     * Increases memory usage proportionally to the number of projects and property accesses.
     *
     * It can be disabled to save on memory.
     *
     * The default is `true`.
     */
    public static class ConfigurationCacheFineGrainedPropertyTracking extends BooleanBuildOption<StartParameterInternal> {
        public static final String PROPERTY_NAME = "org.gradle.configuration-cache.fine-grained-property-tracking";

        public ConfigurationCacheFineGrainedPropertyTracking() {
            super(PROPERTY_NAME);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.setConfigurationCacheFineGrainedPropertyTracking(value);
        }
    }

    public static class PropertyUpgradeReportOption extends EnabledOnlyBooleanBuildOption<StartParameterInternal> {

        public static final String LONG_OPTION = "property-upgrade-report";

        public PropertyUpgradeReportOption() {
            super(null, CommandLineOptionConfiguration.create(LONG_OPTION, "Runs the build with the experimental property upgrade report.").incubating());
        }

        @Override
        public void applyTo(StartParameterInternal settings, Origin origin) {
            settings.setPropertyUpgradeReportEnabled(true);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.DIAGNOSTICS;
        }
    }

    public static class ProblemReportGenerationOption extends BooleanBuildOption<StartParameterInternal> {

        public static final String LONG_OPTION = "problems-report";
        public static final String GRADLE_PROPERTY = "org.gradle.problems.report";

        public ProblemReportGenerationOption() {
            super(GRADLE_PROPERTY, BooleanCommandLineOptionConfiguration.create(LONG_OPTION, "Enables the HTML problems report.", "Disables the HTML problems report.").incubating());
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, Origin origin) {
            settings.enableProblemReportGeneration(value);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.DIAGNOSTICS;
        }
    }

    public static class TaskGraphOption extends EnabledOnlyBooleanBuildOption<StartParameterInternal> {

        public static final String LONG_OPTION = "task-graph";

        public TaskGraphOption() {
            super(null, CommandLineOptionConfiguration.create(LONG_OPTION, "Prints the task graph instead of executing tasks."));
        }

        @Override
        public void applyTo(StartParameterInternal settings, Origin origin) {
            settings.setTaskGraph(true);
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.DIAGNOSTICS;
        }
    }

    public static class ParallelToolingModelBuildingOption extends BooleanBuildOption<StartParameterInternal> {
        public static final String PROPERTY_NAME = "org.gradle.tooling.parallel";

        public ParallelToolingModelBuildingOption() {
            super(PROPERTY_NAME);
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, @Nullable Origin origin) {
            settings.setParallelToolingModelBuilding(Option.Value.value(value));
        }
    }

    public static class AgentOption extends BooleanBuildOption<StartParameterInternal> {
        public static final String LONG_OPTION = "agent";
        public static final String PROPERTY_NAME = "org.gradle.agent";
        public static final String ENVIRONMENT_VARIABLE = "ORG_GRADLE_AGENT";

        public AgentOption() {
            super(
                PROPERTY_NAME,
                BooleanCommandLineOptionConfiguration.create(
                    LONG_OPTION,
                    "Enables agent mode, for builds driven by an AI agent.",
                    "Disables agent mode."
                ).incubating()
            );
        }

        @Override
        public void applyTo(boolean value, StartParameterInternal settings, @Nullable Origin origin) {
            settings.setAgentMode(value);
        }

        @Override
        public void applyFromEnvVar(Map<String, String> envVars, StartParameterInternal settings) {
            String value = envVars.get(ENVIRONMENT_VARIABLE);
            if (value != null) {
                settings.setAgentMode(Boolean.parseBoolean(value.trim()));
            }
        }

        @Override
        protected OptionCategory getCategory() {
            return OptionCategory.CONSOLE;
        }
    }
}
