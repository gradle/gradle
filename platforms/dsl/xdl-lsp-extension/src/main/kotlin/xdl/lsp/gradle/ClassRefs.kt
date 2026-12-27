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

package xdl.lsp.gradle

import com.google.gson.JsonObject
import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.CompletionItemKind
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.jsonrpc.messages.Either
import xdl.eval.ExtensibleScope
import xdl.eval.PrimitiveKind
import xdl.eval.QName
import xdl.eval.ResolvedPrimitive
import xdl.eval.ResolvedProperty
import xdl.eval.SchemaRegistry
import xdl.eval.declaredProperties
import xdl.lsp.SchemaDecls
import xdl.lsp.SchemaIndex
import xdl.lsp.extension.ValueCompletion
import xdl.schema.ast.ListType
import xdl.schema.ast.SchemaFile
import xdl.schema.ast.TypeAliasDecl
import xdl.schema.ast.TypeExpr
import xdl.schema.ast.TypeRef

/**
 * The class that a slot of [ClassRefs] takes: a class that extends [supertype], or any class when [supertype] is null.
 * The slot takes a nested class unless [nestedAllowed] is false. [ClassRefs.of] gives it for a property, and
 * [ClassRefs.marker] writes it into the `data` of the completion marker.
 */
data class ClassRef(val supertype: String? = null, val nestedAllowed: Boolean = true)

/**
 * The symbol slots of a configuration that name a JVM class, and the class that each takes
 * (`docs/specs/intellij-lsp4ij-plugin.md` §4.9). The declared type of such a slot resolves to the Gradle bootstrap's
 * `ClassRef`, or to a list of it. [of] gives the class that a property takes, and [marker] the completion item that
 * marks a slot for a client. [of] reads the slot and its class from the declared type of the property and its aliases.
 *
 * Deliberate: the class that each kind takes is in this module, and not in `:xdl-lsp` or in a client
 * (`docs/specs/intellij-lsp4ij-plugin.md` §4.9).
 */
object ClassRefs {

    private const val BOOTSTRAP_PACKAGE = "xdl.gradle.bootstrap"

    /** The qualified name of the bootstrap's `ClassRef`. */
    val CLASS_REF = bootstrapName("ClassRef")

    /**
     * The bootstrap's aliases of [CLASS_REF] that name a class of a known kind, with the class that each takes. The XDL
     * doc comments of the bootstrap state both classes, and why only one kind takes a nested class
     * (`settings-bootstrap.xdls` in `:xdl-runtime`).
     */
    private val KINDS = mapOf(
        bootstrapName("PluginClassRef") to ClassRef("org.gradle.api.Plugin", nestedAllowed = false),
        bootstrapName("ReactionClassRef") to ClassRef("org.gradle.api.xdl.Reaction"),
    )

    /**
     * The bound on the chain of aliases that [classRefOf] follows. The registry rejects a cycle of aliases, and the
     * reason for the bound is not recorded.
     */
    private const val MAX_ALIAS_DEPTH = 8

    /**
     * The class that [property] of [owner] takes; null when it names no class. When [owner] is null, it reads the owner
     * from [registry] ([ownerOf]), for a caller such as [marker] that has only the property.
     */
    fun of(owner: ExtensibleScope?, property: ResolvedProperty, registry: SchemaRegistry, index: SchemaIndex): ClassRef? {
        val scope = owner ?: ownerOf(property, registry) ?: return null
        val declaring = SchemaDecls.docOwnerOf(property.name, scope, index) ?: return null
        val decl = SchemaDecls.propertyDeclFor(property.name, index.findScope(scope)?.decl, scope, index) ?: return null
        return classRefOf(decl.type, declaring.file, index, takenByFirstKind = null, depth = 0)
    }

