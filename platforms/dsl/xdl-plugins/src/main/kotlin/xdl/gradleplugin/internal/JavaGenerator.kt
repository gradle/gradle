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
import xdl.conventions.UnionBranchLabels
import xdl.eval.DEFAULT_TYPE_NAME
import xdl.eval.DocScope
import xdl.eval.QName
import xdl.eval.ResolvedList
import xdl.eval.ResolvedMap
import xdl.eval.ResolvedPrimitive
import xdl.eval.ResolvedRecord
import xdl.eval.ResolvedType
import xdl.eval.ResolvedUnion
import xdl.eval.SchemaRegistry
import xdl.eval.renderTypeName
import xdl.eval.XdlsDocResolver
import xdl.gradle.BootstrapSchemas
import xdl.gradleplugin.CodegenException
import xdl.gradleplugin.ParsedSchema
import xdl.schema.ast.DocComment
import xdl.schema.ast.ExtensionDecl
import xdl.schema.ast.ListType
import xdl.schema.ast.MapType
import xdl.schema.ast.PrimitiveKind
import xdl.schema.ast.PrimitiveType
import xdl.schema.ast.PropertyDecl
import xdl.schema.ast.RecordDecl
import xdl.schema.ast.RefinedType
import xdl.schema.ast.SetMembershipPredicate
import xdl.schema.ast.SymbolLiteral
import xdl.schema.ast.RootDecl
import xdl.schema.ast.TraitDecl
import xdl.schema.ast.TypeAliasDecl
import xdl.schema.ast.TypeExpr
import xdl.schema.ast.TypeRef
import xdl.schema.ast.UnionType
import xdl.schema.ast.packageName
import xdl.schema.ast.packageParts

/**
 * The generator of the Java types of a source set's schemas, one file for each declaration that generates a type. A
 * reaction reads an evaluated configuration through these types (`platforms/dsl/docs/xdl/gradle-scripting-language.md`
 * §9.3b). Each kind of declaration takes one shape:
 *
 * - a trait `C` is `interface C extends Facade`, with the accessors of its properties;
 * - a root is an interface that extends `RootFacade` and the traits of its `with` clause;
 * - an extension is an interface that extends `ExtensionFacade` and the traits of its `with` clause;
 * - a record is an interface that extends its traits, or `Facade` when it has none, and the unions that permit it
 *   ([NamedBranchCarrier]);
 * - a union alias is a `sealed interface` ([renderUnion]);
 * - a refinement alias is a Java `record` ([renderRefinement]), or an `enum` for a `Symbol` set ([renderSymbolEnum]);
 * - a transparent alias generates no file.
 *
 * Only a facade (§9.3b) carries `Facade`, the marker of a type that a reaction binds to (`Facade` in
 * `:xdl-api`). A trait facade has no `from` and no implementation. A trait intersection such as `with A & B` is
 * two supertypes, and a bootstrap trait that only hosts a quotation slot is none ([isBootstrapHostTrait]). A root,
 * extension or record facade nests its implementation ([implLines]).
 *
 * A refinement and the wrapper of a union branch ([renderUnion]) are values, with no implementation class. A value
 * record has one component, and takes its `equals`, `hashCode` and `toString` from the record.
 *
 * The generated code names what it writes by the rules of `docs/specs/generated-java-names.md`. A schema name goes
 * through [JavaNames.javaName], and each name that the generator mints follows [MintedNames].
 *
 * Each file is in the package of its declaration's schema. [JavaFileBuilder.typeRef] spells a reference to a type of
 * another package.
 */
@Suppress("LargeClass") // The renderers of every kind of declaration, in the regions of one object.
internal object JavaGenerator {
    /** The files of a generation ([generate]), with the declaration of each. */
    data class Output(
        /** The text of each generated file, by its output path. */
        val files: Map<String, String>,
        /**
         * The declaration of each path of [files], in the same order. With it, a caller reports a conflict over a path
         * at the declaration in its schema, and not at a path under `build/generated`.
         */
        val declarations: Map<String, DeclEntry<*>>,
    ) {
        /**
         * The number of generated types, facades and values alike. It is the number of files, since implementations and
         * wrapper records are nested types.
         */
        val facadeCount: Int get() = files.size
    }

    /**
     * The Java files of the declarations of [universe], the source set. [lookupUniverse] is the universe in which names
     * resolve, with the imported library schemas, and is [universe] when there are none. [registry] is the registry
     * that the same schemas built. It gives the branches of each union ([leavesOf]), and resolves the doc references
     * ([DocReferences]).
     *
     * Deliberate: [registry] is required, and not nullable. With a null registry, a mistake in the wiring would emit
     * each doc reference as escaped text, and nothing would report it.
     */
    fun generate(universe: SchemaUniverse, lookupUniverse: SchemaUniverse, registry: SchemaRegistry): Output {
        validateSourcePackages(universe)
        val ctx = TypeRendering.Context.forUniverse(lookupUniverse, universe)
        val branches: NamedBranchCarrier = UnionBranches(ctx)
        val unionSupers = buildUnionSupers(universe, ctx, branches, registry)
        val docs = DocReferenceFactory(XdlsDocResolver(registry), branches)
        val files = LinkedHashMap<String, String>()
        val declarations = LinkedHashMap<String, DeclEntry<*>>()
        fun emit(entry: DeclEntry<*>, render: () -> String) {
            val path = fileOf(entry)
            files[path] = at(entry) { render() }
            declarations[path] = entry
        }

        // Each declaration renders in the scope of its document, where a name resolves as the registry resolved it
        // (`docs/specs/schema-registry.md` §4.1).
        for (entry in universe.traits) {
            emit(entry) { renderTrait(entry.origin.kotlinPackage, entry.decl, ctx.scopeOf(entry.origin), docs.of(entry)) }
        }
        for (entry in universe.records) {
            emit(entry) { renderRecord(entry.origin.kotlinPackage, entry.decl, ctx.scopeOf(entry.origin), unionSupers, docs.of(entry)) }
        }
        for (entry in universe.roots) {
            emit(entry) { renderRoot(entry.origin.kotlinPackage, entry.decl, ctx.scopeOf(entry.origin), docs.of(entry)) }
        }
        for (entry in universe.extensions) {
            emit(entry) { renderExtension(entry.origin.kotlinPackage, entry.decl, ctx.scopeOf(entry.origin), docs.of(entry)) }
        }
        for (entry in universe.typeAliases) {
            val pkg = entry.origin.kotlinPackage
            val scope = ctx.scopeOf(entry.origin)
            val refs = docs.of(entry)
            when (entry.decl.type) {
                is UnionType -> emit(entry) { renderUnion(pkg, entry.decl, scope, branches, refs, registry) }
                is RefinedType -> {
                    val members = enumMembers(entry.decl, scope)
                    emit(entry) {
                        if (members == null) renderRefinement(pkg, entry.decl, scope, unionSupers, refs)
                        else renderSymbolEnum(pkg, entry.decl, scope, enumConstants(entry, members), unionSupers, refs)
                    }
                }
                else -> Unit // a transparent alias generates no file
            }
        }
        return Output(files, declarations)
    }

    /**
     * The maker of the [DocReferences] of each declaration, with the scope in which a reference of the declaration's
     * document resolves (`docs/specs/xdls-doc-references.md` §3).
     */
    private class DocReferenceFactory(val resolver: XdlsDocResolver, val branches: NamedBranchCarrier) {
        fun of(entry: DeclEntry<*>): DocReferences {
            val file = entry.origin.file
            return DocReferences(
                resolver,
                DocScope.of(file, QName(file.packageParts + entry.decl.name.name)),
                filePackage = entry.origin.kotlinPackage,
                branches = branches,
            )
        }
    }

    /**
     * The output path of the file of [entry]. The file has the escaped name of the type, since Java requires a public
     * type to be in a file of its name.
     */
    private fun fileOf(entry: DeclEntry<*>): String =
        pathFor(entry.origin.kotlinPackage, "${JavaNames.javaName(entry.decl.name.name)}.java")

    // region Package validation
    /**
     * Rejects a schema of [universe] whose package has a segment Java cannot spell, such as `package for.type`, with a
     * [CodegenException] at the segment. A restricted type identifier such as `var` is a legal segment
     * ([JavaNames.isLegalPackageSegment]).
     *
     * Deliberate: a package is refused, and not escaped as a type name is ([JavaNames]).
     */
    private fun validateSourcePackages(universe: SchemaUniverse) {
        for (origin in universe.files) {
            val pkg = origin.file.pkg ?: continue
            for (part in pkg.name.parts) {
                if (!JavaNames.isLegalPackageSegment(part.name)) {
                    throw CodegenException(
                        origin.documentName, part.loc, origin.sourceMap,
                        "package segment '${part.name}' is not a valid Java package name; " +
                            "facades cannot be generated under it",
                    )
                }
            }
        }
    }
    // endregion

    /**
     * The result of [render], which renders [entry]. Rethrows a [RenderFailure] as a [CodegenException] in the document
     * of [entry], at [RenderFailure.loc], or at the declaration's name for [RenderFailure.NO_LOC].
     */
    private inline fun <T> at(entry: DeclEntry<*>, render: () -> T): T =
        try {
            render()
        } catch (@Suppress("SwallowedException") e: RenderFailure) { // Its location and message are all it carries.
            throw CodegenException(
                entry.origin.documentName,
                if (e.loc >= 0) e.loc else entry.decl.name.loc,
                entry.origin.sourceMap,
                e.message!!,
            )
        }

    // region Per-declaration renderers
    /**
     * The builder of the file of the declaration [name] in [pkg]. It takes the names of the types of [pkg]
     * ([TypeRendering.Context.typeNamesIn]), which [JavaFileBuilder.qualified] reads from the first reference on.
     */
    private fun javaFile(pkg: String, refs: DocReferences?, name: String, scope: Scope) =
        JavaFileBuilder(pkg, refs, name, scope.ctx.typeNamesIn(pkg))

    private fun renderTrait(pkg: String, decl: TraitDecl, scope: Scope, refs: DocReferences?): String {
        val builder = javaFile(pkg, refs, decl.name.name, scope)
        val name = builder.declaredName
        val facade = builder.wellKnown(FACADE)
        val accessors = renderAccessors(decl.properties, scope, builder)
        builder.docComment(decl.docs, escapeNote(decl.name.name, name, XdlKind.Trait))
            .line("public interface $name extends $facade {")
        if (accessors.isNotEmpty()) builder.lines(indent(accessors, MEMBER_INDENT))
        return builder.line("}").build()
    }

