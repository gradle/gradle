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

package org.gradle.api.xdl;

import org.gradle.api.Incubating;

// Deliberate: this is an interface of this API and not a `java.util.function.Function`, so that the API stays
// within Gradle's public-API surface.
/**
 * A projection of a {@link ConfigurationNode} to a typed value. {@link ConfigurationNode#asList} and
 * {@link ConfigurationNode#asMap} take one and apply it to each element, key or value node. A leaf
 * accessor such as {@code ConfigurationNode::asString}, or the one-argument {@code from} of a
 * generated value, is one.
 *
 * @param <T> the type of the value that a node maps to
 * @since 9.10.0
 */
@FunctionalInterface
@Incubating
public interface NodeMapper<T> {

    /**
     * The value that {@code node} maps to.
     *
     * @since 9.10.0
     */
    T map(ConfigurationNode node);
}
