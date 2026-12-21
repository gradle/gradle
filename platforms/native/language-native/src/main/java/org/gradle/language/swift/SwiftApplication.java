/*
 * Copyright 2017 the original author or authors.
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

package org.gradle.language.swift;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.provider.Provider;
import org.gradle.language.ComponentDependencies;

/**
 * Configuration for a Swift application, defining the source files that make up the application plus other settings.
 *
 * <p>An instance of this type is added as a project extension by the Swift application plugin.</p>
 *
 * @since 4.2
 */
public interface SwiftApplication extends ProductionSwiftComponent {
    /**
     * {@inheritDoc}
     */
    @Override
    Provider<? extends SwiftExecutable> getDevelopmentBinary();

    /**
     * Configures the dependencies of this application.
     *
     * @since 10.0.0
     */
    @Incubating
    void dependencies(Action<? super ComponentDependencies> action);
}
