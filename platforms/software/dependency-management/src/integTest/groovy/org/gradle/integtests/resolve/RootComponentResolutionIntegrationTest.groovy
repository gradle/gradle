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
import org.gradle.integtests.fixtures.resolve.ResolveTestFixture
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

    def "configuration can resolve itself"() {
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

        expect:
        succeeds("resolve")
    }

    def "resolvable configuration and consumable configuration from same project live in different components"() {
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
                def rootComponentProvider = result.rootComponent
                def rootVariantProvider = result.rootVariant

                doLast {
                    def rootComponent = rootComponentProvider.get()
                    def rootVariant = rootVariantProvider.get()

                    assert rootComponent.id instanceof RootComponentIdentifier
                    assert rootComponent.variants*.displayName == ["conf"]

                    def dependencies = rootComponent.getDependenciesForVariant(rootVariant)
                    assert dependencies.size() == 1

                    def projectComponent = dependencies.first().selected
                    assert projectComponent.id instanceof ProjectComponentIdentifier
                    assert projectComponent.id.projectPath == ":"
                    assert projectComponent.variants*.displayName == ["other"]
                }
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

    def "declaring a dependency on the resolving project's module coordinates resolves from repositories"() {
        mavenRepo.module("com.example", "my-project", "1.0.0").publish()
        settingsFile << """
            rootProject.name = "my-project"
        """
        buildFile << """
            group = "com.example"
            version = "1.0.0"

            configurations {
                consumable("elements") {
                    attributes.attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category, Category.LIBRARY))
                }
                dependencyScope("deps")
                resolvable("classpath") {
                    extendsFrom(deps)
                    attributes.attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category, Category.LIBRARY))
                }
            }

            ${mavenTestRepository()}

            dependencies {
                deps("com.example:my-project:1.0.0")
            }

            ${resolve.configureProject("classpath")}
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", "com.example:my-project:1.0.0") {
                module("com.example:my-project:1.0.0")
            }
        }
    }

    def "declaring a dependency on the resolving project's module coordinates from another project resolves from repositories"() {
        mavenRepo.module("org.test", "root", "1.0").publish()
        settingsFile << """
            include("other")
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

            ${resolve.configureProject("runtimeClasspath")}
        """

        file("other/build.gradle") << """
            plugins {
                id("java-library")
            }

            group = "org.test"
            version = "1.0"

            ${mavenTestRepository()}

            dependencies {
                implementation("org.test:root:1.0")
            }
        """

        when:
        succeeds(":checkDeps")

        then:
        resolve.expectGraph {
            root(":", "org.test:root:1.0") {
                project(":other", "org.test:other:1.0") {
                    variant("runtimeElements")
                    module("org.test:root:1.0")
                }
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/847")
    def "a dependency on another project with the same coordinates resolves to that project when its version is #description"() {
        def libraryConfigurations = """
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
        settingsFile << """
            include("a:foo")
            include("b:foo")
        """
        file("a/foo/build.gradle") << """
            ${libraryConfigurations}
            group = "org.test"
            version = "${consumerVersion}"
            dependencies {
                deps(project(":b:foo"))
            }
            ${resolve.configureProject("classpath")}
        """
        file("b/foo/build.gradle") << """
            ${libraryConfigurations}
            group = "org.test"
            version = "${producerVersion}"
        """

        when:
        succeeds(":a:foo:checkDeps")

        then:
        resolve.expectGraph(":a:foo") {
            root(":a:foo", "org.test:foo:${consumerVersion}") {
                project(":b:foo", "org.test:foo:${producerVersion}") {
                    variant("elements")
                    noArtifacts()
                }
            }
        }

        where:
        description | consumerVersion | producerVersion
        "the same"  | "1"             | "1"
        "lower"     | "2"             | "1"
        "higher"    | "1"             | "2"
    }

}
