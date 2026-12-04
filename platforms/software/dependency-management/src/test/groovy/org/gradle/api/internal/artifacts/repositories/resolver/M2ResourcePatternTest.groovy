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
import org.gradle.api.internal.artifacts.DefaultModuleIdentifier
import org.gradle.internal.component.model.DefaultIvyArtifactName
import org.gradle.internal.component.external.model.DefaultModuleComponentArtifactIdentifier
import org.gradle.internal.component.external.model.DefaultModuleComponentArtifactMetadata
import org.gradle.internal.component.external.model.ModuleComponentArtifactMetadata
import spock.lang.Specification

import static org.gradle.internal.component.external.model.DefaultModuleComponentIdentifier.newId

class M2ResourcePatternTest extends Specification {
    def "description does not include the user info of the URI"() {
        def pattern = new M2ResourcePattern(new URI("http://user:secret@host/repo"), "[organisation]/[module]/[revision]")

        expect:
        pattern.toString() == "M2 pattern 'http://***@host/repo/[organisation]/[module]/[revision]'"
        pattern.pattern == "http://user:secret@host/repo/[organisation]/[module]/[revision]"
    }

    def "can construct from URI and pattern"() {
        expect:
        new M2ResourcePattern(new URI(uri), pattern).pattern == expectedPattern

        where:
        uri            | pattern  | expectedPattern
        "http://host/" | "a/b/c"  | "http://host/a/b/c"
        "http://host"  | "a/b/c"  | "http://host/a/b/c"
        "http://host/" | "/a/b/c" | "http://host/a/b/c"
        "http://host/" | ""       | "http://host/"
        "http://host"  | ""       | "http://host"
    }

    def "substitutes artifact attributes into pattern"() {
        def pattern = new M2ResourcePattern("prefix/[organisation]/[module]/[revision]/[type]s/[revision]/[artifact].[ext]")
        def artifact = artifact(group, module, version)

        expect:
        pattern.getLocation(artifact).path == expectPath

        where:
        group       | module     | version | expectPath
        "group"     | "projectA" | "1.2"   | 'prefix/group/projectA/1.2/ivys/1.2/ivy.xml'
        "org.group" | "projectA" | "1.2"   | 'prefix/org/group/projectA/1.2/ivys/1.2/ivy.xml'
        "##??::"    | "projectA" | "1.2"   | 'prefix/##??::/projectA/1.2/ivys/1.2/ivy.xml'
    }

    def "substitutes snapshot artifact attributes into pattern"() {
        def pattern = new M2ResourcePattern("prefix/" + MavenPattern.M2_PATTERN)
        def snapshotId = new MavenUniqueSnapshotComponentIdentifier(DefaultModuleIdentifier.newId("group", "projectA"), "1.2-SNAPSHOT", "2014-timestamp-3333")

        def artifact1 = new DefaultModuleComponentArtifactMetadata(new DefaultModuleComponentArtifactIdentifier(snapshotId, "projectA", "pom", "pom"))

        expect:
        pattern.getLocation(artifact1).path == 'prefix/group/projectA/1.2-SNAPSHOT/projectA-1.2-2014-timestamp-3333.pom'
    }

    def "determines artifact location by substituting artifact attributes into pattern and resolving relative to base URI"() {
        def pattern = new M2ResourcePattern(new URI("http://server/lookup"), "[organisation]/[module]/[revision]/[type]s/[revision]/[artifact].[ext]")
        def artifact = artifact(group, module, version)

        expect:
        pattern.getLocation(artifact).uri == new URI(expectPath)

        where:
        group       | module     | version | expectPath
        "group"     | "projectA" | "1.2"   | 'http://server/lookup/group/projectA/1.2/ivys/1.2/ivy.xml'
        "org.group" | "projectA" | "1.2"   | 'http://server/lookup/org/group/projectA/1.2/ivys/1.2/ivy.xml'
        "#?:%12"    | "projectA" | "1.2"   | 'http://server/lookup/%23%3F:%2512/projectA/1.2/ivys/1.2/ivy.xml'
    }