    private fun renderRoot(pkg: String, decl: RootDecl, scope: Scope, refs: DocReferences?): String {
        val builder = javaFile(pkg, refs, decl.name.name, scope)
        val supers = listOf(builder.wellKnown(ROOT_FACADE)) + traitSupers(decl.traits, scope, builder)
        return renderConstructible(
            builder, decl.name.name, XdlKind.Root, decl.docs, "public interface", supers,
            decl.root.properties, decl.traits, scope,
        )
    }

    private fun renderExtension(pkg: String, decl: ExtensionDecl, scope: Scope, refs: DocReferences?): String {
        val builder = javaFile(pkg, refs, decl.name.name, scope)
        val supers = listOf(builder.wellKnown(EXTENSION_FACADE)) + traitSupers(decl.traits, scope, builder)
        return renderConstructible(
            builder, decl.name.name, XdlKind.Extension, decl.docs, "public interface", supers,
            decl.root.properties, decl.traits, scope,
        )
    }

    private fun renderRecord(pkg: String, decl: RecordDecl, scope: Scope, unionSupers: Map<QName, List<UnionMember>>, refs: DocReferences?): String {
        val builder = javaFile(pkg, refs, decl.name.name, scope)
        val unionSupertypes = unionRefs(qnameOf(pkg, decl.name.name), unionSupers, builder)
        val traitSupers = traitSupers(decl.traits, scope, builder)
        // A record facade must carry `Facade`, or no reaction binds to it. An unmatched record is silent
        // (`ReactionDispatcher` in `:xdl-runtime`). A trait supertype conveys `Facade`, and a union supertype does not.
        val supers = traitSupers.ifEmpty { listOf(builder.wellKnown(FACADE)) } + unionSupertypes
        // Java requires an interface whose superinterface is sealed to be `sealed` or `non-sealed`, and a record facade
        // that a union permits is `non-sealed`. A value branch takes neither (see `implementsClause`).
        val keyword = if (unionSupertypes.isEmpty()) "public interface" else "public non-sealed interface"
        return renderConstructible(
            builder, decl.name.name, XdlKind.Record, decl.docs, keyword, supers, decl.properties, decl.traits, scope,
        )
    }

    /**
     * The ` implements U, …` clause of a value, a refinement record or enum, for the unions that permit it, or empty
     * when there is none. Neither takes the `non-sealed` of a facade branch ([renderRecord]), since a record, and an
     * enum with no constant bodies, is implicitly final.
     */
    private fun implementsClause(
        pkg: String,
        xdlName: String,
        unionSupers: Map<QName, List<UnionMember>>,
        builder: JavaFileBuilder,
    ): String = unionRefs(qnameOf(pkg, xdlName), unionSupers, builder)
        .let { if (it.isEmpty()) "" else " implements ${it.joinToString(", ")}" }

    /**
     * The file of a root, extension or record facade, with the supertypes [supers] and the interface [keyword] that its
     * caller gives. The facade has accessors for its own properties [ownProps], and its implementation implements those
     * of its traits too ([mergedProps]).
     *
     * The caller resolves [supers] before this call. A supertype of another package then claims its simple name before
     * a property type of the same name ([JavaFileBuilder.typeRef]).
     */
    private fun renderConstructible(
        builder: JavaFileBuilder,
        xdlName: String,
        kind: XdlKind,
        docs: List<DocComment>,
        keyword: String,
        supers: List<String>,
        ownProps: List<PropertyDecl>,
        traits: List<TypeRef>,
        scope: Scope,
    ): String {
        val name = builder.declaredName
        // After the supertypes, as `JavaFileBuilder.selfRef` requires.
        val self = builder.selfRef
        val accessors = renderAccessors(ownProps, scope, builder)
        val impl = implLines(self, mergedProps(ownProps, traits, scope), builder)
        builder.docComment(docs, escapeNote(xdlName, name, kind))
            .line("$keyword $name extends ${supers.joinToString(", ")} {")
        if (accessors.isNotEmpty()) builder.lines(indent(accessors, MEMBER_INDENT)).line("")
        return builder
            // The facade's `from` always takes the factory, since the implementation builds the providers of its
            // properties.
            .lines(
                indent(
                    fromFactory(
                        self, oneArg = false, builder = builder,
                        body = listOf("return new $self.${MintedNames.IMPL}(${TypeRendering.fromArgs(oneArg = false)});"),
                    ),
                    MEMBER_INDENT,
                ),
            )
            .line("")
            .lines(indent(impl, MEMBER_INDENT))
            .line("}")
            .build()
    }

    /**
     * The accessors of [properties], each under its doc lines, as lines relative to column 0. A quotation slot has no
     * accessor ([isDefaultsSlot]).
     */
    private fun renderAccessors(properties: List<PropertyDecl>, scope: Scope, builder: JavaFileBuilder): List<String> {
        val lines = mutableListOf<String>()
        for (prop in properties.filterNot { isDefaultsSlot(it, scope) }) {
            if (lines.isNotEmpty()) lines += ""
            val jname = JavaNames.javaName(prop.name.name)
            lines += docLines(prop.docs, escapeNote(prop.name.name, jname, XdlKind.Property), builder.references)
            val t = TypeRendering.property(prop.name.name, prop.type, prop.optional, scope, builder, prop.name.loc).accessor
            lines += "$t $jname();"
        }
        return lines
    }

    /**
     * The doc line that names the schema name [xdlName] behind the Java name [javaName], or null when the two are the
     * same. With it, a plugin author finds the schema name behind a Java name, such as `for` behind `for_()`, in the
     * IDE.
     *
     * Deliberate: the name is a Markdown code span, and not a `{@code …}`. The note joins a Markdown doc comment.
     * [DocMarkdownEscaper] escapes its `{@`, so javadoc would show `{@code for}` as text.
     *
     * Deliberate: the caller passes [javaName], and this function does not compute it. The name of an enum constant
     * comes from [EnumConstantNames] as well as from the escape. `rejectAll` for `reject-all` takes the note as `for_`
     * for `for` does.
     *
     * Deliberate: [kind] has no default. A default noun would be wrong for some kinds, such as "xdl type" for a trait.
     */
    private fun escapeNote(xdlName: String, javaName: String, kind: XdlKind): String? =
        if (javaName == xdlName) null else "xdl ${kind.noun} `$xdlName`."

    /** The kind of a schema item, by the noun that [escapeNote] names it with. */
    private enum class XdlKind(val noun: String) {
        Root("root"),
        Extension("extension"),
        Record("record"),
        Trait("trait"),
        Union("union"),
        Refinement("refinement"),
        Property("property"),
        Symbol("symbol"),
    }

    /**
     * The supertypes of the traits [traits] of a `with` clause, less the bootstrap traits that host a quotation slot
     * ([isBootstrapHostTrait]).
     */
    private fun traitSupers(traits: List<TypeRef>, scope: Scope, builder: JavaFileBuilder): List<String> =
        traits.mapNotNull { traitRef ->
            val qname = scope.resolve(traitRef.name)
            if (qname != null && isBootstrapHostTrait(qname)) return@mapNotNull null
            val simple = traitRef.name.parts.last().name
            // The package of the resolved trait, for a bare reference and a qualified one alike. A name with no entry
            // takes the package written in the reference.
            val pkg = (qname?.let { scope.ctx.entries[it] } as? TypeRendering.TraitEntry)?.kotlinPackage
                ?: packagePath(traitRef.name)
            scope.site(builder, traitRef.loc).typeRef(simple, pkg)
        }
    // endregion

    // region Refinements
    /**
     * The members of [decl], in declaration order, when it is a `Symbol` set refinement, or null when it renders as a
     * record ([renderRefinement]). [declaringScope] is the scope of the alias's document, where a transparent alias of
     * its base resolves, such as `Sym` in `type Mode = Sym where it in [:a, :b]`.
     *
     * A repeated member is kept once, at its first occurrence. The registry accepts `it in [:a, :b, :a]`, and javac
     * rejects a repeated constant. The list is never empty, since the parser rejects an empty set.
     */
    private fun enumMembers(decl: TypeAliasDecl, declaringScope: Scope): List<SymbolLiteral>? {
        val refined = decl.type as? RefinedType ?: return null
        val set = refined.predicate as? SetMembershipPredicate ?: return null
        if (TypeRendering.baseKindOf(refined.base, declaringScope) != PrimitiveKind.Symbol) return null
        // The `return null` is not reached, since the registry rejects a member whose kind is not the base's.
        val symbols = set.values.map { it as? SymbolLiteral ?: return null }
        return symbols.distinctBy { it.value }
    }

    /**
     * A `Symbol` set refinement, such as `type LogLevel = Symbol where it in [:trace, :debug, :for]`, as a Java enum
     * with the constants [members], in declaration order. Its `toString()` returns the symbol of a constant without its
     * `:`, as `ConfigurationNode.asString()` reads a `Symbol`. Its `from` maps that string back to the constant. The
     * `switch (this)` of `toString()` has a case for each constant, at least one ([enumMembers]), and no `default`.
     *
     * Deliberate: the refinement is an enum, and not a record over a `String` as a refinement of another base is. See
     * `platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.3b.
     */
    private fun renderSymbolEnum(
        pkg: String,
        decl: TypeAliasDecl,
        scope: Scope,
        members: List<EnumConstant>,
        unionSupers: Map<QName, List<UnionMember>>,
        refs: DocReferences?,
    ): String {
        val builder = javaFile(pkg, refs, decl.name.name, scope)
        val name = builder.declaredName
        // Before `selfRef` is read in `from`, since the clause claims the names its unions nest (see
        // `JavaFileBuilder.selfRef`).
        val implements = implementsClause(pkg, decl.name.name, unionSupers, builder)
        builder.docComment(decl.docs, escapeNote(decl.name.name, name, XdlKind.Refinement))
            .line("public enum $name$implements {")
        for ((i, member) in members.withIndex()) {
            val note = docLines(note = escapeNote(member.symbol, member.javaName, XdlKind.Symbol), references = builder.references)
            if (note.isNotEmpty() && i > 0) builder.line("")
            builder.lines(indent(note, MEMBER_INDENT))
                .line(MEMBER_INDENT + member.javaName + if (i == members.lastIndex) ";" else ",")
        }
        // TODO: Spell `Override` so that javac does not resolve it to a schema type of that name. Today javac fails
        // here when the enum's package declares a type named `Override`, with an error such as
        // `app.Override cannot be converted to java.lang.annotation.Annotation`.
        val toStringLines = listOf(
            "/// The xdl symbol this constant stands for, as a configuration writes it (without the leading `:`).",
            "@Override public String toString() {",
        ) + indent(switchReturn("this", members.map { it.javaName to "\"${it.symbol}\"" }, unexpected = null), MEMBER_INDENT) +
            "}"
        val fromLines = fromFactory(
            builder.selfRef,
            oneArg = true,
            builder = builder,
            modifier = "public ",
            // The schema name of the refinement (see `switchReturn`).
            body = switchReturn(
                "${MintedNames.NODE}.asString()",
                members.map { "\"${it.symbol}\"" to it.javaName },
                "${decl.name.name} symbol",
            ),
        )
        return builder
            .line("")
            .lines(indent(toStringLines, MEMBER_INDENT))
            .line("")
            .lines(indent(fromLines, MEMBER_INDENT))
            .line("}")
            .build()
    }

