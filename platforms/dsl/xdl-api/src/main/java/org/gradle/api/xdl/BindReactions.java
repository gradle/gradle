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
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.gradle.api.Incubating;

/**
 * The container of the repeated {@link BindReaction} annotations of one carrier. The compiler writes it
 * when a carrier has more than one {@code @BindReaction}; a plugin author writes only the
 * {@code @BindReaction} annotations.
 *
 * @since 9.10.0
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Incubating
public @interface BindReactions {
    /**
     * The bindings of the carrier, in the order of the annotations on it.
     *
     * @since 9.10.0
     */
    BindReaction[] value();
}
