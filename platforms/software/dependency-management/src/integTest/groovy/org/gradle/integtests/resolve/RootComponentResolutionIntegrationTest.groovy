/*
 * Copyright 2023 the original author or authors.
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
import org.gradle.integtests.fixtures.executer.GradleContextualExecuter
import org.gradle.integtests.fixtures.resolve.ResolveTestFixture
import org.gradle.test.fixtures.dsl.GradleDsl
import org.gradle.util.internal.ToBeImplemented
import spock.lang.Issue

/**
 * Tests interactions a Configuration's root component during resolution.
 * This includes verifying component identity in resolution results, and
 * ensuring the configuration can select other variants in the same component.
 */
class RootComponentResolutionIntegrationTest extends AbstractIntegrationSpec {
    ResolveTestFixture resolve = new ResolveTestFixture(testDirectory)

    def setup() {
        settingsFile << "rootProject.name = 'root'"
    }

    def "resolvable configuration does not contribute artifacts"() {
        mavenRepo.module("org", "foo").publish()
        buildFile << """
            configurations {
                conf {
                    outgoing {
                        artifact file("foo.txt")
                    }
                }
            }

            // To ensure we do not run into short-circuit resolver
            repositories { maven { url = "${mavenRepo.uri}" } }
            dependencies {
                conf "org:foo:1.0"
            }

            task resolve {
                def files = configurations.conf.incoming.files
                doLast {
                    assert files.files*.name == ["foo-1.0.jar"]
                }
            }
        """

        expect:
        succeeds("resolve")
    }

    def "resolvable configuration does not contribute artifacts with variant reselection"() {
        mavenRepo.module("org", "foo").artifact(classifier: "sources").publish()
        buildFile << """
            plugins {
                id("jvm-ecosystem")
            }
            configurations {
                conf {
                    outgoing {
                        artifact file("foo.txt")
                    }
                }
                secondary {
                    outgoing {
                        artifact file("bar.txt")
                    }
                    attributes {
                        attribute(DocsType.DOCS_TYPE_ATTRIBUTE, objects.named(DocsType, DocsType.SOURCES))
                    }
                }
            }

            // To ensure we do not run into short-circuit resolver
            repositories { maven { url = "${mavenRepo.uri}" } }
            dependencies {
                conf "org:foo:1.0"
            }

            task resolve {
                def files = configurations.conf.incoming.artifactView {
                    withVariantReselection()
                    attributes {
                        attribute(DocsType.DOCS_TYPE_ATTRIBUTE, objects.named(DocsType, DocsType.SOURCES))
                    }
                }.files
                doLast {
                    assert files*.name == ["foo-1.0-sources.jar"]
                }
            }
        """

        expect:
        succeeds("resolve")
    }

    def "configuration cannot resolve itself"() {
        buildFile << """
            configurations {
                conf {
                    outgoing {
                        artifact file("foo.txt")
                    }
                    attributes {
                        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category, "foo"))
                    }
                }
            }

            dependencies {
                conf project()
            }

            task resolve {
                def files = configurations.conf.incoming.files
                doLast {
                    assert files.files*.name == ["foo.txt"]
                }
            }
        """

        when:
        fails("resolve")

        then:
        failure.assertHasCause("Cannot select root node 'conf' as a variant. Configurations should not act as both a resolution root and a variant simultaneously. Be sure to mark configurations meant for resolution as canBeConsumed=false or use the 'resolvable(String)' configuration factory method to create them.")
    }

    def "resolvable configuration and consumable configuration from same project live in same resolved component"() {
        buildFile << """
            configurations {
                conf {
                    canBeConsumed = false
                    attributes {
                        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category, "foo"))
                    }
                }
                other {
                    outgoing {
                        artifact file("foo.txt")
                    }
                    attributes {
                        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category, "foo"))
                    }
                }
            }

            dependencies {
                conf project()
            }

            task resolve {
                def result = configurations.conf.incoming.resolutionResult
                def root = result.root
                assert root.id.projectName == 'root'
                assert root.variants.size() == 2
                def conf = root.variants.find { it.displayName == 'conf' }
                def other = root.variants.find { it.displayName == 'other' }
                assert conf != null
                assert other != null
            }
        """

        expect:
        succeeds("resolve")
    }