    /** A generated enum constant: its symbol, which `from` switches on, and its Java name. */
    private data class EnumConstant(val symbol: String, val javaName: String)

    /**
     * The constants of [members], each named by [EnumConstantNames]. [members] holds each symbol once ([enumMembers]).
     *
     * Two members that map to one Java name, such as `:a.b` and `:a_b`, are a [CodegenException] at the later member.
     * The mapping is not injective. Without the check, javac would reject a repeated constant in code the author never
     * wrote. The check reads the final Java name, which is the name javac reads.
     */
    private fun enumConstants(entry: DeclEntry<TypeAliasDecl>, members: List<SymbolLiteral>): List<EnumConstant> {
        val claimedBy = HashMap<String, String>(members.size)
        return members.map { literal ->
            val javaName = EnumConstantNames.constantName(literal.value)
            val prior = claimedBy.put(javaName, literal.value)
            if (prior != null) {
                throw CodegenException(
                    entry.origin.documentName, literal.loc, entry.origin.sourceMap,
                    "symbol ':${literal.value}' maps to the Java enum constant '$javaName', which " +
                        "':$prior' already maps to; the members of a Symbol set refinement must map " +
                        "to distinct constants",
                )
            }
            EnumConstant(literal.value, javaName)
        }
    }

    /**
     * A refinement alias, such as `type Port = Int where it in 1..65535`, as a Java record whose one component has the
     * base's unboxed type ([TypeRendering.primitiveLeaf]). A `Port` never equals a `Timeout` of the same value, since
     * each refinement is a Java type of its own.
     *
     * Deliberate: the record does not check the predicate in a compact constructor. The evaluator rejects a value that
     * breaks it at its position in the configuration, and a second check could disagree with the first.
     */
    private fun renderRefinement(pkg: String, decl: TypeAliasDecl, scope: Scope, unionSupers: Map<QName, List<UnionMember>>, refs: DocReferences?): String {
        val refined = decl.type as RefinedType
        val builder = javaFile(pkg, refs, decl.name.name, scope)
        val name = builder.declaredName
        val value = TypeRendering.primitiveLeaf(TypeRendering.baseKindOf(refined.base, scope))
        // Before `selfRef`, since the clause claims the names its unions nest (see `JavaFileBuilder.selfRef`).
        val implements = implementsClause(pkg, decl.name.name, unionSupers, builder)
        return builder
            .docComment(decl.docs, escapeNote(decl.name.name, name, XdlKind.Refinement))
            .lines(
                valueRecordLines(
                    "public record", name, builder.selfRef, value.type, implements,
                    oneArgFrom = true, extract = value.extract, builder = builder, // it reads a primitive
                ),
            )
            .build()
    }
    // endregion

    // region Unions
    /**
     * A union alias as a `sealed interface` over its branches ([leavesOf]), with a `from` that switches on the label
     * that `ConfigurationNode.resolvedBranch()` returns. A [Branch.Named] branch is in `permits`, and its type extends
     * or implements the union. A [Branch.Wrapped] branch is held by a record nested in the union, its wrapper.
     *
     * The `from` of the union takes the factory when the `from` of a branch takes it ([TypeRendering.needsProviders]).
     */
    private fun renderUnion(
        pkg: String,
        decl: TypeAliasDecl,
        scope: Scope,
        branches: NamedBranchCarrier,
        refs: DocReferences?,
        registry: SchemaRegistry,
    ): String {
        val builder = javaFile(pkg, refs, decl.name.name, scope)
        val name = builder.declaredName
        val qname = qnameOf(pkg, decl.name.name)
        val leaves = leavesOf(decl, scope, UnionSite(qname, branches), registry)
        claimWrappers(decl, name, leaves, builder)
        val unionOneArg = leaves.all { it.branch.oneArgFrom }
        val permits = leaves.map { branchRef(it, name, builder) }
        builder.docComment(decl.docs, escapeNote(decl.name.name, name, XdlKind.Union))
            .line("public sealed interface $name permits ${permits.joinToString(", ")} {")
        // A wrapper is a permitted subtype with no `non-sealed`, since a record is implicitly final.
        val wrapped = leaves.filter { it.branch is Branch.Wrapped }
        for ((i, leaf) in wrapped.withIndex()) {
            val b = leaf.branch as Branch.Wrapped
            if (i > 0) builder.line("")
            // An extraction that the component `value` obscures moves to a helper of the union (see
            // `MintedNames.extractor`).
            val payload = builder.valueRecordPayload { wrapperValue(b, builder, leaf.loc) }
            val value = payload.payload
            val hoisted = if (payload.obscured) MintedNames.extractor(b.wrapperName) else null
            builder.lines(indent(docLines(leaf.docs, references = builder.references), MEMBER_INDENT))
                .lines(
                    indent(
                        valueRecordLines(
                            "record", b.wrapperName, b.wrapperName, value.type, " implements $name",
                            oneArgFrom = b.oneArgFrom,
                            extract = hoisted?.let { "$it(${TypeRendering.fromArgs(b.oneArgFrom)})" } ?: value.extract,
                            builder = builder,
                        ),
                        MEMBER_INDENT,
                    ),
                )
            // The helper follows its wrapper, so that the two read together.
            if (hoisted != null) {
                builder.line("").lines(indent(extractorLines(hoisted, value, b.oneArgFrom, builder), MEMBER_INDENT))
            }
        }
        if (wrapped.isNotEmpty()) builder.line("")
        val arms = leaves.map {
            "\"${it.branch.label}\"" to
                "${branchRef(it, name, builder)}.from(${TypeRendering.fromArgs(it.branch.oneArgFrom)})"
        }
        return builder
            .lines(
                indent(
                    fromFactory(
                        name, unionOneArg, builder,
                        // The schema name of the union (see `switchReturn`).
                        body = switchReturn("${MintedNames.NODE}.resolvedBranch()", arms, "${decl.name.name} branch"),
                    ),
                    MEMBER_INDENT,
                ),
            )
            .line("}")
            .build()
    }

    /**
     * The internal error of a union [decl] whose spelled branches do not join with the registry's ([leavesOf]), with
     * the reason [detail]. No schema causes one, since the registry built. The error stands for two readings of one
     * declaration that differ, the generator's and the registry's.
     *
     * Deliberate: the generation fails, and does not skip the branch. A skipped branch would be a `case` label that
     * never matches, with no report. A missing entry is a disagreement too, since `SchemaRegistry.typeAliases()` holds
     * every declared alias.
     */
    private fun registryDisagreement(decl: TypeAliasDecl, detail: String) = RenderFailure(
        RenderFailure.NO_LOC,
        "internal error: codegen cannot match the branches of union '${decl.name.name}' against the ones " +
            "the schema registry resolved — $detail — so the generated dispatch would not match the labels " +
            "'ConfigurationNode.resolvedBranch()' reports at runtime; this is a generator/registry " +
            "disagreement, not a mistake in this schema — please report it",
    )

    /**
     * The label of the resolved branch [type], which [leavesOf] joins the spelled branches on. The labels are the
     * contract of `ConfigurationNode.resolvedBranch()` in `:xdl-api`, and [UnionBranchLabels] holds the two
     * shapes (`docs/specs/conventions-charter.md` §3.3).
     *
     * Deliberate: the arms are a copy of those of [xdl.gradle.reaction.EffectiveValueNode.resolvedBranch], and not a
     * call to it. That function reads the type of an evaluated value, and the generator has a resolved type and no
     * value.
     *
     * Deliberate: it does not call [XdlsDocResolver.branchName], which gives the same labels. That function takes the
     * two shapes from the doc reference syntax of `:xdl-text`, a different fact with the same spelling (§3.3).
     */
    private fun registryBranchLabel(type: ResolvedType): String = when (type) {
        is ResolvedRecord -> type.qname.last
        is ResolvedPrimitive -> type.kind.name
        is ResolvedList -> UnionBranchLabels.LIST
        is ResolvedMap -> UnionBranchLabels.MAP
        else -> renderTypeName(type)
    }

    /**
     * The spelling of the type of the branch [leaf] in the union's `permits` list and in an arm of its `from`. A
     * wrapper is spelled through the union [unionJavaName], as `U.IntValue`. The `permits` list is outside the union's
     * body, where a bare name does not reach a nested record.
     */
    private fun branchRef(leaf: Leaf, unionJavaName: String, builder: JavaFileBuilder): String =
        when (val b = leaf.branch) {
            is Branch.Wrapped -> "$unionJavaName.${b.wrapperName}"
            is Branch.Named -> builder.typeRef(b.simpleName, b.pkg, leaf.loc)
        }

    /**
     * The component type and the extraction of the wrapper of [branch]. A primitive reads unboxed
     * ([TypeRendering.primitiveLeaf]), and any other payload reads as a property of its type does
     * ([TypeRendering.leafValue]).
     */
    private fun wrapperValue(
        branch: Branch.Wrapped,
        builder: JavaFileBuilder,
        loc: Int,
    ): TypeRendering.LeafValue = when (branch) {
        is Branch.Prim -> TypeRendering.primitiveLeaf(branch.kind)
        is Branch.Carried -> TypeRendering.leafValue(branch.type, branch.scope, builder, loc)
    }

