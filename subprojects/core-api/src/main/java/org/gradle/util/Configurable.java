/*
 * Copyright 2010 the original author or authors.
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

package org.gradle.util;

import groovy.lang.Closure;
import kotlin.internal.LowPriorityInOverloadResolution;
import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.declarative.dsl.model.annotations.HiddenInDefinition;
import org.gradle.internal.Cast;

/**
 * An object that can be configured with a Groovy closure or an action.
 *
 * <p>The type parameter is the type of the object itself.
 * For example, {@link org.gradle.api.NamedDomainObjectContainer} is a {@code Configurable<NamedDomainObjectContainer<T>>}.
 * Implementations must be instances of {@code T}, and the configure methods return the object itself.</p>
 *
 * @param <T> the type of the object itself, which the configure methods return.
 * @since 0.9
 */
@HiddenInDefinition
public interface Configurable<T> {
    /**
     * Configures this object with the given closure.
     *
     * @param cl the closure to configure this object with
     * @return this object
     * @since 0.9
     */
    T configure(Closure cl);

    /**
     * Configures this object with the given action.
     *
     * <p>The action receives this object.
     * Unlike {@link #configure(Closure)}, this method adds no extra DSL, such as configuring elements of a container by name.</p>
     *
     * @param action the action to configure this object with
     * @return this object
     * @since 10.0.0
     */
    @Incubating
    // Kotlin prefers extension functions named configure, which builds declared before this method existed
    @LowPriorityInOverloadResolution
    default T configure(Action<? super T> action) {
        T self = Cast.uncheckedNonnullCast(this);
        action.execute(self);
        return self;
    }
}
