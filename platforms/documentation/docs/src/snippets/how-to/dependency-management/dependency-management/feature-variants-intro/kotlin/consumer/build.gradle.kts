// tag::consumer[]
plugins {
    id("application")
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":library")) {
        capabilities {
            requireFeature("json-support")
        }
    }
}
// end::consumer[]