    @ToBeImplemented("See #30320, the final solution might be different and require this test to be updated")
    // This is not necessarily desired behavior, or important behavior at all.
    // The detached configuration is _not_ the project. It should not claim to be the project.
    // Ideally, this configuration would have an unspecified identity, similar to init, settings, and standalone scripts.
    def "project detached configurations are identified by the root project's identity"() {
        mavenRepo.module("org", "foo").publish()
        buildFile << """
            ${mavenTestRepository()}

            version = "1.0"
            group = "foo"

            task resolve {
                def rootComponent = configurations.detachedConfiguration(
                    dependencies.create("org:foo:1.0")
                ).incoming.resolutionResult.rootComponent
                doLast {
                    def root = rootComponent.get()
                    assert root.moduleVersion.group == "foo"
                    assert root.moduleVersion.name == "root-detachedConfiguration1"
                    assert root.moduleVersion.version == "1.0"
                    assert root.id instanceof ModuleComponentIdentifier
                    assert root.id.group == "foo"
                    assert root.id.module == "root-detachedConfiguration1"
                    assert root.id.version == "1.0"
                }
            }
        """

        expect:
        fails("resolve")
    }

    def "declaring a dependency on the resolving project's module identity resolves to the root component"() {
        settingsFile << """
            rootProject.name = 'my-project'
        """
        buildKotlinFile << """
            group = "com.example"
            version = "1.0.0"

            val elements = configurations.consumable("elements") {
                attributes.attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
            }
            val deps = configurations.dependencyScope("deps")
            val classpath = configurations.resolvable("classpath") {
                extendsFrom(deps.get())
                attributes.attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
            }

            ${mavenTestRepository(GradleDsl.KOTLIN)}

            dependencies {
                deps("com.example:my-project:1.0.0")
            }

            tasks.register("resolve") {
                val files = classpath.get().incoming.files
                dependsOn(files)
                doLast {
                    println(files.files.map { it.name })
                }
            }
        """

        expect:
        executer.expectDocumentedDeprecationWarning("Depending on the current project by its module coordinates has been deprecated. Starting with Gradle 10, this dependency will be resolved from repositories instead. To continue resolving to the current project, use a project dependency instead. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_9.html#module_identity_for_root_component")
        succeeds("resolve")
    }

    def "declaring a dependency on the resolving project's module identity from another project resolves to the root component"() {
        settingsFile << """
            include 'other'
            rootProject.name = 'root'
        """

        buildFile << """
            plugins {
                id("java-library")
            }

            group = "org.test"
            version = "1.0"

            ${mavenTestRepository()}

            dependencies {
                implementation(project(":other"))
            }
        """

        file("other/build.gradle") << """
            plugins {
                id("java-library")
            }

            group = "org.test"
            version = "1.0"

            dependencies {
                implementation("org.test:root:1.0")
            }
        """

        expect:
        executer.expectDocumentedDeprecationWarning("Depending on the current project by its module coordinates has been deprecated. Starting with Gradle 10, this dependency will be resolved from repositories instead. To continue resolving to the current project, use a project dependency instead. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_9.html#module_identity_for_root_component")
        succeeds(":dependencies", "--configuration", "runtimeClasspath")
    }

