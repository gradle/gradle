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

package org.gradle.api.internal.tasks.javadoc;

import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.workers.WorkParameters;

/**
 * The parameters of one javadoc invocation in a worker process.
 */
public interface JavadocWorkParameters extends WorkParameters {

    /**
     * The javadoc command line without the launcher's {@code -J} flags, which are JVM arguments of the worker process instead.
     */
    ListProperty<String> getArguments();

    /**
     * Whether javadoc loads a doclet or taglets from a doclet path or a taglet path, in class loaders that it does not close.
     */
    Property<Boolean> getLoadsDocletsOrTaglets();
}
