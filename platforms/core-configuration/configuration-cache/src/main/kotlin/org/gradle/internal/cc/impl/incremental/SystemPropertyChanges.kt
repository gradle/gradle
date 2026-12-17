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

import org.gradle.internal.hash.Hashing
import org.gradle.internal.service.scopes.Scope
import org.gradle.internal.service.scopes.ServiceScope
import org.gradle.util.Path
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap


/**
 * The system properties that the configuration of each project changes, removes or clears, in order, with a hash of each value.
 * A partial update copies the changes of the projects it does not configure, so a configured project must make the same changes as before.
 */
@ServiceScope(Scope.BuildTree::class)
internal
class SystemPropertyChanges {

    private
    val changesByProject = ConcurrentHashMap<Path, MutableList<String>>()

    fun changed(project: Path, key: Any, value: Any?) =
        add(project, "set $key=${value?.let { "${it.javaClass.name}:${Hashing.hashString(it.toString())}" }}")

    fun removed(project: Path, key: Any) =
        add(project, "remove $key")

    fun cleared(project: Path) =
        add(project, CLEARED)

    private
    fun add(project: Path, change: String) {
        changesByProject.computeIfAbsent(project) { Collections.synchronizedList(mutableListOf()) }.add(change)
    }

    fun of(project: Path): List<String> =
        changesByProject[project]?.toList().orEmpty()

    fun all(): Map<String, List<String>> =
        changesByProject.entries.associate { (project, changes) -> project.asString() to changes.toList() }.toSortedMap()

    companion object {
        const val CLEARED = "clear"
    }
}
