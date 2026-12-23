plugins {
    id("myproject.java-library-conventions")
}

// commons-lang3 is published without Gradle module metadata, so it can be consumed as a platform
// tag::dependencies[]
dependencies {
    // This is a platform dependency but you want the library
    implementation(platform("org.apache.commons:commons-lang3:3.22.0"))
}
// end::dependencies[]
