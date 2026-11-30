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

package gradlebuild.xdl

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.ArtifactCollection
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.attributes.AttributeContainer
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.DocsType
import org.gradle.api.attributes.Usage
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.named
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.net.URLClassLoader


/** The group of the modules of the XDL toolkit. */
const val XDL_GROUP = "org.gradle.xdl"


/**
 * Identifies the variant through which an XDL project exposes its classes and sources to the coverage check of
 * `@StableContract`. `gradlebuild.xdl-stable-contract-consumer` declares it, and `gradlebuild.xdl-stable-contract-coverage`
 * requests it, so neither spells the attributes out.
 *
 * The variant is one directory with `<source set>/classes` and `<source set>/sources` for each source set of the
 * project, the layout that [CheckXdlStableContractCoverage] reads. As the package-info data variant does, it is a
 * documentation variant with a docs type of its own, which no other variant of a project matches.
 */
fun AttributeContainer.xdlStableContractConsumerVariant(objects: ObjectFactory) {
    attribute(Usage.USAGE_ATTRIBUTE, objects.named<Usage>(Usage.JAVA_RUNTIME))
    attribute(Category.CATEGORY_ATTRIBUTE, objects.named<Category>(Category.DOCUMENTATION))
    attribute(DocsType.DOCS_TYPE_ATTRIBUTE, objects.named<DocsType>("xdl-stable-contract-consumer"))
}


/**
 * The coverage check of `@StableContract`, the annotation of the declarations of the XDL toolkit that the XDL projects
 * of this build use (`docs/specs/stable-contract.md` of the XDL repository, §3.2 and §8). It fails on a declaration of
 * an `org.gradle.xdl` jar that a consumer references and that no annotation covers, on an annotation that no consumer
 * references, and on a reference to a class of a package `xdl.*` that neither a consumer nor a jar holds.
 *
 * The check is the tool `org.gradle.xdl:xdl-stable-contract`, which the task loads from [toolClasspath] in a class
 * loader whose parent is the platform class loader, and calls reflectively. The tool reads the Kotlin metadata of the
 * classes with the `kotlin-metadata-jvm` of its own classpath. Under a class loader that holds the `kotlin.*` of the
 * running Gradle, such as that of a worker with classloader isolation, it would read with the version that Gradle
 * embeds.
 *
 * The task writes the report of the tool, a table of every referenced declaration, to [report], and fails with the
 * failure message of the tool, which names each declaration to annotate and each annotation to remove.
 */
@CacheableTask
abstract class CheckXdlStableContractCoverage : DefaultTask() {

    /** The variants of [xdlStableContractConsumerVariant], read through [consumerFiles] and [consumerProjects]. */
    @get:Internal
    abstract val consumerArtifacts: SetProperty<ResolvedArtifactResult>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val consumerFiles: ConfigurableFileCollection

    /** The paths of the consumer projects, which the report and the failure message name. */
    @get:Input
    abstract val consumerProjects: ListProperty<String>

    /** The `org.gradle.xdl` jars, read through [providerJars] and [providerModules]. */
    @get:Internal
    abstract val providerArtifacts: SetProperty<ResolvedArtifactResult>

    @get:Classpath
    abstract val providerJars: ConfigurableFileCollection

    /** The module of each jar of [providerJars], with the name of the jar, which the report and the failure message name. */
    @get:Input
    abstract val providerModules: ListProperty<String>

    /** The jars of `org.gradle.xdl:xdl-stable-contract` and of its runtime dependencies. */
    @get:Classpath
    abstract val toolClasspath: ConfigurableFileCollection

    @get:OutputFile
    abstract val report: RegularFileProperty

    /** Reads the consumers from [consumers], the variants of [xdlStableContractConsumerVariant] of the consumer projects. */
    fun consumers(consumers: ArtifactCollection) {
        consumerArtifacts.set(consumers.resolvedArtifacts)
        consumerFiles.from(consumers.artifactFiles)
        consumerProjects.set(consumers.resolvedArtifacts.map { artifacts -> artifacts.map { projectOf(it) }.sorted() })
    }

    /** Adds the jars of [providers], each an `org.gradle.xdl` module, to the providers. */
    fun providers(providers: ArtifactCollection) {
        providerArtifacts.addAll(providers.resolvedArtifacts)
        providerJars.from(providers.artifactFiles)
        providerModules.addAll(providers.resolvedArtifacts.map { artifacts -> artifacts.map { "${moduleOf(it)} ${it.file.name}" }.sorted() })
    }

    @TaskAction
    fun check() {
        val consumers = consumerArtifacts.get().sortedBy { projectOf(it) }.flatMap { artifact ->
            artifact.file.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }.map { sourceSet ->
                mapOf(
                    "name" to projectOf(artifact),
                    "sourceSet" to sourceSet.name,
                    "classes" to listOf(File(sourceSet, "classes")),
                    "sources" to listOf(File(sourceSet, "sources")),
                )
            }
        }
        val providers = providerArtifacts.get().sortedBy { it.file.name }.map { artifact ->
            mapOf("module" to moduleOf(artifact), "published" to true, "jars" to listOf(artifact.file))
        }
        val urls = toolClasspath.files.map { it.toURI().toURL() }.toTypedArray()
        val (reportText, failureMessage) = URLClassLoader(urls, ClassLoader.getPlatformClassLoader()).use { loader ->
            val analyzeCoverage = Class.forName(ENTRY_POINT_CLASS, true, loader)
                .getMethod(ENTRY_POINT_METHOD, List::class.java, List::class.java, String::class.java)
            val result = try {
                analyzeCoverage.invoke(null, consumers, providers, CLOSING_LINE)
            } catch (e: InvocationTargetException) {
                throw e.targetException
            }
            val reportText = result.javaClass.getMethod("getReport").invoke(result) as String
            val failureMessage = result.javaClass.getMethod("getFailureMessage").invoke(result) as String?
            reportText to failureMessage
        }
        report.get().asFile.writeText(reportText)
        if (failureMessage != null) {
            throw GradleException(failureMessage)
        }
    }

    private companion object {
        const val ENTRY_POINT_CLASS = "xdl.stablecontract.StableContractFiles"
        const val ENTRY_POINT_METHOD = "analyzeCoverage"

        const val CLOSING_LINE = "The annotations are in the XDL repository (gradle/xdcl): write or remove them there by the policy of its " +
            "docs/specs/stable-contract.md §4, run ./gradlew updateStableContract there, and bring the new XDL version here."
    }
}


private
fun projectOf(artifact: ResolvedArtifactResult) = (artifact.id.componentIdentifier as ProjectComponentIdentifier).projectPath


/**
 * The module of a provider jar: the capability of its variant, such as `org.gradle.xdl:xdl-eval-jvm` or
 * `org.gradle.xdl:xdl-lsp-test-fixtures`, or else its component.
 */
private
fun moduleOf(artifact: ResolvedArtifactResult): String {
    val capability = artifact.variant.capabilities.firstOrNull()
    return when {
        capability != null -> "${capability.group}:${capability.name}"
        else -> (artifact.id.componentIdentifier as ModuleComponentIdentifier).moduleIdentifier.toString()
    }
}
