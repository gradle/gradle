plugins {
    id("java-library")
}

repositories {
    mavenCentral()
}

// tag::avoid-this[]
dependencies {
    implementation(group = "com.fasterxml.jackson.core", name = "jackson-databind", version = "32.17.0")  // <1>
    api(group = "com.google.guava", name = "guava", version = "33.8.0-jre") {
        exclude(group = "com.google.j2objc", module = "j2objc-annotations") // <2>
    }
}
// end::avoid-this[]
