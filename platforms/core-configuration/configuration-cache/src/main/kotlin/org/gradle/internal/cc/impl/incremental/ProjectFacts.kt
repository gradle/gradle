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

import org.gradle.api.Named
import org.gradle.api.Task
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.capabilities.Capability
import org.gradle.api.internal.TaskInternal
import org.gradle.api.internal.artifacts.ivyservice.projectmodule.BuildTreeLocalComponentProvider
import org.gradle.api.internal.attributes.ImmutableAttributes
import org.gradle.api.internal.attributes.immutable.ImmutableAttributesSchema
import org.gradle.api.internal.project.ProjectState
import org.gradle.api.internal.tasks.TaskDependencyContainer
import org.gradle.api.internal.tasks.TaskDependencyUtil
import org.gradle.internal.action.ConfigurableRules
import org.gradle.internal.action.InstantiatingAction
import org.gradle.internal.component.local.model.LocalComponentArtifactMetadata
import org.gradle.internal.component.local.model.LocalComponentGraphResolveState
import org.gradle.internal.component.local.model.LocalVariantGraphResolveState
import org.gradle.internal.component.model.ComponentArtifactMetadata
import org.gradle.internal.component.model.DependencyMetadata
import org.gradle.internal.component.model.ForcingDependencyMetadata
import org.gradle.internal.component.model.IvyArtifactName
import org.gradle.internal.hash.Hashing
import org.gradle.internal.isolation.Isolatable
import java.io.File
import java.lang.reflect.Modifier
import java.util.UUID


/**
 * Computes a fingerprint of what a project publishes to the projects that depend on it.
 *
 * Two fingerprints are equal only if the rendered facts are equal. When a fact has no stable text form,
 * the fingerprint contains a random part, so it never equals another one.
 */
internal
object ProjectFacts {

    fun fingerprintOf(project: ProjectState, componentProvider: BuildTreeLocalComponentProvider): String {
        val component = componentProvider.getComponent(project.identity, project.owner.identityPath)
        val facts = project.fromMutableState { FactsRenderer().apply { render(component) } }
        val hash = Hashing.md5().hashString(facts.text.toString()).toString()
        return if (facts.isStable) hash else "$hash-unstable-${UUID.randomUUID()}"
    }

    /**
     * Renders the facts as text, for debugging the fingerprint.
     */
    fun textOf(project: ProjectState, componentProvider: BuildTreeLocalComponentProvider): String {
        val component = componentProvider.getComponent(project.identity, project.owner.identityPath)
        return project.fromMutableState { FactsRenderer().apply { render(component) }.text.toString() }
    }

    private
    class FactsRenderer {
        val text = StringBuilder()
        var isStable = true

        fun render(component: LocalComponentGraphResolveState) {
            val metadata = component.metadata
            line("component ${metadata.moduleVersionId} status=${metadata.status}")
            renderSchema(metadata.attributesSchema)
            component.candidatesForGraphVariantSelection.allSelectableVariants
                .sortedBy { it.name }
                .forEach(::renderVariant)
        }

        private
        fun renderSchema(schema: ImmutableAttributesSchema) {
            for (attribute in schema.attributes.sortedBy { it.name }) {
                line("schema ${attribute.name}:${attribute.type.name}")
                schema.compatibilityRules(attribute).forEach { line("  compatibility ${value(it)}") }
                schema.disambiguationRules(attribute).forEach { line("  disambiguation ${value(it)}") }
            }
            line("precedence ${schema.attributeDisambiguationPrecedence.map { it.name }}")
        }

        private
        fun renderVariant(variant: LocalVariantGraphResolveState) {
            line("variant ${variant.name} ${attributes(variant.metadata.attributes)} ${capabilities(variant.capabilities.asSet())}")
            for (dependency in variant.dependencies) {
                line("  dependency ${dependency(dependency)}")
            }
            for (exclude in variant.excludes) {
                line("  exclude ${value(exclude)}")
            }
            for (fileDependency in variant.files) {
                val files = fileDependency.files
                line("  files ${files.files.map { it.path }.sorted()} built by ${producingTasks(files)}")
            }
            for (artifactSet in variant.prepareForArtifactResolution().artifactVariants.sortedBy { it.name }) {
                line("  artifacts ${artifactSet.name} ${attributes(artifactSet.attributes)} ${capabilities(artifactSet.capabilities.asSet())}")
                for (artifact in artifactSet.artifacts) {
                    line("    artifact ${artifactName(artifact.name)} ${fileOf(artifact)} built by ${producingTasks(artifact.buildDependencies)}")
                }
            }
        }

