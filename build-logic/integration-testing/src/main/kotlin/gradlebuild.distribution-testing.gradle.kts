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

import gradlebuild.basics.repoRoot
import gradlebuild.basics.util.getSingleFileProvider
import gradlebuild.cleanup.services.CachesCleaner
import gradlebuild.cleanup.services.DaemonTracker
import gradlebuild.integrationtests.extension.IntegrationTestExtension
import gradlebuild.integrationtests.setSystemPropertiesOfTestJVM
import gradlebuild.integrationtests.tasks.DistributionTest

plugins {
    java
    id("gradlebuild.module-identity")
}

val intTestHomeDir = repoRoot().dir("intTestHomeDir")

val cachesCleanerService = gradle.sharedServices.registerIfAbsent("cachesCleaner", CachesCleaner::class) {
    parameters.gradleVersion = gradleModule.identity.version.map { it.version }
    parameters.homeDir = intTestHomeDir
}

/**
 * Tells the daemon tracker which Java processes the tests of a task left behind.
 * The root project registers the daemon tracker with the `gradlebuild.cleanup` plugin.
 */
abstract class LeakedDaemonsCollector : TaskLifecycleListener<DistributionTest> {
    @get:ServiceReference("daemonTracker")
    abstract val daemonTracker: Property<DaemonTracker>

    private
    var processesBeforeTask = emptySet<String>()

    override fun beforeExecution(task: DistributionTest) {
        processesBeforeTask = daemonTracker.get().runningJavaProcesses()
    }

    override fun afterExecution(task: DistributionTest, state: TaskState) {
        // A task that is skipped, up-to-date or loaded from the build cache ran no tests
        if (!state.skipped) {
            daemonTracker.get().addProcessesLeftBy(task.path, processesBeforeTask)
        }
    }
}

tasks.withType<DistributionTest>().configureEach {
    shouldRunAfter("test")

    setJvmArgsOfTestJvm()
    setSystemPropertiesOfTestJVM("default")
    configureGradleTestEnvironment()
    cachesCleaner = cachesCleanerService
}
tasks.withType<DistributionTest>().addLifecycleListener(LeakedDaemonsCollector::class.java)

fun executerRequiresFullDistribution(taskName: String) =
    taskName.startsWith("noDaemon")

fun DistributionTest.configureGradleTestEnvironment() {
    val taskName = name

    gradleInstallationForTest.apply {
        gradleDistribution.homeDir.fileProvider(
            if (executerRequiresFullDistribution(taskName)) {
                configurations["${prefix}TestFullDistributionRuntimeClasspath"].getSingleFileProvider()
            } else {
                configurations["${prefix}TestDistributionRuntimeClasspath"].getSingleFileProvider()
            }
        )
        // Set the base user home dir to be share by integration tests.
        // The actual user home dir will be a subfolder using the name of the distribution.
        gradleUserHomeDir = intTestHomeDir
        // The user home dir is not wiped out by clean. Move the daemon working space underneath the build dir so they don't pile up on CI.
        // The actual daemon registry dir will be a subfolder using the name of the distribution.
        daemonRegistry = repoRoot().dir("build/daemon")
        gradleSnippetsDir = repoRoot().dir("platforms/documentation/docs/src/snippets") // TODO use dependency management
        distZipVersion = project.version.toString()
    }

    // Wire the different inputs for local distributions and repos that are declared by dependencies in the build scripts
    normalizedDistributionZip.distributionZip = configurations["${prefix}TestNormalizedDistributionPath"]
    binDistributionZip.distributionZip = configurations["${prefix}TestBinDistributionPath"]
    allDistributionZip.distributionZip = configurations["${prefix}TestAllDistributionPath"]
    docsDistributionZip.distributionZip = configurations["${prefix}TestDocsDistributionPath"]
    srcDistributionZip.distributionZip = configurations["${prefix}TestSrcDistributionPath"]
    localRepository.localRepo = configurations["${prefix}TestLocalRepositoryPath"]
}

fun DistributionTest.setJvmArgsOfTestJvm() {
    jvmArgs("-Xmx${project.the<IntegrationTestExtension>().testJvmXmx.get()}", "-XX:+HeapDumpOnOutOfMemoryError", "-XX:+ExitOnOutOfMemoryError")
}
