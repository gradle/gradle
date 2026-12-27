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

package gradlebuild.nullaway

import gradlebuild.basics.traverseGraph
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedVariantResult
import org.gradle.api.attributes.AttributeContainer
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.DocsType
import org.gradle.api.attributes.Usage
import org.gradle.api.model.ObjectFactory
import org.gradle.kotlin.dsl.named

/**
 * The NullAway status of a single project, as produced by [NullawayStatusDataTask] and aggregated by [NullawayStatusReportTask].
 */
internal data class NullawayProjectData(
    /** The build tree path of the project. */
    val path: String,
    /** The project directory, relative to the settings directory, with `/` as separator. */
    val projectDir: String,
    val nullawayEnabled: Boolean,
    /** Paths of all projects on the compile classpath of the main source set that have the NullAway attribute (enabled or not). */
    val compileDependencies: List<String>,
)

internal fun AttributeContainer.nullawayStatusDataVariant(objects: ObjectFactory) {
    attribute(Usage.USAGE_ATTRIBUTE, objects.named<Usage>(Usage.JAVA_RUNTIME))
    attribute(Category.CATEGORY_ATTRIBUTE, objects.named<Category>(Category.DOCUMENTATION))
    attribute(DocsType.DOCS_TYPE_ATTRIBUTE, objects.named<DocsType>("nullaway-status-data"))
}

/**
 * Collects the projects of this build that are reachable in the given resolution graph and carry the NullAway attribute.
 * Only the graph is traversed, so no artifacts get built.
 */
internal fun collectNullawayAwareProjects(root: ResolvedComponentResult, rootVariant: ResolvedVariantResult): List<String> {
    val result = mutableSetOf<String>()
    traverseGraph(root, rootVariant) { variant ->
        val id = variant.owner
        if (id != root.id && id is ProjectComponentIdentifier && id.isInRootBuild && variant.hasNullawayAttribute) {
            result.add(id.buildTreePath)
        }
    }
    return result.sorted()
}

private val ProjectComponentIdentifier.isInRootBuild
    get() = projectPath == buildTreePath

// The resolution result only carries desugared attributes, so look the attribute up by name.
private val ResolvedVariantResult.hasNullawayAttribute
    get() = attributes.keySet().any { it.name == NullawayAttributes.nullawayAttribute.name }
