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

package org.gradle.integtests.resolve.ivy

import org.gradle.integtests.fixtures.AbstractDependencyResolutionTest
import org.gradle.test.fixtures.ivy.IvyFileRepository
import spock.lang.Issue

/**
 * Resolution of Gradle Module Metadata from repositories whose layout is not the Maven layout.
 *
 * <p>The files declared by Gradle Module Metadata are addressed by a name that is relative to the
 * module version directory, which is derived from the repository's artifact pattern. These tests
 * cover patterns where that directory is not {@code [organisation]/[module]/[revision]}.
 */
@Issue("https://github.com/gradle/gradle/issues/33674")
class IvyCustomPatternGradleMetadataResolveIntegrationTest extends AbstractDependencyResolutionTest {

    private static final String DIR_PATTERN = '[organisation]/releases/download/v[revision]'

    def "can resolve Gradle module metadata from a non-Maven layout (m2compatible: #m2compatible, file name pattern: #fileNamePattern)"() {
        given:
        def repo = repository(m2compatible, fileNamePattern)
        repo.module('org.example', 'lib', '1.2').withModuleMetadata().publish()

        and:
        buildFile << buildScriptResolving(repo, m2compatible)

        when:
        succeeds 'retrieve'

        then:
        file('libs').assertHasDescendants(expectedFileName)

        where:
        m2compatible | fileNamePattern                                       | expectedFileName
        false        | '[artifact]-[revision](-[classifier])(.[ext])'        | 'lib-1.2.jar'
        true         | '[artifact]-[revision](-[classifier])(.[ext])'        | 'lib-1.2.jar'
        false        | '[module]-[revision].[ext]'                           | 'lib-1.2.jar'
        true         | '[module]-[revision].[ext]'                           | 'lib-1.2.jar'
        false        | '[module]-[revision](-[classifier]).[ext]'            | 'lib-1.2.jar'
        true         | '[module]-[revision](-[classifier]).[ext]'            | 'lib-1.2.jar'
        false        | 'prefix-[artifact]-[revision](-[classifier])(.[ext])' | 'prefix-lib-1.2.jar'
        true         | 'prefix-[artifact]-[revision](-[classifier])(.[ext])' | 'prefix-lib-1.2.jar'
    }

    def "fails with a helpful message when the file name part of the pattern has no artifact or module token (m2compatible: #m2compatible)"() {
        given:
        def repo = repository(m2compatible, 'release-[revision].[ext]')
        repo.module('org.example', 'lib', '1.2').withModuleMetadata().publish()

        and:
        buildFile << buildScriptResolving(repo, m2compatible)

        when:
        fails 'retrieve'

        then:
        failureCauseContains("the file name part of the pattern must contain a non-optional [artifact] or [module] token")

        where:
        m2compatible << [false, true]
    }

    def "can resolve files with a classifier from the layout of the reproducer (m2compatible: #m2compatible)"() {
        given:
        def repo = repository(m2compatible, '[module]-[revision](-[classifier]).[ext]')
        repo.module('org.example', 'lib', '1.2').artifact().artifact(classifier: 'sources').withModuleMetadata().publish()

        and:
        buildFile << buildScriptResolving(repo, m2compatible, [
            "${DIR_PATTERN}/[module]-[revision].[ext]",
            "${DIR_PATTERN}/[module]-[revision](-[classifier]).[ext]",
        ])

        when:
        succeeds 'retrieve'

        then:
        file('libs').assertHasDescendants('lib-1.2.jar', 'lib-1.2-sources.jar')

        where:
        m2compatible << [false, true]
    }

    def "fails with a helpful message when the directory part of the pattern has a token that a module version does not define (m2compatible: #m2compatible)"() {
        given:
        // the module metadata file is found at the location of the 'module' type, the other files are not
        def repo = new IvyFileRepository(file('repo'), m2compatible, '[organisation]/[module]/[revision]/modules', 'ivy-[revision].xml', '[artifact]-[revision](-[classifier])(.[ext])')
        repo.module('org.example', 'lib', '1.2').withModuleMetadata().publish()

        and:
        buildFile << buildScriptResolving(repo, m2compatible, ['[organisation]/[module]/[revision]/[type]s/[artifact]-[revision](-[classifier])(.[ext])'])

        when:
        fails 'retrieve'

        then:
        failureCauseContains("the directory part of the pattern contains the [type] token, which a module version does not define")

        where:
        m2compatible << [false, true]
    }

    private IvyFileRepository repository(boolean m2compatible, String fileNamePattern) {
        return new IvyFileRepository(file('repo'), m2compatible, DIR_PATTERN, 'ivy-[revision].xml', fileNamePattern)
    }

    private static String buildScriptResolving(IvyFileRepository repo, boolean m2compatible, List<String> artifactPatterns = [repo.baseArtifactPattern]) {
        return """
            repositories {
                ivy {
                    url = '${repo.uri}'
                    patternLayout {
                        ${artifactPatterns.collect { "artifact '${it}'" }.join('\n                        ')}
                        m2compatible = ${m2compatible}
                    }
                    metadataSources {
                        gradleMetadata()
                    }
                }
            }
            configurations {
                conf
            }
            dependencies {
                conf 'org.example:lib:1.2'
            }
            task retrieve(type: Sync) {
                from configurations.conf
                into 'libs'
            }
        """
    }
}
