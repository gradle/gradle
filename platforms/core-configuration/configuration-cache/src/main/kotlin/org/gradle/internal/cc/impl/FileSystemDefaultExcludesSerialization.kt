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

package org.gradle.internal.cc.impl

import org.gradle.internal.file.FileSystemDefaultExcludesProvider
import org.gradle.internal.serialize.graph.ReadContext
import org.gradle.internal.serialize.graph.WriteContext
import org.gradle.internal.serialize.graph.readCollection
import org.gradle.internal.serialize.graph.readStrings
import org.gradle.internal.serialize.graph.writeCollection
import org.gradle.internal.serialize.graph.writeStrings
import org.gradle.util.Path


internal
fun WriteContext.writeDefaultExcludes(state: FileSystemDefaultExcludesProvider.State) {
    writeStrings(state.sharedExcludes)
    writeCollection(state.patternsByBuild.entries) { (buildPath, patterns) ->
        writeString(buildPath.asString())
        writeStrings(patterns.excluded)
        writeStrings(patterns.included)
    }
}


internal
fun ReadContext.readDefaultExcludes(): FileSystemDefaultExcludesProvider.State {
    val sharedExcludes = readStrings()
    val patternsByBuild = buildMap {
        readCollection {
            val buildPath = Path.path(readString())
            put(buildPath, FileSystemDefaultExcludesProvider.Patterns(readStrings(), readStrings()))
        }
    }
    return FileSystemDefaultExcludesProvider.State(sharedExcludes, patternsByBuild)
}
