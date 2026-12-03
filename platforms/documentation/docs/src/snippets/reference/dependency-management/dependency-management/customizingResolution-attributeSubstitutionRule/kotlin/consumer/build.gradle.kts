plugins {
    id("myproject.java-library-conventions")
}

// tag::dependencies[]
dependencies {
    implementation(project(":lib"))
}
// end::dependencies[]

// tag::substitution_rule[]
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(platform(module("org.apache.commons:commons-lang3:3.22.0")))
            .using(module("org.apache.commons:commons-lang3:3.22.0"))
    }
}
// end::substitution_rule[]

// tag::substitution_rule_alternative[]
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(variant(module("org.apache.commons:commons-lang3:3.22.0")) {
            attributes {
                attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.REGULAR_PLATFORM))
            }
        }).using(module("org.apache.commons:commons-lang3:3.22.0"))
    }
}
// end::substitution_rule_alternative[]

tasks.register("resolve") {
    val classpath: FileCollection = configurations.runtimeClasspath.get()
    inputs.files(classpath)
    doLast {
        println(classpath.files.map { it.name })
    }
}
