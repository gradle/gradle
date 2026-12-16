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
import io.kotest.matchers.string.shouldMatch
import xdl.eval.NamedSchema
import xdl.gradleplugin.internal.MintedNames

/**
 * The rule that a schema either generates Java that javac compiles, or fails with a located [CodegenException], over a
 * sweep of package names. The refusals are those of [xdl.gradleplugin.internal.RenderFailure]. Each probe crosses a
 * shape of [Shape] with a name of [SEGMENTS].
 *
 * Deliberate: the sweep asserts no verdict of a probe, since refusing a schema that would compile is a cost and not a
 * fault. The scenarios of `package-capture.yaml` in `codegen-scenarios/errors/` assert each refusal and its message.
 */
class PackageCaptureSweepSpec : FunSpec({
    for (shape in Shape.entries) {
        for (segment in SEGMENTS) {
            test("${shape.label}: package '$segment'") {
                val result = runCatching { Codegen.generate(shape.schemas(segment)) }
                result.fold(
                    onSuccess = { output -> if (output.javaFiles.isNotEmpty()) compileFacades(output) },
                    onFailure = { thrown ->
                        withClue("codegen threw ${thrown::class.qualifiedName}: ${thrown.message}") {
                            (thrown is CodegenException) shouldBe true
                            // A refusal is located, so that the author finds its cause in the schema.
                            thrown.message!! shouldMatch Regex("""^[\w.-]+\.xdls:\d+:\d+:.+""", RegexOption.DOT_MATCHES_ALL)
                        }
                    },
                )
            }
        }
    }
})

/** Names of wrapper records: three that the language fixes, and `RecValue`, the wrapper of a foreign branch `Rec`. */
private val WRAPPER_NAMES = listOf("IntValue", "ListValue", "MapValue", "RecValue")

/** The first segments of the framework and JDK packages that the generated code spells. */
private val FRAMEWORK_SEGMENTS = listOf("org", "java")

/**
 * Names that the generator holds nowhere, the controls of the sweep. `Impl` is among them, the name of the
 * implementation class without its `$` ([MintedNames.IMPL]). Every shape but [Shape.Sibling] generates for them.
 */
private val CONTROLS = listOf("Impl", "app", "plain")

/**
 * The package names of the sweep. [Shape.Sibling] declares a type named as each. The type holds the name, and the
 * generation refuses the probe, but for the three fixed wrapper names. The Java name of a type named as one of them is
 * escaped (see `JavaNames.GENERATED_NESTED_NAMES` in `:xdl-conventions`).
 */
private val SEGMENTS = WRAPPER_NAMES + MintedNames.VALUE_COMPONENT + FRAMEWORK_SEGMENTS + CONTROLS

/**
 * A hazard of the generated code, as the schemas that meet it with a given package name.
 *
 * TODO: Add shapes whose probes reach a union's own wrapper records, and an imported type. Today no probe reaches
 * either captor, and every probe of [Facade] and [UnionWrappers] generates and compiles.
 */
private enum class Shape(val label: String) {
    /**
     * A facade that references a type of the package, beside a type of its own package with the same name
     * ([xdl.gradleplugin.internal.JavaFileBuilder.typeRef]).
     */
    Facade("a facade referencing a type in the package") {
        override fun schemas(seg: String) = listOf(
            lib(seg, "record Dep {\n  a: Int\n}"),
            NamedSchema(
                "app.xdls",
                "package theapp\nimport $seg\n\nrecord Dep {\n  b: Int\n}\n\n" +
                    "root T {\n  root {\n    p: Dep\n    q: $seg.Dep\n  }\n}\n",
            ),
        )
    },

    /** As [Facade], with a type of the referencing package named as the segment. */
    Sibling("a facade whose own package declares the segment's name") {
        override fun schemas(seg: String) = listOf(
            NamedSchema("lib.xdls", "package $seg.sub\n\nrecord Foo {\n  a: Int\n}\n"),
            NamedSchema(
                "app.xdls",
                "package theapp\nimport $seg.sub\n\nrecord $seg {\n  z: Int\n}\n\nrecord Foo {\n  b: Int\n}\n\n" +
                    "root T {\n  root {\n    p: Foo\n    q: $seg.sub.Foo\n  }\n}\n",
            ),
        )
    },

    /**
     * A union over a foreign record named `value` of the package, beside an `Int`, a list and a map branch. See
     * [MintedNames.extractor] for the extraction of the record.
     */
    UnionWrappers("a union wrapper referencing a type in the package") {
        override fun schemas(seg: String) = listOf(
            lib(seg, "record value {\n  on: String\n}"),
            NamedSchema("app.xdls", "package theapp\nimport $seg\n\ntype U = value | Int | [String] | [String: Int]\n"),
        )
    },

    /**
     * A branch of the package, named as a wrapper that its union nests. See
     * [xdl.gradleplugin.internal.JavaFileBuilder.selfRef] for how its body spells its type.
     */
    SelfReference("a union branch in the package naming itself") {
        override fun schemas(seg: String) = listOf(
            NamedSchema("lib.xdls", "package other.lib\n\nrecord Rec {\n  on: String\n}\n"),
            NamedSchema(
                "app.xdls",
                "package $seg\nimport other.lib\n\nrecord RecValue {\n  n: Int\n}\n\ntype U = RecValue | Rec\n",
            ),
        )
    },

    /**
     * The types `Provider` and `List`, named as a framework and a JDK type, beside a type named as the segment (see
     * [xdl.gradleplugin.internal.JavaFileBuilder.wellKnown]).
     */
    WellKnown("a file spelling the framework packages qualified") {
        override fun schemas(seg: String) = listOf(
            NamedSchema(
                "app.xdls",
                "package theapp\n\nrecord $seg {\n  b: Int\n}\n\nrecord Provider {\n  a: Int\n}\n\n" +
                    "record List {\n  c: [Int]\n}\n",
            ),
        )
    },
    ;

    abstract fun schemas(seg: String): List<NamedSchema>

    protected fun lib(seg: String, decl: String) = NamedSchema("lib.xdls", "package $seg\n\n$decl\n")
}