    /**
     * Claims the names of the wrappers of [leaves], before the file holds a reference ([JavaFileBuilder.claimWrapper]).
     *
     * Deliberate: a reference to a top-level type of such a name is then spelled qualified, where a bare name would
     * bind to the wrapper. For example, take a branch `RecValue` and a foreign branch `Rec` ([NamedBranchCarrier]). A
     * bare `case "RecValue" -> RecValue.from(…)` would then build the wrapper of `Rec`, and compile, since both `from`s
     * take the same arguments.
     *
     * A wrapper with the name of the union [unionJavaName] is a [RenderFailure] at its branch. Java forbids a member
     * type to have the name of its enclosing type.
     */
    private fun claimWrappers(decl: TypeAliasDecl, unionJavaName: String, leaves: List<Leaf>, builder: JavaFileBuilder) {
        for (leaf in leaves) {
            val branch = leaf.branch as? Branch.Wrapped ?: continue
            if (branch.wrapperName == unionJavaName) {
                throw RenderFailure(
                    leaf.loc,
                    "union '${decl.name.name}' carries its branch '${branch.label}' in a nested record " +
                        "named '${branch.wrapperName}', which repeats the union's own Java name; Java " +
                        "forbids a member type from repeating its enclosing type's name, so rename the " +
                        "union or the type this branch names",
                )
            }
            builder.claimWrapper(
                branch.wrapperName,
                "the nested record '${branch.wrapperName}' this union carries its '${branch.label}' branch in",
                branch.renameableBranchLabel,
            )
        }
    }

    /**
     * The spellings of the unions that permit the declaration [qname], as its supertypes. Claims first the
     * names of the wrappers those unions nest, which the declaration inherits ([JavaFileBuilder.claimWrapper]).
     *
     * An inherited wrapper shadows a top-level type of its name in the declaration's body. For example, take a
     * `record RecValue` that is a branch of a union with a wrapper `RecValue`. Its body would read its own name as the
     * wrapper. With the claim, [JavaFileBuilder.typeRef] and [JavaFileBuilder.selfRef] spell such a name qualified.
     */
    private fun unionRefs(qname: QName, unionSupers: Map<QName, List<UnionMember>>, builder: JavaFileBuilder): List<String> {
        val members = unionSupers[qname].orEmpty()
        for (member in members) {
            for ((name, renameableLabel) in member.nestedWrappers) {
                builder.claimWrapper(
                    name,
                    "the nested record '$name' this type inherits from union '${member.simpleName}'",
                    renameableLabel,
                )
            }
        }
        return members.map { builder.typeRef(it.simpleName, it.pkg) }
    }

    /** A branch of a flattened union, by the Java type that holds it: [Named] or [Wrapped]. */
    private sealed interface Branch {
        /** Whether the `from` of the branch's Java type takes the node only ([TypeRendering.needsProviders]). */
        val oneArgFrom: Boolean

        /**
         * The label of the branch, which the union's `from` switches on and [leavesOf] joins on. The labels of one
         * union are distinct (`docs/specs/union-branches.md` §2).
         */
        val label: String

        /**
         * A branch held by the record [wrapperName], nested in the union. Its cases are [Prim] and [Carried]. A
         * primitive, a list or a map generates no type, and the union permits no foreign named type
         * ([NamedBranchCarrier]).
         */
        sealed interface Wrapped : Branch {
            val wrapperName: String

            /**
             * The label that the wrapper's name comes from, when the branch names a type that the author can rename, a
             * foreign named branch ([foreignWrapperName]). Null for a primitive, a list or a map, whose wrapper name
             * the language fixes. A refusal about the wrapper then advises renaming that type
             * ([JavaFileBuilder.claimWrapper]).
             */
            val renameableBranchLabel: String?
        }

        data class Prim(val kind: PrimitiveKind) : Wrapped {
            override val wrapperName: String = primitiveWrapperName(kind.name)
            override val label get() = kind.name
            override val oneArgFrom get() = true
            override val renameableBranchLabel: String? get() = null
        }

        /**
         * A wrapped branch whose payload is a type expression, a list or a map ([structural]) or a foreign named type.
         * For example, `U.APValue` holds a branch `AP` with `type AP = lib.Port`. The payload renders and extracts as a
         * property of its type does ([TypeRendering.leafValue]). Its [oneArgFrom] is the payload's, since a wrapper
         * adds no argument.
         */
        class Carried(
            override val label: String,
            override val wrapperName: String,
            /** The branch as written, in the last transparent alias chased, if any. */
            val type: TypeExpr,
            /** The scope of the document in which [type] is written. */
            val scope: Scope,
            override val oneArgFrom: Boolean,
            override val renameableBranchLabel: String?,
        ) : Wrapped

        /** A branch whose generated type the union permits. */
        data class Named(
            override val label: String,
            /**
             * The schema name of the generated type. It differs from [label] for a refinement reached through a
             * transparent alias, such as `Port` for a branch `AP` with `type AP = Port` (`docs/specs/union-branches.md`
             * §2.2).
             */
            val simpleName: String,
            val pkg: String,
            override val oneArgFrom: Boolean,
        ) : Branch
    }

    /**
     * The name of the wrapper of a primitive branch of the kind named [kindName].
     *
     * Deliberate: it takes the name of the kind, and not a [PrimitiveKind]. [DocJavaReference] holds a kind of
     * `:xdl-eval`'s enum, and the generator a kind of the schema AST's. The two enums have the same names
     * ([PrimitiveKind]).
     */
    internal fun primitiveWrapperName(kindName: String): String = kindName + "Value"

    /**
     * The name of the wrapper of a foreign named branch labeled [label], escaped by [JavaNames.javaName], which keeps
     * it off the fixed wrapper names (`docs/specs/generated-java-names.md` §5.3).
     *
     * Deliberate: the name comes from the label, and not from the Java type; see `docs/specs/generated-java-names.md`
     * §5.2.
     */
    internal fun foreignWrapperName(label: String): String = JavaNames.javaName(primitiveWrapperName(label))

    /**
     * The two container shapes of a union branch, each with the name of its wrapper and its label from
     * [UnionBranchLabels] (`docs/specs/conventions-charter.md` §3.3). A union has at most one list branch and one map
     * branch (`docs/specs/union-branches.md` §2.1). The wrapper names of a union then never collide, and nothing checks
     * them.
     */
    internal enum class Shape(val wrapperName: String, val label: String) {
        List("ListValue", UnionBranchLabels.LIST),
        Map("MapValue", UnionBranchLabels.MAP),
    }

    /**
     * A branch of a flattened union, with the XDL doc comments its wrapper renders and the position [loc] of a failure
     * about it. [loc] is in the union's declaration. For a branch of a nested union alias, [loc] is the branch that
     * names that alias, since [at] locates a failure in the union's document.
     */
    private class Leaf(val branch: Branch, val docs: List<DocComment>, val loc: Int)

    /**
     * How the union's declaration spells one branch: its Java shape, and the position in the declaration of a failure
     * about it. The resolved type carries neither.
     */
    private class Spelling(val branch: Branch, val loc: Int)

    /**
     * The union [qname] whose branches [spellingsOf] classifies, with the [carrier] that gives how this union holds a
     * named branch.
     */
    private class UnionSite(val qname: QName, val carrier: NamedBranchCarrier)

    /**
     * The branches of the union [decl], which its `permits` list, its wrappers, the arms of its `from` and
     * [buildUnionSupers] read.
     *
     * The registry gives the set and the order of the branches, from `SchemaRegistry.typeAliases()`, with the XDL doc
     * comments that the merge keeps (`docs/specs/union-branches.md` §1). [spellingsOf] gives how the declaration spells
     * each branch. The two join by label, which is distinct in a union (§2). A resolved branch that no spelling
     * matches, or a spelling that no resolved branch matches, is a [registryDisagreement]. The carrier of [site]
     * classifies each named branch once, for every reader of the list, as [Branch.Named] or [Branch.Carried].
     *
     * Deliberate: the generator reads the registry's branches, and does not flatten and merge the declaration again. A
     * second implementation could differ from the registry, and the difference would be a `case` label that never
     * matches. `ConfigurationNode.resolvedBranch()` labels the branch that the evaluator selected among the registry's.
     */
    @Suppress("ThrowsCount") // Each throw is one way in which the registry and the declaration disagree.
    private fun leavesOf(decl: TypeAliasDecl, scope: Scope, site: UnionSite, registry: SchemaRegistry): List<Leaf> {
        val resolved = registry.typeAliases()[site.qname]
        val union = resolved as? ResolvedUnion ?: throw registryDisagreement(
            decl,
            "it resolved to " + (resolved?.let { "'${renderTypeName(it)}', which is not a union" } ?: "no entry at all"),
        )
        // A label spelled twice keeps its first spelling, as the registry keeps the first occurrence. The two spellings
        // name one type, and differ only in the position of a failure and the scope of a wrapped payload.
        val spellings = LinkedHashMap<String, Spelling>()
        (decl.type as UnionType).branches
            .flatMap { spellingsOf(it.type, scope, it.type.loc, spelledAs = null, site = site) }
            .forEach { spellings.putIfAbsent(it.branch.label, it) }
        val leaves = union.branches.mapIndexed { i, branch ->
            val label = registryBranchLabel(branch)
            val spelling = spellings.remove(label)
                ?: throw registryDisagreement(decl, "it resolved a branch labelled '$label' that the declaration does not spell")
            Leaf(spelling.branch, union.branchDocs.getOrElse(i) { emptyList() }, spelling.loc)
        }
        if (spellings.isNotEmpty()) throw registryDisagreement(decl, "the declaration spells ${spellings.keys}, which it resolved no branch for")
        return leaves
    }

