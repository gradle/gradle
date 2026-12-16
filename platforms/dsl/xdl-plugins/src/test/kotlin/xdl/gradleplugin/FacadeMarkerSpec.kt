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

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.gradle.api.provider.ProviderFactory
import org.gradle.api.xdl.ConfigurationNode
import org.gradle.api.xdl.Facade
import xdl.conventions.JavaNames
import xdl.eval.NamedSchema
import xdl.gradleplugin.internal.Scenario
import xdl.gradleplugin.internal.ScenarioLoader
import xdl.schema.ParseResult
import xdl.schema.Parser
import xdl.schema.ast.ExtensionDecl
import xdl.schema.ast.RecordDecl
import xdl.schema.ast.RefinedType
import xdl.schema.ast.RootDecl
import xdl.schema.ast.TraitDecl
import xdl.schema.ast.TypeAliasDecl
import xdl.schema.ast.UnionType
import xdl.schema.ast.packageName
import java.lang.reflect.Modifier

/**
 * The marker [Facade] and the factory `from(ConfigurationNode, ProviderFactory)` on the compiled generated types, by
 * the contract of [Facade]. [xdl.gradle.reaction.ReflectiveFacadeBinder] finds no facade for a class that is not a
 * [Facade]. A facade that lost the marker would match no reaction, with no warning for a record
 * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.5). A golden holds text, and these are facts of loaded
 * classes.
 *
 * `FileSink`, in [SCHEMA], is a union branch with no `with` clause, whose only other supertype is the union, which
 * does not extend [Facade].
 */
class FacadeMarkerSpec : FunSpec({

    val output by lazy { Codegen.generate(listOf(NamedSchema("marker.xdls", SCHEMA))) }
    val loader by lazy { compileFacades(output) }
    fun load(simple: String): Class<*> = loader.loadClass("$PKG.$simple")

    test("every generated type is classified as a facade or a non-facade") {
        // With each file in one of the two lists, a new generated type fails this test until a list holds it.
        output.javaFiles.keys.map { it.removePrefix("$PATH/").removeSuffix(".java") }.sorted() shouldBe
            (FACADES + NON_FACADES).sorted()
    }

    test("a root, extension, record or trait facade carries the marker") {
        for (name in FACADES) {
            withClue(name) { Facade::class.java.isAssignableFrom(load(name)) shouldBe true }
        }
    }

    test("a value carries no marker — nor does a union, whatever its branches") {
        for (name in NON_FACADES + NESTED_VALUES) {
            withClue(name) { Facade::class.java.isAssignableFrom(load(name)) shouldBe false }
        }
    }

    test("a constructible facade declares the two-arg from the binder resolves") {
        // The lookup that `ReflectiveFacadeBinder.project` makes.
        for (name in FACADES - TRAITS) {
            withClue(name) {
                load(name).getMethod("from", ConfigurationNode::class.java, ProviderFactory::class.java)
                    .parameterCount shouldBe 2
            }
        }
    }

    test("a trait facade declares no factory at all — it is a pure supertype") {
        // `methods` would hold only a `from` of the trait's own, since an interface inherits no static method
        // (JLS 9.4.1).
        for (name in TRAITS) {
            withClue(name) { load(name).methods.none { it.name == "from" } shouldBe true }
        }
    }

    context("a branch the union cannot permit") {
        // `Dep`, in another package, carries no trait. See `JavaGenerator` for the supertypes of a record.
        val foreign by lazy { compileFacades(Codegen.generate(FOREIGN_SCHEMAS)) }
        fun load(fqn: String): Class<*> = foreign.loadClass(fqn)

        test("a cross-package branch record with no trait still carries the marker") {
            Facade::class.java.isAssignableFrom(load("$FOREIGN_LIB.Dep")) shouldBe true
        }

        test("the wrapper carrying it does not — nor does the union") {
            Facade::class.java.isAssignableFrom(load("$FOREIGN_APP.Spec")) shouldBe false
            Facade::class.java.isAssignableFrom(load("$FOREIGN_APP.Spec\$DepValue")) shouldBe false
        }
    }

    context("over every codegen scenario") {
        // The same questions over each scenario that generates, with each declaration classified from its schema
        // (`declaredTypesOf`), since the Java shape is what the test checks.
        for (scenario in ScenarioLoader.loadAll().filter { it.expectedErrors == null }) {
            test(scenario.displayId) {
                val outputs = generatedSets(scenario).filter { it.javaFiles.isNotEmpty() }
                if (outputs.isEmpty()) return@test
                val loader = compileFacades(*outputs.toTypedArray())
                val declared = declaredTypesOf(scenario)
                // With no declaration, the loop below would assert nothing.
                withClue("classified declarations") { declared.isEmpty() shouldBe false }
                for (decl in declared) {
                    val cls = loader.loadClass(decl.fqn)
                    withClue("${scenario.displayId}: ${decl.kind} ${decl.fqn}") {
                        when (decl.kind) {
                            Kind.Constructible -> {
                                Facade::class.java.isAssignableFrom(cls) shouldBe true
                                val from = cls.getMethod("from", ConfigurationNode::class.java, ProviderFactory::class.java)
                                Modifier.isStatic(from.modifiers) shouldBe true
                                cls.isAssignableFrom(from.returnType) shouldBe true
                            }
                            Kind.Trait -> {
                                Facade::class.java.isAssignableFrom(cls) shouldBe true
                                cls.methods.none { it.name == "from" } shouldBe true
                            }
                            Kind.Union -> {
                                Facade::class.java.isAssignableFrom(cls) shouldBe false
                                for (nested in cls.declaredClasses) {
                                    withClue(nested.name) { Facade::class.java.isAssignableFrom(nested) shouldBe false }
                                }
                            }
                            Kind.Value -> Facade::class.java.isAssignableFrom(cls) shouldBe false
                        }
                    }
                }
            }
        }
    }
})

