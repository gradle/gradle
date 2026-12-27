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

package org.gradle.xdl.provider

import org.gradle.api.xdl.internal.UniverseCompositionHolder
import org.gradle.internal.service.Provides
import org.gradle.internal.service.ServiceRegistration
import org.gradle.internal.service.ServiceRegistrationProvider
import org.gradle.internal.service.scopes.AbstractGradleModuleServices

/**
 * The registration of the services of the provider in each build. Gradle's `DefaultServiceLocator` finds it through
 * the `GradleModuleServices` entry of this module's `META-INF/services`.
 */
class XdlServices : AbstractGradleModuleServices() {

    override fun registerBuildServices(registration: ServiceRegistration) {
        registration.addProvider(BuildServices)
    }

    private object BuildServices : ServiceRegistrationProvider {
        @Provides
        fun createXdlSchemaRegistryHolder(): XdlSchemaRegistryHolder =
            DefaultXdlSchemaRegistryHolder()

        // The service has the type `UniverseCompositionHolder`, which both sides of the classloader boundary that its
        // doc comment states load as one class.
        @Provides
        fun createUniverseCompositionHolder(): UniverseCompositionHolder =
            DefaultUniverseCompositionHolder()
    }
}