    /**
     * The branches that the type expression [type] spells, read in [scope], each reported at [loc], a position in the
     * union's declaration ([Leaf]). [spelledAs] is the name the branch is written as, after a transparent alias is
     * chased, and null before. The walk reads a branch as the registry does, since the join is by the label of the
     * resolved branch (`docs/specs/union-branches.md` §1.1 and §2):
     *
     * - a branch that names a union alias gives that alias's branches, read in the alias's document;
     * - a transparent alias is chased, with the name the branch is written as.
     */
    private fun spellingsOf(type: TypeExpr, scope: Scope, loc: Int, spelledAs: String?, site: UnionSite): List<Spelling> = when (type) {
        is PrimitiveType -> listOf(Spelling(Branch.Prim(type.kind), loc))
        is ListType -> listOf(Spelling(structural(Shape.List, type, scope), loc))
        is MapType -> listOf(Spelling(structural(Shape.Map, type, scope), loc))
        is TypeRef -> {
            val simple = type.name.parts.last().name
            // The name written at the union's branch, kept through each transparent alias.
            val label = spelledAs ?: simple
            // The branch of the record or refinement `simpleName` of `pkg`, permitted or wrapped as the carrier gives.
            // Every transparent alias is chased by now, so `simpleName` names the generating declaration, and
            // `Permitted.decl` adds nothing.
            fun named(label: String, simpleName: String, pkg: String, oneArgFrom: Boolean): List<Spelling> = listOf(
                when (val carried = site.carrier.carry(label, qnameOf(pkg, simpleName), site.qname)) {
                    is CarriedBranch.Permitted -> Spelling(Branch.Named(label, simpleName, pkg, oneArgFrom), loc)
                    is CarriedBranch.Wrapped ->
                        // Renaming the branch's type renames the wrapper, whose name comes from the label.
                        Spelling(
                            Branch.Carried(label, carried.wrapperName, type, scope, oneArgFrom, renameableBranchLabel = label),
                            loc,
                        )
                },
            )
            when (val entry = scope.entry(type.name)) {
                null -> named(label, simple, packagePath(type.name), oneArgFrom = false)
                is TypeRendering.AliasEntry -> {
                    val aliasScope = scope.at(entry.scope)
                    val aliased = entry.decl.type
                    if (aliased is UnionType) {
                        // The branches of a union alias, read in its document and reported at the union's branch.
                        aliased.branches.flatMap { spellingsOf(it.type, aliasScope, loc, spelledAs = null, site = site) }
                    } else {
                        // An alias that generates a type is a refinement (see `TypeRendering.generatedAlias`). A
                        // transparent alias is chased, with the label written at the branch.
                        TypeRendering.generatedAlias(entry, scope)
                            ?.let { named(label, it.simpleName, it.kotlinPackage, it.oneArgFrom) }
                            ?: spellingsOf(aliased, aliasScope, loc, spelledAs = label, site = site)
                    }
                }
                // A record's label is its own name, through any alias.
                else -> named(label = simple, simpleName = simple, pkg = entry.kotlinPackage, oneArgFrom = false)
            }
        }
        // Not reached, since a union or a refinement stands only as the type of an alias (see `TypeExpr`).
        is UnionType, is RefinedType -> error("union/refinement types are alias-only")
    }

    /**
     * The wrapped branch of the list or map [type], named and labeled by its [shape]. Its `from` takes the factory when
     * its element type reaches a record ([TypeRendering.needsProviders]).
     */
    private fun structural(shape: Shape, type: TypeExpr, scope: Scope): Branch.Carried = Branch.Carried(
        shape.label, shape.wrapperName, type, scope,
        oneArgFrom = !TypeRendering.needsProviders(type, scope),
        renameableBranchLabel = null,
    )

    /**
     * The unions of [universe] that each record or refinement is a permitted branch of, by its qualified name, for the
     * supertypes of its Java type. The key is the qualified name, since a record of the same simple name in another
     * package is not the branch. The index reads the branches of [leavesOf], which the union's `permits` list reads
     * too, so the two agree. Only a [Branch.Named] branch is in it, since the union does not permit a wrapped one.
     */
    private fun buildUnionSupers(
        universe: SchemaUniverse,
        ctx: TypeRendering.Context,
        branches: NamedBranchCarrier,
        registry: SchemaRegistry,
    ): Map<QName, List<UnionMember>> {
        val result = LinkedHashMap<QName, MutableList<UnionMember>>()
        for (entry in universe.typeAliases) {
            if (entry.decl.type !is UnionType) continue
            val pkg = entry.origin.kotlinPackage
            val site = UnionSite(qnameOf(pkg, entry.decl.name.name), branches)
            // In `at`, which locates a failure in the alias's document. A `registryDisagreement` about a union of the
            // source set is raised here first, since this runs before any file renders.
            val leaves = at(entry) { leavesOf(entry.decl, ctx.scopeOf(entry.origin), site, registry) }
            val nestedWrappers = LinkedHashMap<String, String?>()
            for (leaf in leaves) {
                val wrapped = leaf.branch as? Branch.Wrapped ?: continue
                if (wrapped.wrapperName !in nestedWrappers) nestedWrappers[wrapped.wrapperName] = wrapped.renameableBranchLabel
            }
            val member = UnionMember(entry.decl.name.name, pkg, nestedWrappers)
            for (leaf in leaves) {
                val b = leaf.branch
                if (b is Branch.Named) result.getOrPut(qnameOf(b.pkg, b.simpleName)) { mutableListOf() }.add(member)
            }
        }
        return result
    }

    /**
     * A union that a declaration is a branch of, with the wrappers it nests, which the branch inherits ([unionRefs]).
     * [nestedWrappers] maps the name of each wrapper to its [Branch.Wrapped.renameableBranchLabel].
     */
    private data class UnionMember(val simpleName: String, val pkg: String, val nestedWrappers: Map<String, String?>)
    // endregion

    // region Nested implementation
    /**
     * The implementation `Impl$` of the facade [iface] over the properties [props], as lines relative to column 0,
     * which [renderConstructible] nests as the facade's last member. Its constructor is private, so the facade's `from`
     * is the only way to build one. The constructor reads each value at once, into a local that a provider wraps, or
     * into a facade for a required record. The instance then holds no node. Each name it declares is a [MintedNames]
     * name, and each accessor has the escaped name of its property.
     *
     * Deliberate: the implementation is nested, and not a top-level `FooImpl`; see
     * `docs/specs/generated-java-names.md` §3.3.
     *
     * Deliberate: no provider reads the node when it is queried. See
     * `platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.4.
     */
    private fun implLines(iface: String, props: List<ScopedProperty>, builder: JavaFileBuilder): List<String> {
        val fields = mutableListOf<String>()
        val ctorLines = mutableListOf<String>()
        val accessors = mutableListOf<String>()
        for (scoped in props) {
            val prop = scoped.decl
            val scope = scoped.scope
            val jname = JavaNames.javaName(prop.name.name)
            val field = MintedNames.field(jname)
            val (t, init) = TypeRendering.property(prop.name.name, prop.type, prop.optional, scope, builder, prop.name.loc)
            fields += "    private final $t $field;"
            when (init) {
                is TypeRendering.FieldInit.Provided -> {
                    val local = MintedNames.local(jname)
                    ctorLines += "        ${init.innerType} $local = ${init.extract};"
                    ctorLines += "        this.$field = ${MintedNames.PROVIDERS}.provider(() -> $local);"
                }
                is TypeRendering.FieldInit.Direct -> ctorLines += "        this.$field = ${init.expr};"
            }
            // TODO: Spell `Override` so that javac does not resolve it to a schema type of that name. Today javac fails
            // here when the facade's package declares a type named `Override`, or the facade imports one, with an error
            // such as `app.Override cannot be converted to java.lang.annotation.Annotation`.
            accessors += "    @Override public $t $jname() { return $field; }"
        }
        val out = mutableListOf("final class ${MintedNames.IMPL} implements $iface {")
        out += fields
        if (fields.isNotEmpty()) out += ""
        out += "    private ${MintedNames.IMPL}(${TypeRendering.fromParams(oneArg = false, builder)}) {"
        out += ctorLines
        out += "    }"
        if (accessors.isNotEmpty()) out += ""
        out += accessors
        out += "}"
        return out
    }

    /**
     * The properties that the implementation implements, [own] and those of each trait of [traits], each with the scope
     * of the document that declares it.
     *
     * Deliberate: a trait's property types resolve in the trait's document (`docs/specs/schema-registry.md` §4.1), and
     * not in the facade's scope. There, a simple name that the two documents resolve differently would give the
     * implementation another type than the trait interface. The compiler rejects such an implementation.
     */
    private fun mergedProps(own: List<PropertyDecl>, traits: List<TypeRef>, scope: Scope): List<ScopedProperty> {
        val result = own.mapTo(mutableListOf()) { ScopedProperty(it, scope) }
        for (traitRef in traits) {
            val trait = scope.trait(traitRef.name) ?: continue
            val traitScope = scope.at(trait.scope)
            trait.decl.properties.mapTo(result) { ScopedProperty(it, traitScope) }
        }
        // A facade reads no quotation slot (see `isDefaultsSlot`).
        return result.filterNot { isDefaultsSlot(it.decl, it.scope) }
    }

    /** A property of [mergedProps], with the scope of the document that declares it. */
    private class ScopedProperty(val decl: PropertyDecl, val scope: Scope)
    // endregion

    // region Quotation slots
    /**
     * Whether [prop] is a quotation slot, a `[default]` list or a `[String: default]` map, such as `defaults [ … ]` or
     * `presets [ … ]` (`docs/specs/defaults-as-typed-data.md` §3.2, `docs/specs/presets-spec.md` §2). The composition
     * of defaults reads such a slot, and a facade has no accessor for it.
     *
     * TODO: Recognize a slot whose property is typed by a transparent alias, such as `defaults: Rules?` with
     * `type Rules = [default]`. Today this function reads only the list or map type written on the property. The facade
     * then gets an accessor over the type `default_`. javac fails with `cannot find symbol class default_`, unless the
     * package declares a type named `default`. The accessor then reads the rules as that type.
     */
    private fun isDefaultsSlot(prop: PropertyDecl, scope: Scope): Boolean {
        val element = when (val type = prop.type) {
            is ListType -> type.element
            is MapType -> type.value
            else -> return false
        }
        return isDefaultRule(element, scope)
    }

    /**
     * Whether [type] resolves to the builtin `default`, as the registry resolves a type
     * (`docs/specs/schema-registry.md` §4.1). A bare `default` is the builtin, and a qualified `p.default` names a
     * declaration of the package `p`, which keeps its facade and its accessors. A transparent alias is chased in the
     * document that declares it. For example, `[D]` with `type D = default` is a slot too. The chase ends, since the
     * registry rejects an alias cycle, and the generator runs only after the registry built.
     */
    private fun isDefaultRule(type: TypeExpr, scope: Scope): Boolean {
        if (type !is TypeRef) return false
        val parts = type.name.parts
        if (parts.size == 1 && parts[0].name == DEFAULT_TYPE_NAME) return true
        val alias = scope.entry(type.name) as? TypeRendering.AliasEntry ?: return false
        return isDefaultRule(alias.decl.type, scope.at(alias.scope))
    }

