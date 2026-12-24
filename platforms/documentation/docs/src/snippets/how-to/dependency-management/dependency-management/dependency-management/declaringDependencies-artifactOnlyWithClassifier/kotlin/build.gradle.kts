// tag::artifact-only-dependency-declaration[]
repositories {
    ivy {
        url = uri("https://code.jquery.com")
        patternLayout {
            artifact("[module]-[revision](.[classifier]).[ext]")
        }
        metadataSources {
            artifact()
        }
    }
}

configurations {
    create("js")
}

dependencies {
    "js"("jquery:jquery:4.1.0:min@js")
}
// end::artifact-only-dependency-declaration[]

tasks.register<Copy>("copyLibs") {
    from(configurations["js"])
    into(layout.buildDirectory.dir("libs"))
}
