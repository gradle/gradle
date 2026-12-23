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

import org.gradle.tooling.BuildAction
import org.gradle.tooling.BuildController
import org.gradle.tooling.model.gradle.BasicGradleProject
import org.gradle.tooling.model.gradle.GradleBuild
import xdl.lsp.manifest.UniverseFiles
import java.io.File

/**
 * The build action of a sync, which a Tooling API client sends to the Gradle daemon of a build. It requests the
 * universes of the root build and of its editable builds ([GradleBuild.getEditableBuilds]) from the model builders
 * that the distribution registers in each build (`UniverseBuilderServices` of `xdl-tooling-builders`). It maps them
 * with [MultiverseAssembler], and writes their files with [UniverseFiles] under the root directory of the root build.
 * It returns their content addresses in a [SyncResult].
 *
 * Deliberate: it writes the universe files in the daemon, and returns only their addresses to the client; see
 * [UniverseFiles]. The daemon loads the action and the classes it references, those of `xdl-lsp-manifest` among them,
 * from the client's classpath, so the distribution ships none of them.
 */
class CollectMultiverse : BuildAction<SyncResult> {
    override fun execute(controller: BuildController): SyncResult {
        val rootBuild = controller.buildModel
        val builds = LinkedHashMap<File, GradleBuild>()
        builds[rootBuild.buildIdentifier.rootDir] = rootBuild
        for (build in rootBuild.editableBuilds) builds.putIfAbsent(build.buildIdentifier.rootDir, build)

        val universes = ArrayList<UniverseModel>()
        // Deliberate: the action skips a build whose model fails, and does not fail the sync. The model of a build
        // fails, for example, when its configuration fails or it has no builder. The action still writes the
        // universes of the other builds.
        //
        // A skipped build has no universe in the files that the action writes, and only `SyncResult.skippedBuildCount`
        // counts it; see `platforms/dsl/docs/xdl/xdl-gradle-sync.md` §5.1.
        var skipped = 0
        for (build in builds.values) {
            val model = runCatching { controller.getModel(build.rootProject, MultiverseFragment::class.java) }.getOrNull()
            if (model == null) skipped++ else universes.addAll(model.universes)
        }
        // One request for each project, which `BuildController.run` runs in parallel where the build allows it. Gradle
        // configures every project of every build, also one with no `xdlCodegen` task, since a model request
        // configures its project first (gradle/gradle's `ProjectToolingScope.locateBuilder`). The editable builds
        // include `buildSrc`, and the action requests its projects too.
        //
        // Deliberate: the action requests every project, and does not pick the projects by a scan of their build
        // scripts. Only a configured project shows whether it has schemas, and such a scan would be fragile.
        val projects = builds.values.flatMap { allProjects(it.rootProject) }
        val schemaSources = controller.run(projects.map { SchemaSourcesAction(it) }).flatten()
        universes.addAll(schemaSources)

        val buildDir = rootBuild.buildIdentifier.rootDir
        val resolved = MultiverseAssembler(buildDir).assemble(universes)
        val addresses = UniverseFiles(buildDir).write(resolved)
        return SyncResultData(addresses, builds.size, schemaSources.size, skipped)
    }

    private fun allProjects(root: BasicGradleProject): List<BasicGradleProject> {
        val out = ArrayList<BasicGradleProject>()
        fun visit(project: BasicGradleProject) {
            out.add(project)
            project.children.forEach(::visit)
        }
        visit(root)
        return out
    }

    /**
     * The plugin-sources request of one project, which [BuildController.run] runs with the requests of the other
     * projects. It gives no universe for a project whose model fails, such as a project whose configuration fails or
     * that has no builder.
     *
     * Deliberate: it gives an empty list, and does not throw. [BuildController.run] rethrows the exception of any
     * action it runs, and then gives no result for the other actions.
     */
    private class SchemaSourcesAction(private val project: BasicGradleProject) : BuildAction<List<UniverseModel>> {
        override fun execute(controller: BuildController): List<UniverseModel> =
            runCatching { controller.findModel(project, SchemaSourcesFragment::class.java)?.universes }.getOrNull() ?: emptyList()
    }
}
