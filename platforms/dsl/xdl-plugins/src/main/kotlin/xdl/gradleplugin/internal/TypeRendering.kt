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
import xdl.eval.QName
import xdl.gradleplugin.ParsedSchema
import xdl.schema.ast.ListType
import xdl.schema.ast.MapType
import xdl.schema.ast.PrimitiveKind
import xdl.schema.ast.PrimitiveType
import xdl.schema.ast.QualifiedName
import xdl.schema.ast.RecordDecl
import xdl.schema.ast.RefinedType
import xdl.schema.ast.SchemaFile
import xdl.schema.ast.TraitDecl
import xdl.schema.ast.TypeAliasDecl
import xdl.schema.ast.TypeExpr
import xdl.schema.ast.TypeRef
import xdl.schema.ast.UnionType
import xdl.schema.ast.importParts
import xdl.schema.ast.packageParts
import java.util.IdentityHashMap

/**
 * The lowering of a schema type into the Java of a facade property: its accessor's type, and the expression reading its
 * value from a node. [JavaGenerator] lowers through it the properties of each facade, the payload of a union's wrapper
 * record and the component of a value record. A reference to a schema type resolves through [Context], in the scope of
 * the document in which it is written ([Scope]), and [JavaFileBuilder.typeRef] spells it.
 *
 * A reference to a union alias or a refinement alias names the type that the alias generates ([generatedAlias]). A
 * reference to a transparent alias ([isTransparent]) lowers to what the alias names.
 */
internal object TypeRendering {

    // region Per-property entry point
    /**
     * What one property gives a facade: its accessor's return type, as the file being written spells it, and the
     * initializer of the implementation's field. The type carries no set of imports beside it, since
     * [JavaFileBuilder.typeRef] and [JavaFileBuilder.wellKnown] have registered each import that it requires, or
     * spelled the name qualified. Today [boxed] spells a `java.lang` type bare, with no claim (the `TODO` at [boxed]).
     */
    data class PropertyRendering(val accessor: String, val init: FieldInit)

    /**
     * The accessor type and the field initializer of the property [xdlName] of type [type], as the file of [builder]
     * spells them. [type] resolves in [scope], and [builder] reports a refusal of one of its names at [loc]. Both
     * halves read each reference in [type] through [classify], so that they agree on what it lowers to.
     *
     * The accessor of a required property of an XDL record type returns the record's facade, the shape a reaction
     * walks and matches on. Every other accessor returns a `Provider` of its value, an optional record's included
     * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.3b).
     */
    fun property(
        xdlName: String,
        type: TypeExpr,
        optional: Boolean,
        scope: Scope,
        builder: JavaFileBuilder,
        loc: Int = -1,
    ): PropertyRendering {
        val site = Site(scope, builder, loc)
        val c = (type as? TypeRef)?.let { classify(it, site) }
        val inner = if (c != null) classified(c, site) else element(type, site)
        // A node is keyed by the names of the schema, which the escape of `JavaNames.javaName` does not change.
        val keyLiteral = "\"$xdlName\""
        val node = MintedNames.NODE
        val direct = c is Classified.Generated && c.direct && !optional
        return PropertyRendering(
            accessor = if (direct) inner else provider(inner, builder),
            init = when {
                direct -> FieldInit.Direct(
                    "${c.ref}.from(${fromArgs(c.oneArgFrom, "$node.field($keyLiteral)")})",
                )
                // `Optional.map` takes the extractor of a container element, so that an optional property and an
                // element read their values the same way.
                optional -> FieldInit.Provided(
                    inner,
                    "$node.findField($keyLiteral).map(${extractor(type, 0, site)}).orElse(null)",
                )
                else -> FieldInit.Provided(inner, convert(type, "$node.field($keyLiteral)", 0, site))
            },
        )
    }

