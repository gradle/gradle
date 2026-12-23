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

import xdl.conventions.JavaNames
import xdl.eval.DocDeclKind
import xdl.eval.DocResolution
import xdl.eval.DocScope
import xdl.eval.DocTarget
import xdl.eval.QName
import xdl.eval.ResolvedList
import xdl.eval.ResolvedMap
import xdl.eval.ResolvedPrimitive
import xdl.eval.ResolvedRecord
import xdl.eval.ResolvedRefinement
import xdl.eval.XdlsDocResolver
import xdl.eval.containsDefaultRule
import xdl.text.DocReferenceSite

/**
 * The translation of the doc references of one generated declaration into JEP 467's two-part form,
 * `[display][target]`. The display is the author's text, with a shortcut's kind prefix dropped. The target is the
 * Java element; see `docs/specs/xdls-doc-references.md` §5 for each form and its reasons.
 *
 * [DocMarkdownEscaper] asks it for the translation of each reference form, and escapes a form it does not translate.
 * [Codegen][xdl.gradleplugin.Codegen] reports a reference that does not resolve, in the words of
 * [XdlsDocResolver.warnings].
 *
 * The file's [JavaFileBuilder] holds one for its declaration, against which a bare `[prop]` resolves.
 */
internal class DocReferences(
    private val resolver: XdlsDocResolver,
    private val scope: DocScope,
    /** The Java package of the generated file, in which a link names a target by its simple name. */
    private val filePackage: String,
    /** How the run carries each named union branch, so that a `[U.Branch]` link names the generated element. */
    private val branches: NamedBranchCarrier,
) {

    /**
     * The translation of [site], a form found in [text]: its two-part form, or the italic form of a quotation slot
     * ([isQuotationSlot]). Null when [site] does not resolve, or when [DocJavaReference] gives its target no Java
     * element.
     */
    fun translationOf(site: DocReferenceSite, text: String): String? {
        // TODO: Leave a reference to an alias of a refinement or of a union alias as text, as for a transparent alias.
        // Today the translation of `[AP]` for `type AP = Port` is `[AP][AP]`, since the resolver gives the alias the
        // kind of `Port` (the `TODO` of `aliasKind` in `XdlsDocResolver.kt`). The generator emits no type `AP`, and
        // doclint reports `reference not found`, an error.
        val resolved = resolver.resolve(site, scope) as? DocResolution.Resolved ?: return null
        val display = site.displayIn(text)
        if (isQuotationSlot(resolved.target)) return "_$display (schema only)_"
        val target = DocJavaReference.of(resolved.target, filePackage, scope.enclosingDecl, branches) ?: return null
        return "[$display][$target]"
    }

    /**
     * Whether [target] is a quotation slot, a property typed `[default]` or `[String: default]`
     * (`docs/specs/defaults-as-typed-data.md` §3.2). [translationOf] writes the display of such a target in italics,
     * with no link and no warning (`docs/specs/xdls-doc-references.md` §5).
     *
     * [JavaGenerator] generates no accessor for a quotation slot (`isDefaultsSlot` in `JavaGenerator.kt`). Today the
     * two disagree for a slot typed by a transparent alias, such as `type Rules = [default]`, which gets an accessor;
     * see the `TODO` of `isDefaultsSlot`.
     */
    private fun isQuotationSlot(target: DocTarget): Boolean =
        target is DocTarget.Property && target.type.containsDefaultRule()
}

/**
 * The Java element that a resolved doc target names, as a javadoc link spells it in the file of `enclosingDecl`
 * (`docs/specs/xdls-doc-references.md` §5). The file is in the package `filePackage`. [of] returns null for a
 * transparent alias and for a declaration in a package that Java cannot spell. Neither has a Java element that a link
 * can name, so the reference stays text. An alias of a refinement or of a union alias has no Java element either,
 * and today [of] links it; see the `TODO` in [DocReferences.translationOf].
 *
 * Each form that [of] writes resolves under JDK 25's `javadoc -Xdoclint:all` (§5).
 */
internal object DocJavaReference {

