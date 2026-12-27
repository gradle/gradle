/*
 * Copyright 2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package xdl.gradleplugin

// The harness of the facade specs that run in process. It compiles codegen's output with javac, loads the classes, and
// builds the generated types from stub nodes or from an evaluated configuration.

import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.gradle.api.provider.Provider
import org.gradle.api.provider.ProviderFactory
import org.gradle.api.xdl.ConfigurationNode
import org.gradle.api.xdl.NodeMapper
import xdl.data.ParseResult as DataParseResult
import xdl.data.Parser as DataParser
import xdl.eval.EffectiveDefinition
import xdl.eval.Evaluator
import xdl.eval.NamedSchema
import xdl.eval.RegistryBuildResult
import xdl.eval.SchemaRegistry
import xdl.gradle.reaction.EffectiveValueNode
import java.io.File
import java.lang.reflect.Proxy
import java.net.URLClassLoader
import java.nio.file.Files
import java.util.Optional
import java.util.concurrent.Callable
import javax.tools.DiagnosticCollector
import javax.tools.JavaFileObject
import javax.tools.ToolProvider

/**
 * A class loader over the Java files of [outputs], which javac compiles against the test classpath. There
 * `:xdl-api` and `gradleApi()` hold the types the files reference. Fails the test with javac's diagnostics when
 * the files do not compile.
 */
internal fun compileFacades(vararg outputs: CodegenOutput): URLClassLoader {
    val work = Files.createTempDirectory("xdl-facade-compile").toFile()
    // Deliberate: a shutdown hook deletes the tree, and not `deleteOnExit`, which deletes only the directory and fails
    // on a directory that is not empty.
    Runtime.getRuntime().addShutdownHook(Thread { work.deleteRecursively() })
    val srcDir = File(work, "src")
    // The outputs compile as one source set, since only javac checks that a source set and the library it imports
    // fit together.
    val sources = outputs.flatMap { it.javaFiles.entries }.map { (rel, content) ->
        File(srcDir, rel).apply { parentFile.mkdirs(); writeText(content) }
    }
    check(sources.isNotEmpty()) { "no facades were generated" }

    val compiler = ToolProvider.getSystemJavaCompiler()
        ?: error("no system Java compiler on the test JRE; the facade specs need a JDK")
    val diagnostics = DiagnosticCollector<JavaFileObject>()
    val outDir = File(work, "out").apply { mkdirs() }
    val ok = compiler.getStandardFileManager(diagnostics, null, Charsets.UTF_8).use { files ->
        val options = listOf("-d", outDir.path, "-classpath", System.getProperty("java.class.path"))
        compiler.getTask(null, files, diagnostics, options, null, files.getJavaFileObjectsFromFiles(sources)).call()
    }
    withClue("javac diagnostics:\n${diagnostics.diagnostics.joinToString("\n")}") { ok shouldBe true }
    return URLClassLoader(arrayOf(outDir.toURI().toURL()), FacadeTestSupportMarker::class.java.classLoader)
}

/** The classes generated from the schema [schema], named [schemaDoc]; see [compileFacades]. */
internal fun compileAndLoad(schemaDoc: String, schema: String): URLClassLoader =
    compileAndLoad(listOf(NamedSchema(schemaDoc, schema)))

/**
 * The classes generated from the source set [schemas]; see [compileFacades]. A case across packages, such as a union
 * branch that the union cannot permit, requires several documents, since a document declares one package.
 */
internal fun compileAndLoad(schemas: List<NamedSchema>): URLClassLoader =
    compileFacades(Codegen.generate(schemas))

/** The class whose loader is the parent of the loader of [compileFacades]. */
private object FacadeTestSupportMarker

/**
 * The root record of [config], evaluated against [schema], as the [ConfigurationNode] that a build gives a facade
 * ([EffectiveValueNode]). An optional property that [config] omits is then absent from the record.
 */
internal fun evaluatedRoot(schemaDoc: String, schema: String, config: String): EffectiveValueNode =
    evaluatedRoot(listOf(NamedSchema(schemaDoc, schema)), config)

/** [evaluatedRoot] against the schemas [schemas], for a case across packages. */
internal fun evaluatedRoot(schemas: List<NamedSchema>, config: String): EffectiveValueNode {
    val build = SchemaRegistry.build(schemas)
    check(build is RegistryBuildResult.Built) { "schema build failed: $build" }
    val parsed = DataParser.parse("config.xdl", config) as DataParseResult.Valid
    val result = Evaluator.evaluate(build.registry, parsed.file, parsed.sourceMap)
    check(result.errors.isEmpty()) { "eval errors: ${result.errors.map { it.message }}" }
    return EffectiveValueNode((result.definition as EffectiveDefinition).record)
}

/**
 * An instance of this generated type, built from [node] by its `from`, whatever the arity of the `from`
 * ([xdl.gradleplugin.internal.TypeRendering.needsProviders]). A spec that asserts the arity reads [fromArity].
 */
internal fun Class<*>.from(node: ConfigurationNode): Any {
    val twoArg = methods.firstOrNull { it.name == "from" && it.parameterCount == 2 }
    return twoArg?.invoke(null, node, PROVIDERS)
        ?: getMethod("from", ConfigurationNode::class.java).invoke(null, node)
}

