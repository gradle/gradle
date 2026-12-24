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

package org.gradle.xdl

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.test.fixtures.archive.JarTestFixture

/**
 * The built-in XDL plugin-development ecosystem, end-to-end against a real distribution (forking).
 * Applying {@code declarative-plugins} PULLS its schema from the distribution via
 * ModuleRegistry, so {@code declarativePlugins { }} resolves and DeclarativePluginsReaction wires the
 * REAL plugin-development machinery: java-library + java-gradle-plugin + the bundled
 * xdl-gradle-plugin. The project's own {@code src/main/xdl/} single-sources everything else — the
 * schema generates facades, and the {@code <plugin-id>.xdl} plugin block feeds the {@code
 * gradlePlugin} registration (role 1), from which java-gradle-plugin generates the plugin descriptor.
 */
class DeclarativePluginsDistributionIntegrationTest extends AbstractIntegrationSpec {

    def "the built-in declarative-plugins builds a real XDL plugin jar from a declarative project"() {
        given: 'a build that opts into the built-in plugin-development ecosystem'
        file('settings.gradle.xdl') << '''
            settings {
              plugins [
                { id "declarative-plugins" }
              ]
              rootProject { name "demo-plugin" }
            }
        '''

        and: 'an empty declarativePlugins project type — everything else is single-sourced from src/main/xdl'
        file('build.gradle.xdl') << '''
            declarativePlugins {
            }
        '''

        and: 'the plugin schema and its plugin declaration (file name = plugin id; carrier is generated)'
        file('src/main/xdl/demo.xdls') << '''
            package com.example.demo

            root Demo {
              demo {
                name: String
              }
            }
        '''.stripIndent()
        file('src/main/xdl/com.example.demo.xdl') << '''
            plugin {
            }
        '''.stripIndent()

        when:
        succeeds("jar")

        then: 'codegen ran and the real java-library compiled its output'
        executedAndNotSkipped(":xdlCodegen", ":compileJava", ":jar")

        and: 'the jar is a complete XDL plugin: schema, generated facade, generated carrier, descriptor'
        def jar = new JarTestFixture(file('build/libs/demo-plugin.jar'))
        jar.assertContainsFile('META-INF/xdl/demo.xdls')
        jar.assertContainsFile('com/example/demo/Demo.class')
        jar.assertContainsFile('com/example/demo/xdl/DemoPlugin.class')
        jar.assertContainsFile('META-INF/gradle-plugins/com.example.demo.properties')
    }

    def "the distribution's built-in carrier class and its plugin descriptor name the same generated FQN"() {
        // The carrier class (from CarrierNaming, via codegen) and the descriptor's implementation-class (from the
        // build-logic GenerateXdlCarrierManifests, a separate copy of the naming rule) are derived independently and
        // cannot share code. This pins the exact FQN end-to-end so the two copies cannot drift unnoticed. The id is
        // the fully-qualified org.gradle.declarative-plugins, so the carrier derives under org.gradle.
        given: 'the built-in plugin-development jar shipped in the distribution under lib/plugins'
        def carrierJar = distribution.gradleHomeDir.file('lib/plugins').listFiles().toList()
            .findAll { it.name.endsWith('.jar') && it.name.contains('plugin-development') }
            .collect { new JarTestFixture(it, 'UTF-8', null, false) }
            .find { it.countFiles('META-INF/gradle-plugins/org.gradle.declarative-plugins.properties') > 0 }

        expect:
        carrierJar != null
        carrierJar.assertContainsFile('org/gradle/declarative$h$plugins/xdl/DeclarativePluginsPlugin.class')
        carrierJar.content('META-INF/gradle-plugins/org.gradle.declarative-plugins.properties')
            .contains('implementation-class=org.gradle.declarative$h$plugins.xdl.DeclarativePluginsPlugin')
    }

    def "declared repositories and dependencies map onto the real java-library configurations"() {
        given: 'a hermetic maven repository with one module per dependency scope'
        mavenRepo.module("org.test", "api-dep", "1.0").publish()
        mavenRepo.module("org.test", "impl-dep", "1.0").publish()
        mavenRepo.module("org.test", "compile-only-dep", "1.0").publish()
        mavenRepo.module("org.test", "runtime-only-dep", "1.0").publish()

        and: 'a declarative plugin project: the repository in settings, the four dependency scopes on the root'
        file('settings.gradle.xdl') << """
            settings {
              plugins [
                { id "declarative-plugins" }
              ]
              dependencyResolutionManagement {
                repositories ["${mavenRepo.uri}"]
              }
              rootProject { name "demo-plugin" }
            }
        """
        file('build.gradle.xdl') << '''
            declarativePlugins {
              dependencies {
                api ["org.test:api-dep:1.0"]
                implementation ["org.test:impl-dep:1.0"]
                compileOnly ["org.test:compile-only-dep:1.0"]
                runtimeOnly ["org.test:runtime-only-dep:1.0"]
              }
            }
        '''

        when:
        succeeds("dependencies", "--configuration", "compileClasspath")

        then: 'the compile classpath sees api, implementation, and compileOnly — not runtimeOnly'
        outputContains("org.test:api-dep:1.0")
        outputContains("org.test:impl-dep:1.0")
        outputContains("org.test:compile-only-dep:1.0")
        outputDoesNotContain("org.test:runtime-only-dep")

        when:
        succeeds("dependencies", "--configuration", "runtimeClasspath")

        then: 'the runtime classpath sees api, implementation, and runtimeOnly — not compileOnly'
        outputContains("org.test:api-dep:1.0")
        outputContains("org.test:impl-dep:1.0")
        outputContains("org.test:runtime-only-dep:1.0")
        outputDoesNotContain("org.test:compile-only-dep")
    }

