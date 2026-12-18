// tag::dependency-scope[]
val implementation = configurations.dependencyScope("implementation")
configurations.resolvable("compileClasspath") {
    extendsFrom(implementation)
}
// end::dependency-scope[]

// tag::wiring[]
val tool = extensions.create<ToolExtension>("tool").apply {
    version.convention("1.0")
}

configurations.resolvable("toolClasspath") {
    dependencies.addLater(tool.version.map { version ->
        dependencyFactory.create("org.example:tool:$version")
    })
}
// end::wiring[]