    fun of(
        target: DocTarget,
        filePackage: String,
        enclosingDecl: QName?,
        branches: NamedBranchCarrier,
    ): String? = when (target) {
        is DocTarget.Decl -> generatedTypeOf(target.qname, target.kind, filePackage)
        // A property links through the facade of its owner, a trait's property included, which javadoc resolves by
        // inheritance. In the file of the owner, a bare `[prop]` and `[Decl.prop]` both take the own-member form
        // `#prop()`.
        is DocTarget.Property -> {
            val owner = if (target.ownerQName == enclosingDecl) "" else generatedTypeOf(target.ownerQName, target.ownerKind, filePackage)
            owner?.let { "$it#${JavaNames.javaName(target.name)}()" }
        }
        // A branch links to the wrapper record that carries it, where the generator writes the doc comment of the
        // branch. A primitive branch, a list or map branch and a foreign named branch each have one. A branch that
        // the union permits has no element of its own. Its link names the type of the branch, the lossy mapping of
        // `docs/specs/xdls-doc-references.md` §5.
        is DocTarget.Branch -> when (val type = target.branchType) {
            // The names of the wrappers are those of `JavaGenerator`, so that the link and the record spell one name.
            // A shape names one wrapper, since a union has at most one list branch and one map branch
            // (`docs/specs/union-branches.md` §2.1).
            is ResolvedPrimitive ->
                wrapper(target.unionQName, filePackage, JavaGenerator.primitiveWrapperName(type.kind.name))
            is ResolvedList -> wrapper(target.unionQName, filePackage, JavaGenerator.Shape.List.wrapperName)
            is ResolvedMap -> wrapper(target.unionQName, filePackage, JavaGenerator.Shape.Map.wrapperName)
            is ResolvedRecord -> named(target, type.qname, DocDeclKind.Record, filePackage, branches)
            is ResolvedRefinement -> named(target, type.aliasName, DocDeclKind.Refinement, filePackage, branches)
            else -> null
        }
    }

    /**
     * The link of a named branch: the wrapper that carries it in the union, or else the type that it generates
     * ([NamedBranchCarrier]). The label is [XdlsDocResolver.branchName], which the generator reads from the schema AST
     * too, so that both ask the carrier about one branch.
     *
     * Deliberate: a permitted branch links to the declaration that generates its type, [CarriedBranch.Permitted.decl],
     * and not to [qname]. The registry gives a refinement the name of the outermost alias it is reached through. With
     * `type AP = Port`, a branch `AP` has the Java type `Port`, and `AP` generates no type.
     */
    private fun named(
        target: DocTarget.Branch,
        qname: QName,
        kind: DocDeclKind,
        filePackage: String,
        branches: NamedBranchCarrier,
    ): String? {
        val label = XdlsDocResolver.branchName(target.branchType) ?: return null
        return when (val carried = branches.carry(label, qname, target.unionQName)) {
            is CarriedBranch.Permitted -> generatedTypeOf(carried.decl, kind, filePackage)
            is CarriedBranch.Wrapped -> wrapper(target.unionQName, filePackage, carried.wrapperName)
        }
    }

    private fun wrapper(union: QName, filePackage: String, name: String): String? =
        generatedTypeOf(union, DocDeclKind.Union, filePackage)?.let { "$it.$name" }

    /**
     * The Java type that [qname] generates, as a link in [filePackage] names it: its simple name there, else its
     * qualified name.
     *
     * Deliberate: a link adds no `import`, since an import is a dependency of the compilation and a link is part of a
     * comment.
     */
    private fun generatedTypeOf(qname: QName, kind: DocDeclKind, filePackage: String): String? {
        if (kind == DocDeclKind.TransparentAlias) return null
        val simple = JavaNames.javaName(qname.last)
        val pkg = qname.parts.dropLast(1).joinToString(".")
        if (pkg.isEmpty() || pkg == filePackage) return simple
        if (pkg.split('.').any { !JavaNames.isLegalPackageSegment(it) }) return null
        return "$pkg.$simple"
    }
}
