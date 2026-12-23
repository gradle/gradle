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

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.resolve.ResolveTestFixture
import org.gradle.test.fixtures.dsl.GradleDsl
import spock.lang.Issue

/**
 * Tests for {@code DependencySubstitution.useModule} and {@code DependencySubstitution.useProject},
 * which change the target of a substitution while keeping the attributes and capabilities of the request.
 */
class DependencySubstitutionKeepingVariantIntegrationTest extends AbstractIntegrationSpec {

    def resolve = new ResolveTestFixture(testDirectory)

    def setup() {
        settingsFile << """
            rootProject.name = "depsub"
        """
        buildFile << """
            plugins {
                id("java-library")
            }

            ${mavenTestRepository()}

            ${resolve.configureProject("runtimeClasspath")}
        """
    }

    @Issue("https://github.com/gradle/gradle/issues/14396")
    def "can rewrite the group of every dependency without breaking platform or test fixtures dependencies"() {
        def external = mavenRepo.module("org", "external", "2.0").publish()
        mavenRepo.module("com.mycompany.branch", "platform", "1.0-branch").hasPackaging("pom").dependencyConstraint(external).publish()
        publishLibraryWithTestFixtures("com.mycompany.branch", "lib", "1.0-branch")
        mavenRepo.module("com.mycompany.branch", "service", "1.0-branch").dependsOn("com.mycompany", "lib", "1.0").publish()

        buildFile << """
            dependencies {
                implementation(platform("com.mycompany:platform:1.0"))
                implementation("org:external")
                implementation("com.mycompany:service:1.0")
                implementation(testFixtures("com.mycompany:lib:1.0"))
            }

            def branchGroups = ["com.mycompany": "com.mycompany.branch"]
            configurations.runtimeClasspath.resolutionStrategy.dependencySubstitution {
                all {
                    if (requested instanceof ModuleComponentSelector && branchGroups.containsKey(requested.group)) {
                        useModule(branchGroups[requested.group], requested.module, "1.0-branch")
                    }
                }
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("com.mycompany:platform:1.0", "com.mycompany.branch:platform:1.0-branch") {
                    variant("platform-runtime")
                    selectedByRule()
                    noArtifacts()
                    constraint("org:external:2.0")
                }
                edge("org:external", "org:external:2.0") {
                    byConstraint()
                }
                edge("com.mycompany:service:1.0", "com.mycompany.branch:service:1.0-branch") {
                    selectedByRule()
                    edge("com.mycompany:lib:1.0", "com.mycompany.branch:lib:1.0-branch") {
                        variant("runtime")
                        selectedByRule()
                    }
                }
                edge("com.mycompany:lib:1.0", "com.mycompany.branch:lib:1.0-branch") {
                    variant("testFixturesRuntime")
                    artifact(classifier: "test-fixtures")
                }
            }
        }
    }

    def "useModule keeps a platform dependency a platform"() {
        mavenRepo.module(group, "bom", "2.0").hasPackaging("pom").publish()

        buildFile << """
            dependencies {
                implementation(platform("org:bom:1.0"))
            }

            configurations.runtimeClasspath.resolutionStrategy.dependencySubstitution {
                all {
                    if (requested instanceof ModuleComponentSelector && requested.module == "bom") {
                        useModule("${group}", "bom", "2.0")
                    }
                }
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("org:bom:1.0", "${group}:bom:2.0") {
                    variant("platform-runtime")
                    selectedByRule()
                    noArtifacts()
                }
            }
        }