    /**
     * How the constructor of a facade's implementation sets the field of a property, from [MintedNames.NODE] with
     * [MintedNames.PROVIDERS] in scope.
     */
    sealed interface FieldInit {
        /**
         * A value that the constructor reads into a local, `<innerType> local = <extract>;`, and then wraps in
         * `providers$.provider(() -> local)`; see `implLines` in `JavaGenerator.kt`. [innerType] is the type argument
         * of the accessor's `Provider`.
         */
        data class Provided(val innerType: String, val extract: String) : FieldInit
        /** The facade of a required record property, which the constructor stores as it is: `this.x$ = <expr>;`. */
        data class Direct(val expr: String) : FieldInit
    }
    // endregion

    // region Type lowering
    /** The Java type of [type] with no `Provider` around it, as a type argument or as a direct accessor's type. */
    private fun element(type: TypeExpr, site: Site): String = when (type) {
        is PrimitiveType -> boxed(type.kind)
        is ListType -> listType(element(type.element, site), site.builder)
        is MapType -> mapType(element(type.key, site), element(type.value, site), site.builder)
        // Not reached, since only the right-hand side of an alias is a union or a refinement (`TypeExpr` in
        // `:xdl-schema`).
        is UnionType, is RefinedType -> error("union/refinement types are alias-only")
        is TypeRef -> classified(classify(type, site), site)
    }

    /** The [element] of a reference that [classify] has classified. */
    private fun classified(c: Classified, site: Site): String = when (c) {
        is Classified.Scalar -> boxed(c.kind)
        is Classified.Generated -> c.ref
        is Classified.ListOf -> listType(element(c.element, site.inScope(c.scope)), site.builder)
        is Classified.MapOf -> site.inScope(c.scope).let { inner ->
            mapType(element(c.key, inner), element(c.value, inner), site.builder)
        }
    }

    private fun listType(element: String, builder: JavaFileBuilder): String =
        "${builder.wellKnown(JAVA_LIST)}<$element>"

    private fun mapType(key: String, value: String, builder: JavaFileBuilder): String =
        "${builder.wellKnown(JAVA_MAP)}<$key, $value>"

    private fun provider(inner: String, builder: JavaFileBuilder): String =
        "${builder.wellKnown(PROVIDER)}<$inner>"

    /** The boxed Java type of [kind], for a type argument. */
    private fun boxed(kind: PrimitiveKind): String = when (kind) {
        // TODO: Spell `Boolean`, `Integer` and `Double` so that a schema type of the same name cannot capture them.
        // Today this function spells them bare, and `JavaFileBuilder` claims none of them. A schema type of that name
        // in the file's package, or an imported one that the file references, captures the name. javac then fails
        // inside the generated sources, with no located refusal.
        PrimitiveKind.Bool -> "Boolean"
        PrimitiveKind.Int -> "Integer"
        PrimitiveKind.Float -> "Double"
        // No schema type takes the name `String`, a reserved name of the schema language (`README.md`,
        // "Names And Keywords").
        PrimitiveKind.String -> "String"
        PrimitiveKind.Symbol -> "String"
    }

    private fun unboxed(kind: PrimitiveKind): String = when (kind) {
        PrimitiveKind.Bool -> "boolean"
        PrimitiveKind.Int -> "int"
        PrimitiveKind.Float -> "double"
        PrimitiveKind.String, PrimitiveKind.Symbol -> "String"
    }

    /** What a [TypeRef] lowers to, at the end of its chain of transparent aliases. */
    private sealed interface Classified {
        data class Scalar(val kind: PrimitiveKind) : Classified

        /**
         * A generated type, as [ref] spells it in the file being written. [direct] is true for a record, and for a
         * name that [Context] carries no declaration of, which [classify] lowers as a record. [oneArgFrom] is the
         * negation of [needsProviders] for the type, and says nothing of the accessor's shape.
         */
        data class Generated(val ref: String, val direct: Boolean, val oneArgFrom: Boolean) : Classified

