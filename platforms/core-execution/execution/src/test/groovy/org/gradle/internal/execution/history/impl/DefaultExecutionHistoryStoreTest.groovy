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

package org.gradle.internal.execution.history.impl

import com.google.common.collect.Interners
import org.gradle.cache.CacheDecorator
import org.gradle.cache.IndexedCache
import org.gradle.cache.PersistentCache
import org.gradle.cache.internal.InMemoryCacheDecoratorFactory
import org.gradle.internal.hash.ClassLoaderHierarchyHasher
import spock.lang.Specification

class DefaultExecutionHistoryStoreTest extends Specification {
    def "expires unused entries"() {
        given:
        def cache = Mock(PersistentCache)
        def decoratorFactory = Stub(InMemoryCacheDecoratorFactory) {
            decorator(_, _) >> Stub(CacheDecorator)
        }

        when:
        new DefaultExecutionHistoryStore({ cache }, decoratorFactory, Interners.newStrongInterner(), Stub(ClassLoaderHierarchyHasher))

        then:
        1 * cache.createIndexedCache({ it.cacheName == "executionHistory" && it.unusedEntryExpiryDays == 30 }) >> Stub(IndexedCache)
    }
}