    /**
     * The class that [type], written in [file], takes when it is `ClassRef` or a list of it, directly or through
     * transparent aliases. It is null when [type] is neither, apart from the case of the TODO below. [takenByFirstKind]
     * is null while the chain has passed none of [KINDS].
     *
     * TODO: Mark no list of lists of `ClassRef` as a class slot, whatever aliases stand between the two lists
     * (`docs/specs/intellij-lsp4ij-plugin.md` §4.9). Today the test in the body refuses a list whose element is an
     * alias of a list. It does not refuse the list when its element reaches a list through a further alias, as `[M]`
     * with `type M = L` and `type L = [ClassRef]`.
     */
    @Suppress("ReturnCount") // Each return decides the slot at one step of the chain of aliases.
    private fun classRefOf(type: TypeExpr, file: SchemaFile, index: SchemaIndex, takenByFirstKind: ClassRef?, depth: Int): ClassRef? {
        if (depth > MAX_ALIAS_DEPTH) return null
        val ref = when (type) {
            is TypeRef -> type
            is ListType -> type.element as? TypeRef ?: return null
            else -> return null
        }
        val target = index.resolveFromFile(ref.name.parts.map { it.name }, file, useGlobalFallback = false) ?: return null
        val taken = takenByFirstKind ?: KINDS[target.qname]
        if (target.qname == CLASS_REF) return taken ?: ClassRef()
        val alias = target.decl as? TypeAliasDecl ?: return null
        // See the TODO of `classRefOf` for a list of lists that this test misses.
        if (type is ListType && alias.type is ListType) return null
        return classRefOf(alias.type, target.file, index, taken, depth + 1)
    }

    /**
     * The first scope whose [ExtensibleScope.declaredProperties] hold [property] itself: the scope that declares it, or
     * a carrier of the trait that declares it. The registry puts the [ResolvedProperty] instances of a trait in each
     * carrier, not copies (`mergeOwnAndTraitProperties` in `RegistryBuilder.kt` of `:xdl-eval`). Any carrier gives [of]
     * the same answer, since [of] reads the property of a trait in the trait.
     */
    private fun ownerOf(property: ResolvedProperty, registry: SchemaRegistry): ExtensibleScope? {
        val scopes: Sequence<ExtensibleScope> = registry.allRoots().asSequence() + registry.allExtensions() + registry.allRecords()
        return scopes.firstOrNull { scope -> scope.declaredProperties.any { it === property } }
    }

    private fun bootstrapName(simpleName: String): QName = QName(BOOTSTRAP_PACKAGE.split('.') + simpleName)

    // region Completion marker

    /**
     * The `initializationOptions` entry by which a client asks for [marker] (`docs/specs/intellij-lsp4ij-plugin.md`
     * §4.9).
     */
    const val OPTION = "classRefCompletion"

    /** The key of [marker]'s `data`. A client reads a completion item whose `data` has this key as the marker. */
    const val MARKER_KEY = "xdl.classRef"

    /**
     * The completion item that marks [position] as a class slot; null when the position is not a class slot. Its `data`
     * holds the [ClassRef] of the slot as `{"xdl.classRef": {"supertype": …, "nested": false}}`, with each field only
     * when it differs from its default. When the cursor is in a symbol literal, its text edit gives the range that a
     * class item replaces. A client that asks for the marker shows the classes of the slot in its place.
     */
    fun marker(position: ValueCompletion): CompletionItem? {
        val type = position.type as? ResolvedPrimitive ?: return null
        if (type.kind != PrimitiveKind.Symbol) return null
        val ref = of(null, position.property, position.registry, position.index) ?: return null
        return CompletionItem("JVM class").apply {
            kind = CompletionItemKind.Class
            data = JsonObject().apply {
                add(MARKER_KEY, JsonObject().apply {
                    ref.supertype?.let { addProperty("supertype", it) }
                    if (!ref.nestedAllowed) addProperty("nested", false)
                })
            }
            position.symbolRange?.let { textEdit = Either.forLeft(TextEdit(it, "")) }
        }
    }

    // endregion
}
