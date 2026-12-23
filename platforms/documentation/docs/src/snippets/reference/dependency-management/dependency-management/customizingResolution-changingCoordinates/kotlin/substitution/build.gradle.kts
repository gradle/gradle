plugins {
    id("java-library")
}

dependencies {
    implementation(platform("org.example:platform:1.0"))
    implementation(testFixtures("org.example:lib:1.0"))
    implementation("org.software:managed-library")
    implementation("org.software:some-library:1.2")
}

// tag::relocation[]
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
// end::relocation[]

// tag::custom-versioning-scheme[]
configurations.runtimeClasspath {
    resolutionStrategy.dependencySubstitution {
        all {
            requested.let {
                if (it is ModuleComponentSelector && it.version.isEmpty()) {
                    val version = getVersionFor(it.group, it.module)
                    useModule(it.group, it.module, version.version)
                    because(version.because)
                }
            }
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
    resolutionStrategy.dependencySubstitution {
        all {
            requested.let {
                if (it is ModuleComponentSelector && it.group == "org.software" && it.module == "some-library" && it.version == "1.2") {
                    useModule(it.group, it.module, "1.2.1")
                    because("Fixes critical bug in 1.2")
                }
            }
        }
    }
}
// end::denying_version[]

tasks.register("showResolution") {
    dependsOn(":each-dependency:showResolution")
    val root = configurations.runtimeClasspath.flatMap { it.incoming.resolutionResult.rootComponent }
    doLast {
        root.get().dependencies.filterIsInstance<ResolvedDependencyResult>().forEach {
            println("substitution: ${it.requested.displayName} -> ${it.selected.id.displayName} (${it.resolvedVariant.displayName})")
        }
    }
}
