plugins {
    id("my.tool")
}

// tag::tool-version[]
tool {
    version = "2.0"
}
// end::tool-version[]

// tag::declare-dependencies[]
dependencies {
    implementation("org.example:lib:1.0")
}
// end::declare-dependencies[]
