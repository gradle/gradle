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

package xdl.gradle

import xdl.eval.NamedSchema

/**
 * The bootstrap schema, a resource of this module: the schema of `settings.gradle.xdl` and of a plugin descriptor. The
 * registry of a build holds it beside the schemas of its plugins
 * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §4).
 *
 * Deliberate: the resource is outside [xdl.classpath.PACKED_ROOT], where [xdl.classpath.ClasspathSchemaLoader] reads
 * the packed schemas of a jar. A jar of this module on a plugin classpath would otherwise put the bootstrap in a
 * registry twice, through the loader and through [all].
 */
object BootstrapSchemas {

    /** The package of the bootstrap declarations, as the `package` line of the schema spells it. */
    const val PACKAGE = "xdl.gradle.bootstrap"

    private const val RESOURCE = "xdl-bootstrap/settings-bootstrap.xdls"
    private const val DOCUMENT_NAME = "settings-bootstrap.xdls"

    /** The bootstrap schemas, under the document name `settings-bootstrap.xdls`, which their diagnostics carry. */
    fun all(): List<NamedSchema> = listOf(NamedSchema(DOCUMENT_NAME, read(RESOURCE)))

    private fun read(resource: String): String {
        val stream = javaClass.classLoader.getResourceAsStream(resource)
            ?: error("bootstrap schema resource not found on the classpath: $resource")
        return stream.use { it.readBytes().toString(Charsets.UTF_8) }
    }
}
