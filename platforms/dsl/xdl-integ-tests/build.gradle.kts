plugins {
    id("gradlebuild.internal.java")
    id("gradlebuild.xdl-stable-contract-coverage")
}

description = "XDL (.gradle.xdl) scripting language integration tests"

dependencies {
    integTestImplementation(projects.internalTesting)
    integTestImplementation(projects.baseServices)
    integTestImplementation(projects.logging)
    integTestImplementation(projects.coreApi)

    integTestDistributionRuntimeOnly(projects.distributionsFull)

    // The consumers of the coverage check of @StableContract, `checkXdlStableContractCoverage`. A new project whose code
    // references a class of the XDL toolkit, or whose classes in a package `xdl.*` a consumer references, applies
    // `gradlebuild.xdl-stable-contract-consumer` and is listed here.
    xdlStableContractConsumers(projects.xdlBenchmark)
    xdlStableContractConsumers(projects.xdlLspExtension)
    xdlStableContractConsumers(projects.xdlPlugins)
    xdlStableContractConsumers(projects.xdlProvider)
    xdlStableContractConsumers(projects.xdlRuntime)
    xdlStableContractConsumers(projects.xdlSkills)
    xdlStableContractConsumers(projects.xdlSync)
    xdlStableContractConsumers(projects.xdlToolingBuilders)
    xdlStableContractConsumers(projects.xdlToolingModels)
}

errorprone {
    nullawayEnabled = true
}