        where:
        group << ["org", "other"]
    }

    def "useModule keeps the requested test fixtures capability"() {
        publishLibraryWithTestFixtures(group, "lib", "2.0")

        buildFile << """
            dependencies {
                implementation(testFixtures("org:lib:1.0"))
            }

            configurations.runtimeClasspath.resolutionStrategy.dependencySubstitution {
                all {
                    if (requested instanceof ModuleComponentSelector && requested.module == "lib") {
                        useModule("${group}", "lib", "2.0")
                    }
                }
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("org:lib:1.0", "${group}:lib:2.0") {
                    variant("testFixturesRuntime")
                    selectedByRule()
                    artifact(classifier: "test-fixtures")
                }
            }
        }

        where:
        group << ["org", "other"]
    }

    def "useModule replaces a project dependency with a module and keeps the requested test fixtures capability"() {
        publishLibraryWithTestFixtures("org", "lib", "2.0")

        settingsFile << """
            include("lib")
        """
        file("lib/build.gradle") << """
            plugins {
                id("java-library")
                id("java-test-fixtures")
            }
        """

        buildFile << """
            dependencies {
                implementation(testFixtures(project(":lib")))
            }

            configurations.runtimeClasspath.resolutionStrategy.dependencySubstitution {
                all {
                    if (requested instanceof ProjectComponentSelector) {
                        useModule("org", "lib", "2.0")
                    }
                }
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("project ':lib'", "org:lib:2.0") {
                    variant("testFixturesRuntime")
                    selectedByRule()
                    artifact(classifier: "test-fixtures")
                }
            }
        }
    }

    def "eachDependency useVersion replaces a project dependency with a module and keeps the requested test fixtures capability"() {
        publishLibraryWithTestFixtures("org", "lib", "2.0")

        settingsFile << """
            include("lib")
        """
        file("lib/build.gradle") << """
            plugins {
                id("java-library")
                id("java-test-fixtures")
            }

            group = "org"
        """

        buildFile << """
            dependencies {
                implementation(testFixtures(project(":lib")))
            }

            configurations.runtimeClasspath.resolutionStrategy.eachDependency {
                if (requested.group == "org" && requested.name == "lib") {
                    useVersion("2.0")
                }
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("project ':lib'", "org:lib:2.0") {
                    variant("testFixturesRuntime")
                    selectedByRule()
                    artifact(classifier: "test-fixtures")
                }
            }
        }
    }

    def "useModule replaces a project platform dependency with a module and keeps it a platform"() {
        mavenRepo.module("org", "bom", "2.0").hasPackaging("pom").publish()

        settingsFile << """
            include("platform")
        """
        file("platform/build.gradle") << """
            plugins {
                id("java-platform")
            }
        """

        buildFile << """
            dependencies {
                implementation(platform(project(":platform")))
            }

            configurations.runtimeClasspath.resolutionStrategy.dependencySubstitution {
                all {
                    if (requested instanceof ProjectComponentSelector) {
                        useModule("org", "bom", "2.0")
                    }
                }
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("project ':platform'", "org:bom:2.0") {
                    variant("platform-runtime")
                    selectedByRule()
                    noArtifacts()
                }
            }
        }
    }

    def "useModule interprets the version as in dependency notation: #version"() {
        ["1.0", "2.0", "2.5", "3.0"].each {
            mavenRepo.module("org", "lib", it).publish()
        }
        mavenRepo.module("org", "consumer", "1.0").dependsOn("org", "lib", "3.0").publish()

        buildFile << """
            dependencies {
                implementation("org:lib:1.0")
                implementation("org:consumer:1.0")
            }

            configurations.runtimeClasspath.resolutionStrategy.dependencySubstitution {
                all {
                    if (requested instanceof ModuleComponentSelector && requested.module == "lib" && requested.version == "1.0") {
                        useModule("org", "lib", "${version}")
                    }
                }
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("org:lib:1.0", "org:lib:${selected}") {
                    selectedByRule()
                    reasons(delegate)
                }
                module("org:consumer:1.0") {
                    edge("org:lib:3.0", "org:lib:${selected}")
                }
            }
        }

        where:
        version            | selected | reasons
        "2.0"              | "3.0"    | { it.byConflictResolution("between versions 3.0 and 2.0") }
        "2.0!!"            | "2.0"    | { it.byAncestor() }
        "[2.0, 3.0)!!"     | "2.5"    | { it.notRequested().byReason("didn't match version 3.0").byAncestor() }
        "[2.0, 3.0)!!2.0"  | "2.0"    | { it.byAncestor() }
    }

    def "useModule accepts a rich version"() {
        ["1.0", "2.0", "3.0"].each {
            mavenRepo.module("org", "lib", it).publish()
        }
        mavenRepo.module("org", "consumer", "1.0").dependsOn("org", "lib", "3.0").publish()

        buildFile << """
            dependencies {
                implementation("org:lib:1.0")
                implementation("org:consumer:1.0")
            }

            configurations.runtimeClasspath.resolutionStrategy.dependencySubstitution {
                all {
                    if (requested instanceof ModuleComponentSelector && requested.module == "lib" && requested.version == "1.0") {
                        useModule("org", "lib") {
                            strictly("[2.0, 3.0)")
                            prefer("2.0")
                        }
                    }
                }
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("org:lib:1.0", "org:lib:2.0") {
                    selectedByRule()
                    byAncestor()
                }
                module("org:consumer:1.0") {
                    edge("org:lib:3.0", "org:lib:2.0")
                }
            }
        }
    }

    def "useModule keeps the strict version of the requested dependency when given its version constraint"() {
        ["2.0", "3.0"].each {
            mavenRepo.module("fork", "lib", it).publish()
        }
        mavenRepo.module("org", "consumer", "1.0").dependsOn("fork", "lib", "3.0").publish()

        buildFile << """
            dependencies {
                implementation("org:lib:2.0!!")
                implementation("org:consumer:1.0")
            }

            configurations.runtimeClasspath.resolutionStrategy.dependencySubstitution {
                all {
                    if (requested instanceof ModuleComponentSelector && requested.group == "org" && requested.module == "lib") {
                        useModule("fork", requested.module, requested.versionConstraint)
                    }
                }
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("org:lib:{strictly 2.0}", "fork:lib:2.0") {
                    selectedByRule()
                    byAncestor()
                }
                module("org:consumer:1.0") {
                    edge("fork:lib:3.0", "fork:lib:2.0")
                }
            }
        }
    }

    def "useModule accepts a rich version in the Kotlin DSL"() {
        ["1.0", "2.0", "3.0"].each {
            mavenRepo.module("org", "lib", it).publish()
        }
        mavenRepo.module("org", "consumer", "1.0").dependsOn("org", "lib", "3.0").publish()

        buildFile.delete()
        buildKotlinFile << """
            plugins {
                id("java-library")
            }

            ${mavenTestRepository(GradleDsl.KOTLIN)}

            dependencies {
                implementation("org:lib:1.0")
                implementation("org:consumer:1.0")
            }

            configurations.runtimeClasspath {
                resolutionStrategy.dependencySubstitution {
                    all {
                        requested.let {
                            if (it is ModuleComponentSelector && it.module == "lib" && it.version == "1.0") {
                                useModule("org", "lib") {
                                    strictly("2.0")
                                }
                            }
                        }
                    }
                }
            }

            apply(from = "resolve.gradle")
        """
        file("resolve.gradle") << resolve.configureProject("runtimeClasspath")

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("org:lib:1.0", "org:lib:2.0") {
                    selectedByRule()
                    byAncestor()
                }
                module("org:consumer:1.0") {
                    edge("org:lib:3.0", "org:lib:2.0")
                }
            }
        }
    }

    def "useProject replaces a platform dependency with a project and keeps it a platform"() {
        settingsFile << """
            include("platform")
        """
        file("platform/build.gradle") << """
            plugins {
                id("java-platform")
            }
        """

        buildFile << """
            dependencies {
                implementation(platform("org:bom:1.0"))
            }

            configurations.runtimeClasspath.resolutionStrategy.dependencySubstitution {
                all {
                    if (requested instanceof ModuleComponentSelector && requested.module == "bom") {
                        useProject(":platform")
                    }
                }
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("org:bom:1.0", ":platform", "depsub:platform:") {
                    variant("runtimeElements", ["org.gradle.category": "platform", "org.gradle.usage": "java-runtime"])
                    selectedByRule()
                    noArtifacts()
                }
            }
        }
    }

    def "useProject replaces a module dependency with a project and keeps the requested test fixtures capability"() {
        settingsFile << """
            include("lib")
        """
        file("lib/build.gradle") << """
            plugins {
                id("java-library")
                id("java-test-fixtures")
            }
        """

        buildFile << """
            dependencies {
                implementation(testFixtures("org:lib:1.0"))
            }

            configurations.runtimeClasspath.resolutionStrategy.dependencySubstitution {
                all {
                    if (requested instanceof ModuleComponentSelector && requested.module == "lib") {
                        useProject(":lib")
                    }
                }
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("org:lib:1.0", ":lib", "depsub:lib:") {
                    variant("testFixturesRuntimeElements")
                    selectedByRule()
                    artifact(classifier: "test-fixtures")
                    project(":lib", "depsub:lib:") {
                        variant("runtimeElements")
                        artifact(name: "lib")
                    }
                }
            }
        }
    }

    def "useProject replaces a project platform dependency with another project and keeps it a platform"() {
        settingsFile << """
            include("old")
            include("new")
        """
        file("old/build.gradle") << """
            plugins {
                id("java-platform")
            }
        """
        file("new/build.gradle") << """
            plugins {
                id("java-platform")
            }
        """

        buildFile << """
            dependencies {
                implementation(platform(project(":old")))
            }

            configurations.runtimeClasspath.resolutionStrategy.dependencySubstitution {
                all {
                    if (requested instanceof ProjectComponentSelector && requested.projectPath == ":old") {
                        useProject(":new")
                    }
                }
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("project ':old'", ":new", "depsub:new:") {
                    variant("runtimeElements", ["org.gradle.category": "platform", "org.gradle.usage": "java-runtime"])
                    selectedByRule()
                    noArtifacts()
                }
            }
        }
    }

    def "useProject replaces a project dependency with another project and keeps the requested test fixtures capability"() {
        settingsFile << """
            include("old")
            include("new")
        """
        file("old/build.gradle") << """
            plugins {
                id("java-library")
                id("java-test-fixtures")
            }
        """
        file("new/build.gradle") << """
            plugins {
                id("java-library")
                id("java-test-fixtures")
            }
        """

        buildFile << """
            dependencies {
                implementation(testFixtures(project(":old")))
            }

            configurations.runtimeClasspath.resolutionStrategy.dependencySubstitution {
                all {
                    if (requested instanceof ProjectComponentSelector && requested.projectPath == ":old") {
                        useProject(":new")
                    }
                }
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("project ':old'", ":new", "depsub:new:") {
                    variant("testFixturesRuntimeElements")
                    selectedByRule()
                    artifact(classifier: "test-fixtures")
                    project(":new", "depsub:new:") {
                        variant("runtimeElements")
                        artifact(name: "new")
                    }
                }
            }
        }
    }

    def "because sets the reason of the target selected by the rule (#description)"() {
        mavenRepo.module("org", "lib", "2.0").publish()

        buildFile << """
            dependencies {
                implementation("org:lib:1.0")
            }

            configurations.runtimeClasspath.resolutionStrategy.dependencySubstitution {
                ${rules}
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("org:lib:1.0", "org:lib:2.0") {
                    if (reason) {
                        selectedByRule(reason)
                    } else {
                        selectedByRule()
                    }
                }
            }
        }

        where:
        description                           | rules                                                                                     | reason
        "after the target"                    | 'all { useModule("org", "lib", "2.0"); because("after") }'                                | "after"
        "before the target"                   | 'all { because("before"); useModule("org", "lib", "2.0") }'                               | "before"
        "after the reason of useTarget"       | 'all { useTarget("org:lib:2.0", "first"); because("second") }'                            | "second"
        "before the reason of useTarget"      | 'all { because("first"); useTarget("org:lib:2.0", "second") }'                            | "second"
        "in a rule that selects no target"    | 'all { useModule("org", "lib", "2.0"); because("first") }\n all { because("ignored") }'   | "first"
        "before the target of another rule"   | 'all { because("ignored") }\n all { useModule("org", "lib", "2.0") }'                     | null
    }

    def "useProject selects the project of the build the rule was added for"() {
        settingsFile << """
            include("lib")
            includeBuild("included") {
                dependencySubstitution {
                    all {
                        if (requested instanceof ModuleComponentSelector && requested.module == "from-included") {
                            useProject(":lib")
                        }
                    }
                }
            }
        """
        file("lib/build.gradle") << """
            plugins {
                id("java-library")
            }
            group = "org.root"
            version = "1.0"
        """
        file("included/settings.gradle") << """
            rootProject.name = "included"
            include("lib")
        """
        file("included/lib/build.gradle") << """
            plugins {
                id("java-library")
            }
            group = "org.included"
            version = "1.0"
        """
        buildFile << """
            dependencies {
                implementation("org:from-root:1.0")
                implementation("org:from-included:1.0")
            }

            configurations.runtimeClasspath.resolutionStrategy.dependencySubstitution {
                all {
                    if (requested instanceof ModuleComponentSelector && requested.module == "from-root") {
                        useProject(":lib")
                    }
                }
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", ":depsub:") {
                edge("org:from-root:1.0", ":lib", "org.root:lib:1.0") {
                    selectedByRule()
                }
                edge("org:from-included:1.0", ":included:lib", "org.included:lib:1.0") {
                    selectedByRule()
                }
            }
        }
    }

    private void publishLibraryWithTestFixtures(String group, String name, String version) {
        Map<String, String> runtime = ["org.gradle.usage": "java-runtime", "org.gradle.category": "library"]
        mavenRepo.module(group, name, version)
            .withModuleMetadata()
            .withoutDefaultVariants()
            .variant("runtime", runtime) {
                artifact("${name}-${version}.jar")
            }
            .variant("testFixturesRuntime", runtime) {
                capability(group, "${name}-test-fixtures", version)
                artifact("${name}-${version}-test-fixtures.jar")
            }
            .publish()
    }

}
