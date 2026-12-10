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
    pluginsRuntimeOnly(projects.wrapperMain) {
        because("Need to include the wrapper source in the distribution")
    }
    pluginsRuntimeOnly(projects.buildProfile)
    pluginsRuntimeOnly(projects.antlr)
    pluginsRuntimeOnly(projects.enterprise)
    pluginsRuntimeOnly(projects.unitTestFixtures)

    pluginsRuntimeOnly(projects.xdlPlugins)
    // The model builders of the XDL sync, whose models the `xdl-gradle-sync` program requests over the Tooling API.
    pluginsRuntimeOnly(projects.xdlToolingBuilders)

    // The shared schema foundation the built-in ecosystems import. Also PUBLISHED as
    // org.gradle:gradle-xdl-common-ecosystem and served by the embedded repo (repo/); bundled so its
    // facade classes load parent-first from the distribution.
    pluginsRuntimeOnly(projects.xdlCommonEcosystem)
    // The plugin-development ecosystem — the declarative face of authoring an XDL plugin; its
    // reaction drives the real java-library/java-gradle-plugin/xdl-gradle-plugin machinery.
    pluginsRuntimeOnly(projects.xdlPluginDevelopment)
    pluginsRuntimeOnly(projects.xdlPluginDevelopmentPlugin)

    // The embedded Maven repository (repo/ in the image): the published ecosystem libraries at the
    // distribution version — the full offline-resolution closure a consumer build's settings
    // classpath needs when the XDL provider injects built-in ecosystems into dependency resolution.
    // (The XDL API the libraries' facades extend, :xdl-api, is a compileOnly dependency of theirs, named
    // by no published metadata, and present in lib/ — so the repository has nothing to serve for it.)
    distributionRepositoryOnly(projects.xdlCommonEcosystem)
    distributionRepositoryOnly(projects.xdlPluginDevelopment)
    // Which of those libraries a build's settings classpath gets when it requests a built-in
    // ecosystem plugin: the plugin carriers' companion modules, in gradle-runtime-api-info.
    distributionCompanionModulesOnly(projects.xdlPluginDevelopmentPlugin)

    // The agent skills of tools/skills: the plugins xdl-gradle-lang and xdl-lang, with the marketplace file that lists
    // both. An agent installs them from the directory that `--print-tools-path` prints, so the skills and the programs
    // of tools/bin are of one version.
    distributionSkillsOnly(projects.xdlSkills)
}

// The programs of the XDL editor tooling, in tools/, where editors and agents find them with `--print-tools-path`.
// The main classes are those of the programs' own `application` builds.
val xdlLsp = distributionTools.register("xdl-lsp", "xdl.lsp.MainKt")
val xdlFmt = distributionTools.register("xdl-fmt", "xdl.fmt.cli.MainKt")
val xdlLspClient = distributionTools.register("xdl-lsp-client", "xdl.lsp.client.MainKt")
val xdlGradleSync = distributionTools.register("xdl-gradle-sync", "xdl.gradle.sync.MainKt")

dependencies {
    // The language server, and the server extensions that it finds on its classpath with ServiceLoader.
    xdlLsp(libs.xdlLsp)
    xdlLsp(libs.xdlLspPlanner) {
        because("The edit planner answers the visual editor's model and plans its edits, for the structured edits of xdl-lsp-client")
    }
    xdlLsp(libs.xdlLspEditor) {
        because("The visual editor's extension notifies an editor that opts in of a changed model")
    }
    xdlLsp(projects.xdlLspExtension) {
        because("The extension of Gradle builds completes the class names of ClassRef values and marks the class fields of the visual editor's model")
    }
    xdlFmt(libs.xdlFmtCli)
    xdlLspClient(libs.xdlLspClient)
    // The sync takes the Tooling API as its shaded jar, as every program of tools/ does, and its slf4j binding, which
    // the other programs do not take.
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
