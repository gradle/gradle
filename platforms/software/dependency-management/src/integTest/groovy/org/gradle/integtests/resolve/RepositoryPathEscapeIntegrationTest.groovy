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

package org.gradle.integtests.resolve

import org.gradle.integtests.fixtures.AbstractHttpDependencyResolutionTest
import org.gradle.test.fixtures.file.TestFile

class RepositoryPathEscapeIntegrationTest extends AbstractHttpDependencyResolutionTest {

    def setup() {
        settingsFile << "rootProject.name = 'test'"
    }

    def "version listed by a file repository cannot designate a location outside the repository"() {
        given:
        mavenRepo.module("org", "lib", "1.0").publish()
        // 'repo/org/lib/<version>/lib-<version>.pom' is then 'outside.pom', next to the repository
        def escaping = "2.0/../../../outside"
        writeOutsideModule(file("outside"), "lib", escaping)
        mavenRepo.rootDir.file("org/lib/maven-metadata.xml").text = mavenMetadataListing("lib", "1.0", escaping)
        buildFile << resolving(mavenRepo.uri, "org:lib:+")

        when:
        executer.withArgument("--info")
        succeeds("resolve")

        then:
        outputContains("resolved: lib-1.0.jar")
        outputDoesNotContain("resolved: outside")
        outputContains("Ignoring version '${escaping}' listed in ")
        outputContains(" as it cannot contain '/'.")
    }

    def "snapshot timestamp of a file repository cannot designate a location outside the repository"() {
        given:
        // 'repo/org/lib/1.0-SNAPSHOT/lib-1.0-<timestamp>-1.pom' is then 'outside/y-1.pom', next to the repository
        def escaping = "x/../../../../../outside/y"
        writeOutsideModule(file("outside/y-1"), "lib", "1.0-SNAPSHOT")
        mavenRepo.rootDir.file("org/lib/1.0-SNAPSHOT/maven-metadata.xml").text = mavenMetadataForSnapshot("lib", "1.0-SNAPSHOT", escaping)
        buildFile << resolving(mavenRepo.uri, "org:lib:1.0-SNAPSHOT")

        when:
        fails("resolve")

        then:
        failure.assertHasCause("Could not resolve org:lib:1.0-SNAPSHOT.")
        failure.assertHasCause("Snapshot timestamp '${escaping}-1' cannot contain '/'.")
    }

    def "snapshot timestamp can contain a dollar sign"() {
        given:
        def timestamp = 'a$1b'
        def dir = mavenRepo.rootDir.file("org/lib/1.0-SNAPSHOT")
        writeOutsideModule(dir.file("lib-1.0-${timestamp}-1"), "lib", "1.0-SNAPSHOT")
        dir.file("maven-metadata.xml").text = mavenMetadataForSnapshot("lib", "1.0-SNAPSHOT", timestamp)
        buildFile << resolving(mavenRepo.uri, "org:lib:1.0-SNAPSHOT")

        when:
        succeeds("resolve")

        then:
        outputContains("resolved: lib-1.0-${timestamp}-1.jar")
    }

    def "fails for a dependency on #coordinate '#value' in a file repository"() {
        given:
        buildFile << resolving(mavenRepo.uri, notation)

        when:
        fails("resolve")

        then:
        failure.assertHasCause("Could not resolve ${notation}.")
        failure.assertHasCause(cause)

        where:
        coordinate | value                 | notation                        | cause
        "version"  | "1.0/../../../../lib" | "org:lib:1.0/../../../../lib"   | "Version '1.0/../../../../lib' cannot contain '/'."
        "version"  | ".."                  | "org:lib:.."                    | "Version '..' cannot consist only of '.' characters."
        "version"  | "..\\..\\lib"         | "org:lib:..\\..\\lib"           | "Version '..\\..\\lib' cannot contain '\\'."
        "module"   | ".."                  | "org:..:1.0"                    | "Module name '..' cannot consist only of '.' characters."
        "group"    | "org/../.."           | "org/../..:lib:1.0"             | "Group 'org/../..' cannot contain '/'."
        "group"    | "org..lib"            | "org..lib:lib:1.0"              | "Group 'org..lib' cannot start or end with '.', nor contain '..'."
    }

    def "fails for a dependency on a classifier that is a path"() {
        given:
        mavenRepo.module("org", "lib", "1.0").publish()
        buildFile << resolving(mavenRepo.uri, "org:lib:1.0:x/../../other")

        when:
        fails("resolve")

        then:
        failure.assertHasCause("Could not download lib-1.0-x/../../other.jar (org:lib:1.0)")
        failure.assertHasCause("Artifact classifier 'x/../../other' cannot contain '/'.")
    }

    def "fails for a dependency on version '#version' without a request to an HTTP repository"() {
        given:
        server.start()
        buildFile << resolving(mavenHttpRepo.uri, "org:lib:${version}")

        when:
        fails("resolve")

        then:
        failure.assertHasCause("Could not resolve org:lib:${version}.")
        failure.assertHasCause("Version '${version}' ${problem}.")

        where:
        version               | problem
        "1.0/../../../../lib" | "cannot contain '/'"
        ".."                  | "cannot consist only of '.' characters"
        "..;x"                | "cannot consist only of '.' characters before ';'"
    }

