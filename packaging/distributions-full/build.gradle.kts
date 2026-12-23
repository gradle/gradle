import gradlebuild.basics.BuildEnvironmentExtension

plugins {
    id("gradlebuild.distribution.packaging")
    id("gradlebuild.verify-build-environment")
    id("gradlebuild.install")
}

description = "The collector project for the entirety of the Gradle distribution"

dependencies {
    coreRuntimeOnly(platform(projects.corePlatform))

    publicAbiOnly(projects.publicApi) {
        capabilities {
            requireCapability("org.gradle.experimental:gradle-public-api-legacy")
        }
    }

    agentsRuntimeOnly(projects.instrumentationAgent)

    pluginsRuntimeOnly(platform(projects.distributionsPublishing))
    pluginsRuntimeOnly(platform(projects.distributionsJvm))
    pluginsRuntimeOnly(platform(projects.distributionsNative))

    pluginsRuntimeOnly(projects.pluginDevelopment)
    pluginsRuntimeOnly(projects.buildConfiguration)
    pluginsRuntimeOnly(projects.buildInit)
    pluginsRuntimeOnly(projects.wrapperPlugin)
    pluginsRuntimeOnly(projects.wrapperMain) {
        because("Need to include the wrapper source in the distribution")
    }
    pluginsRuntimeOnly(projects.buildProfile)
    pluginsRuntimeOnly(projects.antlr)
    pluginsRuntimeOnly(projects.enterprise)
    pluginsRuntimeOnly(projects.unitTestFixtures)

    pluginsRuntimeOnly(projects.xdlPlugins)
    pluginsRuntimeOnly(projects.xdlToolingBuilders)
    pluginsRuntimeOnly(projects.xdlCommonEcosystem)
    pluginsRuntimeOnly(projects.xdlPluginDevelopment)
    pluginsRuntimeOnly(projects.xdlPluginDevelopmentPlugin)

    // The embedded Maven repository, repo/
    distributionRepositoryOnly(projects.xdlCommonEcosystem)
    distributionRepositoryOnly(projects.xdlPluginDevelopment)
    distributionCompanionModulesOnly(projects.xdlPluginDevelopmentPlugin)

    distributionSkillsOnly(projects.xdlSkills)
}

// The programs of tools/bin
val xdlLsp = distributionTools.register("xdl-lsp", "xdl.lsp.MainKt")
val xdlFmt = distributionTools.register("xdl-fmt", "xdl.fmt.cli.MainKt")
val xdlLspClient = distributionTools.register("xdl-lsp-client", "xdl.lsp.client.MainKt")
val xdlGradleSync = distributionTools.register("xdl-gradle-sync", "xdl.gradle.sync.MainKt")

dependencies {
    xdlLsp(libs.xdlLsp)
    // Language server extensions, found with ServiceLoader
    xdlLsp(libs.xdlLspPlanner)
    xdlLsp(libs.xdlLspEditor)
    xdlLsp(projects.xdlLspExtension)
    xdlFmt(libs.xdlFmtCli)
    xdlLspClient(libs.xdlLspClient)
    xdlGradleSync(projects.xdlSync)
}

// This is required for the separate promotion build and should be adjusted there in the future
val buildEnvironmentExtension = extensions.getByType(BuildEnvironmentExtension::class)
tasks.register<Copy>("copyDistributionsToRootBuild") {
    group = "distribution"
    description = "Copies the built distributions into the root build's distributions directory for the promotion build."
    dependsOn("buildDists")
    from(layout.buildDirectory.dir("distributions"))
    into(buildEnvironmentExtension.rootProjectBuildDir.dir("distributions"))
}