    @Issue("https://github.com/gradle/gradle/issues/847")
    def "a dependency on another project with the same coordinates and version resolves to the resolving project"() {
        settingsFile << """
            include("a:foo")
            include("b:foo")
        """
        file("a/foo/build.gradle") << """
            ${libraryConfigurations()}
            group = "org.test"
            dependencies {
                deps(project(":b:foo"))
            }
            ${resolve.configureProject("classpath")}
        """
        file("b/foo/build.gradle") << """
            ${libraryConfigurations()}
            group = "org.test"
        """

        when:
        def times = GradleContextualExecuter.configCache ? 2 : 1 // With CC, the second resolution has a build script location, so its warning is not deduplicated
        times.times { executer.expectDocumentedDeprecationWarning("Depending on another project with the same module coordinates as the current project has been deprecated. Starting with Gradle 10, this dependency will resolve to the other project instead of the current project. The dependency is on project ':b:foo'. Give each project distinct module coordinates. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_9.html#module_identity_for_root_component") }
        succeeds(":a:foo:checkDeps")

        then:
        resolve.expectGraph(":a:foo") {
            root(":a:foo", "org.test:foo:unspecified") {
                variant("classpath")
                edge("project ':b:foo'", ":a:foo", "org.test:foo:unspecified") {
                    variant("elements")
                    noArtifacts()
                    edge("project ':b:foo'", ":a:foo", "org.test:foo:unspecified") {
                        variant("elements")
                    }
                }
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/847")
    def "a dependency on another project with the same coordinates and a lower version resolves to the resolving project"() {
        settingsFile << """
            include("a:foo")
            include("b:foo")
        """
        file("a/foo/build.gradle") << """
            ${libraryConfigurations()}
            group = "org.test"
            version = "2"
            dependencies {
                deps(project(":b:foo"))
            }
            ${resolve.configureProject("classpath")}
        """
        file("b/foo/build.gradle") << """
            ${libraryConfigurations()}
            group = "org.test"
            version = "1"
        """

        when:
        def times = GradleContextualExecuter.configCache ? 2 : 1 // With CC, the second resolution has a build script location, so its warning is not deduplicated
        times.times { executer.expectDocumentedDeprecationWarning("Depending on another project with the same module coordinates as the current project has been deprecated. Starting with Gradle 10, this dependency will resolve to the other project instead of the current project. The dependency is on project ':b:foo'. Give each project distinct module coordinates. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_9.html#module_identity_for_root_component") }
        succeeds(":a:foo:checkDeps")

        then:
        resolve.expectGraph(":a:foo") {
            root(":a:foo", "org.test:foo:2") {
                variant("classpath")
                edge("project ':b:foo'", ":a:foo", "org.test:foo:2") {
                    variant("elements")
                    noArtifacts()
                    edge("project ':b:foo'", ":a:foo", "org.test:foo:2") {
                        variant("elements")
                    }
                }
            }
        }
    }

    def "a dependency on another project with the same coordinates and a higher version resolves to that project"() {
        settingsFile << """
            include("a:foo")
            include("b:foo")
        """
        file("a/foo/build.gradle") << """
            ${libraryConfigurations()}
            group = "org.test"
            version = "1"
            dependencies {
                deps(project(":b:foo"))
            }
            ${resolve.configureProject("classpath")}
        """
        file("b/foo/build.gradle") << """
            ${libraryConfigurations()}
            group = "org.test"
            version = "2"
        """

        when:
        succeeds(":a:foo:checkDeps")

        then:
        resolve.expectGraph(":a:foo") {
            root(":a:foo", "org.test:foo:1") {
                project(":b:foo", "org.test:foo:2") {
                    variant("elements")
                    byConflictResolution("between versions 2 and 1")
                    noArtifacts()
                }
            }
        }
    }

    static String libraryConfigurations() {
        """
            def depsScope = configurations.dependencyScope("deps")
            configurations.resolvable("classpath") {
                extendsFrom(depsScope.get())
                attributes.attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category, Category.LIBRARY))
            }
            configurations.consumable("elements") {
                extendsFrom(depsScope.get())
                attributes.attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category, Category.LIBRARY))
            }
        """
    }

}
