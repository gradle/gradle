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

package org.gradle.api.tasks.javadoc.internal;

import org.gradle.external.javadoc.StandardJavadocDocletOptions;

import javax.inject.Inject;

/**
 * A copy of the options of a Javadoc task, which the task completes for one run without changing the options the user configured.
 * Create it with {@link org.gradle.api.model.ObjectFactory#newInstance(Class, Object...)}.
 */
public abstract class StandardJavadocDocletOptionsCopy extends StandardJavadocDocletOptions {

    @Inject
    public StandardJavadocDocletOptionsCopy(StandardJavadocDocletOptions original) {
        super(original);
    }
}