        private
        fun dependency(dependency: DependencyMetadata): String {
            val selector = dependency.selector
            val version = (selector as? ModuleComponentSelector)?.versionConstraint?.let {
                " version(required=${it.requiredVersion}, preferred=${it.preferredVersion}, strict=${it.strictVersion}, rejected=${it.rejectedVersions}, branch=${it.branch})"
            } ?: ""
            return selector.displayName + version +
                " attributes=" + attributes(selector.attributes as ImmutableAttributes) +
                " capabilities=" + selector.capabilitySelectors.map { it.displayName }.sorted() +
                " constraint=" + dependency.isConstraint +
                " transitive=" + dependency.isTransitive +
                " changing=" + dependency.isChanging +
                " endorsing=" + dependency.isEndorsingStrictVersions +
                " force=" + ((dependency as? ForcingDependencyMetadata)?.isForce ?: false) +
                " artifacts=" + dependency.artifacts.map(::artifactName) +
                " excludes=" + dependency.excludes.map(::value) +
                " reason=" + dependency.reason
        }

        private
        fun attributes(attributes: ImmutableAttributes): String =
            attributes.keySet().sortedBy { it.name }.joinToString(",", "{", "}") { key ->
                "${key.name}=${value(attributes.getAttribute(key))}"
            }

        private
        fun capabilities(capabilities: Set<Capability>): String =
            capabilities.map { "${it.group}:${it.name}:${it.version}" }.sorted().toString()

        private
        fun artifactName(name: IvyArtifactName): String =
            "${name.name}/${name.type}/${name.extension}/${name.classifier}"

        private
        fun fileOf(artifact: ComponentArtifactMetadata): String =
            try {
                (artifact as LocalComponentArtifactMetadata).file.path
            } catch (@Suppress("SwallowedException") e: Exception) {
                "<no file: ${e.javaClass.name}>"
            }

        private
        fun producingTasks(dependencies: TaskDependencyContainer): List<String> =
            TaskDependencyUtil.getDependencies(null, dependencies).map(::pathOf).sorted()

        private
        fun pathOf(task: Task) =
            (task as TaskInternal).identityPath.asString()

        private
        fun line(line: String) {
            text.append(line).append('\n')
        }

        private
        fun value(value: Any?): String = valueOf(value, 0)

        @Suppress("CyclomaticComplexMethod")
        private
        fun valueOf(value: Any?, depth: Int): String = when (value) {
            null -> "null"
            is String, is Number, is Boolean, is Char -> value.toString()
            is Enum<*> -> "${value.javaClass.name}.${value.name}"
            is Class<*> -> value.name
            is File -> value.path
            is Named -> value.name
            is Isolatable<*> -> Hashing.newHasher().also(value::appendToHasher).hash().toString()
            is Collection<*> -> value.joinToString(",", "[", "]") { valueOf(it, depth + 1) }
            is Map<*, *> -> value.entries.joinToString(",", "{", "}") { "${valueOf(it.key, depth + 1)}=${valueOf(it.value, depth + 1)}" }
            is InstantiatingAction<*> -> "rules" + valueOf(fieldValue(value, "rules"), depth + 1)
            is ConfigurableRules<*> -> value.configurableRules.joinToString(",", "[", "]") { rule ->
                "${rule.ruleClass.name}(${valueOf(rule.ruleParams, depth + 1)})"
            }

            else -> objectValueOf(value, depth)
        }

        private
        fun objectValueOf(value: Any, depth: Int): String {
            if (depth > MAX_DEPTH) {
                return unstable()
            }
            val type = value.javaClass
            if (type.getMethod("toString").declaringClass != Any::class.java) {
                val text = value.toString()
                return if (IDENTITY.containsMatchIn(text)) unstable() else "${type.name}($text)"
            }
            return try {
                fieldsOf(type).joinToString(",", "${type.name}{", "}") { field ->
                    field.isAccessible = true
                    "${field.name}=${valueOf(field.get(value), depth + 1)}"
                }
            } catch (@Suppress("SwallowedException") e: RuntimeException) {
                unstable()
            }
        }

        private
        fun fieldsOf(type: Class<*>): List<java.lang.reflect.Field> =
            generateSequence(type) { it.superclass }
                .takeWhile { it != Any::class.java }
                .flatMap { it.declaredFields.asSequence() }
                .filter { !Modifier.isStatic(it.modifiers) && !Modifier.isTransient(it.modifiers) }
                .toList()

        private
        fun fieldValue(value: Any, name: String): Any? =
            value.javaClass.getDeclaredField(name).run {
                isAccessible = true
                get(value)
            }

        private
        fun unstable(): String {
            isStable = false
            return "<unstable>"
        }
    }

    private
    const val MAX_DEPTH = 4

    private
    val IDENTITY = Regex("@[0-9a-f]{4,}\\b")
}
