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

import org.gradle.api.internal.cache.StringInterner
import org.gradle.api.internal.changedetection.state.BuildSessionScopeFileTimeStampInspector
import org.gradle.api.internal.changedetection.state.CrossBuildFileHashCache
import org.gradle.api.internal.changedetection.state.FileHasherStatistics
import org.gradle.api.internal.changedetection.state.GradleUserHomeScopeFileTimeStampInspector
import org.gradle.api.internal.changedetection.state.ResourceSnapshotterCacheService
import org.gradle.cache.GlobalCacheLocations
import org.gradle.cache.IndexedCache
import org.gradle.cache.IndexedCacheParameters
import org.gradle.internal.hash.FileHasher
import org.gradle.internal.hash.StreamHasher
import org.gradle.internal.nativeintegration.filesystem.FileSystem
import spock.lang.Specification

class VirtualFileSystemServicesTest extends Specification {
    final CrossBuildFileHashCache store = Mock()
    final Map<String, IndexedCacheParameters<?, ?>> requested = [:]

    def setup() {
        store.createIndexedCache(_, _, _) >> { IndexedCacheParameters<?, ?> parameters, int inMemorySize, boolean shortLived ->
            assert requested.put(parameters.cacheName, parameters) == null
            Stub(IndexedCache)
        }
    }

    def "file hashes in the Gradle user home expire unused entries, resource hashes do not"() {
        given:
        def services = new VirtualFileSystemServices.GradleUserHomeServices()

        when:
        services.createCachingFileHasher(Stub(FileHasherStatistics.Collector), store, Stub(FileSystem), Stub(GradleUserHomeScopeFileTimeStampInspector), Stub(StreamHasher), new StringInterner())
        services.createResourceSnapshotterCacheService(store)

        then:
        requested.keySet() == ["fileHashes", "resourceHashesCache"] as Set
        requested["fileHashes"].unusedEntryExpiryDays == 30
        requested["resourceHashesCache"].unusedEntryExpiryDays == 0
    }

    def "file hashes of the build expire unused entries, resource hashes do not"() {
        given:
        def services = new VirtualFileSystemServices.BuildSessionServices()

        when:
        services.createFileHasher(Stub(GlobalCacheLocations), Stub(BuildSessionScopeFileTimeStampInspector), store, Stub(FileHasher), Stub(FileSystem), Stub(StreamHasher), new StringInterner(), Stub(FileHasherStatistics.Collector))
        services.createResourceSnapshotterCacheService(Stub(GlobalCacheLocations), store, Stub(ResourceSnapshotterCacheService))

        then:
        requested.keySet() == ["fileHashes", "resourceHashesCache"] as Set
        requested["fileHashes"].unusedEntryExpiryDays == 30
        requested["resourceHashesCache"].unusedEntryExpiryDays == 0
    }
}
