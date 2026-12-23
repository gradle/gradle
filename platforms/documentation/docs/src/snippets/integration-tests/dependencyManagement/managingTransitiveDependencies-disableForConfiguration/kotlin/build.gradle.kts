plugins {
    `java-library`
}

repositories {
    mavenCentral()
}

// tag::transitive-per-configuration[]
configurations.configureEach {
    isTransitive = false
}

// tag::dependency-config[]
dependencies {
    implementation("com.google.guava:guava:33.8.0-jre")
}
// end::dependency-config[]
// end::transitive-per-configuration[]

tasks.register<Copy>("copyLibs") {
    from(configurations.compileClasspath)
    into(layout.buildDirectory.dir("libs"))
}
