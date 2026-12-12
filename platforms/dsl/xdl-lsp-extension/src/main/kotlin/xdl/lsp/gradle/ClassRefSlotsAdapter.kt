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

import xdl.editor.ClassRefSlots
import xdl.editor.model.ClassRef
import xdl.eval.SchemaRegistry
import xdl.lsp.SchemaIndex
import xdl.lsp.planner.ClassRefSlotsProvider

/**
 * The [ClassRefSlotsProvider] of the editor model, whose [ClassRefSlots] answer with the class that [ClassRefs] reads
 * for a property (`docs/specs/visual-editor-model.md` §5.1, `docs/specs/intellij-lsp4ij-plugin.md` §4.9).
 * [ClassRefs.marker] takes the class of the completion marker from the same reading. For a client that asks for the
 * marker, the model and the marker then mark the same slots, except a list of lists of `ClassRef`. The marker can mark
 * such a list (the TODO of `ClassRefs.classRefOf`). The model does not; see [ClassRefSlots] for the properties that the
 * builder asks about. `:xdl-lsp-planner` finds this class with `ServiceLoader`
 * (`META-INF/services/xdl.lsp.planner.ClassRefSlotsProvider`), so that only a host that carries this module marks the
 * class fields.
 */
class ClassRefSlotsAdapter : ClassRefSlotsProvider {

    override fun over(registry: SchemaRegistry, index: SchemaIndex): ClassRefSlots = ClassRefSlots { owner, property ->
        ClassRefs.of(owner, property, registry, index)?.let { ClassRef(it.supertype, it.nestedAllowed) }
    }
}