/** The kind of Java type that a declaration generates, read from the schema. */
private enum class Kind {
    /** A root, an extension or a record, whose facade declares a `from`. */
    Constructible,
    Trait,
    Union,
    /** A refinement alias, generated as a record, or as an enum for a `Symbol` set. */
    Value,
}

private class DeclaredType(val fqn: String, val kind: Kind)

/**
 * The top-level Java types that the declarations of [scenario] generate, with the kind of each. It leaves out a
 * library built in another build ([Scenario.prebuiltImports]), which the spec does not compile.
 *
 * Deliberate: the names come from the schema text, by [JavaNames.javaName] of each declared name, as the binder names
 * a facade class. The names of the generated files would restate the output under test.
 */
private fun declaredTypesOf(scenario: Scenario): List<DeclaredType> =
    (scenario.schemas + if (scenario.prebuiltImports) emptyList() else scenario.importedSchemas).flatMap { source ->
        val parsed = Parser.parse(source.documentName, source.source)
        check(parsed is ParseResult.Valid) { "${scenario.displayId}: ${source.documentName} did not parse" }
        val pkg = parsed.file.packageName
        parsed.file.decls.mapNotNull { decl ->
            val kind = when (decl) {
                is RootDecl, is ExtensionDecl, is RecordDecl -> Kind.Constructible
                is TraitDecl -> Kind.Trait
                is TypeAliasDecl -> when (decl.type) {
                    is UnionType -> Kind.Union
                    is RefinedType -> Kind.Value
                    else -> return@mapNotNull null // a transparent alias generates no file
                }
            }
            val simple = JavaNames.javaName(decl.name.name)
            DeclaredType(if (pkg.isEmpty()) simple else "$pkg.$simple", kind)
        }
    }

private const val FOREIGN_LIB = "org.example.marker.lib"
private const val FOREIGN_APP = "org.example.marker.app"

/** A union in one package, with a branch that is a record of another package with no trait. */
private val FOREIGN_SCHEMAS = listOf(
    NamedSchema("lib.xdls", "package $FOREIGN_LIB\n\nrecord Dep {\n  on: String\n}\n"),
    NamedSchema("app.xdls", "package $FOREIGN_APP\nimport $FOREIGN_LIB\n\ntype Spec = Dep | Int\n"),
)

private const val PKG = "org.example.marker"
private const val PATH = "org/example/marker"

private val TRAITS = listOf("Tagged")

/** The facades of [SCHEMA], of the four kinds that a reaction binds to. */
private val FACADES = listOf("App", "Extra", "Plain", "WithTrait", "FileSink", "StdoutSink") + TRAITS

/** The other top-level types of [SCHEMA]: the union, a refinement record and a `Symbol` set enum. */
private val NON_FACADES = listOf("Sink", "Port", "Level")

/** The wrapper record that the union of [SCHEMA] nests, which has no file. */
private val NESTED_VALUES = listOf("Sink\$IntValue")

private val SCHEMA = """
    package org.example.marker

    trait Tagged {
      tag: String
    }

    record Plain {
      n: Int
    }

    record WithTrait with Tagged {
      n: Int
    }

    /// A union branch carrying no trait: the union is its only other supertype, and conveys nothing.
    record FileSink {
      path: String
    }

    record StdoutSink with Tagged {
      color: Bool
    }

    type Sink = StdoutSink | FileSink | Int

    type Port = Int where it in 1..65535

    type Level = Symbol where it in [:quiet, :loud]

    extension Extra with Tagged for App {
      extra {
        on: Bool
      }
    }

    root App with Tagged {
      app {
        sink: Sink
        port: Port
        level: Level
        plain: Plain
        withTrait: WithTrait
      }
    }
""".trimIndent()
