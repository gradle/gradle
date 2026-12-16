/*
 * Copyright 2024 the original author or authors.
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

package org.gradle.internal.component.resolution.failure.interfaces;

import org.gradle.api.artifacts.component.ComponentIdentifier;

import java.util.Set;

/**
 * Represents a failure validating the nodes for a specific component in the final resulting dependency graph.
 * <p>
 * When this failure occurs, we have always selected a component, as the entire graph has been resolved and
 * all components are selected.
 *
 * @implNote Failures are attached to reported problems as additional data, and the build operation trace
 * serializes that data as a bean, walking every getter. So these methods return identifiers and names rather
 * than {@link org.gradle.internal.component.model.ComponentGraphResolveMetadata} and
 * {@link org.gradle.internal.component.model.VariantGraphResolveMetadata}. Metadata for project components
 * happens to serialize, but metadata for external module components holds decorated Gradle objects whose
 * properties refer back to themselves, so serializing it never terminates and the trace cannot be read back.
 * Add plain values to expose more detail instead of returning metadata.
 * @implSpec This interface is meant only to be extended by other interfaces, it should not
 * be implemented directly.
 */
public interface GraphNodesValidationFailure extends GraphValidationFailure {
    /**
     * Gets the id of the component containing the nodes that failed validation.
     *
     * @return the id of the component containing the nodes failing validation
     */
    ComponentIdentifier getFailingComponentId();

    /**
     * Gets the names of the nodes in the graph that failed validation.
     *
     * @return the names of the nodes that failed validation
     */
    Set<String> getFailingNodeNames();
}
