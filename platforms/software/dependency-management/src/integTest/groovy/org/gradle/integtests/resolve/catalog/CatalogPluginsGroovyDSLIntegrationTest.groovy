/*
 * Copyright 2021 the original author or authors.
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

package org.gradle.integtests.resolve.catalog

import org.gradle.api.internal.catalog.problems.VersionCatalogProblemId
import org.gradle.api.internal.catalog.problems.VersionCatalogProblemTestFor
import org.gradle.test.fixtures.lifecycle.Fixture
import org.gradle.test.fixtures.plugin.PluginBuilder
import org.gradle.test.fixtures.server.http.MavenHttpPluginRepository
import spock.lang.Issue

class CatalogPluginsGroovyDSLIntegrationTest extends AbstractVersionCatalogIntegrationTest {
    @Fixture
    final MavenHttpPluginRepository pluginPortal = MavenHttpPluginRepository.asGradlePluginPortal(executer, mavenRepo)


    def "can apply a plugin declared in a catalog"() {
        String taskName = 'greet'
        String message = 'Hello from plugin!'
        String pluginId = 'com.acme.greeter'
        String pluginVersion = '1.5'
        def plugin = new PluginBuilder(file("greeter"))
            .addPluginWithPrintlnTask(taskName, message, pluginId)
            .publishAs("some", "artifact", pluginVersion, pluginPortal, executer)

        file("settings.gradle") << """
dependencyResolutionManagement {
    versionCatalogs {
        libs {
            plugin('$alias', 'com.acme.greeter').version('1.5')
        }
    }
}"""

        buildFile << """
            plugins {
                alias(libs.plugins.${alias.replace('-', '.')})
            }
        """

        when:
        plugin.allowAll()
        succeeds taskName

        then:
        outputContains message

        where:
        alias << ['greeter', 'some.greeter', 'some-greeter']
    }

    def "can apply a plugin declared in a catalog in a TOML file"() {
        String taskName = 'greet'
        String message = 'Hello from plugin!'
        String pluginId = 'com.acme.greeter'
        String pluginVersion = '1.5'
        def plugin = new PluginBuilder(file("greeter"))
            .addPluginWithPrintlnTask(taskName, message, pluginId)
            .publishAs("some", "artifact", pluginVersion, pluginPortal, executer)

        file("gradle/libs.versions.toml") << """
            [plugins]
            ${alias.replace('.', '-')} = "$pluginId:${pluginVersion}"
        """

        buildFile << """
            plugins {
                alias(libs.plugins.${alias.replace('-', '.')})
            }
        """

        when:
        plugin.allowAll()
        succeeds taskName

        then:
        outputContains message

        where:
        alias << ['greeter', 'some.greeter', 'some-greeter']
    }

    def "can override version of a plugin declared in a catalog"() {
        String taskName = 'greet'
        String message = 'Hello from plugin!'
        String pluginId = 'com.acme.greeter'
        String pluginVersion = '1.5'
        def plugin = new PluginBuilder(file("greeter"))
            .addPluginWithPrintlnTask(taskName, message, pluginId)
            .publishAs("some", "artifact", pluginVersion, pluginPortal, executer)

        file("settings.gradle") << """
dependencyResolutionManagement {
    versionCatalogs {
        libs {
            plugin('greeter', 'com.acme.greeter').version('1.4')
        }
    }
}"""

        buildFile << """
            plugins {
                alias(libs.plugins.greeter).version("1.5")
            }
        """

        when:
        plugin.allowAll()
        succeeds taskName

        then:
        outputContains message
    }

    def "can declare a plugin using a version declared in a catalog"() {
        String taskName = 'greet'
        String message = 'Hello from plugin!'
        String pluginId = 'com.acme.greeter'
        String pluginVersion = '1.5'
        def plugin = new PluginBuilder(file("greeter"))
            .addPluginWithPrintlnTask(taskName, message, pluginId)
            .publishAs("some", "artifact", pluginVersion, pluginPortal, executer)

        file("settings.gradle") << """
dependencyResolutionManagement {
    versionCatalogs {
        libs {
            version('greeter', '1.5')
        }
    }
}"""

        buildFile << """
            plugins {
                id("com.acme.greeter").version(libs.versions.greeter)
            }
        """

        when:
        plugin.allowAll()
        succeeds taskName

        then:
        outputContains message
    }

    @Issue("https://github.com/gradle/gradle/issues/27208")
    @VersionCatalogProblemTestFor(
        VersionCatalogProblemId.UNSUPPORTED_PLUGIN_VERSION_NOTATION
    )
    def "declaring a plugin in a TOML catalog with version #version fails"() {
        enableProblemsApiCheck()
        file("gradle/libs.versions.toml") << """
            [plugins]
            greeter = { id = "com.acme.greeter", version = $version }
        """

        when:
        fails 'help'

        then:
        verifyUnsupportedPluginVersionProblem(displayName, "catalog libs.versions.toml")

        where:
        version                                  | displayName
        '{ require = "[1.0,)", prefer = "1.5" }' | '{require [1.0,); prefer 1.5}'
        '{ prefer = "1.5" }'                     | '{prefer 1.5}'
        '{ strictly = "1.5" }'                   | '{strictly 1.5}'
        '"1.5!!"'                                | '{strictly 1.5}'
        '{ require = "1.5", reject = ["1.4"] }'  | '{require 1.5; reject 1.4}'
        '{ rejectAll = true }'                   | '{reject all versions}'
    }

    @Issue("https://github.com/gradle/gradle/issues/27208")
    @VersionCatalogProblemTestFor(
        VersionCatalogProblemId.UNSUPPORTED_PLUGIN_VERSION_NOTATION
    )
    def "declaring a plugin in a TOML catalog referencing a version with non-required constraints fails"() {
        enableProblemsApiCheck()
        file("gradle/libs.versions.toml") << """
            [versions]
            greeter = { require = "[1.0,)", prefer = "1.5" }

            [plugins]
            greeter = { id = "com.acme.greeter", version.ref = "greeter" }
        """

        when:
        fails 'help'

        then:
        verifyUnsupportedPluginVersionProblem('{require [1.0,); prefer 1.5}', "catalog libs.versions.toml")
    }

    @Issue("https://github.com/gradle/gradle/issues/27208")
    @VersionCatalogProblemTestFor(
        VersionCatalogProblemId.UNSUPPORTED_PLUGIN_VERSION_NOTATION
    )
    def "declaring a plugin in a catalog with non-required constraints in settings fails"() {
        enableProblemsApiCheck()
        settingsFile << """
            dependencyResolutionManagement {
                versionCatalogs {
                    libs {
                        plugin('greeter', 'com.acme.greeter').version {
                            prefer '1.5'
                        }
                    }
                }
            }
        """

        when:
        fails 'help'

        then:
        verifyUnsupportedPluginVersionProblem('{prefer 1.5}', null)
    }

    @Issue("https://github.com/gradle/gradle/issues/27208")
    def "declaring a plugin in a TOML catalog with required version #version is accepted"() {
        file("gradle/libs.versions.toml") << """
            [plugins]
            greeter = { id = "com.acme.greeter", version = $version }
        """

        expect:
        succeeds 'help'

        where:
        version << [
            '"1.5"',
            '"[1.0,2.0)"',
            '{ require = "1.5" }',
            '{ require = "1.5", prefer = "1.5" }',
        ]
    }

    def "can apply a plugin alias that has sub-accessors"() {
        String pluginVersion = '1.5'
        String firstLevelTask = 'greet'
        String firstLevelPluginId = 'com.acme.greeter'
        String secondLevelPluginTask = 'greet-second'
        String secondLevelPluginId = 'com.acme.greeter.second'
        new PluginBuilder(file("greeter"))
            .addPluginWithPrintlnTask(firstLevelTask, 'Hello from first plugin!', firstLevelPluginId, "FirstPlugin")
            .addPluginWithPrintlnTask(secondLevelPluginTask, 'Hello from second plugin!', secondLevelPluginId, "SecondPlugin")
            .publishAs("some", "artifact", pluginVersion, pluginPortal, executer)
            .allowAll()

        file("settings.gradle") << """
dependencyResolutionManagement {
    versionCatalogs {
        libs {
            plugin('greeter', '$firstLevelPluginId').version('$pluginVersion')
            plugin('greeter-second', '$secondLevelPluginId').version('$pluginVersion')
        }
    }
}"""

        buildFile << """
            plugins {
                alias(libs.plugins.greeter)
                alias(libs.plugins.greeter.second)
            }
        """

        when:
        succeeds(firstLevelTask, secondLevelPluginTask)

        then:
        outputContains 'Hello from first plugin!'
        outputContains 'Hello from second plugin!'
    }

    def "can apply a plugin via buildscript and also sub-accessor plugin"() {
        String pluginVersion = '1.5'
        String firstPluginId = 'com.acme.greeter'
        new PluginBuilder(file("greeter"))
            .addPluginWithPrintlnTask('greet', 'Hello from first plugin!', firstPluginId, "FirstPlugin")
            .publishAs("some", "artifact", pluginVersion, pluginPortal, executer)
            .allowAll()
        String secondPluginId = 'com.acme.greeter2'
        new PluginBuilder(file("greeter-second"))
            .addPluginWithPrintlnTask('greet2', 'Hello from second plugin!', secondPluginId, "SecondPlugin")
            .publishAs("some", "artifact2", pluginVersion, pluginPortal, executer)
            .allowAll()

        file("settings.gradle") << """
dependencyResolutionManagement {
    versionCatalogs {
        libs {
            library('$alias', 'some', 'artifact').version('1.5')
            library('$alias-second', 'some', 'artifact2').version('1.5')
        }
    }
}"""
        buildFile << """
            buildscript {
                repositories {
                    maven {
                        url = "${pluginPortal.uri}"
                    }
                }
                dependencies {
                    classpath(libs.${alias.replace('-', '.')})
                    classpath(libs.${alias.replace('-', '.')}.second)
                }
            }

            apply plugin: org.gradle.test.FirstPlugin
            apply plugin: org.gradle.test.SecondPlugin
        """

        when:
        succeeds('greet', 'greet2')

        then:
        outputContains 'Hello from first plugin!'
        outputContains 'Hello from second plugin!'

        where:
        alias << ['greeter', 'some.greeter', 'some-greeter']
    }
}
