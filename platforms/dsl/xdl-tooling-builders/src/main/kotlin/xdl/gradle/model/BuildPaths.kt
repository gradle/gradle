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

/**
 * The path of the build of a project, from the project's build-tree path [buildTreePath] and its path [projectPath]
 * in its build. For example, the subproject `:core` of the included build `:build-logic` has the build-tree path
 * `:build-logic:core`, and its build path is `:build-logic`. A subproject of the root build has the build path `:`.
 *
 * A plugin-sources universe has the build path of its project as its [UniverseModel.buildPath], and not
 * the project's build-tree path. [MultiverseAssembler] matches it against the build path of a project component.
 */
internal fun buildPathOf(buildTreePath: String, projectPath: String): String {
    if (projectPath == ":") return buildTreePath
    return buildTreePath.removeSuffix(projectPath).ifEmpty { ":" }
}
