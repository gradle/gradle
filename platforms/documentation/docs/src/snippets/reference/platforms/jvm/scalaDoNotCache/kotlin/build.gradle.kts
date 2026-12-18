plugins {
    id("scala")
}

repositories {
    mavenCentral()
}

scala {
    scalaVersion = "2.13.12"
}

// tag::do-not-cache[]
tasks.withType<ScalaCompile>().configureEach {
    outputs.doNotCacheIf("Dependencies come from a local file repository") { true }
}
// end::do-not-cache[]
