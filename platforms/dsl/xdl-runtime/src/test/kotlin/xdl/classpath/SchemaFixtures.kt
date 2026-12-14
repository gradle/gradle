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

package xdl.classpath

// The fixtures that build plugin jars and extracted schema directories in temporary directories.

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.io.path.outputStream

internal fun writeJar(path: Path, entries: Map<String, String>) {
    Files.createDirectories(path.parent)
    JarOutputStream(path.outputStream()).use { jar ->
        for ((name, content) in entries) {
            jar.putNextEntry(JarEntry(name))
            jar.write(content.toByteArray(Charsets.UTF_8))
            jar.closeEntry()
        }
    }
}

/** A directory of [entries], named [jarName], as [SchemaExtractionTransform] names its output for a jar. */
internal fun schemaDir(jarName: String, entries: Map<String, String>): File {
    val dir = createTempDirectory("xdl-schema-fixture").resolve(jarName).toFile()
    for ((path, content) in entries) {
        val file = dir.resolve(path)
        file.parentFile.mkdirs()
        file.writeText(content)
    }
    return dir
}

internal fun extractedJar(jarName: String, entries: Map<String, String>): File {
    val tmp = createTempDirectory("xdl-classpath-test")
    val jar = tmp.resolve(jarName)
    writeJar(jar, entries)
    val out = tmp.resolve("out/$jarName").toFile()
    ClasspathSchemaLoader.extract(jar.toFile()) { out }
    return out
}
