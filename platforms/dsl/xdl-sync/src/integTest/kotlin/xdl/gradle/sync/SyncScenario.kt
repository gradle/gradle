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

package xdl.gradle.sync

/**
 * One scenario of `sync-scenarios/`: the files of a build tree, and the universes that a sync of it writes, as
 * [dumpUniverses] renders them.
 */
internal data class SyncScenario(
    val file: String,
    val name: String,
    val files: List<FileEntry>,
    val jars: List<JarSpec>,
    val expected: String,
) {
    data class FileEntry(val path: String, val content: String)

    /** A jar to write into the build tree, for a dependency of a build on a file and not on a project. */
    data class JarSpec(val path: String, val entries: List<FileEntry>)
}
