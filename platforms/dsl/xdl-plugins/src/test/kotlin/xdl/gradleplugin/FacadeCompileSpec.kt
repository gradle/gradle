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

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import xdl.eval.NamedSchema
import xdl.gradle.BootstrapSchemas
import java.lang.reflect.Modifier

/**
 * The compilation by javac of generated Java, against the types it references, which `:xdl-api` and
 * `gradleApi()` put on the test classpath. These tests compile outputs of their own schemas, one of them a golden
 * scenario's ([COMPREHENSIVE_SCHEMA]). Some of them also load the compiled classes, and check their shape or the values
 * they read.
 */
class FacadeCompileSpec : FunSpec({

    test("generated facades compile against the facade API + gradle-api") {
        compileAndLoad("compile.xdls", COMPREHENSIVE_SCHEMA)
    }

    test("a `with Defaults` root + a `[default]` slot generate compilable, facade-invisible output") {
        // A root that carries the bootstrap `Defaults` trait, and a root that declares the quotation slot itself. See
        // `isDefaultsSlot` and `isBootstrapHostTrait` in `JavaGenerator.kt`.
        val schema = """
            package demo.hosts

            import xdl.gradle.bootstrap

            trait Component {
              name: String?
            }

            root MyApplication with Component & Defaults {
              application {}
            }

            // the slot declared DIRECTLY (the pre-D18 host form) must also be invisible
            root Legacy {
              legacy {
                title: String
                defaults: [default]?
              }
            }
        """.trimIndent()

        // The bootstrap is in the lookup universe and generates no file, as for the codegen task.
        val output = Codegen.generate(listOf(NamedSchema("hosts.xdls", schema)), BootstrapSchemas.all())

        // The test asserts the whole line of supertypes, since the absence of `Defaults` would also hold with a trait
        // of the schema dropped.
        val all = output.javaFiles.values.joinToString("\n")
        all shouldContain "public interface MyApplication extends RootFacade, Component {"
        output.shouldNotLeakBootstrap()

        // An accessor of the slot would read `defaults(`, in the interface or in its implementation, which share a
        // file.
        val legacy = output.javaFiles.getValue("demo/hosts/Legacy.java")
        val app = output.javaFiles.getValue("demo/hosts/MyApplication.java")
        val defaultsAccessor = Regex("""\bdefaults\s*\(""")
        for (file in listOf(legacy, app)) {
            file shouldNotContain defaultsAccessor
        }
        // The other properties keep their accessors.
        legacy shouldContain "title();"
        app shouldContain "public Provider<String> name()"

        compileFacades(output)
    }

    test("a `with Presets` root + a `[String: default]` slot generate compilable, facade-invisible output") {
        // The same for the bootstrap `Presets` trait and its slot (`docs/specs/presets-spec.md` §10). `P` carries
        // `Presets` and not `Defaults`. The test asserts it first, so that a failure for that trait names `P`, and not
        // a root that also carries `Defaults`.
        val schema = """
            package demo.presethosts

            import xdl.gradle.bootstrap

            trait Component {
              name: String?
            }

            root MyApplication with Component & Defaults & Presets {
              application {}
            }

            root P with Component & Presets {
              p {}
            }
        """.trimIndent()

        val output = Codegen.generate(listOf(NamedSchema("presethosts.xdls", schema)), BootstrapSchemas.all())

        val all = output.javaFiles.values.joinToString("\n")

        all shouldContain "public interface P extends RootFacade, Component {"
        val presetsOnly = output.javaFiles.getValue("demo/presethosts/P.java")
        presetsOnly shouldNotContain Regex("""\bpresets\s*\(""")

        all shouldContain "public interface MyApplication extends RootFacade, Component {"
        output.shouldNotLeakBootstrap()

        val app = output.javaFiles.getValue("demo/presethosts/MyApplication.java")
        app shouldNotContain Regex("""\bpresets\s*\(""")
        app shouldContain "public Provider<String> name()"

        compileFacades(output)
    }

    test("a user's own trait named Defaults is not mistaken for the bootstrap marker") {
        // See `isBootstrapHostTrait` in `JavaGenerator.kt`.
        val schema = """
            package demo.x

            import xdl.gradle.bootstrap

            trait Defaults {
              foo: String?
            }

            root T with Defaults {
              t { }
            }
        """.trimIndent()

        val output = Codegen.generate(listOf(NamedSchema("shadow.xdls", schema)), BootstrapSchemas.all())

        val t = output.javaFiles.getValue("demo/x/T.java")
        t shouldContain "public interface T extends RootFacade, Defaults {"
        output.javaFiles.keys shouldContain "demo/x/Defaults.java"
        output.shouldNotLeakBootstrap()

        val loader = compileFacades(output)
        val facade = loader.loadClass("demo.x.T")
        val accessors = facade.methods.filter { it.parameterCount == 0 }.map { it.name }.toSet()
        withClue("accessors on T: ${accessors.sorted()}") { ("foo" in accessors) shouldBe true }
    }

    test("a user's own trait named Presets is not mistaken for the bootstrap marker") {
        // See `isBootstrapHostTrait` in `JavaGenerator.kt`.
        val schema = """
            package demo.p

            import xdl.gradle.bootstrap

            trait Presets {
              bar: String?
            }

            root T with Presets {
              t { }
            }
        """.trimIndent()

        val output = Codegen.generate(listOf(NamedSchema("shadow-presets.xdls", schema)), BootstrapSchemas.all())

        val t = output.javaFiles.getValue("demo/p/T.java")
        t shouldContain "public interface T extends RootFacade, Presets {"
        output.javaFiles.keys shouldContain "demo/p/Presets.java"
        output.shouldNotLeakBootstrap()

        val loader = compileFacades(output)
        val facade = loader.loadClass("demo.p.T")
        val accessors = facade.methods.filter { it.parameterCount == 0 }.map { it.name }.toSet()
        withClue("accessors on T: ${accessors.sorted()}") { ("bar" in accessors) shouldBe true }
    }

    test("a shadowed simple name resolves per file scope, and the facades still compile") {
        // `Payload` and `Id` are declared in both packages, so that a name resolved in the wrong document resolves to
        // a type that javac rejects. `demo.y` declares no `Component`, and `U` carries the trait of `lib.z`. The test
        // asserts that the trait's properties resolve in the trait's document, not in that of `U` (see
        // `TypeRendering.Entry`). Both schemas are in the source set, so that the output of both compiles.
        //
        // Deliberate: the extension is `CompExt`, since an extension `Component` would hide the imported trait (the
        // next test).
        val libSchema = """
            package lib.z

            record Payload {
              z: Int
            }

            type Id = Int

            trait Component {
              p: Payload?
              id: Id
            }
        """.trimIndent()
        val appSchema = """
            package demo.y

            import lib.z

            record Payload {
              y: String
              other: lib.z.Payload?
            }

            type Id = String

            trait Host {
              marker: String?
            }

            extension CompExt for Host {
              comp {
                enabled: Bool
              }
            }

            root U with Component {
              u {
                version: Int
                own: Payload
              }
            }
        """.trimIndent()

        val output = Codegen.generate(
            listOf(NamedSchema("lib.xdls", libSchema), NamedSchema("app.xdls", appSchema)),
        )

        val u = output.javaFiles.getValue("demo/y/U.java")
        u shouldContain "import lib.z.Component;"
        u shouldContain "public interface U extends RootFacade, Component {"
        // See `MintedNames` for the `$` of the field and the local.
        u shouldContain "private final Provider<lib.z.Payload> p\$;"
        u shouldContain "Integer id\$Value = node\$.field(\"id\").asInt();"
        // `demo.y.Payload` holds the simple name in this file. See `JavaFileBuilder.typeRef` for the spelling of
        // `lib.z.Payload`.
        u shouldContain "private final Payload own\$;"
        u shouldNotContain "import lib.z.Payload;"
        output.javaFiles.getValue("demo/y/CompExt.java") shouldContain
            "public interface CompExt extends ExtensionFacade {"
        // A file does not import a type of the simple name it declares (JLS 7.5.1).
        output.javaFiles.getValue("demo/y/Payload.java") shouldNotContain "import lib.z.Payload;"

        val loader = compileFacades(output)
        @Suppress("VariableNaming") // The class of the source `u` above.
        val u_ = loader.loadClass("demo.y.U")
        u_.getMethod("id").genericReturnType.typeName shouldBe
            "org.gradle.api.provider.Provider<java.lang.Integer>"
        u_.getMethod("p").genericReturnType.typeName shouldBe
            "org.gradle.api.provider.Provider<lib.z.Payload>"
        u_.getMethod("own").returnType.name shouldBe "demo.y.Payload"
    }

    test("an own-package extension captures a bare name an import would have supplied") {
        // The extension hides the imported trait of its name (`docs/specs/extension-targets.md` §2.2). The registry
        // then refuses `with Component`, and codegen reports the registry's error.
        val libSchema = """
            package lib.z

            trait Component {
              b: String?
            }
        """.trimIndent()
        val appSchema = """
            package demo.y

            import lib.z

            trait Host

            extension Component for Host {
              comp {
                enabled: Bool
              }
            }

            root U with Component {
              u {
                version: Int
              }
            }
        """.trimIndent()

        val ex = shouldThrow<CodegenException> {
            Codegen.generate(listOf(NamedSchema("app.xdls", appSchema)), listOf(NamedSchema("lib.xdls", libSchema)))
        }
        ex.message!!.trim() shouldBe "app.xdls:13:13:'Component' is not a trait"
    }

    test("keyword-named properties, decls and `_` escape into compilable Java") {
        val output = Codegen.generate(listOf(NamedSchema("keywords.xdls", KEYWORD_SCHEMA)))
        val loader = compileFacades(output)
        val keywords = loader.loadClass("org.example.keywords.Keywords")
        // The test reads `methods`, since the trait `Named` declares `hashCode_` and `toString_`.
        val accessors = keywords.methods.filter { it.parameterCount == 0 }.map { it.name }.toSet()
        withClue("accessors on Keywords: ${accessors.sorted()}") {
            for (expected in listOf(
                "for_", "for__", "package_", "class_", "default_", "__", "new_", "null_", "int_",
                "goto_", "var_", "switch_", "hashCode_", "toString_", "ordinary",
            )) {
                (expected in accessors) shouldBe true
            }
        }

        // A public type's file is named for the type (JLS 7.6), here for its escaped name.
        val recordFacade = loader.loadClass("org.example.keywords.record_")
        recordFacade.declaredMethods.filter { it.parameterCount == 0 }.map { it.name } shouldContainExactly listOf("clone_")
        output.javaFiles.keys.toList() shouldContainExactly listOf(
            "org/example/keywords/Named.java",
            "org/example/keywords/record_.java",
            "org/example/keywords/Keywords.java",
            "org/example/keywords/Linting.java",
            "org/example/keywords/Port.java",
            "org/example/keywords/Scalar.java",
        )
    }

    test("each facade's Impl$ is nested, private-constructed and the LAST member") {
        // See `implLines` in `JavaGenerator.kt` for the nesting, and `MintedNames.IMPL` for the name.
        //
        // TODO: Check the nesting, the private constructor and the last position of `Impl$` in `record_` and
        // `Linting` too. Today the test checks them in `Keywords` only, and of the other two facades only that no
        // implementation class has a file of its own.
        val output = Codegen.generate(listOf(NamedSchema("keywords.xdls", KEYWORD_SCHEMA)))
        val loader = compileFacades(output)

        // No implementation class has a file of its own.
        output.javaFiles.keys.filter { it.substringAfterLast('/').startsWith("Impl") }.shouldBeEmpty()
        output.javaFiles.keys.filter { it.endsWith("Impl.java") }.shouldBeEmpty()

        val src = output.javaFiles.getValue("org/example/keywords/Keywords.java")
        src.indexOf("    final class Impl\$ implements Keywords {") shouldBeGreaterThan
            src.indexOf("    static Keywords from(")
        // The implementation's closing brace is the last line before the interface's.
        src.trimEnd().endsWith("    }\n}") shouldBe true

        val keywords = loader.loadClass("org.example.keywords.Keywords")
        val nested = keywords.declaredClasses
        nested.map { it.simpleName } shouldContainExactly listOf("Impl\$")
        Modifier.isFinal(nested[0].modifiers) shouldBe true
        nested[0].declaredConstructors.all { Modifier.isPrivate(it.modifiers) } shouldBe true

        // A union's wrapper and a refinement are records, which nest no implementation.
        val intValue = loader.loadClass("org.example.keywords.Scalar\$IntValue")
        intValue.isRecord shouldBe true
        intValue.declaredClasses.toList().shouldBeEmpty()
        val port = loader.loadClass("org.example.keywords.Port")
        port.isRecord shouldBe true
        port.declaredClasses.toList().shouldBeEmpty()
    }

    test("doc text cannot inject Java source or break javac's unicode-escape pass") {
        // See `neutralizeLexicalHazards` in `JavaGenerator.kt`.
        val output = Codegen.generate(listOf(NamedSchema("hazards.xdls", LEXICAL_HAZARD_SCHEMA)))
        val loader = compileFacades(output)
        val hazards = loader.loadClass("org.example.hazards.Hazards")
        val methods = hazards.methods.map { it.name }.toSet()
        withClue("methods on Hazards: ${methods.sorted()}") {
            ("injected" in methods) shouldBe false
            ("injected2" in methods) shouldBe false
        }
        // The properties of the schema keep their accessors.
        for (expected in listOf("home", "matches", "cafe", "cr")) (expected in methods) shouldBe true
    }

    test("union list/map branches generate compilable nested wrappers") {
        // List and map branches whose element is a scalar, a record or a list, and a transparent alias of a list. A
        // list branch stands beside a primitive, a record and a refinement branch.
        val schema = """
            package org.example.structural

            record Dep {
              on: String
            }

            type Port = Int where it in 1..65535
            type Names = [String]

            // One list branch and one map branch per union is the language's rule, so `ListValue` /
            // `MapValue` are unique by construction and the generator needs no collision check.
            type Spec = String | [Dep] | Dep | Port
            type Deps = [Dep] | [String: Dep]
            type Matrix = Symbol | [[Int]] | [String: [Int]]
            type NameSpec = Bool | Names

            root Structural {
              structural {
                spec: Spec
                deps: Deps
                matrix: Matrix
                names: NameSpec
                maybeSpec: Spec?
              }
            }
        """.trimIndent()

        val output = Codegen.generate(listOf(NamedSchema("structural.xdls", schema)))
        val loader = compileFacades(output)
        val spec = loader.loadClass("org.example.structural.Spec")
        spec.declaredClasses.map { it.simpleName }.toSet() shouldBe setOf("StringValue", "ListValue")
        loader.loadClass("org.example.structural.Spec\$ListValue").isRecord shouldBe true
        // See `JavaGenerator` for the supertypes of `Dep`, a record that carries no trait.
        loader.loadClass("org.example.structural.Dep").interfaces.map { it.simpleName } shouldContainExactly
            listOf("Facade", "Spec")
        loader.loadClass("org.example.structural.Deps").declaredClasses
            .map { it.simpleName }.toSet() shouldBe setOf("ListValue", "MapValue")
        output.javaFiles.keys.none { it.endsWith("Names.java") } shouldBe true
    }

    test("optional + nested containers of records use distinct lambda params (compile)") {
        // See `MintedNames.lambda`.
        val schema = """
            record R {
              p: String
            }

            root T {
              t {
                rs: [R]?               // optional list of records   (.map(n$ -> n$.asList(n1$ -> R.from(n1$,…))))
                byName: [String: R]?   // optional map of records    (value extractor lambda inside .map)
                matrix: [[R]]          // nested list of records      (collides even when not optional)
                deep: [[R]]?           // optional nested list        (three lambda levels)
              }
            }
        """.trimIndent()

        compileAndLoad("nested.xdls", schema)
    }

    test("a foreign union branch compiles to a nested wrapper record over the foreign type") {
        // A branch that the union cannot permit, `Remote`, beside one it permits, `Local` (`UnionBranches` in
        // `JavaGenerator.kt`).
        val lib = NamedSchema(
            "lib.xdls",
            "package org.example.foreign.lib\n\nrecord Remote {\n  host: String\n}\n",
        )
        val app = NamedSchema(
            "app.xdls",
            """
                package org.example.foreign.app
                import org.example.foreign.lib

                record Local {
                  n: Int
                }

                type Choice = Local | Remote | Int
            """.trimIndent(),
        )
        val loader = compileFacades(Codegen.generate(listOf(lib, app)))
        val choice = loader.loadClass("org.example.foreign.app.Choice")
        choice.declaredClasses.map { it.simpleName }.toSet() shouldBe setOf("RemoteValue", "IntValue")

        val wrapper = loader.loadClass("org.example.foreign.app.Choice\$RemoteValue")
        wrapper.isRecord shouldBe true
        // The component is the facade of `Remote`, with no `Provider` around it.
        wrapper.getMethod("value").returnType shouldBe loader.loadClass("org.example.foreign.lib.Remote")
        choice.isAssignableFrom(wrapper) shouldBe true

        loader.loadClass("org.example.foreign.app.Local").interfaces.map { it.simpleName } shouldContainExactly
            listOf("Facade", "Choice")
        loader.loadClass("org.example.foreign.lib.Remote").interfaces.map { it.simpleName } shouldContainExactly
            listOf("Facade")
    }

    test("a property named like its own record type reads its values back") {
        // A property `dep` of the record type `dep`, which a field named `dep` would obscure
        // (`docs/specs/generated-java-names.md` §3.1).
        // `GoldenCompileSpec` compiles the scenarios of `mapping/obscuring.yaml`. This test also reads values, since a
        // name bound to the wrong declaration does not always fail to compile. It reads a direct accessor and the
        // `Provider` of an optional property.
        val schema = """
            package org.app

            record dep {
              version: String
            }

            root App {
              app {
                dep: dep
                other: dep?
              }
            }
        """.trimIndent()
        val config = """
            app {
              dep { version "1.0" }
              other { version "2.0" }
            }
        """.trimIndent()

        val app = compileAndLoad("obscuring.xdls", schema)
            .loadClass("org.app.App")
            .from(evaluatedRoot("obscuring.xdls", schema, config))

        val own = app.javaClass.getMethod("dep").invoke(app)!!
        own.provider("version").get() shouldBe "1.0"
        val other = app.provider("other").get()
        other.provider("version").get() shouldBe "2.0"
    }
})

