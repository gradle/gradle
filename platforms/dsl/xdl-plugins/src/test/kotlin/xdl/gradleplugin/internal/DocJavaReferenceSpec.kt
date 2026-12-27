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

package xdl.gradleplugin.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import xdl.conventions.UnionBranchLabels
import xdl.eval.DocDeclKind
import xdl.eval.DocTarget
import xdl.eval.PrimitiveKind
import xdl.eval.QName
import xdl.eval.ResolvedComparison
import xdl.eval.ResolvedComparisonOp
import xdl.eval.ResolvedIntLiteral
import xdl.eval.ResolvedList
import xdl.eval.ResolvedMap
import xdl.eval.ResolvedPredicateSubject
import xdl.eval.ResolvedPrimitive
import xdl.eval.ResolvedRecord
import xdl.eval.ResolvedRefinement
import xdl.text.DocReferenceScanner

/**
 * The Java element that [DocJavaReference] gives a resolved doc target, with no registry and no text, as its doc
 * comment states it. `codegen-scenarios/docs/doc-references.yaml` holds the same forms in generated files.
 */
class DocJavaReferenceSpec : FunSpec({

    val pkg = "org.example"
    val server = QName(listOf("org", "example", "Server"))
    val shared = QName(listOf("org", "shared", "Toolchain"))

    /** A carrier with the rule of [UnionBranches], over the list [generatedHere] in place of a schema universe. */
    fun carrier(vararg generatedHere: QName) = NamedBranchCarrier { label, branchType, union ->
        val permitted = branchType in generatedHere && branchType.parts.dropLast(1) == union.parts.dropLast(1)
        if (permitted) CarriedBranch.Permitted(branchType)
        else CarriedBranch.Wrapped(JavaGenerator.foreignWrapperName(label))
    }

    /** A carrier for the tests of targets that are not branches, for which [DocJavaReference.of] calls no carrier. */
    val noBranches = carrier()

    fun ref(
        target: DocTarget,
        filePackage: String = pkg,
        enclosing: QName? = server,
        branches: NamedBranchCarrier = noBranches,
    ) = DocJavaReference.of(target, filePackage, enclosing, branches)

    context("declarations") {
        test("a declaration in the generated file's own package is named simply") {
            for (kind in listOf(
                DocDeclKind.Root, DocDeclKind.Record, DocDeclKind.Extension,
                DocDeclKind.Trait, DocDeclKind.Union, DocDeclKind.Refinement,
            )) {
                ref(DocTarget.Decl(server, kind)) shouldBe "Server"
            }
        }

        test("a declaration elsewhere is fully qualified — a doc never adds an import") {
            ref(DocTarget.Decl(shared, DocDeclKind.Trait)) shouldBe "org.shared.Toolchain"
        }

        test("the Java-name escape applies to the target half only") {
            ref(DocTarget.Decl(QName(listOf("org", "example", "for")), DocDeclKind.Record)) shouldBe "for_"
            ref(DocTarget.Decl(QName(listOf("org", "shared", "record")), DocDeclKind.Record)) shouldBe
                "org.shared.record_"
        }

        test("a transparent alias has no facade, so it has no Java reference at all") {
            ref(DocTarget.Decl(server, DocDeclKind.TransparentAlias)) shouldBe null
        }

        test("a package Java cannot spell yields no reference rather than an illegal one") {
            ref(DocTarget.Decl(QName(listOf("for", "Foo")), DocDeclKind.Record)) shouldBe null
        }

        test("a declaration in the default package is named simply from anywhere") {
            ref(DocTarget.Decl(QName(listOf("Loose")), DocDeclKind.Record)) shouldBe "Loose"
        }
    }

    context("properties") {
        fun property(owner: QName, name: String, kind: DocDeclKind = DocDeclKind.Record) =
            DocTarget.Property(owner, kind, name, declaringTrait = null, type = ResolvedPrimitive(PrimitiveKind.Int))

        test("a property of the declaration being generated takes javadoc's own-member form") {
            ref(property(server, "port")) shouldBe "#port()"
        }

        test("a property of another declaration is reached through that facade") {
            ref(property(QName(listOf("org", "example", "Other")), "port")) shouldBe "Other#port()"
            ref(property(shared, "javaVersion", DocDeclKind.Trait)) shouldBe "org.shared.Toolchain#javaVersion()"
        }

        test("both halves of the name escape independently") {
            ref(property(QName(listOf("org", "example", "for")), "record")) shouldBe "for_#record_()"
            // The own-member form, which has only the member name.
            ref(property(server, "for")) shouldBe "#for_()"
        }
    }

    context("union branches") {
        val union = QName(listOf("org", "example", "Value"))

        test("a primitive branch targets the nested wrapper codegen puts its docs on") {
            ref(DocTarget.Branch(union, 0, ResolvedPrimitive(PrimitiveKind.Int))) shouldBe "Value.IntValue"
            ref(DocTarget.Branch(union, 0, ResolvedPrimitive(PrimitiveKind.Symbol))) shouldBe "Value.SymbolValue"
            ref(
                DocTarget.Branch(QName(listOf("org", "shared", "Value")), 0, ResolvedPrimitive(PrimitiveKind.String)),
            ) shouldBe "org.shared.Value.StringValue"
        }

        val named = QName(listOf("org", "example", "Named"))
        val record = ResolvedRecord(named, emptyList(), emptySet())
        fun refinement(qname: QName) = ResolvedRefinement(
            qname,
            ResolvedPrimitive(PrimitiveKind.String),
            ResolvedComparison(ResolvedPredicateSubject.Length, ResolvedComparisonOp.LE, ResolvedIntLiteral(32)),
        )

        test("a PERMITTED record or refinement branch lands on that type's own generated type — the accepted lossy mapping") {
            val tag = QName(listOf("org", "example", "Tag"))
            ref(DocTarget.Branch(union, 1, record), branches = carrier(named)) shouldBe "Named"
            ref(DocTarget.Branch(union, 2, refinement(tag)), branches = carrier(tag)) shouldBe "Tag"
        }

        test("a FOREIGN branch lands on the wrapper the union carries it in — the element it now has") {
            ref(DocTarget.Branch(union, 1, record)) shouldBe "Value.NamedValue"
            val tag = QName(listOf("org", "shared", "Tag"))
            ref(DocTarget.Branch(union, 2, refinement(tag))) shouldBe "Value.TagValue"
            ref(
                DocTarget.Branch(QName(listOf("org", "shared", "Value")), 1, record),
            ) shouldBe "org.shared.Value.NamedValue"
        }

        test("a permitted branch links the type that is GENERATED, not the alias it was reached through") {
            // The branch `AP` of `type AP = Port` (see `named` in `DocReferences.kt`).
            val ap = QName(listOf("org", "example", "AP"))
            val port = QName(listOf("org", "example", "Port"))
            val chasing = NamedBranchCarrier { _, _, _ -> CarriedBranch.Permitted(port) }
            ref(DocTarget.Branch(union, 1, refinement(ap)), branches = chasing) shouldBe "Port"
        }

        test("a foreign branch whose wrapper name is one of the fixed seven is escaped away from it") {
            // A record named `List` (see `JavaGenerator.foreignWrapperName`).
            val list = QName(listOf("org", "shared", "List"))
            ref(DocTarget.Branch(union, 1, ResolvedRecord(list, emptyList(), emptySet()))) shouldBe
                "Value.ListValue_"
        }

        test("a structural branch targets the container wrapper, addressed by shape") {
            ref(DocTarget.Branch(union, 0, ResolvedList(ResolvedPrimitive(PrimitiveKind.Int)))) shouldBe
                "Value.ListValue"
            ref(
                DocTarget.Branch(
                    union, 1,
                    ResolvedMap(ResolvedPrimitive(PrimitiveKind.String), ResolvedPrimitive(PrimitiveKind.Int)),
                ),
            ) shouldBe "Value.MapValue"
            ref(
                DocTarget.Branch(
                    QName(listOf("org", "shared", "Value")), 0,
                    ResolvedList(ResolvedPrimitive(PrimitiveKind.Int)),
                ),
            ) shouldBe "org.shared.Value.ListValue"
        }

        test("the doc-reference shapes and the branch labels are the same two strings") {
            // See `docs/specs/conventions-charter.md` §3.3.
            DocReferenceScanner.LIST_SHAPE shouldBe UnionBranchLabels.LIST
            DocReferenceScanner.MAP_SHAPE shouldBe UnionBranchLabels.MAP
        }
    }
})