    def "an HTTP repository stays usable after a dependency that cannot be located in it"() {
        given:
        server.start()
        def module = mavenHttpRepo.module("org", "lib", "1.0").publish()
        buildFile << """
            repositories {
                maven { url = "${mavenHttpRepo.uri}" }
            }
            configurations {
                compile
            }
            dependencies {
                compile("org:other:1.0/../lib")
                compile("org:lib:1.0")
            }
            def resolved = configurations.compile.incoming.artifactView { lenient = true }.files
            tasks.register("resolve") {
                inputs.files(resolved)
                doLast {
                    resolved.each { println("resolved: " + it.name) }
                }
            }
        """

        when:
        module.pom.expectGet()
        module.artifact.expectGet()

        then:
        succeeds("resolve")
        outputContains("resolved: lib-1.0.jar")
    }

    def "fails for a plugin whose version is a path, with a #kind repository"() {
        given:
        server.start()
        // 'repo/org/example/plugin/org.example.plugin.gradle.plugin/<version>/org.example.plugin.gradle.plugin-<version>.pom' is then 'repo/org/example/plugin/outside.pom'
        def version = "1.0/../../outside"
        writeOutsideModule(mavenRepo.rootDir.file("org/example/plugin/outside"), "org.example.plugin.gradle.plugin", version, "org.example.plugin")
        settingsFile.text = """
            pluginManagement {
                repositories {
                    maven { url = "${http ? mavenHttpRepo.uri : mavenRepo.uri}" }
                }
            }
            rootProject.name = 'test'
        """
        buildFile << """
            plugins {
                id("org.example.plugin") version "${version}"
            }
        """

        when:
        fails("help")

        then:
        failure.assertHasDescription("Plugin [id: 'org.example.plugin', version: '${version}'] was not found in any of the following sources:")
        failure.assertHasErrorOutput("could not resolve plugin artifact 'org.example.plugin:org.example.plugin.gradle.plugin:${version}'")
        failure.assertHasCause("Could not resolve org.example.plugin:org.example.plugin.gradle.plugin:${version}.")
        failure.assertHasCause("Version '${version}' cannot contain '/'.")

        where:
        kind   | http
        "file" | false
        "HTTP" | true
    }

    def "version listed by an HTTP repository cannot designate a location outside the repository"() {
        given:
        server.start()
        def module = mavenHttpRepo.module("org", "lib", "1.0").publish()
        module.rootMetaData.file.text = mavenMetadataListing("lib", "1.0", "2.0/../../../outside", "..")
        buildFile << resolving(mavenHttpRepo.uri, "org:lib:+")

        when:
        module.rootMetaData.expectGet()
        module.pom.expectGet()
        module.artifact.expectGet()

        then:
        succeeds("resolve")
        outputContains("resolved: lib-1.0.jar")
    }

    def "fails for an Ivy module that declares an artifact with a #attribute that is a path"() {
        given:
        def module = ivyRepo.module("org", "lib", "1.0").publish()
        module.ivyFile.text = """<?xml version="1.0" encoding="UTF-8"?>
<ivy-module version="2.0" xmlns:m="http://ant.apache.org/ivy/maven">
  <info organisation="org" module="lib" revision="1.0"/>
  <configurations>
    <conf name="default"/>
  </configurations>
  <publications>
    <artifact ${["name": "lib", "type": "jar", "ext": "jar", "conf": "default"].plus((attribute): "x/../../../../outside").collect { k, v -> "$k=\"$v\"" }.join(" ")}/>
  </publications>
</ivy-module>
"""
        buildFile << resolving(ivyRepo.uri, "org:lib:1.0").replace("maven {", "ivy {")

        when:
        fails("resolve")

        then:
        failure.assertHasCause("${description} 'x/../../../../outside' cannot contain '/'.")

        where:
        attribute      | description
        "name"         | "Artifact name"
        "ext"          | "Artifact extension"
        "m:classifier" | "Artifact classifier"
    }

    private static void writeOutsideModule(TestFile baseName, String module, String version, String group = "org") {
        baseName.parentFile.mkdirs()
        new File(baseName.parentFile, baseName.name + ".jar").text = "outside"
        new File(baseName.parentFile, baseName.name + ".pom").text = """<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>${group}</groupId>
  <artifactId>${module}</artifactId>
  <version>${version}</version>
</project>
"""
    }

    private static String mavenMetadataListing(String module, String... versions) {
        """<?xml version="1.0" encoding="UTF-8"?>
<metadata>
  <groupId>org</groupId>
  <artifactId>${module}</artifactId>
  <versioning>
    <versions>
${versions.collect { "      <version>${it}</version>" }.join("\n")}
    </versions>
  </versioning>
</metadata>
"""
    }

    private static String mavenMetadataForSnapshot(String module, String version, String timestamp) {
        """<?xml version="1.0" encoding="UTF-8"?>
<metadata>
  <groupId>org</groupId>
  <artifactId>${module}</artifactId>
  <version>${version}</version>
  <versioning>
    <snapshot>
      <timestamp>${timestamp}</timestamp>
      <buildNumber>1</buildNumber>
    </snapshot>
  </versioning>
</metadata>
"""
    }

    private static String resolving(URI repository, String notation) {
        """
            repositories {
                maven { url = "${repository}" }
            }
            configurations {
                compile
            }
            dependencies {
                compile("${notation.replace('\\', '\\\\').replace('$', '\\$')}")
            }
            def resolved = configurations.compile.incoming.files
            tasks.register("resolve") {
                inputs.files(resolved)
                doLast {
                    resolved.each { println("resolved: " + it.name) }
                }
            }
        """
    }
}