    /**
     * Whether [qname] is a bootstrap trait that only hosts a quotation slot, `Defaults` or `Presets`
     * (`docs/specs/defaults-as-typed-data.md` §0, `docs/specs/presets-spec.md` §2). Neither has a Java type, since the
     * bootstrap schema is imported and ships no facade. [traitSupers] leaves both out, such as from the
     * `with Defaults & Presets` of a bootstrap root.
     *
     * The test compares the qualified name that a reference resolves to, and not its spelling. A schema may declare a
     * trait named `Defaults` of its own, which is an ordinary trait with a facade.
     */
    private fun isBootstrapHostTrait(qname: QName): Boolean = qname in BOOTSTRAP_HOST_TRAITS

    /** The qualified names of the traits of [isBootstrapHostTrait]. */
    private val BOOTSTRAP_HOST_TRAITS: Set<QName> = setOf("Defaults", "Presets")
        .mapTo(LinkedHashSet()) { QName(BootstrapSchemas.PACKAGE.split('.') + it) }
    // endregion

    // region Emitters
    // The Java shapes that several renderers write. A function that returns lines returns them relative to column 0,
    // and its caller shifts them with `indent`.

    private const val MEMBER_INDENT = "    "

    /**
     * [lines], each with the prefix [prefix] but an empty line, which stays empty so that a file has no trailing space.
     */
    private fun indent(lines: List<String>, prefix: String): List<String> =
        lines.map { if (it.isEmpty()) it else prefix + it }

    /**
     * The factory `static [name] from(…)` with the body [body]. [modifier] is `public ` in a record or an enum, whose
     * members are not implicitly public as an interface's are.
     */
    private fun fromFactory(
        name: String,
        oneArg: Boolean,
        builder: JavaFileBuilder,
        modifier: String = "",
        body: List<String>,
    ): List<String> =
        listOf("${modifier}static $name from(${TypeRendering.fromParams(oneArg, builder)}) {") +
            indent(body, MEMBER_INDENT) + "}"

    /**
     * The statement `return switch ([subject]) { … };`. Each of [arms] pairs a `case` label with its result.
     * [unexpected] names what the `default` arm reports, such as `Sink branch`. It is null for a switch with a case for
     * each value, such as an enum's `switch (this)`, which then has no `default` arm.
     *
     * Deliberate: [unexpected] names the declaration by its name in the schema, and not by its escaped Java name. The
     * reader of the message looks for the value it reports in a configuration, and not in the generated Java.
     */
    private fun switchReturn(subject: String, arms: List<Pair<String, String>>, unexpected: String?): List<String> =
        listOf("return switch ($subject) {") +
            indent(
                arms.map { (label, result) -> "case $label -> $result;" } +
                    listOfNotNull(
                        // TODO: Spell `IllegalStateException` so that javac does not resolve it to a schema type of
                        // that name.
                        // Today javac fails here when the package of the union or the enum declares a type of that
                        // name, or its file imports one. An example of the error is
                        // `app.IllegalStateException is abstract; cannot be instantiated`.
                        unexpected?.let { "default -> throw new IllegalStateException(\"unexpected $it: \" + $subject);" },
                    ),
                MEMBER_INDENT,
            ) +
            "};"

    /**
     * The `private static` helper [name] of a union, which returns the extraction of a wrapper's payload [value]
     * ([MintedNames.extractor]). It takes the parameters of the wrapper's `from`, which returns a record of its result.
     * A private static method of an interface requires Java 9, and a sealed interface already requires Java 17.
     */
    private fun extractorLines(name: String, value: TypeRendering.LeafValue, oneArg: Boolean, builder: JavaFileBuilder): List<String> =
        listOf("private static ${value.type} $name(${TypeRendering.fromParams(oneArg, builder)}) {") +
            indent(listOf("return ${value.extract};"), MEMBER_INDENT) +
            "}"

    /**
     * The value record [name] with one component of type [component]. Its `from` returns a record of the extraction
     * [extract]. [bodyName] is how the record's body spells the record, [JavaFileBuilder.selfRef] for a top-level one.
     *
     * The component `value` ([MintedNames.VALUE_COMPONENT]) obscures a type of that name in [extract], the only
     * expression of the body that can name a schema type. A refinement's extraction reads a primitive and names no
     * type. A wrapper whose extraction names such a type passes a call to an [extractorLines] helper instead.
     */
    private fun valueRecordLines(
        keyword: String,
        name: String,
        bodyName: String,
        component: String,
        implementsClause: String,
        oneArgFrom: Boolean,
        extract: String,
        builder: JavaFileBuilder,
    ): List<String> =
        listOf("$keyword $name($component ${MintedNames.VALUE_COMPONENT})$implementsClause {") +
            indent(
                fromFactory(bodyName, oneArgFrom, builder, modifier = "public ", body = listOf("return new $bodyName($extract);")),
                MEMBER_INDENT,
            ) +
            "}"
    // endregion

    /** The qualified name of the declaration [simpleName] of the dotted package [pkg], which may be empty. */
    private fun qnameOf(pkg: String, simpleName: String): QName =
        QName(if (pkg.isEmpty()) listOf(simpleName) else pkg.split('.') + simpleName)

    private fun pathFor(pkg: String, fileName: String): String =
        if (pkg.isEmpty()) fileName else pkg.replace('.', '/') + "/" + fileName
}

/**
 * A failure to render a declaration, with its message and its position [loc] in the declaration's document. The code
 * that raises the failure has the position, and not the document. [loc] is [NO_LOC] when that code has no position
 * either. [JavaGenerator.at] completes the failure into a [CodegenException] in the declaration's document.
 *
 * One type covers each cause, since the code after the throw handles every cause alike:
 *
 * - a referenced type of a package Java cannot spell;
 * - a top-level type that a nested type of the file shadows, with no spelling left ([JavaFileBuilder.claimWrapper]);
 * - a qualified name whose first segment a type in scope holds ([JavaFileBuilder.qualified]);
 * - a wrapper record with the name of its union;
 * - an internal disagreement of the generator and the registry ([JavaGenerator.registryDisagreement]).
 *
 * Each cause but the last is a located refusal of a schema whose Java would not compile, or would bind to another
 * type (`docs/specs/generated-java-names.md` §1).
 */
internal class RenderFailure(val loc: Int, message: String) : RuntimeException(message) {
    companion object {
        const val NO_LOC = -1
    }
}

/**
 * The rendered payload of a value record, and whether the record's component `value` obscures it
 * ([JavaFileBuilder.valueRecordPayload]). When it does, the extraction moves to a helper of the union
 * ([MintedNames.extractor]).
 */
internal class ValuePayload<T>(val payload: T, val obscured: Boolean)

// region Union branch carriers
/**
 * How a union holds a named branch: as a permitted subtype, or in a record nested in the union, under a name. A union
 * permits a branch when the generation emits the branch's Java type in the union's package. Java requires a permitted
 * subtype to be in the package of its sealed type, in the unnamed module. A type compiled in another build cannot
 * extend the union either. Any other named branch is foreign, and is wrapped.
 *
 * The generator's branches, its supertype index and [DocJavaReference] all read one carrier, so that a doc link names
 * the Java type that the generator emits.
 *
 * Deliberate: it is an interface, and not a function of the universe. [DocJavaReference] then takes a carrier, and not
 * the schema universe.
 */
internal fun interface NamedBranchCarrier {
    /**
     * How [union] holds its branch labeled [label], of the type [branchType]. [branchType] may name a transparent
     * alias, which an implementation chases, so that each caller passes the name it holds. A caller that reads the
     * resolved types holds the alias name of a refinement, such as `AP` for `type AP = Port`.
     */
    fun carry(label: String, branchType: QName, union: QName): CarriedBranch
}

/** How a union holds a named branch ([NamedBranchCarrier]). */
internal sealed interface CarriedBranch {
    /**
     * A branch that the union permits. [decl] is the declaration that generates its Java type, such as `Port` for a
     * branch `AP` with `type AP = Port`.
     */
    data class Permitted(val decl: QName) : CarriedBranch

    /** A branch held by the record [wrapperName], nested in the union. */
    data class Wrapped(val wrapperName: String) : CarriedBranch
}

/**
 * The [NamedBranchCarrier] of a generation, over its context [ctx]. A branch is permitted when the declaration that
 * generates its type ([TypeRendering.Context.generatingDecl]) is one that this generation emits, in the union's
 * package.
 *
 * Deliberate: the test is "emitted by this generation", and not only "in the same package". An imported schema can
 * declare the union's package, a package split across jars, and its Java type is compiled elsewhere.
 */
internal class UnionBranches(private val ctx: TypeRendering.Context) : NamedBranchCarrier {
    override fun carry(label: String, branchType: QName, union: QName): CarriedBranch {
        val decl = ctx.generatingDecl(branchType)
        return if (decl != null && ctx.generatesHere(decl) && decl.parts.dropLast(1) == union.parts.dropLast(1)) {
            CarriedBranch.Permitted(decl)
        } else {
            CarriedBranch.Wrapped(JavaGenerator.foreignWrapperName(label))
        }
    }
}
// endregion

/** The package of the schema, dotted, which is the package of its Java types, or empty when it declares none. */
internal val ParsedSchema.kotlinPackage: String
    get() = file.packageName

internal fun packagePath(name: xdl.schema.ast.QualifiedName): String =
    if (name.parts.size > 1) name.parts.dropLast(1).joinToString(".") { it.name } else ""

// region Doc comments
/**
 * The doc comment lines of a generated item: its XDL doc comments [docs], then the note [note] as a paragraph of its
 * own. The note names the schema name of an item whose Java name is escaped or mapped. The result is empty when both
 * are. [references] translates the doc references ([formatDocComment]).
 *
 * Deliberate: the note is in the run of `///` lines of the doc comments, and not in a run of its own. JEP 467 reads
 * only the run right before a declaration, so a second run would hide the first.
 */
internal fun docLines(
    docs: List<DocComment> = emptyList(),
    note: String? = null,
    references: DocReferences? = null,
): List<String> {
    val text = listOfNotNull(docs.joinToString("\n") { it.text }.trim().ifEmpty { null }, note)
        .joinToString("\n\n")
    return if (text.isEmpty()) emptyList() else formatDocComment(text, references)
}

