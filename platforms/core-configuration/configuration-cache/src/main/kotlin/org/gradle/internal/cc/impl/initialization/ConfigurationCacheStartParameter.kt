/*
 * Copyright 2020 the original author or authors.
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

package org.gradle.internal.cc.impl.initialization

import org.gradle.StartParameter
import org.gradle.api.internal.StartParameterInternal
import org.gradle.api.logging.LogLevel
import org.gradle.initialization.StartParameterBuildOptions.ConfigurationCacheProblemsOption
import org.gradle.internal.buildoption.InternalOptions
import org.gradle.internal.buildtree.BuildModelParameters
import org.gradle.internal.cc.impl.Workarounds
import org.gradle.internal.extensions.stdlib.unsafeLazy
import org.gradle.internal.initialization.layout.BuildTreeLocations
import org.gradle.internal.service.scopes.Scope
import org.gradle.internal.service.scopes.ServiceScope
import org.gradle.util.internal.IncubationLogger
import java.io.File


@ServiceScope(Scope.BuildTree::class)
class ConfigurationCacheStartParameter internal constructor(
    private val buildTreeLocations: BuildTreeLocations,
    private val startParameter: StartParameterInternal,
    internalOptions: InternalOptions,
    private val modelParameters: BuildModelParameters,
) {

    /**
     * Should be provided if a link to the report is expected even if no errors were found.
     * Useful in testing.
     */
    val alwaysLogReportLinkAsWarning: Boolean = internalOptions.getBoolean("org.gradle.internal.configuration-cache.report-link-as-warning", false)

    /**
     * Custom output directory for the Configuration Cache report relative to the build tree root directory.
     * Useful in testing.
     *
     * The default (when null) is to write the report under `<root build buildDir>/reports/configuration-cache`.
     */
    val customReportOutputDirectory: File? by lazy {
        internalOptions.getStringOrNull("org.gradle.internal.configuration-cache.report-output-directory")?.let {
            buildTreeLocations.buildTreeRootDirectory.resolve(it)
        }
    }

    /**
     * Whether a cache entry whose fingerprint is invalid for a single project can be updated by configuring only that project.
     * Takes effect only with Isolated Projects in builds that run tasks and build no models.
     *
     * The default is `false`.
     */
    val isIncrementalConfiguration: Boolean =
        internalOptions.getBoolean("org.gradle.internal.isolated-projects.incremental-configuration", false) &&
            modelParameters.isIsolatedProjects &&
            !modelParameters.isModelBuilding

    /**
     * Prototype aid for measurements with incremental configuration: every build service that is not Gradle's own gives each project
     * its own instance while the project is configured, as if it were marked with
     * [org.gradle.api.services.internal.ProjectScopedWhileConfiguring].
     */
    val isEveryBuildServiceProjectScoped: Boolean =
        internalOptions.getStringOrNull("org.gradle.internal.isolated-projects.incremental-configuration.project-scoped-services") == "all"

    /**
     * Prototype aid for measurements with incremental configuration: parts of the names of plugins or scripts whose callbacks that are
     * not isolated are assumed not to change what projects produce, separated by commas.
     */
    val trustedCallbackSources: List<String> =
        internalOptions.getStringOrNull("org.gradle.internal.isolated-projects.incremental-configuration.trusted-callback-sources")
            ?.split(',')?.filter { it.isNotBlank() }.orEmpty()

    /**
     * Prototype aid for incremental configuration: a file to write one line per written fingerprint entry to.
     */
    val fingerprintDumpFile: File? =
        internalOptions.getStringOrNull("org.gradle.internal.isolated-projects.incremental-configuration.dump-fingerprint")?.let(::File)

    /**
     * Whether strings stored to the configuration cache should be deduplicated
     * in order to save space on disk and to use less memory on a cache hit.
     *
     * The default is `true`. With [isIncrementalConfiguration], strings are deduplicated inside each state file only,
     * as one strings file per entry cannot be updated per project.
     */
    val isDeduplicatingStrings: Boolean =
        internalOptions.getBoolean("org.gradle.internal.configuration-cache.deduplicate-strings", true)

    /**
     * Whether shareable objects in the configuration cache should be shared
     * in order to save space on disk and to use less memory on a cache hit.
     *
     * The default is `true`. Always `false` with [isIncrementalConfiguration], for the same reason as [isDeduplicatingStrings].
     */
    val isSharingObjects: Boolean =
        !isIncrementalConfiguration && internalOptions.getBoolean("org.gradle.internal.configuration-cache.share-objects", true)

    /**
     * See [org.gradle.initialization.StartParameterBuildOptions.ConfigurationCacheFineGrainedPropertyTracking].
     */
    val isFineGrainedPropertyTracking: Boolean
        get() = startParameter.isConfigurationCacheFineGrainedPropertyTracking

    val gradleProperties: Map<String, Any?>
        get() = startParameter.projectPropertiesUntracked
            .filterKeys { !Workarounds.isIgnoredStartParameterProperty(it) }

    val configurationCacheLogLevel: LogLevel by lazy {
        if (startParameter.isConfigurationCacheQuiet) LogLevel.INFO else LogLevel.LIFECYCLE
    }

    val isIgnoreInputsDuringStore: Boolean
        get() = startParameter.configurationCacheIgnoreInputsDuringStore.get()

    val maxProblems: Int
        get() = startParameter.configurationCacheMaxProblems

    val ignoredFileSystemCheckInputs: String?
        get() = startParameter.configurationCacheIgnoredFileSystemCheckInputs

    val isDebug: Boolean
        get() = startParameter.isConfigurationCacheDebug

    val isWarningMode: Boolean
        get() = startParameter.configurationCacheProblems == ConfigurationCacheProblemsOption.Value.WARN

    val recreateCache: Boolean
        get() = startParameter.isConfigurationCacheRecreateCache

    /**
     * Whether we should skip creating an entry in case of a cache miss.
     */
    val isReadOnlyCache: Boolean by lazy {
        startParameter.isConfigurationCacheReadOnly.also { enabled ->
            if (enabled) {
                IncubationLogger.incubatingFeatureUsed("Read-only Configuration Cache")
            }
        }
    }

    val isIntegrityCheckEnabled: Boolean
        get() = startParameter.isConfigurationCacheIntegrityCheckEnabled

    /**
     * See [StartParameter.getProjectDir].
     */
    val projectDirectory: File?
        get() = startParameter.projectDir

    val currentDirectory: File
        get() = startParameter.currentDir

    val buildTreeRootDirectory: File
        get() = buildTreeLocations.buildTreeRootDirectory

    val isOffline
        get() = startParameter.isOffline

    /**
     * Whether the local Maven settings.xml applies to this build's Maven repositories. Part of the cache
     * key rather than a fingerprint input: with the feature off nothing reads the settings, so there is no
     * input to invalidate when it is turned on.
     */
    val isSharedMavenMirrorSettings
        get() = startParameter.isSharedMavenMirrorSettings

    val isRefreshDependencies
        get() = startParameter.isRefreshDependencies

    val isWriteDependencyLocks
        get() = startParameter.isWriteDependencyLocks && !isUpdateDependencyLocks

    val isUpdateDependencyLocks
        get() = startParameter.lockedDependenciesToUpdate.isNotEmpty()

    val requestedTaskNames: List<String> by unsafeLazy {
        startParameter.taskNames
    }

    val excludedTaskNames: Set<String>
        get() = startParameter.excludedTaskNames

    val allInitScripts: List<File>
        get() = startParameter.allInitScripts

    val gradleUserHomeDir: File
        get() = startParameter.gradleUserHomeDir

    val includedBuilds: List<File>
        get() = startParameter.includedBuilds

    val isBuildScan: Boolean
        get() = startParameter.isBuildScan

    val isNoBuildScan: Boolean
        get() = startParameter.isNoBuildScan

    val develocityUrl: String?
        get() = startParameter.develocityUrl

    val develocityPluginVersion: String?
        get() = startParameter.develocityPluginVersion

    /**
     * Determines whether Isolated Projects option was enabled.
     *
     * Uses a build model parameter rather than a start parameter as the latter is not final and can be affected by other options of the build.
     */
    val isIsolatedProjects: Boolean
        get() = modelParameters.isIsolatedProjects

    /**
     * Determines whether Isolated Projects Diagnostics mode is enabled.
     *
     * In Diagnostics mode, project configuration runs sequentially so that all IP violations can be collected
     * deterministically. Outside Diagnostics mode, IP runs in optimistic-parallel mode and violations should
     * fail the build as soon as they are discovered.
     *
     * Uses a build model parameter rather than a start parameter as the latter is not final and can be affected by other options of the build.
     */
    val isIsolatedProjectsDiagnostics: Boolean
        get() = modelParameters.isIsolatedProjectsDiagnostics

    /**
     * Determines whether Isolated Projects "dangerously ignore problems" option is enabled.
     *
     * With this option, IP violations are reported but do not fail the build, so it can be timed to
     * estimate the speedup before the violations are fixed. Outputs may be incorrect and the build
     * may crash.
     *
     * Uses a build model parameter rather than a start parameter as the latter is not final and can be affected by other options of the build.
     */
    val isIsolatedProjectsDangerouslyIgnoreProblems: Boolean
        get() = modelParameters.isIsolatedProjectsDangerouslyIgnoreProblems

    val entriesPerKey: Int
        get() = startParameter.configurationCacheEntriesPerKey
}
