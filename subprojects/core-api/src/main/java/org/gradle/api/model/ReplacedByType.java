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

package org.gradle.api.model;

import org.gradle.api.Incubating;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a legacy type with eager properties as replaced by a type with lazy properties.
 * <p>
 * Gradle implements the abstract properties of the legacy type by delegating to the properties with the same name
 * on an instance of the replacement type, which must be provided when the legacy type is instantiated.
 * The legacy type must be an abstract class or interface, and must not declare instance fields or constructors.
 *
 * @since 10.0.0
 */
@Incubating
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface ReplacedByType {
    /**
     * The replacement type.
     *
     * @since 10.0.0
     */
    Class<?> value();

    /**
     * The version of the plugin that will remove the annotated type.
     *
     * @since 10.0.0
     */
    String removedIn();
}