/**
 * The package of the bootstrap schemas, which no generated file names. A reference to one of its types would not
 * compile, since the bootstrap is in the lookup universe only and ships no Java type.
 */
private const val BOOTSTRAP_PACKAGE = "xdl.gradle.bootstrap"

/** Asserts that no generated file is in, or names, the bootstrap package. */
private fun CodegenOutput.shouldNotLeakBootstrap() {
    javaFiles.keys.filter { it.startsWith(BOOTSTRAP_PACKAGE.replace('.', '/') + "/") }.shouldBeEmpty()
    javaFiles.values.joinToString("\n") shouldNotContain BOOTSTRAP_PACKAGE
}

/**
 * The schema of the golden scenario `realistic/comprehensive`, read from its resource, so that this spec compiles the
 * input whose output the golden holds. Its shapes:
 *
 * - a root, an extension and records with a trait;
 * - scalar, list and map leaves, a map with a `Symbol` key among them;
 * - a required record property beside an optional one;
 * - a union of records and a union of values;
 * - two refinement records;
 * - a `Symbol` set enum with an escaped constant, at a required, an optional and a list property and as a union branch.
 *
 * javac checks the arity of the `from` of each value where a union's `from` calls it
 * ([xdl.gradleplugin.internal.TypeRendering.needsProviders]).
 */
