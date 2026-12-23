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

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.gradle.api.Incubating;

/**
 * The binding of a {@link Reaction} class to the plugin class it annotates, the reaction's carrier. The
 * runtime registers the reactions of a carrier when the build applies the plugin, so only the reactions
 * of the applied plugins fire. A carrier has one annotation for each reaction.
 *
 * @since 9.10.0
 */
@Repeatable(BindReactions.class)
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Incubating
public @interface BindReaction {
    /**
     * The reaction class. It has a zero-argument constructor, since the runtime constructs the instances.
     *
     * @since 9.10.0
     */
    Class<? extends Reaction<?, ?>> value();
}