        /**
         * A list reached through a transparent alias, whose [element] resolves in [scope], the scope of the alias's
         * document. With `type Names = [Payload]`, `Payload` is the alias document's, whatever the referencing
         * document names `Payload`.
         */
        data class ListOf(val element: TypeExpr, val scope: FileScope) : Classified
        /** A map reached through a transparent alias, whose [key] and [value] resolve in [scope]; see [ListOf]. */
        data class MapOf(val key: TypeExpr, val value: TypeExpr, val scope: FileScope) : Classified
    }

    /** What [ref] lowers to, through its chain of transparent aliases ([classifyAlias]). */
    private fun classify(ref: TypeRef, site: Site): Classified {
        val simple = ref.name.parts.last().name
        return when (val entry = site.scope.entry(ref.name)) {
            // A name with no declaration in `Context` is not an error here, since the registry has accepted the
            // reference.
            null -> recordRef(
                if (ref.name.parts.size == 1) JavaNames.javaName(simple)
                else site.typeRef(simple, packagePath(ref.name)),
            )
            is AliasEntry -> classifyAlias(entry, site)
            else -> recordRef(site.typeRef(simple, entry.kotlinPackage))
        }
    }

    private fun recordRef(ref: String) = Classified.Generated(ref, direct = true, oneArgFrom = false)

    /**
     * What a reference to [alias] lowers to: the type that [alias] generates ([generatedAlias]), or else what the
     * transparent [alias] names. What it names resolves in the scope of the alias's document, where its right-hand
     * side is written. [site] still writes the reference into its file, with any import that it requires.
     */
    private fun classifyAlias(alias: AliasEntry, site: Site): Classified {
        generatedAlias(alias, site.scope)?.let {
            return Classified.Generated(
                site.typeRef(it.simpleName, it.kotlinPackage),
                direct = false,
                oneArgFrom = it.oneArgFrom,
            )
        }
        return when (val t = alias.decl.type) {
            is PrimitiveType -> Classified.Scalar(t.kind)
            is ListType -> Classified.ListOf(t.element, alias.scope)
            is MapType -> Classified.MapOf(t.key, t.value, alias.scope)
            is TypeRef -> classify(t, site.inScope(alias.scope))
            is UnionType, is RefinedType -> error("a union/refinement alias names a generated type")
        }
    }
    // endregion

    // region From arity
    /**
     * Whether [type], written in [scope], is an XDL record, or a container or a union that holds one. Reading a value
     * of such a type calls the `from` of a record, which takes the `ProviderFactory`. The `from` of a generated type
     * takes the factory when this is true, and only then (`org.gradle.api.xdl.Facade` in `:xdl-api`). Where the
     * arity of a `from` depends on the type, the generator reads it here.
     */
    fun needsProviders(type: TypeExpr, scope: Scope): Boolean = when (type) {
        is PrimitiveType, is RefinedType -> false
        is ListType -> needsProviders(type.element, scope)
        // Deliberate: the key type does not count. A map key is a primitive or a refinement of one
        // (`docs/specs/map-key-types.md` §1), which reaches no record.
        //
        // TODO: Count the key type too, when a map key can hold a record (`docs/specs/map-key-types.md` §6). Today
        // only the value type counts. A union whose branches reach a record only through a map key would get a
        // one-argument `from`, whose key mapper names `providers$`.
        is MapType -> needsProviders(type.value, scope)
        // A union's `from` calls the `from` of each branch.
        is UnionType -> type.branches.any { needsProviders(it.type, scope) }
        is TypeRef -> when (val entry = scope.entry(type.name)) {
            is AliasEntry -> needsProviders(entry.decl.type, scope.at(entry.scope))
            else -> true
        }
    }

    /**
     * The parameters of a `from`, only the node when [oneArg] is true ([needsProviders]), with their types as the file
     * of [builder] spells them.
     */
    fun fromParams(oneArg: Boolean, builder: JavaFileBuilder): String {
        val node = "${builder.wellKnown(CONFIG_NODE)} ${MintedNames.NODE}"
        return if (oneArg) node else "$node, ${builder.wellKnown(PROVIDER_FACTORY)} ${MintedNames.PROVIDERS}"
    }