private val COMPREHENSIVE_SCHEMA: String =
    FacadeCompileSpec::class.java
        .getResourceAsStream("/codegen-scenarios/realistic/comprehensive/schemas/comprehensive.xdls")
        ?.use { it.readBytes().toString(Charsets.UTF_8) }
        ?: error("comprehensive.xdls is not on the test classpath")

/**
 * A schema of names that [xdl.conventions.JavaNames.javaName] escapes, among them Java keywords and literals, and
 * names of zero-argument methods of `Object`. It also has `_`, a record named `record`, and a property `for_` beside
 * `for`.
 */
private val KEYWORD_SCHEMA = """
    package org.example.keywords

    trait Named {
      hashCode: String
      toString: Int
    }

    /// A record whose name Java cannot spell.
    record record {
      clone: Bool
    }

    type Port = Int where it in 1..65535
    type Scalar = String | Int

    root Keywords with Named {
      keywords {
        /// The `for` property, with docs of its own — the escape note must MERGE with these.
        for: String
        for_: String
        package: Int
        class: Bool
        default: Symbol
        _: Float
        new: record
        null: Scalar
        int: Port
        goto: [String]
        var: [String: Int]
        switch: record?
        ordinary: String
      }
    }

    extension Linting for Named {
      finalize {
        static: Bool = false
      }
    }
""".trimIndent()

/**
 * A schema whose docs hold the hazards of javac's two passes before lexing (JLS 3.3 and 3.4):
 *
 * - an escape that is not well formed, `\usr`;
 * - an escape of a line terminator, which would make the rest of the line source, `\u000A int injected();`;
 * - a well-formed escape, which would change the author's text, `\u00e9`;
 * - a lone carriage return (CR), which ends a line too.
 *
 * The CR is added after [trimIndent], which splits the text at every line terminator, a CR included, and joins the
 * lines with `\n`.
 */
private val LEXICAL_HAZARD_SCHEMA = """
    package org.example.hazards

    record Hazards {
      /// Home lives under \usr/local
      home: String
      /// Matches \u000A int injected();
      matches: String
      /// A caf\u00e9 in the docs
      cafe: String
      /// A CR here@CR@ int injected2();
      cr: String
    }
""".trimIndent().replace("@CR@", "\r")
