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

package xdl.lsp.gradle

import org.eclipse.lsp4j.CompletionItem
import xdl.lsp.extension.ExtensionContext
import xdl.lsp.extension.ServerExtension
import xdl.lsp.extension.ValueCompletion
import xdl.lsp.extension.WriterView

/**
 * The server extension of the Gradle integration: what the language server does for a Gradle build beyond the
 * language. It marks the class slots of [ClassRefs] for class-name completion, which a client fills with the classes
 * of its own index (`docs/specs/intellij-lsp4ij-plugin.md` §4.9). It announces the slots as the feature [FEATURE]
 * (`docs/specs/language-server.md` §7).
 */
class GradleServerExtension : ServerExtension {

    override val commands: List<String> = emptyList()

    /**
     * [FEATURE], for the marker of [completeValue] and for the class fields of the editor model that
     * [ClassRefSlotsAdapter] gives.
     *
     * Deliberate: one feature for both, and not one for each. This module serves both, from the one reading of
     * [ClassRefs], so a server that carries the module serves both: the class fields whenever its planner answers a
     * model.
     */
    override val features: Map<String, Int> = mapOf(FEATURE to FEATURE_VERSION)

    /** Whether the connected client asked for the class-name completion marker ([ClassRefs.marker]). */
    @Volatile
    private var classRefCompletion = false

    override fun initialize(context: ExtensionContext) {
        classRefCompletion = context.booleanOption(ClassRefs.OPTION)
    }

    override fun execute(command: String, arguments: List<Any?>, server: WriterView): Any? =
        error("no command of the Gradle extension is '$command'")

    /**
     * The marker of [ClassRefs.marker] at a class slot, only for a client that asked for it with [ClassRefs.OPTION];
     * see `docs/specs/intellij-lsp4ij-plugin.md` §4.9.
     */
    override fun completeValue(position: ValueCompletion): List<CompletionItem> =
        if (classRefCompletion) listOfNotNull(ClassRefs.marker(position)) else emptyList()

    companion object {

        /** The name of the feature of the class slots, which a client finds in the announcement of the server. */
        const val FEATURE = "classRef"

        /**
         * The version of [FEATURE]. It rises only with a change that breaks a client of the marker or of the class
         * fields, such as a change of the `data` of [ClassRefs.marker], and never with an addition that a client can
         * ignore (`docs/specs/language-server.md` §7).
         */
        const val FEATURE_VERSION = 1
    }
}