/** The number of parameters of the only `from` of this generated type. */
internal fun Class<*>.fromArity(): Int = methods.single { it.name == "from" }.parameterCount

/** The `Provider` that the accessor [accessor] of this facade returns. */
internal fun Any.provider(accessor: String): Provider<*> =
    javaClass.getMethod(accessor).invoke(this) as Provider<*>

/** The component of this value record. */
internal fun Any.valueOf(): Any? = javaClass.getMethod("value").invoke(this)

/** The name of the type `Provider<inner>`, as `java.lang.reflect.Type.getTypeName` writes it for [inner]. */
internal fun providerOf(inner: String): String = "org.gradle.api.provider.Provider<$inner>"

/**
 * A `ProviderFactory` that implements only `provider(Callable)`, which returns a [valueProvider] of the callable's
 * value. A generated implementation calls no other method of the factory (`implLines` in `JavaGenerator.kt`).
 */
internal val PROVIDERS: ProviderFactory = Proxy.newProxyInstance(
    ProviderFactory::class.java.classLoader,
    arrayOf(ProviderFactory::class.java),
) { _, method, args ->
    when (method.name) {
        "provider" -> valueProvider((args!![0] as Callable<*>).call())
        else -> error("unsupported ProviderFactory method: ${method.name}")
    }
} as ProviderFactory

/**
 * A `Provider` of [value], with no value when [value] is null, as for an optional property that the configuration
 * omits. Its `get` then throws an `IllegalStateException`, of which Gradle's `MissingValueException` is a subclass.
 */
private fun valueProvider(value: Any?): Provider<*> = Proxy.newProxyInstance(
    Provider::class.java.classLoader,
    arrayOf(Provider::class.java),
) { _, method, args ->
    when (method.name) {
        "get" -> value ?: error("cannot query the value of this provider because it has no value available")
        "getOrNull" -> value
        "isPresent" -> value != null
        "getOrElse" -> value ?: args!![0]
        else -> error("unsupported Provider method: ${method.name}")
    }
} as Provider<*>

/**
 * A [ConfigurationNode] of a primitive value, whose primitive accessors and [ConfigurationNode.resolvedBranch] return
 * the stub's fields. `field` and the container accessors throw, so that a value that calls one fails the test.
 */
internal class ScalarNode(
    private val int: Int = 0,
    private val string: String = "",
    private val bool: Boolean = false,
    private val float: Double = 0.0,
    private val branch: String = "",
) : ConfigurationNode {
    override fun field(name: String): ConfigurationNode = error("leaf node has no field '$name'")
    override fun findField(name: String): Optional<ConfigurationNode> = Optional.empty()
    override fun asInt(): Int = int
    override fun asBool(): Boolean = bool
    override fun asString(): String = string
    override fun asFloat(): Double = float
    override fun <T : Any> asList(element: NodeMapper<T>): List<T> = error("leaf node is not a list")
    override fun <K : Any, V : Any> asMap(key: NodeMapper<K>, value: NodeMapper<V>): Map<K, V> = error("leaf node is not a map")
    override fun resolvedBranch(): String = branch
}

/** A record [ConfigurationNode] whose properties are `String` values. */
internal class RecordNode(private val fields: Map<String, String>) : ConfigurationNode by NotALeaf {
    override fun field(name: String): ConfigurationNode =
        ScalarNode(string = fields[name] ?: error("record node has no field '$name'"))

    override fun findField(name: String): Optional<ConfigurationNode> =
        Optional.ofNullable(fields[name]?.let { ScalarNode(string = it) })
}

internal class IntListNode(private val values: List<Int>) : ConfigurationNode by NotALeaf {
    override fun <T : Any> asList(element: NodeMapper<T>): List<T> = values.map { element.map(ScalarNode(int = it)) }
}

/** A map [ConfigurationNode] of `String` keys and `Int` values. */
internal class IntMapNode(private val entries: Map<String, Int>) : ConfigurationNode by NotALeaf {
    override fun <K : Any, V : Any> asMap(key: NodeMapper<K>, value: NodeMapper<V>): Map<K, V> =
        entries.entries.associate { (k, v) -> key.map(ScalarNode(string = k)) to value.map(ScalarNode(int = v)) }
}

/** The [ConfigurationNode] to which a container stub delegates the accessors it has no value for. */
private object NotALeaf : ConfigurationNode {
    override fun field(name: String): ConfigurationNode = error("container node has no field '$name'")
    override fun findField(name: String): Optional<ConfigurationNode> = Optional.empty()
    override fun asInt(): Int = error("container node is not a primitive")
    override fun asBool(): Boolean = error("container node is not a primitive")
    override fun asString(): String = error("container node is not a primitive")
    override fun asFloat(): Double = error("container node is not a primitive")
    override fun <T : Any> asList(element: NodeMapper<T>): List<T> = error("container node is not a list")
    override fun <K : Any, V : Any> asMap(key: NodeMapper<K>, value: NodeMapper<V>): Map<K, V> = error("container node is not a map")
    override fun resolvedBranch(): String = error("container node has no branch")
}
