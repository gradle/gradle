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

package org.gradle.integtests.composite

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

/**
 * Tests for {@link org.gradle.api.invocation.Gradle#getBuildLogicIncludedBuilds()}, which exposes the
 * builds that contribute build logic: {@code pluginManagement { includeBuild(...) }} builds together
 * with {@code buildSrc}, but not regular library {@code includeBuild(...)} builds.
 */
class GradleBuildLogicIncludedBuildsIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        buildFile << """
            def sortedNames = { builds -> builds*.name.sort() }
            def includedBuilds = sortedNames(gradle.includedBuilds)
            def buildLogicIncludedBuilds = sortedNames(gradle.buildLogicIncludedBuilds)
            tasks.register("show") {
                doLast {
                    println "includedBuilds=" + includedBuilds
                    println "buildLogicIncludedBuilds=" + buildLogicIncludedBuilds
                }
            }
        """
    }

    def "build logic included builds contain buildSrc and plugin builds but not library builds"() {
        given:
        file("buildSrc/build.gradle") << ""
        pluginBuild("plugin-build")
        libraryBuild("lib-build")

        settingsFile << """
            pluginManagement {
                includeBuild("plugin-build")
            }
            includeBuild("lib-build")
        """

        when:
        succeeds("show")

        then:
        outputContains("includedBuilds=[lib-build, plugin-build]")
        outputContains("buildLogicIncludedBuilds=[buildSrc, plugin-build]")
    }

    def "build logic included builds contain only buildSrc when there are no plugin builds"() {
        given:
        file("buildSrc/build.gradle") << ""
        libraryBuild("lib-build")

        settingsFile << """
            includeBuild("lib-build")
        """

        when:
        succeeds("show")

        then:
        outputContains("includedBuilds=[lib-build]")
        outputContains("buildLogicIncludedBuilds=[buildSrc]")
    }

    def "build logic included builds are empty when there is no buildSrc and no plugin build"() {
        given:
        libraryBuild("lib-build")

        settingsFile << """
            includeBuild("lib-build")
        """

        when:
        succeeds("show")

        then:
        outputContains("includedBuilds=[lib-build]")
        outputContains("buildLogicIncludedBuilds=[]")
    }

    private void pluginBuild(String name) {
        file("${name}/settings.gradle") << "rootProject.name = '${name}'"
        file("${name}/build.gradle") << ""
    }

    private void libraryBuild(String name) {
        file("${name}/settings.gradle") << "rootProject.name = '${name}'"
        file("${name}/build.gradle") << ""
    }
}