    /** The arguments of a call of the `from` of [fromParams], with [node] as the node. */
    fun fromArgs(oneArg: Boolean, node: String = MintedNames.NODE): String =
        if (oneArg) node else "$node, ${MintedNames.PROVIDERS}"
    // endregion

    // region Aliases
    /**
     * The type that a union alias or a refinement alias generates, by simple name and Java package, with the arity of
     * its `from` ([needsProviders]).
     */
    data class GeneratedAlias(val simpleName: String, val kotlinPackage: String, val oneArgFrom: Boolean)

    /**
     * Whether [alias] is transparent. A transparent alias generates no Java type, and a reference to it lowers to what
     * it names.
     */
    fun isTransparent(alias: TypeAliasDecl): Boolean = alias.type !is UnionType && alias.type !is RefinedType

    /**
     * The type that [alias] generates, or null when [alias] is transparent. It reads the arity of the type's `from` in
     * the scope of the alias's document, where the alias's branches or base are written. [classifyAlias] and the
     * classification of a union's branches in [JavaGenerator] both read it, so that the two agree on the type and on
     * its arity.
     */
    fun generatedAlias(alias: AliasEntry, scope: Scope): GeneratedAlias? =
        if (isTransparent(alias.decl)) {
            null
        } else {
            GeneratedAlias(
                alias.decl.name.name,
                alias.kotlinPackage,
                oneArgFrom = !needsProviders(alias.decl.type, scope.at(alias.scope)),
            )
        }

    /**
     * The primitive kind that the refinement base [type] resolves to, through transparent aliases. Each alias is read
     * in the scope of the document it is written in. [JavaGenerator] reads it to choose an enum for a `Symbol` set and
     * to choose a record's component type, so that the two agree. The `error` arms are not reached, since the registry
     * has checked that a refinement grounds to a primitive (`docs/specs/schema-registry.md` §2).
     */
    fun baseKindOf(type: TypeExpr, scope: Scope): PrimitiveKind = when (type) {
        is PrimitiveType -> type.kind
        is RefinedType -> baseKindOf(type.base, scope)
        is TypeRef -> {
            val alias = scope.entry(type.name) as? AliasEntry
                ?: error("refinement base must resolve to a primitive")
            baseKindOf(alias.decl.type, scope.at(alias.scope))
        }
        else -> error("refinement base must resolve to a primitive")
    }
    // endregion

    // region Values read from a node
    /** A value read from a node: its Java type, as the file being written spells it, and the expression reading it. */
    data class LeafValue(val type: String, val extract: String)

    /**
     * The component and reader of a value record whose node is a primitive of [kind]: a refinement record, or a union's
     * primitive wrapper. The component of a `Bool`, an `Int` or a `Float` has a primitive type, since it is not a type
     * argument.
     */
    fun primitiveLeaf(kind: PrimitiveKind): LeafValue =
        LeafValue(unboxed(kind), "${MintedNames.NODE}.${asAccessor(kind)}()")

    /**
     * The payload of a union's wrapper record for a list or a map branch, or for a branch the union cannot permit. It
     * reads the wrapper's node, and not a field of it (`node$.asList(…)`). [type] resolves in [scope], and [builder]
     * reports a refusal of one of its names at [loc].
     *
     * Deliberate: [element] and [convert] lower [type], as for a property, and not a lowering of its own, which would
     * have to stay in step with them.
     */
    fun leafValue(type: TypeExpr, scope: Scope, builder: JavaFileBuilder, loc: Int = -1): LeafValue {
        val site = Site(scope, builder, loc)
        return LeafValue(element(type, site), convert(type, MintedNames.NODE, 0, site))
    }

