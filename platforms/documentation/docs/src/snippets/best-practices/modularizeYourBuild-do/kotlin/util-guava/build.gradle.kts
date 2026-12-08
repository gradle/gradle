// tag::do-this[]
// This is the build.gradle file for the util-guava module

plugins {
    `java-library`
}

dependencies {
    api(project(":util"))
    implementation("com.google.guava:guava:33.8.0-jre")
}
// end::do-this[]
