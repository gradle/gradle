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

package org.gradle.internal.cc.impl.incremental

import org.gradle.api.artifacts.ModuleVersionIdentifier
import org.gradle.api.component.ComponentWithVariants
import org.gradle.api.component.SoftwareComponent
import org.gradle.api.internal.artifacts.ivyservice.projectmodule.ProjectComponentPublication
import org.gradle.api.internal.artifacts.ivyservice.projectmodule.ProjectPublicationRegistry
import org.gradle.api.internal.component.SoftwareComponentInternal
import org.gradle.api.internal.initialization.DefaultClassLoaderScope
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.internal.classloader.ClasspathHasher
import org.gradle.internal.hash.Hashing
import java.util.UUID


/**
 * What the class loader scope of a project exports to its child projects.
 * A child project's stored state refers to classes loaded through this scope.
 */
internal
object ClassLoaderExports {

    fun fingerprintOf(project: ProjectInternal, hasher: ClasspathHasher): String {
        val scope = project.classLoaderScope as? DefaultClassLoaderScope
        if (scope == null || scope.isExportingClassLoaders) {
            return unstable()
        }
        val classPath = scope.exportedClassPath
        return "${classPath.asFiles.map { it.path }} ${hasher.hash(classPath)}"
    }
}


/**
 * What publishing in other projects can see of a project, see `DefaultProjectDependencyPublicationResolver`.
 * It reads the publication registry, which other projects reach without an observation event.
 */
internal
object ProjectPublications {

    fun fingerprintOf(project: ProjectInternal, registry: ProjectPublicationRegistry): String {
        val text = StringBuilder()
        text.append("implicit ${project.group}:${project.name}:${project.version}\n")
        return try {
            for (publication in registry.getPublicationsForProject(ProjectComponentPublication::class.java, project.identityPath)) {
                text.append(publication.displayName.displayName)
                    .append(" legacy=").append(publication.isLegacy)
                    .append(" alias=").append(publication.isAlias)
                    .append(" coordinates=").append(publication.getCoordinates(ModuleVersionIdentifier::class.java))
                    .append(" component=")
                renderComponent(publication.component.orNull, text, HashSet())
                text.append('\n')
            }
            Hashing.md5().hashString(text.toString()).toString()
        } catch (@Suppress("SwallowedException") e: RuntimeException) {
            unstable()
        }
    }

    private
    fun renderComponent(component: SoftwareComponent?, text: StringBuilder, seen: MutableSet<SoftwareComponent>) {
        if (component == null) {
            text.append("null")
            return
        }
        text.append(component.name)
        if (!seen.add(component)) {
            return
        }
        if (component is SoftwareComponentInternal) {
            text.append(component.usages.map { it.name }.sorted())
        }
        if (component is ComponentWithVariants) {
            text.append('{')
            component.variants.forEach {
                renderComponent(it, text, seen)
                text.append(',')
            }
            text.append('}')
        }
    }
}


private
fun unstable() = "unstable-${UUID.randomUUID()}"
