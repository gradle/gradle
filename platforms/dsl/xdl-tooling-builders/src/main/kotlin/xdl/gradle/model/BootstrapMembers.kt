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

package xdl.gradle.model

// The members of a universe that carry the text of a schema, of the jar of an external component or of the bootstrap.

import xdl.eval.NamedSchema
import xdl.gradle.BootstrapSchemas
import xdl.lsp.manifest.BOOTSTRAP_OWNER
import xdl.lsp.manifest.ROLE_LIBRARY

internal fun libraryMember(schema: NamedSchema, owner: String?): MemberData = MemberData(
    documentName = schema.documentName,
    role = ROLE_LIBRARY,
    readOnly = true,
    owner = owner,
    sourceFile = null,
    sourceText = schema.source,
    owningBuildPath = null,
    owningProjectPath = null,
)

/**
 * The bootstrap schemas of the copy of `:xdl-runtime` that this module runs with, as members. A build-scripts universe
 * has the distribution's from its composition instead ([buildScriptsMembers]); see
 * [org.gradle.api.xdl.internal.UniverseComposition.getBootstrapSchemas].
 */
internal fun bootstrapMembers(): List<MemberData> =
    BootstrapSchemas.all().map { libraryMember(it, BOOTSTRAP_OWNER) }
