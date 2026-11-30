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
