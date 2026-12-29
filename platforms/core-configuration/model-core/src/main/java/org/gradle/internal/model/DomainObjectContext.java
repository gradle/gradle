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
package org.gradle.internal.model;

import org.gradle.api.Describable;
import org.gradle.internal.Describables;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;
import org.gradle.util.Path;

/**
 * Models and controls access to an abstract set of related mutable objects.
 */
@ServiceScope({Scope.Build.class, Scope.Project.class})
public interface DomainObjectContext {

    /**
     * A domain object context modeling no mutable state.
     */
    DomainObjectContext NONE = new DomainObjectContext() {

        private final Describable displayName = Describables.of("none");

        @Override
        public Path getBuildPath() {
            return Path.ROOT;
        }

        @Override
        public ModelContainer<?> getModel() {
            return ModelContainer.EMPTY;
        }

        @Override
        public Describable getDisplayName() {
            return displayName;
        }

    };

    /**
     * The identity of the build that this context belongs to.
     */
    Path getBuildPath();

    /**
     * The container that holds the model for this context, to allow synchronized access to the model.
     */
    ModelContainer<?> getModel();

    /**
     * A description of this domain object context.
     */
    Describable getDisplayName();

}