/**
 * The JEP 467 doc comment of the doc text [text], one `///` line for each line of [text]
 * (`docs/specs/xdls-doc-references.md` §10.1). [DocMarkdownEscaper] escapes the text and translates each doc
 * reference that [references] resolves (§10.2), then [neutralizeLexicalHazards] rewrites the result (§10.3).
 *
 * An empty line is a bare `///`, so that the file has no trailing space.
 */
internal fun formatDocComment(text: String, references: DocReferences? = null): List<String> =
    neutralizeLexicalHazards(DocMarkdownEscaper.escape(text) { site -> references?.translationOf(site, text) })
        .lines().map { if (it.isEmpty()) "///" else "/// $it" }

private const val ESCAPED_BACKSLASH = "\\u005c"

/**
 * The doc text [text], rewritten so that the lexical translations of javac cannot reach inside a `///` comment
 * (`docs/specs/xdls-doc-references.md` §10.3). It drops every carriage return (CR), and rewrites each eligible `\u`
 * as `\u005cu`.
 *
 * The CR drop runs first, so that the rewrite also finds a `\u` that a CR kept apart. An example is a `\` and a
 * `u000A` around a CR.
 *
 * Deliberate: the rewrite does not double the backslash into `\\u`; see §10.3.
 */
internal fun neutralizeLexicalHazards(text: String): String {
    val noCarriageReturns = if ('\r' in text) text.replace("\r", "") else text
    if (!noCarriageReturns.contains("\\u")) return noCarriageReturns
    val out = StringBuilder(noCarriageReturns.length)
    var precedingBackslashes = 0
    for ((i, c) in noCarriageReturns.withIndex()) {
        val eligible = c == '\\' && precedingBackslashes % 2 == 0 &&
            i + 1 < noCarriageReturns.length && noCarriageReturns[i + 1] == 'u'
        when {
            eligible -> {
                out.append(ESCAPED_BACKSLASH)
                // `\u005c` ends in `c`, so the next character follows no backslash.
                precedingBackslashes = 0
            }
            c == '\\' -> { out.append(c); precedingBackslashes++ }
            else -> { out.append(c); precedingBackslashes = 0 }
        }
    }
    return out.toString()
}
// endregion

// region Well-known types
// The framework and JDK types that the generated code spells by their simple names.

internal const val FACADE = "Facade"
internal const val ROOT_FACADE = "RootFacade"
internal const val EXTENSION_FACADE = "ExtensionFacade"
internal const val CONFIG_NODE = "ConfigurationNode"

internal const val PROVIDER = "Provider"
internal const val PROVIDER_FACTORY = "ProviderFactory"

internal const val JAVA_LIST = "List"
internal const val JAVA_MAP = "Map"

/**
 * The package of each framework or JDK type that the generated code spells by its simple name.
 *
 * Deliberate: a file claims these names as it claims the name of a schema type ([JavaFileBuilder]). An import that
 * claimed nothing would let a schema type of the same name be imported over it, as in
 * `public interface Facade extends Facade`.
 *
 * TODO: Keep a schema type from taking the place of a `java.lang` type that the generated code names by its simple
 * name. Today a file claims none of `Integer`, `Boolean`, `Double`, `Override` and `IllegalStateException`. A schema
 * type of such a name in the file's package, or one the file imports, takes its place, and javac fails.
 */
private val WELL_KNOWN_TYPES: Map<String, String> = mapOf(
    FACADE to "org.gradle.api.xdl",
    ROOT_FACADE to "org.gradle.api.xdl",
    EXTENSION_FACADE to "org.gradle.api.xdl",
    CONFIG_NODE to "org.gradle.api.xdl",
    PROVIDER to "org.gradle.api.provider",
    PROVIDER_FACTORY to "org.gradle.api.provider",
    JAVA_LIST to "java.util",
    JAVA_MAP to "java.util",
)

/** The qualified names of [WELL_KNOWN_TYPES], imports that a refusal does not tell the author to rename. */
private val WELL_KNOWN_FQNS: Set<String> =
    WELL_KNOWN_TYPES.mapTo(HashSet()) { (simple, pkg) -> "$pkg.$simple" }
// endregion

/**
 * A generated Java file under construction, in the package [pkg], whose type is the declaration [ownType] of the
 * schema. [siblingTypes] holds the escaped names of the types that declarations generate in [pkg], this file's type
 * included ([TypeRendering.Context.typeNamesIn]). It holds a library type of a split package too. [qualified] reads
 * them. The imports are sorted, so that a file is the same bytes at each run.
 *
 * Three functions spell a type name of the schema or the framework:
 *
 * - [typeRef], a schema type;
 * - [wellKnown], a framework or JDK type;
 * - [selfRef], the file's type.
 *
 * [typeRef] and [wellKnown] read one table of claimed simple names ([claims]), whose design is
 * `docs/specs/generated-java-names.md` §6.1. Today none of the three spells the `java.lang` types that the file names
 * by their simple names (the `TODO` of [WELL_KNOWN_TYPES]).
 *
 * The three functions write each qualified name with [qualified], which refuses a name that the file cannot reach.
 */
