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

import xdl.gradleplugin.ParsedSchema
import xdl.schema.ast.ExtensionDecl
import xdl.schema.ast.RecordDecl
import xdl.schema.ast.RootDecl
import xdl.schema.ast.TraitDecl
import xdl.schema.ast.TypeAliasDecl
import xdl.schema.ast.TopLevelDecl

/** The declarations of a set of parsed schemas, by kind, each with the schema that declares it ([DeclEntry]). */
internal class SchemaUniverse private constructor(
    /**
     * The schemas, for a check of a whole file, such as the check of each `package`. A schema that declares a package
     * and nothing else has no [DeclEntry].
     */
    val files: List<ParsedSchema>,
    val roots: List<DeclEntry<RootDecl>>,
    val records: List<DeclEntry<RecordDecl>>,
    val traits: List<DeclEntry<TraitDecl>>,
    val extensions: List<DeclEntry<ExtensionDecl>>,
    val typeAliases: List<DeclEntry<TypeAliasDecl>>,
) {

    companion object {
        fun build(files: List<ParsedSchema>): SchemaUniverse {
            val roots = mutableListOf<DeclEntry<RootDecl>>()
            val records = mutableListOf<DeclEntry<RecordDecl>>()
            val traits = mutableListOf<DeclEntry<TraitDecl>>()
            val extensions = mutableListOf<DeclEntry<ExtensionDecl>>()
            val typeAliases = mutableListOf<DeclEntry<TypeAliasDecl>>()
            for (parsed in files) {
                for (decl in parsed.file.decls) {
                    when (decl) {
                        is RootDecl -> roots += DeclEntry(parsed, decl)
                        is RecordDecl -> records += DeclEntry(parsed, decl)
                        is TraitDecl -> traits += DeclEntry(parsed, decl)
                        is ExtensionDecl -> extensions += DeclEntry(parsed, decl)
                        is TypeAliasDecl -> typeAliases += DeclEntry(parsed, decl)
                    }
                }
            }
            return SchemaUniverse(files, roots, records, traits, extensions, typeAliases)
        }
    }
}

/**
 * A declaration with the schema that declares it. The package of the schema gives the path of the generated file, and
 * its source map locates the errors of the declaration.
 */
internal data class DeclEntry<T : TopLevelDecl>(
    val origin: ParsedSchema,
    val decl: T,
)
