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

package org.gradle.internal.resource.local.ivy

import org.gradle.api.internal.artifacts.DefaultModuleIdentifier
import org.gradle.api.internal.artifacts.repositories.resolver.M2ResourcePattern
import org.gradle.api.internal.artifacts.repositories.resolver.MavenPattern
import org.gradle.internal.component.external.model.DefaultModuleComponentArtifactMetadata
import org.gradle.internal.component.external.model.DefaultModuleComponentIdentifier
import org.gradle.internal.component.model.DefaultIvyArtifactName
import org.gradle.internal.hash.ChecksumService
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.util.UsesNativeServices
import org.junit.Rule
import spock.lang.Specification

@UsesNativeServices
class PatternBasedLocallyAvailableResourceFinderTest extends Specification {
    @Rule
    TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def finder = new PatternBasedLocallyAvailableResourceFinder(tmpDir.testDirectory, new M2ResourcePattern(MavenPattern.M2_PATTERN), Stub(ChecksumService))

    def "has a candidate for the file that the pattern locates"() {
        tmpDir.file("group/lib/1.0/lib-1.0.jar").createFile()

        expect:
        !finder.findCandidates(artifact("lib")).isNone()
    }

    def "has no candidate for an artifact whose name is a path"() {
        tmpDir.file("group/lib/sibling/file-1.0.jar").createFile()

        expect:
        finder.findCandidates(artifact("../sibling/file")).isNone()
    }

    private static artifact(String name) {
        def id = DefaultModuleComponentIdentifier.newId(DefaultModuleIdentifier.newId("group", "lib"), "1.0")
        new DefaultModuleComponentArtifactMetadata(id, new DefaultIvyArtifactName(name, "jar", "jar"))
    }
}
