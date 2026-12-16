/*
 * Copyright 2025 the original author or authors.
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

package org.gradle.problems.internal.rendering;

import org.gradle.api.problems.ProblemId;
import org.gradle.api.problems.internal.ProblemIdInternal;
import org.gradle.api.problems.internal.ProblemInternal;

import java.io.PrintWriter;

/**
 * Writes the header line for a problem.
 */
class ProblemHeaderWriter implements PartialProblemWriter {

    public ProblemHeaderWriter() {
    }

    @Override
    public void write(ProblemInternal problem, RenderOptions options, PrintWriter output) {
        output.print(headerFor(options, problem));
    }

    private String headerFor(RenderOptions options, ProblemInternal problem) {
        ProblemId id = problem.getDefinition().getId();
        String displayName = ProblemIdInternal.displayNameOf(id);
        StringBuilder result = new StringBuilder(options.getPrefix());
        result.append(ProblemGroupRenderer.renderProblemName(displayName));
        if (options.isRenderId()) {
            // The display name is shown already, so only add the id name when it differs, then the group chain.
            result.append(" (");
            if (!id.getName().equals(displayName)) {
                result.append("id: ").append(ProblemGroupRenderer.renderProblemName(id.getName())).append(", ");
            }
            result.append("in ").append(ProblemGroupRenderer.render(id.getGroup())).append(")");
        }
        return result.toString();
    }
}
