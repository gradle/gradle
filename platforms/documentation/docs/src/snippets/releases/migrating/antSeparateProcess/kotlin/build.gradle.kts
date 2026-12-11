// tag::run-ant[]
val antTool = configurations.dependencyScope("antTool")
val antClasspath = configurations.resolvable("antClasspath") {
    extendsFrom(antTool)
}

repositories {
    mavenCentral()
}

dependencies {
    antTool("org.apache.ant:ant:1.10.17")
    antTool("org.glassfish.jaxb:jaxb-xjc:4.0.9")
}

tasks.register<GenerateJaxbClasses>("generateJaxbClasses") {
    toolClasspath.from(antClasspath)
    schema = layout.projectDirectory.file("src/main/schema/order.xsd")
    packageName = "com.example.order"
    outputDir = layout.buildDirectory.dir("generated/jaxb")
}
// end::run-ant[]

tasks.register("printGeneratedClasses") {
    val generated = tasks.named<GenerateJaxbClasses>("generateJaxbClasses").flatMap { it.outputDir }
    inputs.dir(generated)
    doLast {
        val dir = generated.get().asFile
        dir.walk().filter { it.isFile }.map { it.relativeTo(dir).invariantSeparatorsPath }.sorted().forEach { println(it) }
    }
}