    def "substitutes attributes into pattern to determine version list pattern"() {
        def pattern = new M2ResourcePattern("prefix/[organisation]/[module]/[revision]/[type]s/[revision]/[artifact].[ext]")
        def ivyName = new DefaultIvyArtifactName("projectA", "pom", "pom")
        def moduleId = DefaultModuleIdentifier.newId(group, module)

        expect:
        pattern.toVersionListPattern(moduleId, ivyName).path == expectedPath

        where:
        group       | module     | expectedPath
        "group"     | "projectA" | 'prefix/group/projectA/[revision]/poms/[revision]/projectA.pom'
        "org.group" | "projectA" | 'prefix/org/group/projectA/[revision]/poms/[revision]/projectA.pom'
    }

    def "can build module path"() {
        def pattern = new M2ResourcePattern("prefix/" + MavenPattern.M2_PATTERN)
        def module1 = DefaultModuleIdentifier.newId("group", "projectA")
        def module2 = DefaultModuleIdentifier.newId("org.group", "projectA")

        expect:
        pattern.toModulePath(module1).path == 'prefix/group/projectA'
        pattern.toModulePath(module2).path == 'prefix/org/group/projectA'
    }

    def "can build root path"() {
        expect:
        new M2ResourcePattern("prefix/" + MavenPattern.M2_PATTERN).toRootPath().path == 'prefix/'
        new M2ResourcePattern(new URI("http://host/repo"), MavenPattern.M2_PATTERN).toRootPath().uri == new URI("http://host/repo/")
        new M2ResourcePattern(new URI("http://host"), MavenPattern.M2_PATTERN).toRootPath().uri == new URI("http://host/")
        new M2ResourcePattern(new URI("http://host/a(b)/repo"), MavenPattern.M2_PATTERN).toRootPath().uri == new URI("http://host/a(b)/repo/")
        new M2ResourcePattern(new URI("file:/C:/Program%20Files%20(x86)/repo/"), MavenPattern.M2_PATTERN).toRootPath().path == "/C:/Program Files (x86)/repo/"
    }

    def "can build module version path"() {
        def pattern = new M2ResourcePattern("prefix/" + MavenPattern.M2_PATTERN)
        def component1 = newId(DefaultModuleIdentifier.newId("group", "projectA"), "1.2")
        def component2 = newId(DefaultModuleIdentifier.newId("org.group", "projectA"), "1.2")

        expect:
        pattern.toModuleVersionPath(component1).path == 'prefix/group/projectA/1.2'
        pattern.toModuleVersionPath(component2).path == 'prefix/org/group/projectA/1.2'
    }

    def "throws UnsupportedOperationException for non M2 compatible pattern"() {
        def pattern = new M2ResourcePattern("/non/m2/pattern")

        when:
        pattern.toModulePath(DefaultModuleIdentifier.newId("group", "module"))

        then:
        thrown(UnsupportedOperationException)
    }

    def "rejects #coordinate '#value' in the location of an artifact"() {
        def pattern = new M2ResourcePattern("prefix/[organisation]/[module]/[revision]/[type]s/[artifact]-[revision](-[classifier])(.[ext])")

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
        def pattern = new M2ResourcePattern("prefix/[organisation]/[module]/[revision]/[artifact]-[revision](-[classifier])(.[ext])")

        expect:
        pattern.getLocation(artifactWith(module: value, version: value, name: value, type: value, extension: value, classifier: value)).path.startsWith("prefix/")

        where:
        value << ["a..b", "..a", "a..", ".a", "a.", "1.0+build", "a b", 'a$1', "a(b)", "[1.0,2.0)", "\u00e9", "a;b", "a..;b", ";a"]
    }

