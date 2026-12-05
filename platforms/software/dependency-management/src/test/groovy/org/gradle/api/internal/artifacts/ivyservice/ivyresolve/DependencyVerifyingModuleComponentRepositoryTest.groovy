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

package org.gradle.api.internal.artifacts.ivyservice.ivyresolve

import org.gradle.api.internal.artifacts.DefaultModuleIdentifier
import org.gradle.api.internal.artifacts.ivyservice.ivyresolve.verification.ArtifactVerificationOperation
import org.gradle.internal.Factory
import org.gradle.internal.component.external.model.DefaultModuleComponentArtifactIdentifier
import org.gradle.internal.component.external.model.DefaultModuleComponentArtifactMetadata
import org.gradle.internal.component.external.model.DefaultModuleComponentIdentifier
import org.gradle.internal.component.external.model.UrlBackedArtifactMetadata
import org.gradle.internal.component.model.DefaultIvyArtifactName
import org.gradle.internal.component.model.ImmutableModuleSources
import org.gradle.internal.resolve.result.BuildableArtifactFileResolveResult
import org.gradle.internal.resolve.result.DefaultBuildableArtifactFileResolveResult
import spock.lang.Issue
import spock.lang.Specification

class DependencyVerifyingModuleComponentRepositoryTest extends Specification {
    def localAccess = Mock(ModuleComponentRepositoryAccess)
    def remoteAccess = Mock(ModuleComponentRepositoryAccess)
    def delegate = Mock(ModuleComponentRepository) {
        getId() >> "repo-id"
        getName() >> "repo"
        getLocalAccess() >> localAccess
        getRemoteAccess() >> remoteAccess
    }
    def operation = Mock(ArtifactVerificationOperation)
    def componentId = DefaultModuleComponentIdentifier.newId(DefaultModuleIdentifier.newId("com.example", "producer"), "1.0")
    def moduleSources = ImmutableModuleSources.of()

    @Issue("https://github.com/gradle/gradle/issues/39881")
    def "fetches signature as UrlBackedArtifactMetadata for url-backed artifact '#relativeUrl'"() {
        given:
        def repository = new DependencyVerifyingModuleComponentRepository(delegate, operation, true)
        def artifact = new UrlBackedArtifactMetadata(componentId, fileName, relativeUrl)
        def artifactFile = new File(fileName)
        def signatureFile = new File("${fileName}.asc")
        def result = new DefaultBuildableArtifactFileResolveResult()
        Factory<File> capturedSignatureFactory = null

        when:
        repository.remoteAccess.resolveArtifact(artifact, moduleSources, result)

        then:
        1 * remoteAccess.resolveArtifact(artifact, moduleSources, result) >> { args ->
            args[2].resolved(artifactFile)
        }
        1 * operation.onArtifact(ArtifactVerificationOperation.ArtifactKind.REGULAR, artifact.id, artifactFile, _ as Factory, "repo", "repo-id") >> { args ->
            capturedSignatureFactory = args[3]
        }

        when:
        def resolvedSignature = capturedSignatureFactory.create()

        then:
        1 * localAccess.resolveArtifact({ UrlBackedArtifactMetadata sig ->
            sig.componentId == componentId &&
                sig.fileName == "${fileName}.asc" &&
                sig.relativeUrl == "${relativeUrl}.asc"
        }, moduleSources, _ as BuildableArtifactFileResolveResult)
        1 * remoteAccess.resolveArtifact({ UrlBackedArtifactMetadata sig ->
            sig.componentId == componentId &&
                sig.fileName == "${fileName}.asc" &&
                sig.relativeUrl == "${relativeUrl}.asc"
        }, moduleSources, _ as BuildableArtifactFileResolveResult) >> { args ->
            args[2].resolved(signatureFile)
        }
        resolvedSignature == signatureFile

        where:
        fileName                    | relativeUrl
        "producer-1.0.tar.gz"       | "producer-1.0.tar.gz"
        "producer-1.0.kar.xz"       | "producer-1.0.kar.xz"
        "producer-1.0-linux.kar.xz" | "producer-1.0-linux.kar.xz"
        "producer-1.0.tar.gz"       | "nested/producer-1.0.tar.gz"
        "foo.klib"                  | "foo-linux64-1.0.klib"
    }

    def "fetches signature using IvyArtifactName for coordinate-backed artifact with extension '#ext'"() {
        given:
        def repository = new DependencyVerifyingModuleComponentRepository(delegate, operation, true)
        def artifactName = new DefaultIvyArtifactName("producer", ext, ext, classifier)
        def artifact = new DefaultModuleComponentArtifactMetadata(componentId, artifactName)
        def artifactFile = new File(artifact.id.destinationFileName)
        def signatureFile = new File("${artifact.id.destinationFileName}.asc")
        def result = new DefaultBuildableArtifactFileResolveResult()
        Factory<File> capturedSignatureFactory = null

        when:
        repository.remoteAccess.resolveArtifact(artifact, moduleSources, result)

        then:
        1 * remoteAccess.resolveArtifact(artifact, moduleSources, result) >> { args ->
            args[2].resolved(artifactFile)
        }
        1 * operation.onArtifact(ArtifactVerificationOperation.ArtifactKind.REGULAR, artifact.id, artifactFile, _ as Factory, "repo", "repo-id") >> { args ->
            capturedSignatureFactory = args[3]
        }

        when:
        def resolvedSignature = capturedSignatureFactory.create()

        then:
        1 * localAccess.resolveArtifact(_, moduleSources, _ as BuildableArtifactFileResolveResult)
        1 * remoteAccess.resolveArtifact({
            it.id instanceof DefaultModuleComponentArtifactIdentifier &&
                it.name.name == "producer" &&
                it.name.type == "asc" &&
                it.name.extension == "${ext}.asc" &&
                it.name.classifier == classifier &&
                it.id.destinationFileName == expectedSignatureFileName
        }, moduleSources, _ as BuildableArtifactFileResolveResult) >> { args ->
            args[2].resolved(signatureFile)
        }
        resolvedSignature == signatureFile

        where:
        ext      | classifier | expectedSignatureFileName
        "jar"    | null       | "producer-1.0.jar.asc"
        "tar.gz" | null       | "producer-1.0.tar.gz.asc"
        "kar.xz" | "linux"    | "producer-1.0-linux.kar.xz.asc"
    }

    def "does not fetch signature when signature verification is disabled"() {
        given:
        def repository = new DependencyVerifyingModuleComponentRepository(delegate, operation, false)
        def artifact = new UrlBackedArtifactMetadata(componentId, "producer-1.0.tar.gz", "producer-1.0.tar.gz")
        def artifactFile = new File("producer-1.0.tar.gz")
        def result = new DefaultBuildableArtifactFileResolveResult()
        Factory<File> capturedSignatureFactory = null

        when:
        repository.remoteAccess.resolveArtifact(artifact, moduleSources, result)

        then:
        1 * remoteAccess.resolveArtifact(artifact, moduleSources, result) >> { args ->
            args[2].resolved(artifactFile)
        }
        1 * operation.onArtifact(ArtifactVerificationOperation.ArtifactKind.REGULAR, artifact.id, artifactFile, _ as Factory, "repo", "repo-id") >> { args ->
            capturedSignatureFactory = args[3]
        }

        when:
        def resolvedSignature = capturedSignatureFactory.create()

        then:
        0 * localAccess.resolveArtifact(_, _, _)
        0 * remoteAccess.resolveArtifact(_, _, _)
        resolvedSignature == null
    }
}
