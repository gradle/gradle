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

package org.gradle.integtests.resolve.api

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.test.fixtures.plugin.PluginBuilder

/**
 * Tests the behavior of the dependencies block and the configuration's dependency and
 * dependency constraint sets between configuration types and DSLs.
 */
class DeclarableConfigurationIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        mavenRepo.module("org", "foo", "1.0").publish()
        mavenRepo.module("org", "bar", "1.0").publish()

        // `libs.nested` is a ProviderConvertible, because `nested` is both a library and a group of libraries.
        versionCatalogFile """
            [libraries]
            foo = "org:foo:1.0"
            bar = "org:bar:1.0"
            nested = "org:foo:1.0"
            nested-leaf = "org:bar:1.0"

            [bundles]
            both = ["foo", "bar"]
        """
    }

    def "Groovy DSL can't declare dependency #notation against non-declarable configuration"() {
        buildFile """
            ${groovyConfigurations()}

            dependencies {
                $notation
            }
        """

        when:
        fails("help")

        then:
        failure.assertHasErrorOutput("Dependencies can not be declared against the `$configuration` configuration.")

        where:
        declaration << [
            'CONF("org:foo:1.0")',
            'CONF("org:foo:1.0") { transitive = false }',
            'CONF(project.dependencies.create("org:foo:1.0"))',
            'CONF(files("a.jar"))',
            'CONF(platform("org:foo:1.0"))',
            'CONF(libs.bundles.both)',
            'add("CONF", "org:foo:1.0")',
            'add("CONF", "org:foo:1.0") { transitive = false }',
        ]

        combined:
        configuration << ["toolClasspath", "toolElements"]

        notation = declaration.replace("CONF", configuration)
    }

    def "Groovy DSL can't declare dependency constraint #notation against non-declarable configuration"() {
        buildFile """
            ${groovyConfigurations()}

            dependencies {
                $notation
            }
        """

        when:
        fails("help")

        then:
        failure.assertHasErrorOutput("Dependency constraints can not be declared against the `$configuration` configuration.")

        where:
        declaration << [
            'constraints { CONF("org:foo:1.0") }',
            'constraints { CONF("org:foo:1.0") { because("reasons") } }',
            'constraints { CONF(libs.bundles.both) }',
            'constraints { add("CONF", "org:foo:1.0") }',
        ]

        combined:
        configuration << ["toolClasspath", "toolElements"]

        notation = declaration.replace("CONF", configuration)
    }

    def "Kotlin DSL can't declare dependency #notation against non-declarable configuration"() {
        buildKotlinFile """
            ${kotlinConfigurations(accessor)}

            val target = configurations.named("$configuration")

            dependencies {
                $notation
            }
        """

        when:
        fails("help")

        then:
        failure.assertHasErrorOutput("Dependencies can not be declared against the `$configuration` configuration.")

        and:
        accessorDeprecationWarnings(configuration).size() == (accessor ? 1 : 0)

        where:
        declaration                                                                                     | accessor
        'CONF("org:foo:1.0")'                                                                           | true
        'CONF("org:foo:1.0") { isTransitive = false }'                                                  | true
        'CONF(project.dependencies.create("org:foo:1.0"))'                                              | true
        'CONF(project.dependencies.create("org:foo:1.0") as ModuleDependency) { isTransitive = false }' | true
        'CONF(files("a.jar"))'                                                                          | true
        'CONF(platform("org:foo:1.0"))'                                                                 | true
        'CONF(libs.bundles.both)'                                                                       | true
        '"CONF"("org:foo:1.0")'                                                                         | false
        '"CONF"("org:foo:1.0") { isTransitive = false }'                                                | false
        'target("org:foo:1.0")'                                                                         | false
        'target.get()("org:foo:1.0")'                                                                   | false
        'add("CONF", "org:foo:1.0")'                                                                    | false

        combined:
        configuration << ["toolClasspath", "toolElements"]

        notation = declaration.replace("CONF", configuration)
    }

    def "Kotlin DSL can't declare dependency constraint #notation against non-declarable configuration"() {
        buildKotlinFile """
            ${kotlinConfigurations(accessor)}

            val target = configurations.named("$configuration")

            dependencies {
                $notation
            }
        """

        when:
        fails("help")

        then:
        failure.assertHasErrorOutput("Dependency constraints can not be declared against the `$configuration` configuration.")

        and:
        accessorDeprecationWarnings(configuration).size() == (accessor ? 1 : 0)

        where:
        declaration                                                  | accessor
        'constraints { CONF("org:foo:1.0") }'                        | true
        'constraints { CONF("org:foo:1.0") { because("reasons") } }' | true
        'constraints { "CONF"("org:foo:1.0") }'                      | false
        'constraints { target("org:foo:1.0") }'                      | false
        'constraints { add("CONF", "org:foo:1.0") }'                 | false

        combined:
        configuration << ["toolClasspath", "toolElements"]

        notation = declaration.replace("CONF", configuration)
    }

    def "Groovy DSL declaring dependency provider #notation against non-declarable configuration is deprecated"() {
        buildFile """
            ${groovyConfigurations()}

            dependencies {
                $notation
            }
        """

        expect:
        executer.expectDocumentedDeprecationWarning(dependencyProviderDeprecation(configuration))
        succeeds("help")

        where:
        declaration << [
            'CONF(provider { "org:foo:1.0" })',
            'CONF(provider { "org:foo:1.0" }) { transitive = false }',
            'CONF(libs.foo)',
            'CONF(libs.nested)',
            'add("CONF", provider { "org:foo:1.0" })',
            'addProvider("CONF", provider { "org:foo:1.0" })',
            'addProviderConvertible("CONF", libs.nested)',
        ]

        combined:
        configuration << ["toolClasspath", "toolElements"]

        notation = declaration.replace("CONF", configuration)
    }

    def "Groovy DSL declaring dependency constraint provider #notation against non-declarable configuration is deprecated"() {
        buildFile """
            ${groovyConfigurations()}

            dependencies {
                $notation
            }
        """

        expect:
        executer.expectDocumentedDeprecationWarning(dependencyConstraintProviderDeprecation(configuration))
        succeeds("help")

        where:
        declaration << [
            'constraints { CONF(provider { "org:foo:1.0" }) }',
            'constraints { CONF(libs.foo) }',
            'constraints { CONF(libs.nested) }',
            'constraints { add("CONF", provider { "org:foo:1.0" }) }',
            'constraints { addProvider("CONF", provider { "org:foo:1.0" }) }',
        ]

        combined:
        configuration << ["toolClasspath", "toolElements"]

        notation = declaration.replace("CONF", configuration)
    }

    def "Kotlin DSL declaring dependency provider #notation against non-declarable configuration is deprecated"() {
        buildKotlinFile """
            ${kotlinConfigurations(accessor)}

            val target = configurations.named("$configuration")

            dependencies {
                $notation
            }
        """

        when:
        executer.expectDocumentedDeprecationWarning(dependencyProviderDeprecation(configuration))
        succeeds("help")

        then:
        noExceptionThrown()

        and:
        accessorDeprecationWarnings(configuration).size() == (accessor ? 1 : 0)

        where:
        declaration                                                 | accessor
        'CONF(provider { "org:foo:1.0" })'                          | true
        'CONF(provider { "org:foo:1.0" }) { isTransitive = false }' | true
        'CONF(libs.foo)'                                            | true
        'CONF(libs.nested)'                                         | true
        'CONF(libs.nested) { isTransitive = false }'                | true
        '"CONF"(provider { "org:foo:1.0" })'                        | false
        'target(provider { "org:foo:1.0" })'                        | false
        'target.get()(provider { "org:foo:1.0" })'                  | false
        'add("CONF", provider { "org:foo:1.0" })'                   | false
        'addProvider("CONF", provider { "org:foo:1.0" })'           | false
        'addProviderConvertible("CONF", libs.nested)'               | false

        combined:
        configuration << ["toolClasspath", "toolElements"]

        notation = declaration.replace("CONF", configuration)
    }

    def "Kotlin DSL declaring dependency constraint provider #notation against non-declarable configuration is deprecated"() {
        buildKotlinFile """
            ${kotlinConfigurations(accessor)}

            val target = configurations.named("$configuration")

            dependencies {
                $notation
            }
        """

        when:
        executer.expectDocumentedDeprecationWarning(dependencyConstraintProviderDeprecation(configuration))
        succeeds("help")

        then:
        noExceptionThrown()

        and:
        accessorDeprecationWarnings(configuration).size() == (accessor ? 1 : 0)

        where:
        declaration                                                               | accessor
        'constraints { CONF(provider { "org:foo:1.0" }) }'                        | true
        'constraints { CONF(provider { "org:foo:1.0" }) { because("reasons") } }' | true
        'constraints { CONF(libs.foo) }'                                          | true
        'constraints { CONF(libs.nested) }'                                       | true
        'constraints { "CONF"(provider { "org:foo:1.0" }) }'                      | false
        'constraints { add("CONF", provider { "org:foo:1.0" }) }'                 | false
        'constraints { addProvider("CONF", provider { "org:foo:1.0" }) }'         | false

        combined:
        configuration << ["toolClasspath", "toolElements"]

        notation = declaration.replace("CONF", configuration)
    }

    def "can #method dependencies of a resolvable configuration"() {
        buildFile """
            ${groovyConfigurations()}

            ${mavenTestRepository()}

            configurations.toolClasspath.dependencies.$call
        """

        when:
        succeeds("resolve")

        then:
        outputContains("files: [foo-1.0.jar]")

        where:
        method        | call
        "add"         | 'add(project.dependencyFactory.create("org:foo:1.0"))'
        "addAll"      | 'addAll([project.dependencyFactory.create("org:foo:1.0")])'
        "addLater"    | 'addLater(provider { project.dependencyFactory.create("org:foo:1.0") })'
        "addAllLater" | 'addAllLater(provider { [project.dependencyFactory.create("org:foo:1.0")] })'
    }

    def "can #method dependency constraints of a resolvable configuration"() {
        buildFile """
            ${groovyConfigurations()}

            ${mavenTestRepository()}

            dependencies {
                toolDeps("org:foo")
            }

            configurations.toolClasspath.dependencyConstraints.$call
        """

        when:
        succeeds("resolve")

        then:
        outputContains("files: [foo-1.0.jar]")

        where:
        method        | call
        "add"         | 'add(project.dependencies.constraints.create("org:foo:1.0"))'
        "addAll"      | 'addAll([project.dependencies.constraints.create("org:foo:1.0")])'
        "addLater"    | 'addLater(provider { project.dependencies.constraints.create("org:foo:1.0") })'
        "addAllLater" | 'addAllLater(provider { [project.dependencies.constraints.create("org:foo:1.0")] })'
    }

    def "can #method dependencies of a consumable configuration"() {
        settingsFile """
            include("producer")
        """
        buildFile("producer/build.gradle", """
            ${groovyConfigurations()}

            configurations.toolElements.dependencies.$call
        """)
        buildFile """
            ${groovyConfigurations()}

            ${mavenTestRepository()}

            dependencies {
                toolDeps(project(":producer"))
            }
        """

        when:
        succeeds("resolve")

        then:
        outputContains("files: [foo-1.0.jar]")

        where:
        method        | call
        "add"         | 'add(project.dependencyFactory.create("org:foo:1.0"))'
        "addAll"      | 'addAll([project.dependencyFactory.create("org:foo:1.0")])'
        "addLater"    | 'addLater(provider { project.dependencyFactory.create("org:foo:1.0") })'
        "addAllLater" | 'addAllLater(provider { [project.dependencyFactory.create("org:foo:1.0")] })'
    }

    def "can #method dependency constraints of a consumable configuration"() {
        settingsFile """
            include("producer")
        """
        buildFile("producer/build.gradle", """
            ${groovyConfigurations()}

            configurations.toolElements.dependencyConstraints.$call
        """)
        buildFile """
            ${groovyConfigurations()}

            ${mavenTestRepository()}

            dependencies {
                toolDeps(project(":producer"))
                toolDeps("org:foo")
            }
        """

        when:
        succeeds("resolve")

        then:
        outputContains("files: [foo-1.0.jar]")

        where:
        method        | call
        "add"         | 'add(project.dependencies.constraints.create("org:foo:1.0"))'
        "addAll"      | 'addAll([project.dependencies.constraints.create("org:foo:1.0")])'
        "addLater"    | 'addLater(provider { project.dependencies.constraints.create("org:foo:1.0") })'
        "addAllLater" | 'addAllLater(provider { [project.dependencies.constraints.create("org:foo:1.0")] })'
    }

    private static String groovyConfigurations() {
        return """
            def kind = org.gradle.api.attributes.Attribute.of("kind", String)
            def scope = project.configurations.dependencyScope("toolDeps")
            def resolvable = project.configurations.resolvable("toolClasspath") {
                it.extendsFrom(scope.get())
                it.attributes.attribute(kind, "tool")
            }
            project.configurations.consumable("toolElements") {
                it.extendsFrom(scope.get())
                it.attributes.attribute(kind, "tool")
            }
            project.tasks.register("resolve") {
                def files = resolvable.get().incoming.files
                dependsOn(files)
                doLast {
                    println("files: " + files*.name.sort())
                }
            }
        """
    }

    /**
     * @param useBuildLogic True if the configurations should be generated in build logic,
     * false if they should be generated in the build script. Build logic tests are slower,
     * so this should only be enabled for tests that need kotlin dsl accessors.
     */
    private String kotlinConfigurations(boolean useBuildLogic = false) {
        if (useBuildLogic) {
            def pluginBuilder = new PluginBuilder(file("buildSrc"))
            pluginBuilder.addPlugin(groovyConfigurations(), "test-configurations")
            pluginBuilder.generateForBuildSrc()
            return """
                plugins {
                    id("test-configurations")
                }
            """
        }
        return """
            val kind = Attribute.of("kind", String::class.java)
            val toolDeps = configurations.dependencyScope("toolDeps")
            configurations.resolvable("toolClasspath") {
                extendsFrom(toolDeps.get())
                attributes.attribute(kind, "tool")
            }
            configurations.consumable("toolElements") {
                extendsFrom(toolDeps.get())
                attributes.attribute(kind, "tool")
            }
        """
    }

    private List<String> accessorDeprecationWarnings(String configuration) {
        return result.output.readLines().findAll {
            it.startsWith("w: ") && it.endsWith("is deprecated. The '$configuration' configuration is not declarable. Please use a dependency scope configuration that '$configuration' extends from instead.")
        }
    }

    private static String dependencyProviderDeprecation(String configuration) {
        return providerDeprecation("dependency", configuration)
    }

    private static String dependencyConstraintProviderDeprecation(String configuration) {
        return providerDeprecation("dependency constraint", configuration)
    }

    private static String providerDeprecation(String kind, String configuration) {
        return "Declaring a $kind provider against a non-declarable configuration has been deprecated. " +
            "This will fail with an error in Gradle 10. " +
            "The `$configuration` configuration is not declarable. " +
            "Declare it against a dependency scope configuration that `$configuration` extends from. " +
            "Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_9.html#declaring_dependency_providers_against_non_declarable_configurations"
    }

}