    def "rejects a path in the coordinates of a module"() {
        def pattern = new M2ResourcePattern("prefix/[organisation]/[module]/[revision]/[artifact]-[revision](-[classifier])(.[ext])")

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
            [{ it.toModuleVersionPath(newId(DefaultModuleIdentifier.newId("group", "projectA"), "../1.2")) }, "Version '../1.2' cannot contain '/'."],
            [{ it.toModulePath(DefaultModuleIdentifier.newId("group", "a/../../b")) }, "Module name 'a/../../b' cannot contain '/'."]
        ]
    }

    def "rejects a location outside the root path of the pattern"() {
        def pattern = new M2ResourcePattern("prefix/[organisation]/[module]/[revision]/[artifact]-[revision](-[classifier])(.[ext])")

        when:
        pattern.locate("other/[module]", [module: "projectA"])

        then:
        def e = thrown(InvalidUserDataException)
        e.message == "Cannot use location 'other/projectA' as it is outside the root 'prefix/' of ${pattern}."
    }

    def "rejects group '#group' that has an empty path element"() {
        def pattern = new M2ResourcePattern("prefix/" + MavenPattern.M2_PATTERN)

        when:
        locate(pattern, group)

        then:
        def e = thrown(InvalidUserDataException)
        e.message == "Group '${group}' cannot start or end with '.', nor contain '..'."

        where:
        [group, locate] << [
            ["a..b", ".a", "a.", "a...b"],
            [
                { it, group -> it.getLocation(artifactWith(group: group)) },
                { it, group -> it.toModulePath(DefaultModuleIdentifier.newId(group, "projectA")) },
                { it, group -> it.toModuleVersionPath(newId(DefaultModuleIdentifier.newId(group, "projectA"), "1.2")) },
                { it, group -> it.toVersionListPattern(DefaultModuleIdentifier.newId(group, "projectA"), new DefaultIvyArtifactName("projectA", "pom", "pom")) }
            ]
        ].combinations()
    }

    def "rejects snapshot timestamp '#timestamp'"() {
        def pattern = new M2ResourcePattern("prefix/" + MavenPattern.M2_PATTERN)
        def snapshotId = new MavenUniqueSnapshotComponentIdentifier(DefaultModuleIdentifier.newId("group", "projectA"), "1.2-SNAPSHOT", timestamp)

        when:
        pattern.getLocation(new DefaultModuleComponentArtifactMetadata(new DefaultModuleComponentArtifactIdentifier(snapshotId, "projectA", "pom", "pom")))

        then:
        def e = thrown(InvalidUserDataException)
        e.message == "Snapshot timestamp '${timestamp}' ${problem}."

        where:
        timestamp               | problem
        "x/../../../../other-1" | "cannot contain '/'"
        "x\\..\\other-1"        | "cannot contain '\\'"
        ".."                    | "cannot consist only of '.' characters"
    }

    def "substitutes snapshot timestamp '#timestamp' as it is"() {
        def pattern = new M2ResourcePattern("prefix/" + MavenPattern.M2_PATTERN)
        def snapshotId = new MavenUniqueSnapshotComponentIdentifier(DefaultModuleIdentifier.newId("group", "projectA"), "1.2-SNAPSHOT", timestamp)

        expect:
        pattern.getLocation(new DefaultModuleComponentArtifactMetadata(new DefaultModuleComponentArtifactIdentifier(snapshotId, "projectA", "pom", "pom"))).path == "prefix/group/projectA/1.2-SNAPSHOT/projectA-1.2-${timestamp}.pom"

        where:
        timestamp << ['a$1-1', 'a(b-1', '[module]-1', '[revision]-1']
    }

    private static ModuleComponentArtifactMetadata artifactWith(Map<String, String> values) {
        def coordinates = [group: "group", module: "projectA", version: "1.2", name: "projectA", type: "jar", extension: "jar", classifier: "sources"] + values
        def componentIdentifier = newId(DefaultModuleIdentifier.newId(coordinates.group, coordinates.module), coordinates.version)
        return new DefaultModuleComponentArtifactMetadata(new DefaultModuleComponentArtifactIdentifier(componentIdentifier, coordinates.name, coordinates.type, coordinates.extension, coordinates.classifier))
    }

    private static ModuleComponentArtifactMetadata artifact(String group, String name, String version) {
        final moduleVersionId = newId(DefaultModuleIdentifier.newId(group, name), version)
        return new DefaultModuleComponentArtifactMetadata(new DefaultModuleComponentArtifactIdentifier(moduleVersionId, "ivy", "ivy", "xml"))
    }

    def "locates an artifact in a repository whose URL has path parameters"() {
        def pattern = new M2ResourcePattern(new URI("http://host/repos/libs;build=12/"), "[organisation]/[module]/[revision]/[artifact]-[revision].[ext]")

        expect:
        pattern.getLocation(artifact("group", "projectA", "1.2")).uri == new URI("http://host/repos/libs;build=12/group/projectA/1.2/ivy-1.2.xml")
    }
}
