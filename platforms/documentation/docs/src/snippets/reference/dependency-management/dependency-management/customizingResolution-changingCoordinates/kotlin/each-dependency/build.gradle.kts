plugins {
    id("java-library")
}

dependencies {
    implementation("org.software:managed-library")
    implementation("org.software:some-library:1.2")
}

// tag::custom-versioning-scheme[]
configurations.runtimeClasspath {
    resolutionStrategy.eachDependency {
        if (requested.version.isNullOrEmpty()) {
            val version = getVersionFor(requested.group, requested.name)
            useVersion(version.version)
            because(version.because)
        }
    }
}

data class ManagedVersion(val version: String, val because: String)

fun getVersionFor(group: String, name: String): ManagedVersion {
    // Some custom logic that finds the version to use
    return ManagedVersion(version = "1.0", because = "Tested by QA")
}
// end::custom-versioning-scheme[]

// tag::denying_version[]
configurations.runtimeClasspath {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.software" && requested.name == "some-library" && requested.version == "1.2") {
            useVersion("1.2.1")
            because("Fixes critical bug in 1.2")
        }
    }
}
// end::denying_version[]

tasks.register("showResolution") {
    val root = configurations.runtimeClasspath.flatMap { it.incoming.resolutionResult.rootComponent }
    doLast {
        root.get().dependencies.filterIsInstance<ResolvedDependencyResult>().forEach {
            println("each-dependency: ${it.requested.displayName} -> ${it.selected.id.displayName} (${it.resolvedVariant.displayName})")
        }
    }
}
