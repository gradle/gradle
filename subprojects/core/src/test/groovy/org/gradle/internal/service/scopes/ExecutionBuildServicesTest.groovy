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

package org.gradle.internal.service.scopes

import org.gradle.api.internal.cache.CacheConfigurationsInternal
import org.gradle.api.internal.provider.Providers
import org.gradle.cache.CacheBuilder
import org.gradle.cache.CleanupFrequency
import org.gradle.cache.PersistentCache
import org.gradle.cache.internal.DefaultCacheCleanupStrategyFactory
import org.gradle.cache.scopes.BuildScopedCacheBuilderFactory
import org.gradle.internal.operations.BuildOperationRunner
import spock.lang.Specification

class ExecutionBuildServicesTest extends Specification {
    def "execution history is cleaned up with the configured frequency"() {
        given:
        def cacheConfigurations = Stub(CacheConfigurationsInternal) {
            getCleanupFrequency() >> Providers.of(CleanupFrequency.NEVER)
        }
        def cacheBuilder = Mock(CacheBuilder)
        def cacheBuilderFactory = Stub(BuildScopedCacheBuilderFactory) {
            createCacheBuilder("executionHistory") >> cacheBuilder
        }

        when:
        new ExecutionBuildServices().createCacheAccess(cacheBuilderFactory, new DefaultCacheCleanupStrategyFactory(Stub(BuildOperationRunner)), cacheConfigurations)

        then:
        _ * cacheBuilder.withDisplayName(_) >> cacheBuilder
        _ * cacheBuilder.withInitialLockMode(_) >> cacheBuilder
        1 * cacheBuilder.withCleanupStrategy({ it.cleanupFrequency == CleanupFrequency.NEVER }) >> cacheBuilder
        1 * cacheBuilder.open() >> Stub(PersistentCache)
    }
}