internal class JavaFileBuilder(
    private val pkg: String,
    val references: DocReferences?,
    ownType: String,
    siblingTypes: Set<String>,
) {
    /** The escaped name of the file's type, which names the file too. */
    val declaredName: String = JavaNames.javaName(ownType)

    private val imports = sortedSetOf<String>()
    private val leadingDocLines = mutableListOf<String>()
    private val bodyLines = mutableListOf<String>()

    /**
     * The package that each simple name stands for in this file, by the first claim. [WELL_KNOWN_TYPES] seed it, and
     * the file's type then replaces a seed of its name. A reference to a type of the file's package claims its name
     * too.
     *
     * Deliberate: a type of another package with that name is then spelled qualified, and not imported. An import of it
     * would shadow the type of the file's package. The file would then bind the other type, or not compile when the
     * name is the file's type.
     */
    private val claims: MutableMap<String, String> =
        HashMap<String, String>(WELL_KNOWN_TYPES).apply { put(declaredName, pkg) }

    // region Captors
    /**
     * The [Captor] of each simple name that a type holds in this file's scope. [typeRef] reads it to spell qualified a
     * reference that a nested type hides ([Captor.nested]). [qualified] reads it to refuse a qualified name whose first
     * segment a type holds. Java reads that segment as the type (JLS 6.5.2 and 6.5.4.1).
     *
     * A type of the file's package is here for [qualified] only, since [claims] already spells qualified a reference
     * that it hides. An imported type is not here, and [build] checks it.
     */
    private val captured = HashMap<String, Captor>()

    init {
        // A type of the file's package is in scope in the file (JLS 6.3), whatever build compiled it. The file's type
        // is added too, for a package that `siblingTypes` holds nothing for.
        for (name in siblingTypes) captured[name] = schemaTypeCaptor(name, qualify(name))
        captured[declaredName] = schemaTypeCaptor(declaredName, qualify(declaredName))
        // The nested `Impl$` holds no name that a schema can spell (`docs/specs/generated-java-names.md` §3.3).
    }

    /**
     * A type that holds a simple name in this file's scope, with what a refusal says of it. When the refused name
     * spells a package of the schema, the author can rename either side. When it spells a framework or JDK package,
     * only the author's type can change.
     */
    private class Captor(
        /** The noun phrase that names it in a refusal ([captureMessage]). */
        val holds: String,
        /** The advice when the refused name spells a package of the schema. */
        val remedy: String,
        /** The advice when the refused name spells a framework or JDK package, which the author cannot rename. */
        val frameworkRemedy: String,
        /**
         * Whether it is a type that this file nests, which shadows each top-level type of its name in the body that
         * declares it (JLS 6.4.1).
         */
        val nested: Boolean,
    )

    /**
     * A captor that the author declared or imported, [name] with the qualified name [fqn], which the author can rename.
     * A refusal of a framework package, such as `org`, then still has advice.
     */
    private fun schemaTypeCaptor(name: String, fqn: String, holds: String = samePackageClause(name)) = Captor(
        holds,
        remedy = "rename the type '$fqn' or the package segment '$name'",
        frameworkRemedy = "rename the type '$fqn'",
        nested = false,
    )

    /** The qualified name of [name] in this file's package, by which a refusal names it. */
    private fun qualify(name: String): String = if (pkg.isEmpty()) name else "$pkg.$name"

    private fun shadows(java: String): Boolean = captured[java]?.nested == true

    /** The noun phrase that names a type of this file's package in a refusal ([captureMessage]). */
    private fun samePackageClause(name: String): String =
        "the type '${qualify(name)}' this schema declares in the same package"

    /**
     * Claims [simpleName] for a wrapper record that this file's type nests, a union's own or one it inherits from a
     * union. [held] names the wrapper in a refusal, and [renameableBranchLabel] is the label its name comes from
     * ([JavaGenerator.Branch.Wrapped.renameableBranchLabel]).
     *
     * A nested type shadows each top-level type of its name in the body that declares it (JLS 6.4.1, and see
     * `JavaNames.GENERATED_NESTED_NAMES` in `:xdl-conventions`). Each later [typeRef] of such a type spells it
     * qualified, or refuses it in the default package, which has no qualified name. A caller claims before the file
     * holds a reference, since a written reference cannot change.
     */
    fun claimWrapper(simpleName: String, held: String, renameableBranchLabel: String?) {
        val renamePackage = "rename the package segment '$simpleName'"
        val remedy = if (renameableBranchLabel == null) renamePackage
        else "$renamePackage, or the type the union's '$renameableBranchLabel' branch names"
        captured[simpleName] = Captor(
            held,
            remedy = remedy,
            // One advice for both, since a wrapper's name ends in `Value` or `Value_`. It is never `org` or `java`, the
            // first segment of a framework or JDK package.
            frameworkRemedy = remedy,
            nested = true,
        )
    }
    // endregion

    // region References
    /**
     * The payload that [render] returns, with whether the component `value` of its record obscures a spelling that
     * [render] wrote ([MintedNames.obscuredBy]). When it does, the caller moves the extraction to a helper of the union
     * ([MintedNames.extractor]).
     *
     * This function is on the builder, since the builder writes each spelling, the first identifier included. It
     * counts the spellings of [typeRef], which writes every reference to a schema type. [wellKnown] writes a framework
     * name, whose first identifier is never `value`. [selfRef] writes the file's type, which no payload of a union
     * references, since a union is not its own branch.
     *
     * Deliberate: it counts the spellings of the component's type too, though the component's type is not obscured.
     * One call renders the type and the extraction, which spell the same types.
     */
    fun <T> valueRecordPayload(render: () -> T): ValuePayload<T> {
        val before = obscurableSpellings
        val payload = render()
        return ValuePayload(payload, obscured = obscurableSpellings != before)
    }

    /**
     * The spelling of the file's type inside its body, such as the return type of its `from` or the `implements` of its
     * `Impl$`. It is the simple name, unless a wrapper inherited from a union shadows it ([claimWrapper]). It is then
     * the qualified name, or a [RenderFailure] in the default package, which has no qualified name.
     *
     * A caller reads it after the supertypes are resolved, which claim the inherited names ([JavaGenerator.unionRefs]).
     */
    val selfRef: String
        get() {
            if (!shadows(declaredName)) return declaredName
            if (pkg.isEmpty()) {
                throw RenderFailure(
                    RenderFailure.NO_LOC,
                    "'$declaredName' is a branch of a union that generates a nested type of the same " +
                        "name, which shadows it throughout its own body, and a type in the default " +
                        "package has no qualified name to reach past it with; move '$declaredName' " +
                        "into a named package, or rename it",
                )
            }
            return qualified(declaredName, pkg, declaredName, RenderFailure.NO_LOC)
        }

    /**
     * The spelling of the schema type of the schema name [simpleName] in the package [typePackage], escaped by
     * [JavaNames.javaName]. Registers the import that the spelling takes, and claims the simple name ([claims]). The
     * spelling is:
     *
     * - the simple name with an import, for another package, when no earlier claim holds the simple name;
     * - the simple name, for the file's package. The claim keeps a type of another package with that name from being
     *   imported over it;
     * - the qualified name ([qualified]), when an earlier claim holds the simple name for another package, the file's
     *   type and the seeds of [WELL_KNOWN_TYPES] included;
     * - the simple name with no claim, for the default package, which no import or qualified name can name.
     *
     * When a nested type of this file shadows the simple name ([claimWrapper]), the spelling is the qualified name. In
     * the default package it is a [RenderFailure] at [loc]. A package Java cannot spell is a [RenderFailure] at [loc]
     * too, since a package is checked and not escaped.
     *
     * TODO: Keep an import from shadowing a type of the default package that has the same simple name (JLS 6.4.1).
     * Today, in a file of the default package, a reference to `lib.Dep` imports it. A reference to the default
     * package's `Dep`, before or after it, then names `lib.Dep`. The facade compiles, and reads the node of `Dep` as a
     * `lib.Dep`.
     */
    fun typeRef(simpleName: String, typePackage: String, loc: Int = RenderFailure.NO_LOC): String =
        noteSpelling(spellTypeRef(simpleName, typePackage, loc))

    /** The spelling of [typeRef], before [noteSpelling] counts it. */
    private fun spellTypeRef(simpleName: String, typePackage: String, loc: Int): String {
        val java = JavaNames.javaName(simpleName)
        if (shadows(java)) {
            if (typePackage.isEmpty()) {
                throw RenderFailure(
                    loc,
                    "type '$simpleName' cannot be referenced from '$declaredName', which generates a " +
                        "nested type of the same name: a nested type shadows every top-level '$java' " +
                        "in the body declaring it, and a type in the default package has no qualified " +
                        "name to reach past it with; move '$simpleName' into a named package, or rename it",
                )
            }
            if (typePackage != pkg) validatePackage(simpleName, typePackage, loc)
            return qualified(simpleName, typePackage, java, loc)
        }
        // The default package has no name to import or to qualify with.
        if (typePackage.isEmpty()) return java
        if (typePackage != pkg) validatePackage(simpleName, typePackage, loc)
        return when (claims[java]) {
            null -> {
                claims[java] = typePackage
                if (typePackage != pkg) imports += "$typePackage.$java"
                java
            }
            typePackage -> java
            else -> qualified(simpleName, typePackage, java, loc)
        }
    }

    /**
     * The number of spellings this file has written that the component `value` of a value record would obscure.
     * [valueRecordPayload] reads only its change across one rendering.
     */
    private var obscurableSpellings = 0

    /** [spelling], unchanged. Counts it in [obscurableSpellings] when the component `value` would obscure it. */
    private fun noteSpelling(spelling: String): String {
        if (MintedNames.obscuredBy(spelling)) obscurableSpellings++
        return spelling
    }

    /**
     * The spelling of the framework or JDK type [simpleName] of [WELL_KNOWN_TYPES]. It is the simple name with an
     * import, or the qualified name in the file whose type has that name. A schema type of that name in another file is
     * spelled qualified by [typeRef].
     *
     * [qualified] checks the qualified name too, since a schema type named `org` or `java` can hold the first segment
     * of a framework or JDK package.
     */
    fun wellKnown(simpleName: String): String {
        val wellKnownPackage = WELL_KNOWN_TYPES[simpleName] ?: error("'$simpleName' is not a well-known type")
        if (claims[simpleName] != wellKnownPackage) {
            return qualified(simpleName, wellKnownPackage, simpleName, RenderFailure.NO_LOC, frameworkPackage = true)
        }
        if (wellKnownPackage != pkg) imports += "$wellKnownPackage.$simpleName"
        return simpleName
    }

    /**
     * Rejects the package [typePackage] of the type [simpleName] with a [RenderFailure] at [loc], when Java cannot
     * spell one of its segments.
     */
    private fun validatePackage(simpleName: String, typePackage: String, loc: Int) {
        for (segment in typePackage.split('.')) {
            if (!JavaNames.isLegalPackageSegment(segment)) {
                throw RenderFailure(
                    loc,
                    "type '$simpleName' is declared in package '$typePackage', whose segment " +
                        "'$segment' is not a valid Java package name; facades cannot reference it",
                )
            }
        }
    }
    // endregion

    // region Qualified names
    /**
     * The qualified name of the type [java], of the schema name [simpleName], in [typePackage], after a check of its
     * first segment. This function writes every qualified name of the file's code.
     *
     * When a type in scope holds the first segment, the name is a [RenderFailure] at [loc] that names that type, the
     * captor (`docs/specs/generated-java-names.md` §6.3). This function checks the captors of [captured], and [build]
     * checks each name written here against the final imports.
     *
     * [frameworkPackage] is true when [typePackage] is a framework or JDK package, which the author cannot rename. The
     * advice of the refusal depends on it ([Captor]).
     *
     * TODO: Refuse a qualified name whose first segment is a `java.lang` type, which is in scope in every file. Today
     * nothing checks it, so a type of `package Math.util` spelled qualified gives Java that javac rejects, since it
     * finds no member `util` in `java.lang.Math`.
     */
    private fun qualified(
        // Unused: the callers pass the schema name, which the doc comment names.
        @Suppress("UnusedParameter") simpleName: String,
        typePackage: String,
        java: String,
        loc: Int,
        frameworkPackage: Boolean = false,
    ): String {
        val first = typePackage.substringBefore('.')
        val captor = captured[first]
        val fqn = "$typePackage.$java"
        if (captor != null) throw RenderFailure(loc, captureMessage(fqn, first, captor, frameworkPackage))
        spelledQualified += QualifiedName(fqn, first, loc, frameworkPackage)
        return fqn
    }

    /** A qualified name that this file wrote, which [checkQualifiedNamesAgainstImports] checks against the imports. */
    private class QualifiedName(
        val fqn: String,
        val firstSegment: String,
        val loc: Int,
        val frameworkPackage: Boolean,
    )

    private val spelledQualified = mutableListOf<QualifiedName>()

    /** The message of the refusal of [fqn], whose first segment [first] names [captor] and not a package. */
    private fun captureMessage(fqn: String, first: String, captor: Captor, frameworkPackage: Boolean): String =
        "'$fqn' cannot be spelled from '$declaredName': its first segment '$first' names ${captor.holds}, " +
            "so Java resolves the whole name through that type rather than through the package " +
            "(JLS 6.5.2), and no other spelling reaches past it; " +
            if (frameworkPackage) captor.frameworkRemedy else captor.remedy

    /**
     * Raises a [RenderFailure] for the first qualified name of [spelledQualified] whose first segment an import holds,
     * when the imports are final ([qualified]). The author cannot rename the import of a framework or JDK type, so its
     * refusal advises renaming the package segment.
     */
    private fun checkQualifiedNamesAgainstImports() {
        if (spelledQualified.isEmpty() || imports.isEmpty()) return
        val bySimpleName = imports.associateBy { it.substringAfterLast('.') }
        for (spelled in spelledQualified) {
            val imported = bySimpleName[spelled.firstSegment] ?: continue
            val holds = "the type '$imported' this file imports"
            val captor = if (imported in WELL_KNOWN_FQNS) {
                Captor(holds, "rename the package segment '${spelled.firstSegment}'", "rename the package segment '${spelled.firstSegment}'", nested = false)
            } else {
                schemaTypeCaptor(spelled.firstSegment, imported, holds)
            }
            throw RenderFailure(
                spelled.loc,
                captureMessage(spelled.fqn, spelled.firstSegment, captor, spelled.frameworkPackage),
            )
        }
    }
    // endregion

    // region Output
    /**
     * This builder, with the doc comment of the file's type, made of its XDL doc comments [docs] and its escape note
     * [note] ([docLines]).
     */
    fun docComment(docs: List<DocComment>, note: String? = null) = apply {
        leadingDocLines += docLines(docs, note, references)
    }

    /** This builder, with the body line [s], at its final indentation and with no line break in it. */
    fun line(s: String) = apply { bodyLines += s }

    fun lines(ls: List<String>) = apply { bodyLines += ls }

    fun build(): String = buildString {
        // The imports are final only when the body is complete. `JavaGenerator.at` still locates a failure here.
        checkQualifiedNamesAgainstImports()
        if (pkg.isNotEmpty()) append("package ").append(pkg).append(";\n\n")
        if (imports.isNotEmpty()) {
            for (imp in imports) append("import ").append(imp).append(";\n")
            append("\n")
        }
        for (l in leadingDocLines) append(l).append("\n")
        for (l in bodyLines) append(l).append("\n")
    }
    // endregion
}
