/*
 * Copyright 2011 the original author or authors.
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
package org.gradle.plugins.ide.api;

import groovy.lang.Closure;
import org.gradle.api.Action;
import org.gradle.internal.MutableActionSet;
import org.gradle.util.internal.ConfigureUtil;

/**
 * Holds the {@code beforeMerged} and {@code whenMerged} hooks of an IDE model.
 * <p>
 * For examples see docs for {@link org.gradle.plugins.ide.eclipse.model.EclipseProject}
 * or {@link org.gradle.plugins.ide.eclipse.model.EclipseClasspath}.
 * @since 1.0
 */
public class FileContentMerger {

    private MutableActionSet whenMerged = new MutableActionSet();
    private MutableActionSet beforeMerged = new MutableActionSet();

    /**
     * Returns the when merged.
     *
     * @since 1.0
     */
    public MutableActionSet getWhenMerged() {
        return whenMerged;
    }

    /**
     * Sets the when merged.
     *
     * @since 3.5
     */
    public void setWhenMerged(MutableActionSet whenMerged) {
        this.whenMerged = whenMerged;
    }

    /**
     * Returns the before merged.
     *
     * @since 1.0
     */
    public MutableActionSet getBeforeMerged() {
        return beforeMerged;
    }

    /**
     * Sets the before merged.
     *
     * @since 3.5
     */
    public void setBeforeMerged(MutableActionSet beforeMerged) {
        this.beforeMerged = beforeMerged;
    }


    /**
     * Adds an action to be called with the empty domain object, before gradle build information is merged.
     * <p>
     * This is advanced api that gives access to internal implementation.
     * <p>
     * For examples see docs for {@link org.gradle.plugins.ide.eclipse.model.EclipseProject}
     * or {@link org.gradle.plugins.ide.eclipse.model.EclipseClasspath}.
     *
     * @param action The action to execute.
     * @since 3.0
     */
    @SuppressWarnings("unchecked")
    public void beforeMerged(Action<?> action) {
        beforeMerged.add(action);
    }

    /**
     * Adds an action to be called with the fully populated domain object, after gradle build information is merged.
     * <p>
     * This is advanced api that gives access to internal implementation.
     * Use it only to tackle some tricky edge cases.
     * <p>
     * For examples see docs for {@link org.gradle.plugins.ide.eclipse.model.EclipseProject}
     * or {@link org.gradle.plugins.ide.eclipse.model.EclipseClasspath}.
     *
     * @param action The action to execute.
     * @since 3.0
     */
    @SuppressWarnings("unchecked")
    public void whenMerged(Action<?> action) {
        whenMerged.add(action);
    }

    /**
     * Adds a closure to be called with the empty domain object, before gradle build information is merged.
     * <p>
     * This is advanced api that gives access to internal implementation.
     * <p>
     * For examples see docs for {@link org.gradle.plugins.ide.eclipse.model.EclipseProject}
     * or {@link org.gradle.plugins.ide.eclipse.model.EclipseClasspath}.
     *
     * @param closure The closure to execute.
     * @since 1.0
     */
    @SuppressWarnings("unchecked")
    public void beforeMerged(Closure closure) {
        beforeMerged.add(ConfigureUtil.configureUsing(closure));
    }

    /**
     * Adds a closure to be called with the fully populated domain object, after gradle build information is merged.
     * <p>
     * This is advanced api that gives access to internal implementation.
     * Use it only to tackle some tricky edge cases.
     * <p>
     * For examples see docs for {@link org.gradle.plugins.ide.eclipse.model.EclipseProject}
     * or {@link org.gradle.plugins.ide.eclipse.model.EclipseClasspath}.
     *
     * @param closure The closure to execute.
     * @since 1.0
     */
    @SuppressWarnings("unchecked")
    public void whenMerged(Closure closure) {
        whenMerged.add(ConfigureUtil.configureUsing(closure));
    }
}
