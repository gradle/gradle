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

package org.gradle.api.internal.artifacts.ivyservice.ivyresolve.verification.writer

import org.gradle.api.internal.artifacts.DefaultModuleIdentifier
import org.gradle.api.internal.artifacts.ivyservice.ivyresolve.verification.ArtifactVerificationOperation
import org.gradle.api.internal.artifacts.verification.model.Checksum
import org.gradle.api.internal.artifacts.verification.model.ChecksumKind
import org.gradle.api.internal.artifacts.verification.verifier.DependencyVerifier
import org.gradle.internal.component.external.model.DefaultModuleComponentArtifactIdentifier
import org.gradle.internal.component.external.model.DefaultModuleComponentIdentifier
import org.gradle.internal.component.external.model.ModuleComponentArtifactIdentifier
import org.gradle.internal.component.external.model.ModuleComponentFileArtifactIdentifier
import spock.lang.Specification

import java.util.concurrent.atomic.AtomicReference

/**
 * Regression tests for gradle/gradle#40100: on an empty Gradle home the same
 * metadata file can be reported twice in one build, once with the identifier
 * it was downloaded with and once with the identifier decoded from the
 * metadata cache. The two identifiers name the same file but are not equal,
 * so the writer must match a checksum entry to its PGP entry by component
 * and file name instead of by artifact identifier.
 */
class WriteDependencyVerificationFileTest extends Specification {
    private static final String KEY = '6F538074CCEBF35F28AF9B066A0975F8B1127B83'
    private static final String SHA256 = '5e1ed156cb8d38b61e2ccc546dbd8b2bde778367eb298f8875bd820fbfd0b0f2'
    private static final String POM = 'kotlin-compiler-runner-2.4.0.pom'

    def "does not write a reason-less sha256 for a PGP-verified metadata file reported with two different artifact ids"() {
        given:
        def component = component()
        def downloadId = downloadArtifactId(component)
        def cacheId = cacheArtifactId(component)
        def file = new File(POM)

        // The premise of #40100: same component, same file name, but the
        // identifiers are not equal because their file paths differ.
        assert downloadId.destinationFileName == cacheId.destinationFileName
        assert !downloadId.equals(cacheId)

        def pgpDownload = pgpEntry(downloadId, file).addVerifiedKey(KEY)
        def pgpCache = pgpEntry(cacheId, file).addVerifiedKey(KEY)
        def shaDownload = checksumEntry(downloadId, file)
        def shaCache = checksumEntry(cacheId, file)

        when:
        def verifier = writeEntries(pgpDownload, pgpCache, shaDownload, shaCache)

        then:
        checksumsFor(verifier, POM).empty
        artifactFor(verifier, POM).trustedPgpKeys*.keyId == [KEY]
    }

    def "writes a sha256 with a reason when PGP verification failed for both ids"() {
        given:
        def component = component()
        def downloadId = downloadArtifactId(component)
        def cacheId = cacheArtifactId(component)
        def file = new File(POM)

        def pgpDownload = pgpEntry(downloadId, file)
        pgpDownload.fail('DEADBEEFDEADBEEF')
        def pgpCache = pgpEntry(cacheId, file)
        pgpCache.fail('DEADBEEFDEADBEEF')

        when:
        def verifier = writeEntries(pgpDownload, pgpCache, checksumEntry(downloadId, file), checksumEntry(cacheId, file))

        then:
        def checksums = checksumsFor(verifier, POM)
        checksums.size() == 1
        checksums[0].kind == ChecksumKind.sha256
        checksums[0].value == SHA256
        checksums[0].reason == 'PGP signature verification failed!'
    }

    def "writes a sha256 for a checksum entry unrelated to the previous PGP entry"() {
        given:
        def component = component()
        def jarFile = new File('kotlin-compiler-runner-2.4.0.jar')
        def jarId = new DefaultModuleComponentArtifactIdentifier(component, 'kotlin-compiler-runner', 'jar', 'jar')

        def pgpPom = pgpEntry(downloadArtifactId(component), new File(POM)).addVerifiedKey(KEY)
        def shaJar = new ChecksumEntry(jarId, ArtifactVerificationOperation.ArtifactKind.REGULAR, jarFile, ChecksumKind.sha256)
        shaJar.checksum = SHA256

        when:
        def verifier = writeEntries(pgpPom, shaJar)

        then:
        def checksums = checksumsFor(verifier, 'kotlin-compiler-runner-2.4.0.jar')
        checksums.size() == 1
        checksums[0].reason == null
    }

    def "does not write a sha256 when the same artifact id is reported twice"() {
        given:
        def component = component()
        def downloadId = downloadArtifactId(component)
        def file = new File(POM)

        def pgpFirst = pgpEntry(downloadId, file).addVerifiedKey(KEY)
        def pgpSecond = pgpEntry(downloadArtifactId(component), file).addVerifiedKey(KEY)

        when:
        def verifier = writeEntries(pgpFirst, pgpSecond, checksumEntry(downloadId, file), checksumEntry(downloadId, file))

        then:
        checksumsFor(verifier, POM).empty
    }

    private DependencyVerifier writeEntries(VerificationEntry... entries) {
        def writer = new WriteDependencyVerificationFile(new File('verification-metadata.xml'), null, null, ['pgp', 'sha256'], null, null, false, false)
        def previous = new AtomicReference<PgpEntry>()
        entries.each { writer.registerEntryToBuilder(it, previous) }
        writer.buildVerifier()
    }

    private static DefaultModuleComponentIdentifier component() {
        new DefaultModuleComponentIdentifier(
            DefaultModuleIdentifier.newId('org.jetbrains.kotlin', 'kotlin-compiler-runner'),
            '2.4.0'
        )
    }

    /**
     * The identifier a metadata file is downloaded with: built from the
     * artifact name, type and extension, its file path is just the file name.
     */
    private static DefaultModuleComponentArtifactIdentifier downloadArtifactId(DefaultModuleComponentIdentifier component) {
        new DefaultModuleComponentArtifactIdentifier(component, 'kotlin-compiler-runner', 'pom', 'pom')
    }

    /**
     * The identifier the same metadata file is read back with from the
     * persistent cache: built from the repository-relative URL path, so its
     * file path differs from the download identifier's.
     */
    private static ModuleComponentFileArtifactIdentifier cacheArtifactId(DefaultModuleComponentIdentifier component) {
        new ModuleComponentFileArtifactIdentifier(
            component,
            POM,
            'org/jetbrains/kotlin/kotlin-compiler-runner/2.4.0/' + POM
        )
    }

    private static PgpEntry pgpEntry(ModuleComponentArtifactIdentifier id, File file) {
        new PgpEntry(id, ArtifactVerificationOperation.ArtifactKind.METADATA, file, null)
    }

    private static ChecksumEntry checksumEntry(ModuleComponentArtifactIdentifier id, File file) {
        def entry = new ChecksumEntry(id, ArtifactVerificationOperation.ArtifactKind.METADATA, file, ChecksumKind.sha256)
        entry.checksum = SHA256
        entry
    }

    private static List<Checksum> checksumsFor(DependencyVerifier verifier, String artifactName) {
        artifactFor(verifier, artifactName)?.checksums ?: []
    }

    private static artifactFor(DependencyVerifier verifier, String artifactName) {
        verifier.verificationMetadata
            .collectMany { it.artifactVerifications }
            .find { it.artifactName == artifactName }
    }
}
