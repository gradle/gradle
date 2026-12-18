/*
 * Copyright 2020 the original author or authors.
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

package org.gradle.integtests.resolve.capabilities

import org.gradle.api.JavaVersion
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.modes.UnsupportedWithConfigurationCache
import org.gradle.integtests.fixtures.resolve.ResolveTestFixture
import spock.lang.Issue

class CapabilitiesConflictResolutionIssuesIntegrationTest extends AbstractIntegrationSpec {

    def resolve = new ResolveTestFixture(testDirectory)

    def setup() {
        settingsFile << """
            rootProject.name = 'test'
        """
    }

    String getCommon() {
        """
            plugins {
                id("java-library")
            }

            ${resolve.configureProject("runtimeClasspath")}

            ${mavenTestRepository()}
        """
    }

    @Issue("https://github.com/gradle/gradle/issues/30969")
    def "dependency may have same capability as its transitive dependency and fails with rejection without capability resolution rule"() {
        mavenRepo.module("org.hamcrest", "hamcrest-core", "2.2")
            .dependsOn(mavenRepo.module("org.hamcrest", "hamcrest", "2.2").publish())
            .publish()

        buildFile << """
            $common

            dependencies {
                implementation("org.hamcrest:hamcrest-core:2.2")
            }

            dependencies.components.withModule('org.hamcrest:hamcrest-core') {
                allVariants {
                    withCapabilities {
                        addCapability('org.hamcrest', 'hamcrest', id.version)
                    }
                }
            }
        """

        when:
        fails(":checkDeps")

        then:
        failure.assertHasCause("Could not resolve org.hamcrest:hamcrest-core:2.2")
        failure.assertHasCause("Module 'org.hamcrest:hamcrest-core' has been rejected")
        failure.assertHasErrorOutput("Cannot select module because of conflict with org.hamcrest:hamcrest:2.2 (runtime). Both provide capability 'org.hamcrest:hamcrest:2.2'.")
        failure.assertHasCause("Module 'org.hamcrest:hamcrest' has been rejected")
        failure.assertHasErrorOutput("Cannot select module because of conflict with org.hamcrest:hamcrest-core:2.2 (runtime). Both provide capability 'org.hamcrest:hamcrest:2.2'.")
    }

    @Issue("https://github.com/gradle/gradle/issues/30969")
    def "dependency may have same capability as its transitive dependency"() {
        mavenRepo.module("org.hamcrest", "hamcrest-core", "2.2")
            .dependsOn(mavenRepo.module("org.hamcrest", "hamcrest", "2.2").publish())
            .publish()

        buildFile << """
            $common

            dependencies {
                implementation("org.hamcrest:hamcrest-core:2.2")
            }
        """

        capability("org.hamcrest", "hamcrest") {
            forModule("org.hamcrest:hamcrest-core")
            selectModule("org.hamcrest", winner)
        }

        when:
        succeeds(":checkDeps")

        then:
        if (winner == "hamcrest-core") {
            resolve.expectGraph {
                root(":", ":test:") {
                    module("org.hamcrest:hamcrest-core:2.2") {
                        edge("org.hamcrest:hamcrest:2.2", "org.hamcrest:hamcrest-core:2.2")
                        byConflictResolution('Explicit selection of org.hamcrest:hamcrest-core:2.2 variant runtime')
                    }
                }
            }
        } else {
            resolve.expectGraph {
                root(":", ":test:") {
                    edge("org.hamcrest:hamcrest-core:2.2", "org.hamcrest:hamcrest:2.2") {
                        byConflictResolution('Explicit selection of org.hamcrest:hamcrest:2.2 variant runtime')
                    }
                }
            }
        }

        where:
        winner << ["hamcrest-core", "hamcrest"]
    }

    @Issue("https://github.com/gradle/gradle/issues/30969")
    def "dependency may have same capability as its distant transitive dependency"() {
        mavenRepo.module("org", "parent", "2.2").dependsOn(
            mavenRepo.module("org", "middle", "2.2").dependsOn(
                mavenRepo.module("org", "child", "2.2").publish()
            ).publish()
        ).publish()

        buildFile << """
            $common

            dependencies {
                implementation("org:parent:2.2")
            }
        """

        capability("org", "child") {
            forModule("org:parent")
            selectModule("org", winner)
        }

        when:
        succeeds(":checkDeps")

        then:
        if (winner == "parent") {
            resolve.expectGraph {
                root(":", ":test:") {
                    module("org:parent:2.2") {
                        module("org:middle:2.2") {
                            edge("org:child:2.2", "org:parent:2.2") {
                                byConflictResolution('Explicit selection of org:parent:2.2 variant runtime')
                            }
                        }
                    }
                }
            }
        } else {
            resolve.expectGraph {
                root(":", ":test:") {
                    edge("org:parent:2.2", "org:child:2.2") {
                        byConflictResolution('Explicit selection of org:child:2.2 variant runtime')
                    }
                }
            }
        }

        where:
        winner << ["parent", "child"]
    }

    @Issue("https://github.com/gradle/gradle/issues/30969")
    def "parent child capability conflict can also conflict with a third node"() {
        mavenRepo.module("org", "A")
            .dependsOn(mavenRepo.module("org", "B").publish())
            .publish()

        mavenRepo.module("org", "x")
            .dependsOn(mavenRepo.module("org", "y")
                .dependsOn(mavenRepo.module("org", "C").publish())
                .publish())
            .publish()

        buildFile << """
            $common

            dependencies {
                implementation("org:A:1.0")
                implementation("org:x:1.0")
            }
        """

        capability("org", "capability") {
            forModule("org:A")
            forModule("org:B")
            forModule("org:C")
            withResolutionRule(rule)
        }

        when:
        succeeds("checkDeps")

        then:
        if (winner == "A") {
            resolve.expectGraph {
                root(":", ":test:") {
                    module("org:A:1.0") {
                        edge("org:B:1.0", "org:A:1.0") {
                            byConflictResolution("Explicit selection of org:A:1.0 variant runtime")
                        }
                    }
                    module("org:x:1.0") {
                        module("org:y:1.0") {
                            edge("org:C:1.0", "org:A:1.0")
                        }
                    }
                }
            }
        } else if (winner == "B") {
            resolve.expectGraph {
                root(":", ":test:") {
                    edge("org:A:1.0", "org:B:1.0") {
                        byConflictResolution("Explicit selection of org:B:1.0 variant runtime")
                    }
                    module("org:x:1.0") {
                        module("org:y:1.0") {
                            edge("org:C:1.0", "org:B:1.0")
                        }
                    }
                }
            }
        } else if (winner == "C") {
            resolve.expectGraph {
                root(":", ":test:") {
                    edge("org:A:1.0", "org:C:1.0") {
                        byConflictResolution("Explicit selection of org:C:1.0 variant runtime")
                    }
                    module("org:x:1.0") {
                        module("org:y:1.0") {
                            module("org:C:1.0")
                        }
                    }
                }
            }
        }

        where:
        rule                                                            | winner
        [[group: "org", module: "A"]]                                   | "A"
        [[group: "org", module: "B"], [group: "org", module: "A"]]      | "B"
        [[group: "org", module: "C"]]                                   | "C"
    }

    @Issue("https://github.com/gradle/gradle/issues/14770")
    def "capabilities resolution shouldn't put graph in inconsistent state"() {
        file("shared/build.gradle") << """
            plugins {
                id("java-library")
            }

            sourceSets {
                one {}
                onePref {}
                two {}
                twoPref {}
            }

            java {
                registerFeature('one') {
                    usingSourceSet(sourceSets.one)
                    capability('o', 'n', 'e')
                    capability('g', 'one', 'v')
                }
                registerFeature('one-preferred') {
                    usingSourceSet(sourceSets.onePref)
                    capability('o', 'n', 'e')
                    capability('g', 'one-preferred', 'v')
                }

                registerFeature('two') {
                    usingSourceSet(sourceSets.two)
                    capability('t', 'w', 'o')
                    capability('g', 'two', 'v')
                }
                registerFeature('two-preferred') {
                    usingSourceSet(sourceSets.twoPref)
                    capability('t', 'w', 'o')
                    capability('g', 'two-preferred', 'v')
                }
            }

            dependencies {
                twoImplementation(project(':shared')) {
                    capabilities {
                        requireCapability('g:one:v')
                    }
                }
                twoPrefImplementation(project(':shared')) {
                    capabilities {
                        requireCapability('g:one-preferred:v')
                    }
                }
            }
        """
        file("p1/build.gradle") << """
            $common

            dependencies {
                implementation project(':p2')
                implementation(project(':shared')) {
                    capabilities {
                        requireCapability('g:one-preferred:v')
                    }
                }
                implementation(project(':shared')) {
                    capabilities {
                        requireCapability('g:two-preferred:v')
                    }
                }
            }

            configurations.compileClasspath {
                resolutionStrategy.capabilitiesResolution.all { details ->
                    def selection =
                        details.candidates.find { it.variantName.endsWith('PrefApiElements') }
                    println("Selecting \$selection from \${details.candidates}")
                    details.select(selection)
                }
            }

            configurations.runtimeClasspath {
                resolutionStrategy.capabilitiesResolution.all { details ->
                    def selection =
                        details.candidates.find { it.variantName.endsWith('PrefRuntimeElements') }
                    println("Selecting \$selection from \${details.candidates}")
                    details.select(selection)
                }
            }
        """
        file("p2/build.gradle") << """
            plugins {
                id("java-library")
            }

            dependencies {
                implementation(project(':shared')) {
                    capabilities {
                        requireCapability('g:one:v')
                    }
                }
                implementation(project(':shared')) {
                    capabilities {
                        requireCapability('g:two:v')
                    }
                }
            }
        """
        settingsFile << """
            include 'shared'
            include 'p1'
            include 'p2'
        """

        when:
        succeeds(":p1:checkDeps", "-s")

        then:
        resolve.expectGraph(":p1") {
            root(":p1", "test:p1:") {
                project(":p2", "test:p2:") {
                    variant('runtimeElements')
                    project(":shared", "test:shared:") {
                        variant('onePrefRuntimeElements')
                        artifact(classifier: 'one-preferred')
                        byConflictResolution("Explicit selection of project ':shared' variant onePrefRuntimeElements")
                    }
                    project(":shared", "test:shared:") {
                        variant('twoPrefRuntimeElements')
                        artifact(classifier: 'two-preferred')
                        byConflictResolution("Explicit selection of project ':shared' variant twoPrefRuntimeElements")
                    }
                }
                project(":shared", "test:shared:") {
                    variant('onePrefRuntimeElements', [
                        'org.gradle.category': 'library',
                        'org.gradle.dependency.bundling': 'external',
                        'org.gradle.jvm.version': "${JavaVersion.current().majorVersion}",
                        'org.gradle.libraryelements': 'jar',
                        'org.gradle.usage': 'java-runtime'])
                }
                project(":shared", "test:shared:") {
                    variant('twoPrefRuntimeElements', [
                        'org.gradle.category': 'library',
                        'org.gradle.dependency.bundling': 'external',
                        'org.gradle.jvm.version': "${JavaVersion.current().majorVersion}",
                        'org.gradle.libraryelements': 'jar',
                        'org.gradle.usage': 'java-runtime'])
                    project(":shared", "test:shared:") {
                        variant('onePrefRuntimeElements')
                    }
                }
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/14220#issuecomment-1423804572")
    def "pending dependencies are transferred to new module after capability conflict"() {

        mavenRepo.module("org.hibernate", "hibernate-core", "5.4.18.Final")
            .dependsOn("org.dom4j", "dom4j", "2.1.3", null, null, null, [[group: "*", module: "*"]])
            .publish()
        mavenRepo.module("jaxen", "jaxen", "1.1.1")
            .dependsOn(mavenRepo.module("dom4j", "dom4j", "1.6.1").publish())
            .publish()
        mavenRepo.module("org.dom4j", "dom4j", "2.1.3").publish()
            .dependsOn(mavenRepo.module("jaxen", "jaxen", "1.1.6").publish())
            .publish()

        buildFile << """
            $common

            dependencies {
                implementation 'org.hibernate:hibernate-core:5.4.18.Final'
                implementation 'jaxen:jaxen:1.1.1'
            }
        """

        capability("org.dom4j", "dom4j") {
            forModule("dom4j:dom4j")
            selectHighest()
        }

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                module("org.hibernate:hibernate-core:5.4.18.Final") {
                    module("org.dom4j:dom4j:2.1.3") {
                        byConflictResolution("latest version of capability org.dom4j:dom4j")
                    }
                }
                edge("jaxen:jaxen:1.1.1", "jaxen:jaxen:1.1.6") {
                    byConflictResolution("between versions 1.1.6 and 1.1.1")
                }
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/14220#issuecomment-1967573024")
    def "first-level dependencies are retained after conflict resolution"() {

        mavenRepo.module("org.bouncycastle", "bcprov-jdk14", "1.70").publish()
        mavenRepo.module("org.bouncycastle", "bcprov-jdk18on", "1.71").publish()
        mavenRepo.module("org.bouncycastle", "bctls-fips", "1.0.9").publish()
        mavenRepo.module("org.bouncycastle", "bctls-jdk14", "1.70")
            .dependsOn(mavenRepo.module("org.bouncycastle", "bcprov-jdk14", "1.70").publish())
            .publish()
        mavenRepo.module("org.bouncycastle", "bctls-jdk18on", "1.72")
            .dependsOn(mavenRepo.module("org.bouncycastle", "bcprov-jdk18on", "1.72").publish())
            .publish()

        buildFile << """
            $common

            dependencies {
                implementation("org.bouncycastle:bctls-fips:1.0.9")
                implementation("org.bouncycastle:bctls-jdk14:1.70")
                implementation("org.bouncycastle:bctls-jdk18on:1.72")
                implementation("org.bouncycastle:bcprov-jdk14:1.70")
                implementation("org.bouncycastle:bcprov-jdk18on:1.71")
            }
        """

        capability("foo", "bcprov") {
            forModule("org.bouncycastle:bcprov-jdk14")
            forModule("org.bouncycastle:bcprov-jdk18on")
            selectHighest()
        }

        capability("foo", "bctls") {
            forModule("org.bouncycastle:bctls-fips")
            forModule("org.bouncycastle:bctls-jdk14")
            forModule("org.bouncycastle:bctls-jdk18on")
            selectHighest()
        }

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                edge("org.bouncycastle:bcprov-jdk14:1.70", "org.bouncycastle:bcprov-jdk18on:1.72") {
                    byConflictResolution("between versions 1.72 and 1.71")
                    byConflictResolution("latest version of capability foo:bcprov")
                }
                edge("org.bouncycastle:bcprov-jdk18on:1.71", "org.bouncycastle:bcprov-jdk18on:1.72")
                edge("org.bouncycastle:bctls-fips:1.0.9", "org.bouncycastle:bctls-jdk18on:1.72") {
                    byConflictResolution("latest version of capability foo:bctls")
                }
                edge("org.bouncycastle:bctls-jdk14:1.70", "org.bouncycastle:bctls-jdk18on:1.72")
                module("org.bouncycastle:bctls-jdk18on:1.72") {
                    module("org.bouncycastle:bcprov-jdk18on:1.72")
                }
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/14220#issuecomment-1291618229")
    def "avoids corrupt serialized resolution result"() {

        mavenRepo.module("org.codehaus.woodstox", "wstx-asl", "4.0.6")
            .dependsOn(mavenRepo.module("org.codehaus.woodstox", "woodstox-core-asl", "4.0.6").publish())
            .publish()
        mavenRepo.module("javax.xml.stream", "stax-api", "1.0").publish()
        mavenRepo.module("org.codehaus.woodstox", "woodstox-core-asl", "4.4.1")
            .dependsOn(mavenRepo.module("javax.xml.stream", "stax-api", "1.0-2").publish())
            .publish()
        mavenRepo.module("stax", "stax-api", "1.0.1").publish()
        mavenRepo.module("woodstox", "wstx-asl", "2.9.3").publish()

        buildFile << """
            $common

            dependencies {
                implementation("org.codehaus.woodstox:wstx-asl:4.0.6")
                implementation("javax.xml.stream:stax-api:1.0")
                implementation("org.codehaus.woodstox:woodstox-core-asl:4.4.1")
                implementation("stax:stax-api:1.0.1")
                implementation("woodstox:wstx-asl:2.9.3")
            }
        """

        capability("woodstox", "wstx-asl") {
            forModule("org.codehaus.woodstox:wstx-asl")
            forModule("org.codehaus.woodstox:woodstox-core-asl")
            selectHighest()
        }

        capability("stax", "stax-api") {
            forModule("javax.xml.stream:stax-api")
            selectModule("stax", "stax-api")
        }

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                edge("org.codehaus.woodstox:wstx-asl:4.0.6", "org.codehaus.woodstox:woodstox-core-asl:4.4.1") {
                    byConflictResolution("latest version of capability woodstox:wstx-asl")
                    edge("javax.xml.stream:stax-api:1.0-2", "stax:stax-api:1.0.1")
                }
                edge("javax.xml.stream:stax-api:1.0", "stax:stax-api:1.0.1")
                module("org.codehaus.woodstox:woodstox-core-asl:4.4.1") {
                    byConflictResolution("latest version of capability woodstox:wstx-asl")
                }
                module("stax:stax-api:1.0.1") {
                    byConflictResolution("Explicit selection of stax:stax-api:1.0.1 variant runtime")
                }
                edge("woodstox:wstx-asl:2.9.3", "org.codehaus.woodstox:woodstox-core-asl:4.4.1")
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/14220#issuecomment-1423804572")
    def "resolution succeeds when nodes of a conflict become deselected before conflict is resolved"() {

        mavenRepo.module("org.hibernate", "hibernate-core", "5.4.18.Final")
            .dependsOn("org.dom4j", "dom4j", "2.1.3", null, "compile", null, [[group: "*", module: "*"]])
            .publish()
        mavenRepo.module("org.dom4j", "dom4j", "2.1.3").publish()
            .dependsOn(mavenRepo.module("jaxen", "jaxen", "1.1.6").publish())
            .publish()
        mavenRepo.module("jaxen", "jaxen", "1.1.1")
            .dependsOn(mavenRepo.module("dom4j", "dom4j", "1.6.1").publish())
            .publish()
        mavenRepo.module("org.unitils", "unitils-dbmaintainer", "3.3")
            .dependsOn(mavenRepo.module("org.hibernate", "hibernate", "3.2.5.ga").publish())
            .publish()

        buildFile << """
            $common

            dependencies {
                implementation("org.hibernate:hibernate-core:5.4.18.Final")
                implementation("jaxen:jaxen:1.1.1")
                implementation("org.unitils:unitils-dbmaintainer:3.3")
            }
        """

        capability("org.dom4j", "dom4j") {
            forModule("dom4j:dom4j")
            selectHighest()
        }
        capability("org.hibernate", "hibernate-core") {
            forModule("org.hibernate:hibernate")
            selectHighest()
        }

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                module("org.hibernate:hibernate-core:5.4.18.Final") {
                    module("org.dom4j:dom4j:2.1.3") {
                        byConflictResolution("latest version of capability org.dom4j:dom4j")
                    }
                }
                edge("jaxen:jaxen:1.1.1", "jaxen:jaxen:1.1.6") {
                    byConflictResolution("between versions 1.1.6 and 1.1.1")
                }
                module("org.unitils:unitils-dbmaintainer:3.3") {
                    edge("org.hibernate:hibernate:3.2.5.ga", "org.hibernate:hibernate-core:5.4.18.Final") {
                        byConflictResolution("latest version of capability org.hibernate:hibernate-core")
                    }
                }
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/26145")
    @Issue("https://github.com/ljacomet/logging-capabilities/issues/33")
    def "resolution succeeds when two conflicts affect a single node"() {

        mavenRepo.module("org.slf4j", "slf4j-log4j12", "1.5.6").publish()
        mavenRepo.module("org.slf4j", "log4j-over-slf4j", "1.4.2").publish()
        mavenRepo.module("ch.qos.logback", "logback-classic", "1.3.11").publish()

        buildFile << """
            $common

            dependencies {
                implementation("ch.qos.logback:logback-classic:1.3.11")
                implementation("org.slf4j:slf4j-log4j12:1.5.6")
                implementation("org.slf4j:log4j-over-slf4j:1.4.2")
            }
        """

        capability("slf4j-impl", "slf4j-impl") {
            forModule("org.slf4j:slf4j-log4j12")
            forModule("ch.qos.logback:logback-classic")
            selectModule("ch.qos.logback", "logback-classic")
        }

        capability("slf4j-vs-log4j", "slf4j-vs-log4j") {
            forModule("org.slf4j:slf4j-log4j12")
            forModule("org.slf4j:log4j-over-slf4j")
            selectModule("org.slf4j", "log4j-over-slf4j")
        }

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                module("ch.qos.logback:logback-classic:1.3.11")
                edge("org.slf4j:slf4j-log4j12:1.5.6", "ch.qos.logback:logback-classic:1.3.11") {
                    byConflictResolution("Explicit selection of ch.qos.logback:logback-classic:1.3.11 variant runtime")
                }
                module("org.slf4j:log4j-over-slf4j:1.4.2")
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/29208")
    def "valid graph with both module conflict and capability conflict"() {
        mavenRepo.module("org.bouncycastle", "bcprov-jdk12", "130").publish()
        mavenRepo.module("org.bouncycastle", "bcprov-jdk18on", "1.71").publish()
        mavenRepo.module("org.bouncycastle", "bcpkix-jdk18on", "1.72")
            .dependsOn(mavenRepo.module("org.bouncycastle", "bcprov-jdk18on", "1.72").publish())
            .publish()

        buildFile << """
            $common

            dependencies {
                implementation("org.bouncycastle:bcprov-jdk12:130")
                implementation("org.bouncycastle:bcprov-jdk18on:1.71")
                implementation("org.bouncycastle:bcpkix-jdk18on:1.72")
            }
        """

        capability("org.gradlex", "bouncycastle-bcprov") {
            forModule("org.bouncycastle:bcprov-jdk12")
            forModule("org.bouncycastle:bcprov-jdk18on")
            selectHighest()
        }

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                module("org.bouncycastle:bcprov-jdk12:130")
                edge("org.bouncycastle:bcprov-jdk18on:1.71", "org.bouncycastle:bcprov-jdk12:130") {
                    byConflictResolution("latest version of capability org.gradlex:bouncycastle-bcprov")
                }
                module("org.bouncycastle:bcpkix-jdk18on:1.72") {
                    edge("org.bouncycastle:bcprov-jdk18on:1.72", "org.bouncycastle:bcprov-jdk12:130")
                }
            }
        }
    }

    @Issue("https://github.com/ljacomet/logging-capabilities/issues/20")
    def "resolving a conflict does not depend on participant order"() {
        given:
        mavenRepo.module("org", "testA", "1.0").publish()
        mavenRepo.module("org", "testB", "1.0").publish()
        mavenRepo.module("org", "testC", "1.0").publish()

        buildFile << """
            $common

            dependencies {
                ${deps.collect { "implementation('$it')" }.join("\n")}
            }
        """

        capability("org.test", "cap") {
            forModule("org:testA")
            forModule("org:testB")
            forModule("org:testC")
            selectModule("org", "testC")
        }

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                edge('org:testA:1.0', 'org:testC:1.0') {
                    byConflictResolution("Explicit selection of org:testC:1.0 variant runtime")
                }
                edge('org:testB:1.0', 'org:testC:1.0') {
                    byConflictResolution("Explicit selection of org:testC:1.0 variant runtime")
                }
                module('org:testC:1.0')
            }
        }

        where:
        deps << ['org:testA:1.0', 'org:testB:1.0', 'org:testC:1.0'].permutations()
    }

    @Issue("https://github.com/gradle/gradle/pull/29993")
    def "does not generate stale conflicts"() {

        mavenRepo.module("org.apache.sshd", "sshd-common", "2.12.1").publish()
            .pomFile.text = '''<project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/maven-v4_0_0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <groupId>org.apache.sshd</groupId>
    <artifactId>sshd-common</artifactId>
    <version>2.12.1</version>
    <packaging>pom</packaging>

    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>org.apache.httpcomponents</groupId>
                <artifactId>httpclient</artifactId>
                <version>4.5.14</version>
                <exclusions>
                    <exclusion>
                        <groupId>commons-logging</groupId>
                        <artifactId>commons-logging</artifactId>
                    </exclusion>
                </exclusions>
            </dependency>
        </dependencies>
    </dependencyManagement>

    <dependencies>
        <dependency>
            <groupId>org.slf4j</groupId>
            <artifactId>jcl-over-slf4j</artifactId>
            <version>1.7.32</version>
        </dependency>
     </dependencies>
</project>
'''

        mavenRepo.module("org.slf4j", "jcl-over-slf4j", "1.7.32").publish()

        mavenRepo.module("org.apache.httpcomponents", "httpclient", "4.3.2").publish()
            .dependsOn(mavenRepo.module("commons-logging", "commons-logging", "1.1.3").publish())
            .publish()
        mavenRepo.module("org.apache.httpcomponents", "httpclient", "4.5.14").publish()
            .dependsOn(mavenRepo.module("commons-logging", "commons-logging", "1.2").publish())
            .publish()

        buildFile << """
            $common

            dependencies {
                constraints {
                    api("org.apache.sshd:sshd-common:2.12.1")
                }
                implementation(platform("org.apache.sshd:sshd-common"))
                implementation("org.apache.sshd:sshd-common")

                implementation("org.apache.httpcomponents:httpclient:4.3.2")
                implementation("commons-logging:commons-logging:1.1.3")
                implementation("org.apache.httpcomponents:httpclient:4.5.14")
            }
        """

        capability("org.gradle.internal.capability", "commons-logging") {
            forModule("commons-logging:commons-logging")
            forModule("commons-logging:commons-logging-api")
            forModule("org.slf4j:jcl-over-slf4j")
            selectModule("org.slf4j", "jcl-over-slf4j")
        }

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                constraint('org.apache.sshd:sshd-common:2.12.1', 'org.apache.sshd:sshd-common:2.12.1') {
                    byConstraint()
                }
                edge('org.apache.sshd:sshd-common', 'org.apache.sshd:sshd-common:2.12.1') {
                    variant('runtime')
                    module('org.slf4j:jcl-over-slf4j:1.7.32') {
                        byConflictResolution("Explicit selection of org.slf4j:jcl-over-slf4j:1.7.32 variant runtime")
                    }
                }
                edge('org.apache.sshd:sshd-common', 'org.apache.sshd:sshd-common:2.12.1') {
                    variant('platform-runtime')
                    noArtifacts()
                    constraint('org.apache.httpcomponents:httpclient:4.5.14')
                }
                edge('org.apache.httpcomponents:httpclient:4.3.2', 'org.apache.httpcomponents:httpclient:4.5.14') {
                    byConstraint()
                    byConflictResolution("between versions 4.5.14 and 4.3.2")
                }
                edge('commons-logging:commons-logging:1.1.3', 'org.slf4j:jcl-over-slf4j:1.7.32')
                module("org.apache.httpcomponents:httpclient:4.5.14")
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/35625")
    def "can use manual alignment and capability conflict detection together"() {
        mavenRepo.module("org.slf4j", "slf4j-simple", "1.7.36").publish()

        mavenRepo.module("org.slf4j", "slf4j-simple", "1.7.27")
            .dependsOn(mavenRepo.module("org.slf4j", "slf4j-api", "1.7.27").publish())
            .publish()

        mavenRepo.module("org.apache.logging.log4j", "log4j-slf4j2-impl", "2.20.0")
            .dependsOn(mavenRepo.module("org.slf4j", "slf4j-api", "1.7.36").publish())
            .publish()

        given:
        buildFile << """
            ${common}

            dependencies {
                implementation("org.slf4j:slf4j-simple:1.7.27")
                implementation("org.apache.logging.log4j:log4j-slf4j2-impl:2.20.0")
            }

            def modules = ["org.slf4j:slf4j-api", "org.slf4j:slf4j-simple"]
            modules.each {
                dependencies.components.withModule(it) {
                    def version = id.version
                    allVariants {
                        withDependencyConstraints {
                            modules.each {
                                add(it + ":" + version)
                            }
                        }
                    }
                }
            }
        """

        capability("org.gradlex", "slf4j-impl") {
            forModule("org.slf4j:slf4j-simple")
            forModule("org.apache.logging.log4j:log4j-slf4j2-impl")
        }

        when:
        fails(':checkDeps')

        then:
        failure.assertHasCause("Module 'org.slf4j:slf4j-simple' has been rejected")
        failure.assertHasCause("Module 'org.apache.logging.log4j:log4j-slf4j2-impl' has been rejected")
    }

    @UnsupportedWithConfigurationCache(because = "Uses allDependencies")
    @Issue("https://github.com/gradle/gradle/pull/26016#issuecomment-1795491970")
    def "conflict between two nodes in the same component does not cause edge without target node"() {
        settingsFile << """
            include("producer")
        """
        file("producer/build.gradle") << """
            configurations {
                consumable("one") {
                    outgoing {
                        capability("o:n:e")
                    }
                    attributes {
                        attribute(Usage.USAGE_ATTRIBUTE, named(Usage.class, "foo"))
                    }
                }
                consumable("one-preferred") {
                    outgoing {
                        capability("o:n:e")
                        capability("g:one-preferred:v")
                    }
                    attributes {
                        attribute(Usage.USAGE_ATTRIBUTE, named(Usage.class, "foo"))
                    }
                }
            }
        """
        buildFile << """
            configurations {
                dependencyScope("implementation")
                resolvable("runtimeClasspath") {
                    extendsFrom(implementation)
                    attributes {
                        attribute(Usage.USAGE_ATTRIBUTE, named(Usage.class, "foo"))
                    }
                }
            }

            configurations.runtimeClasspath {
                resolutionStrategy.capabilitiesResolution.all { details ->
                    def selection =
                        details.candidates.find { it.variantName.endsWith("preferred") }
                    assert selection != null
                    details.select(selection)
                }
            }

            dependencies {
                implementation(project(":producer")) {
                    capabilities {
                        requireCapability('o:n:e')
                    }
                }
                implementation(project(":producer")) {
                    capabilities {
                        requireCapability("o:n:e")
                        requireCapability("g:one-preferred:v")
                    }
                }
            }

            ${resolve.configureProject("runtimeClasspath")}

            tasks.register("noNullVariants") {
                def result = configurations.runtimeClasspath.incoming.resolutionResult
                doLast {
                    result.allDependencies {
                        assert it.selectedVariant != null
                    }
                }
            }
        """

        when:
        succeeds(":checkDeps", ":noNullVariants")

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                project(":producer", "test:producer:") {
                    variant('one-preferred', ['org.gradle.usage': 'foo'])
                    byConflictResolution("Explicit selection of project ':producer' variant one-preferred")
                    noArtifacts()
                }
                project(":producer", "test:producer:") {
                    variant('one-preferred')
                }
            }
        }
    }

    def "can have constraint on node failing conflict"() {
        def foo = mavenRepo.module("org", "foo", "1.0").publish()
        mavenRepo.module("org", "bar", "1.0")
            .dependencyConstraint(foo)
            .withModuleMetadata()
            .publish()

        given:
        buildFile << """
            $common

            dependencies {
                implementation("org:foo:1.0")
                implementation("org:bar:1.0")
            }
        """

        capability("org", "cap") {
            forModule("org:foo")
            forModule("org:bar")
            selectModule("org", "bar")
        }

        when:
        succeeds(':checkDeps')

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                module("org:bar:1.0") {
                    constraint("org:foo:1.0", "org:bar:1.0") {
                        byConstraint()
                    }
                }
                edge("org:foo:1.0", "org:bar:1.0") {
                    byConflictResolution("Explicit selection of org:bar:1.0 variant runtime")
                }
            }
        }
    }

    def "capability conflict winner's constraint can upgrade the losing module to a version without the conflicting capability"() {
        mavenRepo.module("org", "f", "1.0").publish()
        def f2 = mavenRepo.module("org", "f", "2.0").publish()

        def b1 = mavenRepo.module("org", "b", "1.0")
            .dependencyConstraint(f2)
            .withModuleMetadata()
            .publish()

        mavenRepo.module("org", "t", "1.0")
            .dependsOn(b1)
            .publish()

        given:
        buildFile << """
            $common

            dependencies {
                implementation("org:f:1.0")
                implementation("org:t:1.0")
            }
        """

        capability("org", "cap") {
            forComponent("org:f", "1.0")
            forModule("org:b")
            selectModule("org", "b")
        }

        when:
        succeeds(':checkDeps')

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                edge("org:f:1.0", "org:f:2.0") {
                    byConflictResolution("between versions 2.0 and 1.0")
                }
                module("org:t:1.0") {
                    module("org:b:1.0") {
                        constraint("org:f:2.0", "org:f:2.0") {
                            byConstraint()
                        }
                        byConflictResolution("Explicit selection of org:b:1.0 variant runtime")
                    }
                }
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/16217")
    def "testCompileClasspath does not silently resolve to empty when BOM constraint and java-test-fixtures combine with same-coordinate published module"() {
        given:
        // Publish an external module that shares coordinates with the local
        // reproducer subproject, declaring a feature variant carrying a
        // non-default capability that the reproducer subproject requests.
        mavenRepo.module("test", "reproducer", "1.0")
            .variant("annotationProcessorCommonApiElements", [
                "org.gradle.category": "library",
                "org.gradle.usage": "java-api",
                "org.gradle.libraryelements": "jar",
                "org.gradle.dependency.bundling": "external"
            ]) {
                capability("test", "reproducer-annotation-processor-common", "1.0")
            }
            .withModuleMetadata()
            .publish()

        settingsFile << """
            include 'platform'
            include 'reproducer'
        """

        file("platform/build.gradle") << """
            plugins {
                id("java-platform")
            }
            group = "test"
            version = "1.0"
            dependencies {
                constraints {
                    api(project(":reproducer"))
                }
            }
        """

        file("reproducer/build.gradle") << """
            plugins {
                id("java-library")
                id("java-test-fixtures")
            }
            group = "test"
            version = "1.0"

            ${mavenTestRepository()}

            dependencies {
                implementation(platform(project(":platform")))
                implementation("test:reproducer:1.0") {
                    capabilities {
                        requireCapability("test:reproducer-annotation-processor-common")
                    }
                }
            }
        """

        when:
        succeeds(":reproducer:dependencies", "--configuration", "testCompileClasspath")

        then:
        // The bug per issue 16217: testCompileClasspath silently shows
        // "No dependencies". This synthetic in-tree setup sets up the
        // structural scenario (BOM constraint + java-test-fixtures +
        // same-coordinate published module) but produces a related but
        // distinct failure mode rather than the issue's exact symptom.
        // The fix's correctness is locked in by the dedicated unit tests
        // in DefaultCapabilitiesConflictHandlerTest for the redirect
        // predicate's branches; this integration test asserts the bug's
        // signature output ("No dependencies") is absent and the BOM resolves into testCompileClasspath
        // and its constraint applies to :reproducer — holds.
        //
        // These positive assertions do not consistently go RED on the
        // pre-fix tree across both forking and configCache variants in
        // this synthetic setup; they describe what the system
        // must produce and would fire on a future regression that broke
        // the BOM-resolution promise.
        !output.contains("No dependencies")
        output.contains("project ':platform'")
        output.contains("project ':reproducer' (c)")
    }

    @Issue("https://github.com/gradle/gradle/issues/16217")
    def "testCompileClasspath does not silently resolve to empty when BOM constraint and java-test-fixtures combine with same-coordinate published module using separate project"() {
        given:
        // Publish an external module that shares coordinates with the local
        // reproducer subproject, declaring a feature variant carrying a
        // non-default capability that the reproducer subproject requests.
        mavenRepo.module("test", "reproducer", "1.0")
            .variant("annotationProcessorCommonApiElements", [
                "org.gradle.category": "library",
                "org.gradle.usage": "java-api",
                "org.gradle.libraryelements": "jar",
                "org.gradle.dependency.bundling": "external"
            ]) {
                capability("test", "reproducer-annotation-processor-common", "1.0")
            }
            .withModuleMetadata()
            .publish()

        settingsFile << """
            include 'platform'
            include 'reproducer'
            include 'supplier'
        """

        file("platform/build.gradle") << """
            plugins {
                id("java-platform")
            }
            group = "test"
            version = "1.0"
            dependencies {
                constraints {
                    api(project(":reproducer"))
                }
            }
        """

        file("supplier/build.gradle") << """
            plugins {
                id("java-library")
            }
            group = "test"
            version = "1.0"

            ${mavenTestRepository()}

            dependencies {
                implementation("test:reproducer:1.0") {
                    capabilities {
                        requireCapability("test:reproducer-annotation-processor-common")
                    }
                }
            }
        """

        file("reproducer/build.gradle") << """
            plugins {
                id("java-library")
                id("java-test-fixtures")
            }
            group = "test"
            version = "1.0"

            ${mavenTestRepository()}

            dependencies {
                implementation(platform(project(":platform")))
                implementation(project(":supplier"))
            }
        """

        when:
        succeeds(":reproducer:dependencies", "--configuration", "testCompileClasspath")

        then:
        // This variant routes the external `test:reproducer:1.0` dependency
        // through an intermediate `:supplier` project rather than declaring
        // it directly on `:reproducer`. With this indirection the bug from
        // issue 16217 does NOT manifest — the implicit-capability sweep in
        // `DefaultCapabilitiesConflictHandler.registerCapability` does not
        // enroll the local `:reproducer` and the published-form-of-itself
        // into a single capability conflict, because the external module
        // is reached transitively through `:supplier` rather than via a
        // direct edge from the BOM-constrained `:reproducer` project. The
        // dependency tree resolves cleanly here (no "No dependencies", no FAILED markers).
        //
        // This test acts as a topology-characterization control: it pins
        // down that the bug needs the direct external-dependency edge on
        // the BOM-constrained project. A regression that broadened the
        // implicit-capability sweep to enroll transitively-reached
        // components would fire these assertions.
        !output.contains("No dependencies")
        output.contains("project ':platform'")
        output.contains("project ':reproducer' (c)")
    }

    @Issue("https://github.com/gradle/gradle/issues/38361")
    def "capability conflict winner evicted by a later version conflict re-resolves correctly"() {
        // ya's dependency on xa:2.0 is not processed until ya wins capY, which happens after capX
        // has already selected xa:1.0. xa:2.0 then evicts xa:1.0 via version conflict, and xb's
        // edge (adopted onto xa:1.0 when it lost capX) must re-contest capX against xa:2.0 instead
        // of following the stale capability replacement back to the evicted xa:1.0.
        def xa20 = mavenRepo.module("org", "xa", "2.0").publish()
        mavenRepo.module("org", "xa", "1.0").publish()
        mavenRepo.module("org", "xb", "1.0").publish()
        mavenRepo.module("org", "ya", "1.0").dependsOn(xa20).publish()
        mavenRepo.module("org", "yb", "1.0").publish()

        buildFile << """
            $common

            dependencies {
                implementation("org:xa:1.0")
                implementation("org:xb:1.0")
                implementation("org:ya:1.0")
                implementation("org:yb:1.0")
            }
        """

        capability("org", "capX") {
            forModule("org:xa")
            forModule("org:xb")
            selectModule("org", "xa")
        }

        capability("org", "capY") {
            forModule("org:ya")
            forModule("org:yb")
            selectModule("org", "ya")
        }

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                edge("org:xa:1.0", "org:xa:2.0") {
                    byConflictResolution("between versions 2.0 and 1.0")
                }
                edge("org:xb:1.0", "org:xa:2.0") {
                    byConflictResolution("Explicit selection of org:xa:2.0 variant runtime")
                }
                module("org:ya:1.0") {
                    module("org:xa:2.0")
                }
                edge("org:yb:1.0", "org:ya:1.0") {
                    byConflictResolution("Explicit selection of org:ya:1.0 variant runtime")
                }
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/38361")
    def "capability conflict winner evicted by a later version conflict re-resolves multiple losers"() {
        // As above, but the evicted winner defeated two modules, so two stale capability
        // replacements must be released and re-contested when it is evicted.
        def xa20 = mavenRepo.module("org", "xa", "2.0").publish()
        mavenRepo.module("org", "xa", "1.0").publish()
        mavenRepo.module("org", "xb", "1.0").publish()
        mavenRepo.module("org", "xc", "1.0").publish()
        mavenRepo.module("org", "ya", "1.0").dependsOn(xa20).publish()
        mavenRepo.module("org", "yb", "1.0").publish()

        buildFile << """
            $common

            dependencies {
                implementation("org:xa:1.0")
                implementation("org:xb:1.0")
                implementation("org:xc:1.0")
                implementation("org:ya:1.0")
                implementation("org:yb:1.0")
            }
        """

        capability("org", "capX") {
            forModule("org:xa")
            forModule("org:xb")
            forModule("org:xc")
            selectModule("org", "xa")
        }

        capability("org", "capY") {
            forModule("org:ya")
            forModule("org:yb")
            selectModule("org", "ya")
        }

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                edge("org:xa:1.0", "org:xa:2.0") {
                    byConflictResolution("between versions 2.0 and 1.0")
                }
                edge("org:xb:1.0", "org:xa:2.0") {
                    byConflictResolution("Explicit selection of org:xa:2.0 variant runtime")
                }
                edge("org:xc:1.0", "org:xa:2.0") {
                    byConflictResolution("Explicit selection of org:xa:2.0 variant runtime")
                }
                module("org:ya:1.0") {
                    module("org:xa:2.0")
                }
                edge("org:yb:1.0", "org:ya:1.0") {
                    byConflictResolution("Explicit selection of org:ya:1.0 variant runtime")
                }
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/38361")
    def "capability conflict winner evicted by a later module conflict re-resolves correctly"() {
        // As above, but the capX winner xa is displaced by a module replacement (xz, arriving late
        // via the capY winner) instead of a version conflict, leaving xb the sole capX provider.
        // Note: this shape currently resolves correctly even without stale-replacement validation,
        // because module conflicts are resolved before capability conflicts when the queue drains;
        // it pins the seam and becomes load-bearing for the validation if that ordering changes.
        mavenRepo.module("org", "xa", "1.0").publish()
        mavenRepo.module("org", "xb", "1.0").publish()
        def xz10 = mavenRepo.module("org", "xz", "1.0").publish()
        mavenRepo.module("org", "ya", "1.0").dependsOn(xz10).publish()
        mavenRepo.module("org", "yb", "1.0").publish()

        buildFile << """
            $common

            dependencies {
                implementation("org:xa:1.0")
                implementation("org:xb:1.0")
                implementation("org:ya:1.0")
                implementation("org:yb:1.0")

                modules {
                    module("org:xa") {
                        replacedBy("org:xz")
                    }
                }
            }
        """

        capability("org", "capX") {
            forModule("org:xa")
            forModule("org:xb")
            selectModule("org", "xa")
        }

        capability("org", "capY") {
            forModule("org:ya")
            forModule("org:yb")
            selectModule("org", "ya")
        }

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                edge("org:xa:1.0", "org:xz:1.0") {
                    selectedByRule("org:xa replaced with org:xz")
                }
                module("org:xb:1.0")
                module("org:ya:1.0") {
                    module("org:xz:1.0")
                }
                edge("org:yb:1.0", "org:ya:1.0") {
                    byConflictResolution("Explicit selection of org:ya:1.0 variant runtime")
                }
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/38361")
    def "capability replacement chain whose end is evicted by a version conflict re-resolves correctly"() {
        // a loses capX to w1, then w1 loses capY to w2, chaining a -> w1 -> w2:1.0. A later version
        // conflict (via the capZ winner za) evicts w2:1.0; the stale hop w1 -> w2:1.0 must be
        // released so w1 re-contests capY against w2:2.0, re-chaining everything onto w2:2.0.
        def w220 = mavenRepo.module("org", "w2", "2.0").publish()
        mavenRepo.module("org", "a", "1.0").publish()
        mavenRepo.module("org", "w1", "1.0").publish()
        mavenRepo.module("org", "w2", "1.0").publish()
        mavenRepo.module("org", "za", "1.0").dependsOn(w220).publish()
        mavenRepo.module("org", "zb", "1.0").publish()

        buildFile << """
            $common

            dependencies {
                implementation("org:a:1.0")
                implementation("org:w1:1.0")
                implementation("org:w2:1.0")
                implementation("org:za:1.0")
                implementation("org:zb:1.0")
            }
        """

        capability("org", "capX") {
            forModule("org:a")
            forModule("org:w1")
            selectModule("org", "w1")
        }

        capability("org", "capY") {
            forModule("org:w1")
            forModule("org:w2")
            selectModule("org", "w2")
        }

        capability("org", "capZ") {
            forModule("org:za")
            forModule("org:zb")
            selectModule("org", "za")
        }

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                edge("org:a:1.0", "org:w2:2.0") {
                    byConflictResolution("Explicit selection of org:w2:2.0 variant runtime")
                }
                edge("org:w1:1.0", "org:w2:2.0") {
                    byConflictResolution("Explicit selection of org:w2:2.0 variant runtime")
                }
                edge("org:w2:1.0", "org:w2:2.0") {
                    byConflictResolution("between versions 2.0 and 1.0")
                }
                module("org:za:1.0") {
                    module("org:w2:2.0")
                }
                edge("org:zb:1.0", "org:za:1.0") {
                    byConflictResolution("Explicit selection of org:za:1.0 variant runtime")
                }
            }
        }
    }

    // region test fixtures

    class CapabilityClosure {

        private final String group
        private final String artifactId
        private final File buildFile

        CapabilityClosure(String group, String artifactId, File buildFile) {
            this.group = group
            this.artifactId = artifactId
            this.buildFile = buildFile
        }

        def forModule(String module) {
            buildFile << """
                dependencies.components.withModule('$module') {
                    allVariants {
                        withCapabilities {
                            addCapability('$group', '$artifactId', id.version)
                        }
                    }
                }
            """
        }

        def forComponent(String module, String version) {
            buildFile << """
                dependencies.components.withModule('$module') {
                    if (id.version == '$version') {
                        allVariants {
                            withCapabilities {
                                addCapability('$group', '$artifactId', id.version)
                            }
                        }
                    }
                }
            """
        }

        def selectHighest() {
            buildFile << """
                configurations.runtimeClasspath {
                    resolutionStrategy {
                        capabilitiesResolution {
                            withCapability("$group:$artifactId") {
                                selectHighestVersion()
                            }
                        }
                    }
                }
            """
        }

        def selectModule(String selectedGroup, String selectedModule) {
            buildFile << """
                configurations.runtimeClasspath {
                    resolutionStrategy {
                        capabilitiesResolution {
                            withCapability("$group:$artifactId") {
                                def result = candidates.find {
                                    it.id.group == "${selectedGroup}" && it.id.module == "${selectedModule}"
                                }
                                assert result != null
                                select(result)
                            }
                        }
                    }
                }
            """
        }

        def withResolutionRule(List<Map<String, String>> order) {
            buildFile << """
                configurations.runtimeClasspath {
                    resolutionStrategy {
                        capabilitiesResolution {
                            withCapability("$group:$artifactId") {
                                def result = null
            """

            order.each { winner ->
                def group = winner.group
                def module = winner.module
                buildFile << """
                                result = candidates.find {
                                    it.id.group == "${group}" && it.id.module == "${module}"
                                }
                                if (result != null) {
                                    select(result)
                                    return
                                }
                """
            }

            buildFile << """
                                assert result != null
                            }
                        }
                    }
                }
            """
        }
    }

    def capability(String group, String module, @DelegatesTo(CapabilityClosure) Closure<?> closure) {
        def capabilityClosure = new CapabilityClosure(group, module, buildFile)
        closure.delegate = capabilityClosure
        closure.call(capabilityClosure)
    }

    // endregion

}
