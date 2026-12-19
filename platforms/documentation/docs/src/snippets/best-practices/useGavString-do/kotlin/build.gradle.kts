plugins {
    id("java-library")
}

repositories {
    mavenCentral()
}

// tag::do-this[]
dependencies {
    implementation("com.fasterxml.jackson.core:jackson-databind:2.17.0") // <1>
    api("com.google.guava:guava:33.8.0-jre") {
        exclude(group = "com.google.j2objc", module = "j2objc-annotations") // <2>
    }
}
// end::do-this[]
