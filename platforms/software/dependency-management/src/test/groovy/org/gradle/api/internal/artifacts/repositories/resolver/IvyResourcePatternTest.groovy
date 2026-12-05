/*
 * Copyright 2012 the original author or authors.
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

package org.gradle.api.internal.artifacts.repositories.resolver

import org.gradle.api.InvalidUserDataException
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.repositories.IvyArtifactRepository
import org.gradle.api.internal.artifacts.DefaultModuleIdentifier
import org.gradle.internal.component.external.model.DefaultModuleComponentArtifactIdentifier
import org.gradle.internal.component.external.model.DefaultModuleComponentArtifactMetadata
import org.gradle.internal.component.external.model.DefaultModuleComponentIdentifier
import org.gradle.internal.component.external.model.ModuleComponentArtifactMetadata
import org.gradle.internal.component.model.DefaultIvyArtifactName
import spock.lang.Specification

import static org.gradle.internal.component.external.model.DefaultModuleComponentIdentifier.newId

class IvyResourcePatternTest extends Specification {
    def "description does not include the user info of the URI"() {
        def pattern = new IvyResourcePattern(new URI("http://user:secret@host/repo"), "[organisation]/[module]/[revision]")

        expect:
        pattern.toString() == "Ivy pattern 'http://***@host/repo/[organisation]/[module]/[revision]'"
        pattern.pattern == "http://user:secret@host/repo/[organisation]/[module]/[revision]"
    }

    def "can construct from URI and pattern"() {
        expect:
        new IvyResourcePattern(new URI(uri), pattern).pattern == expectedPattern

        where:
        uri                | pattern            | expectedPattern
        "http://host/"     | "a/[revision]/c"   | "http://host/a/[revision]/c"
        "http://host"      | "a/b/c"            | "http://host/a/b/c"
        "http://host/"     | "/a/b/c"           | "http://host/a/b/c"
        "http://host/"     | ""                 | "http://host/"
        "http://host"      | ""                 | "http://host"
        "http://host/"     | "/"                | "http://host/"
        "http://host/repo" | "query?[revision]" | "http://host/repo/query%3F[revision]"
    }

    def "substitutes artifact attributes into pattern"() {
        def pattern = new IvyResourcePattern("prefix/[organisation]-[module]/[revision]/[type]s/[revision]/[artifact].[ext]")
        def artifact = artifact(group, module, version)

        expect:
        pattern.getLocation(artifact).path == expectedPath

        where:
        group       | module     | version | expectedPath
        "group"     | "projectA" | "1.2"   | 'prefix/group-projectA/1.2/ivys/1.2/ivy.xml'
        "org.group" | "projectA" | "1.2"   | 'prefix/org.group-projectA/1.2/ivys/1.2/ivy.xml'
        "##??::"    | "projectA" | "1.2"   | 'prefix/##??::-projectA/1.2/ivys/1.2/ivy.xml'
    }

    def "determines artifact location by substituting artifact attributes into pattern and resolving relative to base URI"() {
        def pattern = new IvyResourcePattern(new URI('http://server/repo'), "lookup/[organisation]-[module]/[revision]/[type]s/[revision]/[artifact].[ext]")
        def artifact = artifact(group, module, version)

        expect:
        pattern.getLocation(artifact).uri == new URI(expectedUri)

        where:
        group       | module     | version | expectedUri
        "group"     | "projectA" | "1.2"   | 'http://server/repo/lookup/group-projectA/1.2/ivys/1.2/ivy.xml'
        "org.group" | "projectA" | "1.2"   | 'http://server/repo/lookup/org.group-projectA/1.2/ivys/1.2/ivy.xml'
        "#?: %12"   | "projectA" | "1.2"   | 'http://server/repo/lookup/%23%3F:%20%2512-projectA/1.2/ivys/1.2/ivy.xml'
    }

    def "substitutes attributes into pattern to determine version list pattern"() {
        def pattern = new IvyResourcePattern("prefix/[organisation]-[module]/[revision]/[type]s/[revision]/[artifact].[ext]")
        def ivyName = new DefaultIvyArtifactName("ivy", "ivy", "xml")
        def moduleId = new DefaultModuleIdentifier(group, module)

        expect:
        pattern.toVersionListPattern(moduleId, ivyName).path == expectedPath

        where:
        group       | module     | expectedPath
        "group"     | "projectA" | 'prefix/group-projectA/[revision]/ivys/[revision]/ivy.xml'
        "org.group" | "projectA" | 'prefix/org.group-projectA/[revision]/ivys/[revision]/ivy.xml'
    }

    def "computes root path"() {
        expect:
        new IvyResourcePattern(pattern).toRootPath().path == expectedPath

        where:
        pattern                                                                 | expectedPath
        'prefix/[organisation]/[module]/[revision]/[artifact]-[revision].[ext]' | 'prefix/'
        'prefix/dir/lib-[module]/[artifact]-[revision].[ext]'                   | 'prefix/dir/'
        '/prefix/(lib-[module]/)[artifact]-[revision].[ext]'                    | '/prefix/'
        '[organisation]/[module]/[artifact]-[revision].[ext]'                   | ''
        'prefix/dir/file.txt'                                                   | 'prefix/dir/'
        '/work (old)/repo/[module]/[artifact]-[revision].[ext]'                 | '/work (old)/repo/'
        '/a(b)/(lib-[module]/)[artifact]-[revision].[ext]'                      | '/a(b)/'
        '/a(b)/repo/file.txt'                                                   | '/a(b)/repo/'
        '/prefix/(opt/[module]/)[artifact]-[revision].[ext]'                    | '/prefix/'
        '/a(b)/(opt/dir/[module]/)[artifact]-[revision].[ext]'                  | '/a(b)/'
    }

    def "computes module version path"() {
        def ivyPattern = new IvyResourcePattern(pattern)
        def moduleId = newModuleComponentIdentifier(id)

        expect:
        ivyPattern.toModuleVersionPath(moduleId).path == expectedPath

        where:
        id                              | pattern                                                                                  | expectedPath
        'org.gradle:test:1.0'           | 'prefix/[organisation]/[module]/[revision]/[artifact]-[revision](-[classifier])(.[ext])' | 'prefix/org.gradle/test/1.0'
        'org.gradle:test:1.1'           | 'prefix/[organisation]/[module]/[revision]/[artifact]-[revision]-artifact.bin'           | 'prefix/org.gradle/test/1.1'
        'org.gradle:test:1.2'           | 'repo/[organisation]-[module]-[revision]/[artifact]-[revision]-artifact.bin'             | 'repo/org.gradle-test-1.2'
        // the artifact token does not have to start the file name part
        'org.gradle:test:1.3'           | 'repo/[organisation]/[revision]/prefix-[artifact]-[revision].jar'                        | 'repo/org.gradle/1.3'
        // the directory part does not have to mention the module, see https://github.com/gradle/gradle/issues/33674
        'org.example:lib:1.2'           | '[orgPath]/releases/download/v[revision]/[artifact]-[revision](-[classifier]).[ext]'     | 'org/example/releases/download/v1.2'
        // the patterns of the reproducer in https://github.com/gradle/gradle/issues/33674
        'GitHubUsername:demo-lib:4.4.4' | '[organisation]/releases/download/v[revision]/[module]-[revision].[ext]'                 | 'GitHubUsername/releases/download/v4.4.4'
        'GitHubUsername:demo-lib:4.4.4' | '[organisation]/releases/download/v[revision]/[module]-[revision](-[classifier]).[ext]'  | 'GitHubUsername/releases/download/v4.4.4'
        'org.example:lib:1.3'           | '[organisation]/releases/download/v[revision]/[module]-[revision].[ext]'                 | 'org.example/releases/download/v1.3'
        // the module token can name the file instead of the artifact token, also after a prefix
        'org.gradle:test:1.4'           | 'repo/[organisation]/[revision]/prefix-[module]-[revision].jar'                          | 'repo/org.gradle/1.4'
        // the artifact token in the directory part stands for the module name
        'org.gradle:test:1.5'           | 'repo/[organisation]/[artifact]/[revision]/[artifact]-[revision].[ext]'                  | 'repo/org.gradle/test/1.5'
        // an optional part whose token a module version does not define is left out
        'org.gradle:test:1.6'           | 'repo/[organisation]/[module](/[branch])/[revision]/[artifact]-[revision].[ext]'         | 'repo/org.gradle/test/1.6'
    }

    def "computes module version path relative to the repository URL"() {
        def ivyPattern = new IvyResourcePattern(new URI(repositoryUrl), pattern)
        def moduleId = newModuleComponentIdentifier("org.gradle:test:1.0")

        expect:
        ivyPattern.toModuleVersionPath(moduleId).uri == new URI(expectedUri)

        where:
        repositoryUrl                            | pattern                                       | expectedUri
        'http://host/repo/'                      | IvyArtifactRepository.GRADLE_ARTIFACT_PATTERN | 'http://host/repo/org.gradle/test/1.0'
        // parentheses in the repository URL that do not enclose a token are literal characters
        'file:/C:/Program%20Files%20(x86)/repo/' | IvyArtifactRepository.GRADLE_ARTIFACT_PATTERN | 'file:/C:/Program%20Files%20(x86)/repo/org.gradle/test/1.0'
        // the files are at the root of the repository
        'http://host/'                           | '[artifact]-[revision].[ext]'                 | 'http://host/'
        'http://host'                            | '[artifact]-[revision].[ext]'                 | 'http://host/'
    }

    def "cannot compute module version path when the file name part of the pattern has no artifact or module token"() {
        def ivyPattern = new IvyResourcePattern(pattern)
        def moduleId = newModuleComponentIdentifier("org.gradle:test:1.0")

        when:
        ivyPattern.toModuleVersionPath(moduleId)

        then:
        UnsupportedOperationException e = thrown()
        e.message == "Cannot determine the module version directory for ${ivyPattern}: the file name part of the pattern must contain a non-optional [artifact] or [module] token."

        where:
        pattern << [
            "/non/ivy/pattern",
            // no directory part at all
            "blah-(optional-[artifact])-x",
            "[module]-[revision].[ext]",
            // the artifact and module tokens are in directory segments, so the last '/' does not separate a directory from a file
            'prefix/[organisation]/[module]/[artifact]/[revision]',
            'xxx/a-[organisation]-a/b-[module]-b/c-[artifact]-c/d-[revision]-d/xxx',
            // the artifact or module token is optional, so the file name is not necessarily derived from it
            'prefix/[organisation]/[module]/[revision]/(x[artifact])-[revision]',
            'prefix/[organisation]/[revision]/(x[module])-[revision].[ext]',
            // the last '/' is inside an optional part, so it does not always separate a directory from a file
            '/prefix/(lib-[module]/)[artifact]-[revision].[ext]',
        ]
    }

    def "cannot compute module version path when the directory part of the pattern has a token that a module version does not define"() {
        def ivyPattern = new IvyResourcePattern(pattern)

        when:
        ivyPattern.toModuleVersionPath(newModuleComponentIdentifier("org.gradle:test:1.0"))

        then:
        UnsupportedOperationException e = thrown()
        e.message == "Cannot determine the module version directory for ${ivyPattern}: the directory part of the pattern contains the $token token, which a module version does not define."

        where:
        pattern                                                                       | token
        IvyArtifactRepository.IVY_ARTIFACT_PATTERN                                    | '[type]'
        '[organisation]/[module]/[revision]/[type]s/[artifact]-[revision].[ext]'      | '[type]'
        '[organisation]/[module]/[revision]/[classifier]/[artifact]-[revision].[ext]' | '[classifier]'
        '[organisation]/[module]/[revision]/[ext]/[artifact]-[revision].[ext]'        | '[ext]'
    }

    private static ModuleComponentIdentifier newModuleComponentIdentifier(String groupArtifactVersion) {
        def gav = groupArtifactVersion.split(':')
        return DefaultModuleComponentIdentifier.newId(DefaultModuleIdentifier.newId(gav[0], gav[1]), gav[2])
    }

    def "rejects #coordinate '#value' in the location of an artifact"() {
        def pattern = new IvyResourcePattern("prefix/[organisation]/[module]/[revision]/[type]s/[artifact]-[revision](-[classifier])(.[ext])")

        when:
        pattern.getLocation(artifactWith((coordinate): value))

        then:
        def e = thrown(InvalidUserDataException)
        e.message == "${description} '${displayedValue}' ${problem}."

        where:
        [coordinate, description, value, displayedValue, problem] << [
            [
                ["group", "Group"],
                ["module", "Module name"],
                ["version", "Version"],
                ["name", "Artifact name"],
                ["type", "Artifact type"],
                ["extension", "Artifact extension"],
                ["classifier", "Artifact classifier"]
            ],
            [
                ["..", "..", "cannot consist only of '.' characters"],
                [".", ".", "cannot consist only of '.' characters"],
                ["...", "...", "cannot consist only of '.' characters"],
                ["..;", "..;", "cannot consist only of '.' characters before ';'"],
                ["..;x", "..;x", "cannot consist only of '.' characters before ';'"],
                ["a/../b", "a/../b", "cannot contain '/'"],
                ["/a", "/a", "cannot contain '/'"],
                ["a\\b", "a\\b", "cannot contain '\\'"],
                ["..\\b", "..\\b", "cannot contain '\\'"],
                ["a\nb", "a\\u000ab", "cannot contain ISO control character '\\u000a'"],
                ["a\u0000b", "a\\u0000b", "cannot contain ISO control character '\\u0000'"]
            ]
        ].combinations().collect { it.flatten() }
    }

    def "accepts #value as a coordinate"() {
        def pattern = new IvyResourcePattern("prefix/[organisation]/[module]/[revision]/[type]s/[artifact]-[revision](-[classifier])(.[ext])")

        expect:
        pattern.getLocation(artifactWith(module: value, version: value, name: value, type: value, extension: value, classifier: value)).path.startsWith("prefix/")

        where:
        value << ["a..b", "..a", "a..", ".a", "a.", "1.0+build", "a b", 'a$1', "a(b)", "[1.0,2.0)", "\u00e9", "a;b", "a..;b", ";a"]
    }

    def "rejects a path in the coordinates of a module"() {
        def pattern = new IvyResourcePattern("prefix/[organisation]/[module]/[revision]/[artifact]-[revision](-[classifier])(.[ext])")

        when:
        locate(pattern)

        then:
        def e = thrown(InvalidUserDataException)
        e.message == message

        where:
        [locate, message] << [
            [{ it.toVersionListPattern(DefaultModuleIdentifier.newId("a/b", "projectA"), new DefaultIvyArtifactName("a", "b", "c")) }, "Group 'a/b' cannot contain '/'."],
            [{ it.toVersionListPattern(DefaultModuleIdentifier.newId("group", ".."), new DefaultIvyArtifactName("a", "b", "c")) }, "Module name '..' cannot consist only of '.' characters."],
            [{ it.toVersionListPattern(DefaultModuleIdentifier.newId("group", "projectA"), new DefaultIvyArtifactName("a/b", "b", "c")) }, "Artifact name 'a/b' cannot contain '/'."],
            [{ it.toModuleVersionPath(newId(DefaultModuleIdentifier.newId("group", "a\\b"), "1.2")) }, "Module name 'a\\b' cannot contain '\\'."],
            [{ it.toModuleVersionPath(newId(DefaultModuleIdentifier.newId("group", "projectA"), "../1.2")) }, "Version '../1.2' cannot contain '/'."]
        ]
    }

    def "rejects a location outside the root path of the pattern"() {
        def pattern = new IvyResourcePattern("prefix/[organisation]/[module]/[revision]/[type]s/[artifact]-[revision](-[classifier])(.[ext])")

        when:
        pattern.locate("other/[module]", [module: "projectA"])

        then:
        def e = thrown(InvalidUserDataException)
        e.message == "Cannot use location 'other/projectA' as it is outside the root 'prefix/' of ${pattern}."
    }

    def "accepts group '#group' when the pattern does not split it into a path"() {
        def pattern = new IvyResourcePattern("prefix/[organisation]/[module]/[revision]/[artifact]-[revision].[ext]")

        expect:
        pattern.getLocation(artifactWith(group: group)).path == "prefix/${group}/projectA/1.2/projectA-1.2.jar"

        where:
        group << ["a..b", ".a", "a."]
    }

    def "rejects group '#group' that has an empty path element when the pattern splits it into a path"() {
        def pattern = new IvyResourcePattern("prefix/[orgPath]/[module]/[revision]/[artifact]-[revision].[ext]")

        when:
        pattern.getLocation(artifactWith(group: group))

        then:
        def e = thrown(InvalidUserDataException)
        e.message == "Group '${group}' cannot start or end with '.', nor contain '..'."

        where:
        group << ["a..b", ".a", "a."]
    }

    private static ModuleComponentArtifactMetadata artifactWith(Map<String, String> values) {
        def coordinates = [group: "group", module: "projectA", version: "1.2", name: "projectA", type: "jar", extension: "jar", classifier: "sources"] + values
        def componentIdentifier = newId(DefaultModuleIdentifier.newId(coordinates.group, coordinates.module), coordinates.version)
        return new DefaultModuleComponentArtifactMetadata(new DefaultModuleComponentArtifactIdentifier(componentIdentifier, coordinates.name, coordinates.type, coordinates.extension, coordinates.classifier))
    }

    private static ModuleComponentArtifactMetadata artifact(String group, String name, String version) {
        final componentIdentifier = DefaultModuleComponentIdentifier.newId(DefaultModuleIdentifier.newId(group, name), version)
        return new DefaultModuleComponentArtifactMetadata(new DefaultModuleComponentArtifactIdentifier(componentIdentifier, "ivy", "ivy", "xml"))
    }

    def "locates an artifact in a repository whose URL has path parameters"() {
        def pattern = new IvyResourcePattern(new URI("http://host/repos/libs;build=12/"), "[organisation]/[module]/[revision]/[artifact]-[revision].[ext]")

        expect:
        pattern.getLocation(artifact("group", "projectA", "1.2")).uri == new URI("http://host/repos/libs;build=12/group/projectA/1.2/ivy-1.2.xml")
    }
}
