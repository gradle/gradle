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

package org.gradle.execution.plan;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import org.jspecify.annotations.NullMarked;

import java.util.Set;
import java.util.function.Function;

/**
 * The relationships of a node to other nodes, computed by {@link Node#computeRelationships} and not yet added to the graph.
 * Each set keeps the order in which the nodes were resolved.
 */
@NullMarked
public final class NodeRelationships {

    public static final NodeRelationships NONE = new NodeRelationships(ImmutableSet.of(), ImmutableSet.of(), ImmutableSet.of(), ImmutableSet.of(), ImmutableSet.of());

    private final ImmutableSet<Node> dependencies;
    private final ImmutableSet<Node> lifecycleDependencies;
    private final ImmutableSet<Node> finalizedBy;
    private final ImmutableSet<Node> mustRunAfter;
    private final ImmutableSet<Node> shouldRunAfter;

    private NodeRelationships(
        ImmutableSet<Node> dependencies,
        ImmutableSet<Node> lifecycleDependencies,
        ImmutableSet<Node> finalizedBy,
        ImmutableSet<Node> mustRunAfter,
        ImmutableSet<Node> shouldRunAfter
    ) {
        this.dependencies = dependencies;
        this.lifecycleDependencies = lifecycleDependencies;
        this.finalizedBy = finalizedBy;
        this.mustRunAfter = mustRunAfter;
        this.shouldRunAfter = shouldRunAfter;
    }

    public static NodeRelationships dependencies(Set<Node> dependencies) {
        return new NodeRelationships(ImmutableSet.copyOf(dependencies), ImmutableSet.of(), ImmutableSet.of(), ImmutableSet.of(), ImmutableSet.of());
    }

    public static NodeRelationships ofTask(
        Set<Node> dependencies,
        Set<Node> lifecycleDependencies,
        Set<Node> finalizedBy,
        Set<Node> mustRunAfter,
        Set<Node> shouldRunAfter
    ) {
        return new NodeRelationships(
            ImmutableSet.copyOf(dependencies),
            ImmutableSet.copyOf(lifecycleDependencies),
            ImmutableSet.copyOf(finalizedBy),
            ImmutableSet.copyOf(mustRunAfter),
            ImmutableSet.copyOf(shouldRunAfter)
        );
    }

    public ImmutableSet<Node> getDependencies() {
        return dependencies;
    }

    public ImmutableSet<Node> getLifecycleDependencies() {
        return lifecycleDependencies;
    }

    public ImmutableSet<Node> getFinalizedBy() {
        return finalizedBy;
    }

    public ImmutableSet<Node> getMustRunAfter() {
        return mustRunAfter;
    }

    public ImmutableSet<Node> getShouldRunAfter() {
        return shouldRunAfter;
    }

    /**
     * Returns the five sets in the order in which a task resolves them.
     */
    ImmutableList<ImmutableSet<Node>> inResolveOrder() {
        return ImmutableList.of(dependencies, lifecycleDependencies, finalizedBy, mustRunAfter, shouldRunAfter);
    }

    NodeRelationships map(Function<ImmutableSet<Node>, ImmutableSet<Node>> function) {
        return new NodeRelationships(
            function.apply(dependencies),
            function.apply(lifecycleDependencies),
            function.apply(finalizedBy),
            function.apply(mustRunAfter),
            function.apply(shouldRunAfter)
        );
    }

    @Override
    public String toString() {
        return "dependencies=" + dependencies
            + ", lifecycleDependencies=" + lifecycleDependencies
            + ", finalizedBy=" + finalizedBy
            + ", mustRunAfter=" + mustRunAfter
            + ", shouldRunAfter=" + shouldRunAfter;
    }
}