    /**
     * The expression that reads a value of [type] from the node expression [nodeExpr]. [depth] counts the element
     * lambdas around it, and a lambda nested in another takes the parameter of its depth ([MintedNames.lambda]).
     */
    private fun convert(type: TypeExpr, nodeExpr: String, depth: Int, site: Site): String = when (type) {
        is PrimitiveType -> "$nodeExpr.${asAccessor(type.kind)}()"
        is ListType -> "$nodeExpr.asList(${extractor(type.element, depth, site)})"
        is MapType -> "$nodeExpr.asMap(${extractor(type.key, depth, site)}, ${extractor(type.value, depth, site)})"
        is UnionType, is RefinedType -> error("union/refinement types are alias-only")
        is TypeRef -> when (val c = classify(type, site)) {
            is Classified.Scalar -> "$nodeExpr.${asAccessor(c.kind)}()"
            is Classified.Generated -> "${c.ref}.from(${fromArgs(c.oneArgFrom, nodeExpr)})"
            is Classified.ListOf -> "$nodeExpr.asList(${extractor(c.element, depth, site.inScope(c.scope))})"
            is Classified.MapOf -> site.inScope(c.scope).let { inner ->
                "$nodeExpr.asMap(${extractor(c.key, depth, inner)}, ${extractor(c.value, depth, inner)})"
            }
        }
    }

    /**
     * The `NodeMapper` that reads a list element, a map key or a map value of [type], or the value of an optional
     * property ([property]). It is a method reference where one exists, else a lambda whose parameter is that of
     * [depth] ([MintedNames.lambda]).
     */
    private fun extractor(type: TypeExpr, depth: Int, site: Site): String {
        val v = MintedNames.lambda(depth)
        return when (type) {
            is PrimitiveType -> "${site.builder.wellKnown(CONFIG_NODE)}::${asAccessor(type.kind)}"
            is ListType, is MapType -> "$v -> ${convert(type, v, depth + 1, site)}"
            is UnionType, is RefinedType -> error("union/refinement types are alias-only")
            is TypeRef -> when (val c = classify(type, site)) {
                is Classified.Scalar -> "${site.builder.wellKnown(CONFIG_NODE)}::${asAccessor(c.kind)}"
                is Classified.Generated ->
                    if (c.oneArgFrom) "${c.ref}::from" else "$v -> ${c.ref}.from(${fromArgs(false, v)})"
                is Classified.ListOf, is Classified.MapOf -> "$v -> ${convert(type, v, depth + 1, site)}"
            }
        }
    }

    private fun asAccessor(kind: PrimitiveKind): String = when (kind) {
        PrimitiveKind.Bool -> "asBool"
        PrimitiveKind.Int -> "asInt"
        PrimitiveKind.Float -> "asFloat"
        PrimitiveKind.String, PrimitiveKind.Symbol -> "asString"
    }
    // endregion