    def "a project dependency lets one declarative plugin project build on another's schema"() {
        given: 'a hermetic maven repository, so a module dependency can sit next to the project one'
        mavenRepo.module("org.test", "impl-dep", "1.0").publish()

        and: 'two declarative plugin projects in one build'
        file('settings.gradle.xdl') << """
            settings {
              plugins [
                { id "declarative-plugins" }
              ]
              dependencyResolutionManagement {
                repositories ["${mavenRepo.uri}"]
              }
              include ["base", "app"]
              rootProject { name "plugins" }
            }
        """

        and: 'a base plugin declaring a trait'
        file('base/build.gradle.xdl') << '''
            declarativePlugins {
            }
        '''
        file('base/src/main/xdl/base.xdls') << '''
            package com.example.base

            trait Component {
              description: String = "A component."
            }
        '''.stripIndent()
        file('base/src/main/xdl/com.example.base.xdl') << '''
            plugin {
            }
        '''.stripIndent()

        and: 'an app plugin whose schema builds on it, depending on :base as a project'
        file('app/build.gradle.xdl') << '''
            declarativePlugins {
              dependencies {
                api [{ project ":base" }]
                implementation ["org.test:impl-dep:1.0"]
              }
            }
        '''
        file('app/src/main/xdl/app.xdls') << '''
            package com.example.app

            import com.example.base

            root App with Component {
              app {
              }
            }
        '''.stripIndent()
        file('app/src/main/xdl/com.example.app.xdl') << '''
            plugin {
            }
        '''.stripIndent()

        when:
        succeeds(":app:dependencies", "--configuration", "compileClasspath")

        then: 'the project and the module both land in the real configurations'
        outputContains("project ':base'")
        outputContains("org.test:impl-dep:1.0")

        when:
        succeeds(":app:jar")

        then: "the app's codegen resolved the base schema through the project dependency"
        executedAndNotSkipped(":base:jar", ":app:xdlCodegen", ":app:compileJava")
        new JarTestFixture(file('app/build/libs/app.jar')).assertContainsFile('com/example/app/App.class')
    }

    def "an included build authored with declarativePlugins supplies a plugin consumed by a declarative root build"() {
        given: 'an included build-logic build that is itself declarative: an declarativePlugins project'
        file('build-logic/settings.gradle.xdl') << '''
            settings {
              plugins [
                { id "declarative-plugins" }
              ]
            }
        '''
        file('build-logic/build.gradle.xdl') << '''
            declarativePlugins {
            }
        '''

        and: 'its plugin: a schema, a reaction bound through the plugin config, and nothing imperative'
        file('build-logic/src/main/xdl/demo.xdls') << '''
            package com.example.demo

            root Demo {
              demo {
                name: String
              }
            }
        '''.stripIndent()
        file('build-logic/src/main/xdl/com.example.demo.xdl') << '''
            plugin {
              reactions [ :com.example.demo.DemoReaction ]
            }
        '''.stripIndent()
        file('build-logic/src/main/java/com/example/demo/DemoReaction.java') << '''
            package com.example.demo;

            import org.gradle.api.Project;
            import org.gradle.api.xdl.Reaction;
            import org.gradle.api.xdl.ReactionScope;

            public class DemoReaction implements Reaction<Demo, Project> {
                @Override
                public void on(Demo data, Project project, ReactionScope scope) {
                    System.out.println("demo-reaction-name=" + data.name().get() + " in " + project.getName());
                }
            }
        '''.stripIndent()

        and: 'a declarative root build consuming the plugin from the included build'
        file('settings.gradle.xdl') << '''
            settings {
              pluginManagement {
                includedBuilds ["build-logic"]
              }
              plugins [
                { id "com.example.demo" }
              ]
              rootProject { name "consumer" }
            }
        '''
        file('build.gradle.xdl') << '''
            demo {
              name "hello-from-xdl"
            }
        '''

        when:
        succeeds("help")

        then: 'the plugin was built declaratively, its schema resolved the root, and its reaction fired'
        outputContains("demo-reaction-name=hello-from-xdl in consumer")
    }

    def "declarativePlugins is unavailable when the plugin-development ecosystem is not applied"() {
        given: 'a build that opts into no ecosystem'
        enableProblemsApiCheck()
        file('settings.gradle.xdl') << '''
            settings {
              rootProject { name "demo-plugin" }
            }
        '''
        file('build.gradle.xdl') << '''
            declarativePlugins {
            }
        '''

        when: 'the unapplied ecosystem contributed no schema, so its root never reached the frozen registry'
        fails("help")

        then:
        verifyAll(receivedProblem) {
            definition.id.fqid == 'Gradle:DSL Evaluation:XDL evaluation error'
            contextualLabel.contains("declarativePlugins")
        }
    }
}
