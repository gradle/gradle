plugins {
    id("gradlebuild.internal.java")
    id("gradlebuild.kotlin-dsl-plugin-bundle-integ-tests")
}

description = "Execution engine end-to-end tests"

dependencies {
    integTestDistributionRuntimeOnly(projects.distributionsFull)

    integTestImplementation(projects.baseServices)
    integTestImplementation(projects.coreApi)
    integTestImplementation(projects.execution)
    integTestImplementation(libs.groovy)
    integTestImplementation(libs.guava)
    integTestImplementation(testLibs.spock)
}

errorprone {
    nullawayEnabled = true
}
