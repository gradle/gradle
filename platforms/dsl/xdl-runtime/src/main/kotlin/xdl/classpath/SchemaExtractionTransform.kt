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

import org.gradle.api.artifacts.transform.CacheableTransform
import org.gradle.api.artifacts.transform.InputArtifact
import org.gradle.api.artifacts.transform.TransformAction
import org.gradle.api.artifacts.transform.TransformOutputs
import org.gradle.api.artifacts.transform.TransformParameters
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity

/**
 * The artifact transform of a jar into the directory of its schemas, the `.xdls` entries under [PACKED_ROOT] at their
 * entry paths ([ClasspathSchemaLoader.extract]). The transformed view of a classpath holds only the jars that pack a
 * schema, since a jar with no schema gives no output. The directory has the name of the jar, which
 * [ClasspathSchemaLoader] takes as the root name of a document name.
 *
 * Deliberate: the transform only extracts, and does not parse, so that its output is a cacheable copy of the entries.
 *
 * It reads the jar as resolved. The schemas of an instrumented jar are the same, since the instrumentation of a script
 * classpath rewrites bytecode and not resources.
 */
@CacheableTransform
abstract class SchemaExtractionTransform : TransformAction<TransformParameters.None> {

    // The output depends on the content and the name of the jar, which names the output directory, and not on its
    // location.
    @get:InputArtifact
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val inputArtifact: Provider<FileSystemLocation>

    override fun transform(outputs: TransformOutputs) {
        val jar = inputArtifact.get().asFile
        ClasspathSchemaLoader.extract(jar) { outputs.dir(jar.name) }
    }
}
