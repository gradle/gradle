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

import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.dsl.DependencyHandler
import org.gradle.api.artifacts.type.ArtifactTypeDefinition
import org.gradle.api.file.FileCollection
import java.io.File

/**
 * The schemas of a plugin classpath as a resolved input, from the view of a classpath configuration that
 * [SchemaExtractionTransform] transforms.
 *
 * Deliberate: the schemas are the directories of an artifact transform, and not a walk of a live classloader. The
 * directories are files, which the configuration cache can store.
 */
object SchemaArtifacts {

    /** The artifact type [SchemaExtractionTransform] produces. */
    private const val SCHEMA_DIRECTORY_TYPE = "xdl-schema-directory"

    /**
     * Registers [SchemaExtractionTransform] on [dependencies], the dependency handler of a script handler or of a
     * project. It must precede the resolution of a classpath configuration of [dependencies], since the registration
     * is what makes the transformed view of [schemaRoots] resolvable.
     */
    fun registerTransform(dependencies: DependencyHandler) {
        dependencies.registerTransform(SchemaExtractionTransform::class.java) { spec ->
            spec.from.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, ArtifactTypeDefinition.JAR_TYPE)
            spec.to.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, SCHEMA_DIRECTORY_TYPE)
        }
    }

    /**
     * A [SchemaRoot] for each jar on [classpath] that packs a schema, with its owning component, in the order of the
     * resolved artifacts. A jar with no schema has no root, since [SchemaExtractionTransform] gives it no output.
     */
    fun schemaRoots(classpath: Configuration): List<SchemaRoot> =
        schemaDirectoryView(classpath)
            .artifacts
            .map { artifact ->
                val id = artifact.id.componentIdentifier
                val project = (id as? ProjectComponentIdentifier)?.let { ProjectOwner(it.build.buildPath, it.projectPath) }
                SchemaRoot(artifact.file, id.displayName, project)
            }

    /**
     * The directories of [schemaRoots], as a [FileCollection] that resolves only when it is read, for a task input.
     * The input then carries the dependencies on the transform and on the tasks that build the jars. It has no
     * owners, which only [schemaRoots] gives.
     */
    fun schemaDirectories(classpath: Configuration): FileCollection =
        schemaDirectoryView(classpath).files

    private fun schemaDirectoryView(classpath: Configuration) =
        classpath.incoming
            .artifactView { view ->
                view.attributes.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, SCHEMA_DIRECTORY_TYPE)
            }

    /**
     * The jars of the external components of [classpath], untransformed, in the order of the resolved artifacts. They
     * hold the packed descriptors that [ClasspathSchemaLoader.descriptorDocsFromJars] reads (see there), which
     * [SchemaExtractionTransform] does not extract. A project component has no jar here, since a caller reads its
     * descriptor from its sources.
     */
    fun externalJars(classpath: Configuration): List<File> =
        classpath.incoming.artifacts.artifacts
            .filter { it.id.componentIdentifier !is ProjectComponentIdentifier }
            .map { it.file }
}