    // region Resolution index
    /**
     * The declarations of a run's lookup universe, the source set and the library schemas, through which a schema
     * reference resolves without the registry ([resolve]). Its key is the qualified name, since a simple name is not
     * an identity. Two packages may both declare `Component`, and which one a reference names depends on the document
     * in which it is written. [forUniverse] builds one for each run.
     */
    class Context internal constructor(
        /** The declarations that a reference can lower to or chase through: the records, the traits and the aliases. */
        val entries: Map<QName, Entry>,
        /**
         * The qualified names that a reference can resolve to: the keys of [entries], and the roots and the extensions.
         * No property has the type of a root or an extension. Their names still hide an imported declaration of the
         * same name (`docs/specs/schema-registry.md` §4.1).
         */
        private val declared: Set<QName>,
        /** The [FileScope] of each document of the universe, by identity; see [forUniverse]. */
        private val scopes: Map<ParsedSchema, FileScope>,
        /**
         * The declarations that this run writes a Java file for, those of the source set. A declaration of a library
         * schema resolves through [entries] like any other, but another build compiled its Java type. This run cannot
         * then declare it a subtype of one of its own types.
         */
        private val generatedHere: Set<QName>,
        /** The escaped simple names of the top-level Java types of each Java package; see [typeNamesIn]. */
        private val typeNamesByPackage: Map<String, Set<String>>,
    ) {
        fun generatesHere(qname: QName): Boolean = qname in generatedHere

        /**
         * The escaped simple names of the declarations in the Java package [pkg] with a Java type of their own, unlike
         * a transparent alias ([isTransparent]). A library's type of [pkg] counts, since it is in scope in a file of
         * [pkg] whichever build compiled it (JLS 6.3). With the set, [JavaFileBuilder] finds a qualified name whose
         * first segment a type of the package captures.
         */
        fun typeNamesIn(pkg: String): Set<String> = typeNamesByPackage[pkg].orEmpty()

        /**
         * The declaration whose Java type a reference to [qname] names: [qname] itself, unless it is a transparent
         * alias ([isTransparent]), whose chain is followed. Null when the chain ends at a primitive or a container, or
         * at a name that [entries] does not carry. The chase ends, since a cycle of aliases is an error of the registry
         * (`docs/specs/schema-registry.md` §2), which codegen builds before it writes a file.
         */
        fun generatingDecl(qname: QName): QName? {
            var current = qname
            while (true) {
                val entry = entries[current] ?: return null
                if (entry !is AliasEntry) return current
                if (!isTransparent(entry.decl)) return current
                val next = entry.decl.type as? TypeRef ?: return null
                current = resolve(next.name, entry.scope) ?: return null
            }
        }

        /**
         * The qualified name that [name], written in [file], resolves to, or null when it resolves to none of
         * [declared]. It applies the rule of `docs/specs/schema-registry.md` §4.1, with one difference. At a type
         * position the registry reads a bare `default` as the builtin quotation type, and this function looks it up as
         * any other name. The first import that matches is the only one, since the registry has rejected an ambiguous
         * reference before codegen runs.
         */
        fun resolve(name: QualifiedName, file: FileScope): QName? {
            val parts = name.parts
            if (parts.size > 1) return QName(parts.map { it.name }).takeIf { it in declared }
            val simple = parts[0].name
            val own = QName(file.packageParts + simple)
            if (own in declared) return own
            for (imported in file.imports) {
                val candidate = QName(imported + simple)
                if (candidate in declared) return candidate
            }
            return null
        }

        /** The [Scope] of [origin]'s document, in which a name written there resolves. */
        fun scopeOf(origin: ParsedSchema): Scope = Scope(this, scopes[origin] ?: FileScope.of(origin.file))

        companion object {
            /**
             * The index of [universe], the schemas that a reference can resolve to, with the declarations of
             * [sourceSet], the schemas this run generates from, as [Context.generatedHere].
             */
            fun forUniverse(universe: SchemaUniverse, sourceSet: SchemaUniverse): Context {
                // Deliberate: an `IdentityHashMap`, since `ParsedSchema` is a data class, whose hash would hash its AST
                // and its source text.
                val scopes = IdentityHashMap<ParsedSchema, FileScope>()
                for (file in universe.files) scopes[file] = FileScope.of(file.file)
                fun scopeOf(origin: ParsedSchema) = scopes[origin] ?: FileScope.of(origin.file)
                fun qnameOf(entry: DeclEntry<*>) = QName(entry.origin.file.packageParts + entry.decl.name.name)
                fun javaTypeDeclarations(schemas: SchemaUniverse): List<DeclEntry<*>> =
                    schemas.records + schemas.traits + schemas.roots + schemas.extensions +
                        schemas.typeAliases.filterNot { isTransparent(it.decl) }

                val entries = HashMap<QName, Entry>()
                for (entry in universe.typeAliases) {
                    entries[qnameOf(entry)] = AliasEntry(entry.decl, entry.origin.kotlinPackage, scopeOf(entry.origin))
                }
                for (entry in universe.records) {
                    entries[qnameOf(entry)] = RecordEntry(entry.decl, entry.origin.kotlinPackage, scopeOf(entry.origin))
                }
                for (entry in universe.traits) {
                    entries[qnameOf(entry)] = TraitEntry(entry.decl, entry.origin.kotlinPackage, scopeOf(entry.origin))
                }
                val declared = HashSet(entries.keys)
                for (entry in universe.roots) declared += qnameOf(entry)
                for (entry in universe.extensions) declared += qnameOf(entry)
                val generatedHere = javaTypeDeclarations(sourceSet).mapTo(HashSet()) { qnameOf(it) }
                val typeNames = HashMap<String, MutableSet<String>>()
                for (entry in javaTypeDeclarations(universe)) {
                    val inPackage = typeNames.getOrPut(entry.origin.kotlinPackage) { HashSet() }
                    inPackage += JavaNames.javaName(entry.decl.name.name)
                }
                return Context(entries, declared, scopes, generatedHere, typeNames)
            }
        }
    }

