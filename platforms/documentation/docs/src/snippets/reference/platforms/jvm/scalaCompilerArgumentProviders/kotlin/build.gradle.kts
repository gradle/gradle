plugins {
    id("scala")
}

repositories {
    mavenCentral()
}

scala {
    scalaVersion = "2.13.12"
}

// tag::argument-providers[]
abstract class CompilerArguments : CommandLineArgumentProvider {
    @get:Input
    abstract val arguments: ListProperty<String>

    override fun asArguments(): Iterable<String> = arguments.get()
}

val compilerArguments = objects.newInstance<CompilerArguments>()
compilerArguments.arguments.add("-feature")

tasks.withType<ScalaCompile>().configureEach {
    scalaCompileOptions.compilerArgumentProviders.add(compilerArguments)
    scalaCompileOptions.additionalParameters = listOf("-deprecation")
}
// end::argument-providers[]

tasks.register("printScalaCompilerArgs") {
    val allCompilerArgs = tasks.compileScala.flatMap { it.scalaCompileOptions.allCompilerArgs }
    doLast {
        println("Scala compiler arguments: ${allCompilerArgs.get()}")
    }
}
