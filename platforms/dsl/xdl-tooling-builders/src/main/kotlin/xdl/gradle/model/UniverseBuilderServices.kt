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

package xdl.gradle.model

import org.gradle.internal.service.Provides
import org.gradle.internal.service.ServiceRegistration
import org.gradle.internal.service.ServiceRegistrationProvider
import org.gradle.internal.service.scopes.AbstractGradleModuleServices
import org.gradle.tooling.provider.model.internal.BuildScopeToolingModelBuilderRegistryAction

/**
 * The registration of the two model builders of a sync in the build-scoped tooling model registry of each build of a
 * build tree, `buildSrc` and included builds among them. Gradle's `DefaultServiceLocator` finds it through the
 * `GradleModuleServices` entry of this module's `META-INF/services`.
 *
 * A model request for a project finds a builder in the registry of the project, which delegates to the registry of its
 * build. So the builders serve the root project of each build and every project of it.
 *
 * Deliberate: the registration builds the two builders and does nothing else. Gradle runs it when it creates the
 * registry of a build, and a builder reads no schema, no file and no service until a client requests its model.
 */
class UniverseBuilderServices : AbstractGradleModuleServices() {

    override fun registerBuildServices(registration: ServiceRegistration) {
        registration.addProvider(BuildScopeToolingServices)
    }

    private object BuildScopeToolingServices : ServiceRegistrationProvider {
        @Provides
        fun createUniverseBuilderRegistryAction(): BuildScopeToolingModelBuilderRegistryAction =
            BuildScopeToolingModelBuilderRegistryAction { registry ->
                registry.register(MultiverseFragmentBuilder())
                registry.register(SchemaSourcesModelBuilder())
            }
    }
}