    /**
     * A declaration of [Context]: the Java package of its type, and the scope of the document in which it is written.
     * Its type expressions resolve in that scope, such as an alias's right-hand side or a trait's property types.
     */
    internal sealed interface Entry {
        val kotlinPackage: String
        val scope: FileScope
    }

    internal data class AliasEntry(
        val decl: TypeAliasDecl,
        override val kotlinPackage: String,
        override val scope: FileScope,
    ) : Entry

    internal data class RecordEntry(
        val decl: RecordDecl,
        override val kotlinPackage: String,
        override val scope: FileScope,
    ) : Entry

    internal data class TraitEntry(
        val decl: TraitDecl,
        override val kotlinPackage: String,
        override val scope: FileScope,
    ) : Entry
    // endregion
}

/**
 * The scope of a schema document in which a name resolves ([TypeRendering.Context.resolve]): its package, and its
 * imports in declaration order. [TypeRendering.Context.forUniverse] derives it once per document, so that a rendering
 * does not walk the document's AST for it again.
 */
internal data class FileScope(val packageParts: List<String>, val imports: List<List<String>>) {
    companion object {
        fun of(file: SchemaFile): FileScope = FileScope(file.packageParts, file.importParts)
    }
}

/**
 * The resolution of a name from one document: the index of the universe, and the document's [FileScope]. A name
 * resolves in the scope of the document in which it is written. A rendering passes the [Scope] of the declaration it
 * writes. It switches the scope ([at]) where resolution enters another document, such as a transparent alias's
 * right-hand side or a refinement's base.
 */
internal class Scope(val ctx: TypeRendering.Context, val file: FileScope) {
    fun resolve(name: QualifiedName): QName? = ctx.resolve(name, file)

    /** The declaration that [name] resolves to, or null when [TypeRendering.Context.entries] carries none. */
    fun entry(name: QualifiedName): TypeRendering.Entry? = resolve(name)?.let { ctx.entries[it] }

    fun trait(name: QualifiedName): TypeRendering.TraitEntry? = entry(name) as? TypeRendering.TraitEntry

    /** The same universe, read from [other]'s document. */
    fun at(other: FileScope): Scope = Scope(ctx, other)

    /** The [Site] of a reference written in this document into the file of [builder], reported at [loc]. */
    fun site(builder: JavaFileBuilder, loc: Int): Site = Site(this, builder, loc)
}

/**
 * The site of one type reference: the [scope] it resolves in, the file it is written into ([builder]), and the position
 * of a refusal, [loc]. [loc] is the offset of the property, the `with` clause or the union branch that makes the
 * reference, or `-1` where there is no position to report. Each reference has a [Site] of its own, so that a refusal
 * raised deep in resolution names the reference that caused it.
 */
internal class Site(val scope: Scope, val builder: JavaFileBuilder, val loc: Int) {
    /** [JavaFileBuilder.typeRef] for this site, which reports a refusal at [loc]. */
    fun typeRef(simpleName: String, typePackage: String): String = builder.typeRef(simpleName, typePackage, loc)

    /**
     * The same site, resolving in [other]'s document. A transparent alias moves resolution into the document in
     * which it is written, while [builder] still writes the reference into its file.
     */
    fun inScope(other: FileScope): Site = Site(scope.at(other), builder, loc)
}
