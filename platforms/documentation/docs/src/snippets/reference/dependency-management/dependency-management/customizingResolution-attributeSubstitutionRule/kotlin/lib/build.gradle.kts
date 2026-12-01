plugins {
    id("myproject.java-library-conventions")
}

// tag::dependencies[]
dependencies {
    // This is a platform dependency but you want the library
    implementation(platform("com.google.guava:guava:33.8.0-jre"))
}
// end::dependencies[]
