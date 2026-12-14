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

import java.io.Serializable

/**
 * The result of [CollectMultiverse], the only model of a sync that reaches the client. A manifest lists
 * [universeAddresses] (`docs/specs/multiverse-manifest.md` §2).
 */
interface SyncResult {
    /** The content addresses of the universe files that the action wrote. */
    val universeAddresses: List<String>

    /** The builds of the build tree, each once, [skippedBuildCount] included. */
    val buildCount: Int

    /** The projects that have a plugin-sources universe. */
    val schemaProjectCount: Int

    /** The builds that the action left out, since their model failed. */
    val skippedBuildCount: Int
}

/**
 * The [SyncResult] that [CollectMultiverse] builds in the daemon, which the Tooling API serializes to the client.
 *
 * Deliberate: the class declares no `serialVersionUID`, and the JVM computes one from it. The daemon loads the action,
 * this class included, from the client's classpath (gradle/gradle's `DaemonSidePayloadClassLoaderFactory`). The daemon
 * and the client then serialize and deserialize it with the same class.
 */
internal data class SyncResultData(
    override val universeAddresses: List<String>,
    override val buildCount: Int,
    override val schemaProjectCount: Int,
    override val skippedBuildCount: Int,
) : SyncResult, Serializable
