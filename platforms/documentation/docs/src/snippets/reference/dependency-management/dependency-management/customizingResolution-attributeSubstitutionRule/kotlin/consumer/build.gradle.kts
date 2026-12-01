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
        substitute(platform(module("com.google.guava:guava:33.8.0-jre")))
            .using(module("com.google.guava:guava:33.8.0-jre"))
    }
}
// end::substitution_rule[]

// tag::substitution_rule_alternative[]
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(variant(module("com.google.guava:guava:33.8.0-jre")) {
            attributes {
                attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.REGULAR_PLATFORM))
            }
        }).using(module("com.google.guava:guava:33.8.0-jre"))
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
