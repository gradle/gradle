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

package org.gradle.api.tasks.bundling

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.test.fixtures.archive.JarTestFixture
import org.gradle.test.fixtures.dsl.GradleDsl

class ArchiveParametersPluginsIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        settingsFile << "rootProject.name = 'root'"
    }

    def "the block gets the narrow parameters type in scripts and plugins"() {
        file("buildSrc/build.gradle.kts") << """
            plugins {
                `kotlin-dsl`
                groovy
            }
            ${mavenCentralRepository(GradleDsl.KOTLIN)}
        """
        file("buildSrc/src/main/kotlin/archive-convention.gradle.kts") << """
            import org.gradle.jvm.tasks.JarParameters

            // Applies to the War task too, with the parameters type of Jar
            tasks.withType<Jar>().configureEach {
                parameters.configure {
                    val narrow: JarParameters = this
                    manifestContentCharset = "UTF-16"
                }
            }
        """
        file("buildSrc/src/main/kotlin/KotlinArchivePlugin.kt") << """
            import org.gradle.api.Plugin
            import org.gradle.api.Project
            import org.gradle.api.tasks.bundling.War
            import org.gradle.api.tasks.bundling.WarParameters
            import org.gradle.api.tasks.bundling.Zip
            import org.gradle.api.tasks.bundling.ZipParameters
            import org.gradle.kotlin.dsl.assign
            import org.gradle.kotlin.dsl.configure

            class KotlinArchivePlugin : Plugin<Project> {
                override fun apply(project: Project) {
                    project.tasks.named("war", War::class.java) {
                        parameters.configure {
                            val narrow: WarParameters = this
                            webInf { from("kotlin-class") }
                        }
                    }
                    project.tasks.register("myZip", Zip::class.java) {
                        parameters.configure {
                            val narrow: ZipParameters = this
                            zip64 = true
                        }
                    }
                }
            }
        """
        file("buildSrc/src/main/groovy/GroovyArchivePlugin.groovy") << """
            import groovy.transform.CompileStatic
            import org.gradle.api.Plugin
            import org.gradle.api.Project
            import org.gradle.api.tasks.bundling.War
            import org.gradle.api.tasks.bundling.WarParameters
            import org.gradle.api.tasks.bundling.ZipEntryCompression

            @CompileStatic
            class GroovyArchivePlugin implements Plugin<Project> {
                void apply(Project project) {
                    project.tasks.named("war", War).configure { War task ->
                        // configure { } is not visible to static Groovy, see the stage 1 finding
                        task.parameters.with {
                            WarParameters narrow = it
                            entryCompression.set(ZipEntryCompression.STORED)
                            metaInf { it.from('static-groovy') }
                        }
                    }
                }
            }
        """
        file("buildSrc/src/main/java/JavaArchivePlugin.java") << """
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            import org.gradle.api.tasks.bundling.Jar;
            import org.gradle.api.tasks.bundling.War;
            import org.gradle.api.tasks.bundling.WarParameters;
            import org.gradle.jvm.tasks.JarParameters;

            public class JavaArchivePlugin implements Plugin<Project> {
                public void apply(Project project) {
                    project.getTasks().named("war", War.class, task -> {
                        WarParameters parameters = task.getParameters();
                        parameters.getPreserveFileTimestamps().set(true);
                        parameters.webInf(spec -> spec.from("java"));
                    });
                    project.getTasks().withType(Jar.class).configureEach(task -> {
                        JarParameters parameters = task.getParameters();
                        parameters.manifest(manifest -> manifest.attributes(java.util.Collections.singletonMap("From-Java", "yes")));
                    });
                }
            }
        """
        ["kotlin-class", "static-groovy", "java"].each { file("${it}/${it}.txt") << it }
        file("src/main/java/Main.java") << "public class Main {}"
        buildFile """
            plugins {
                id 'war'
                id 'archive-convention'
            }
            apply plugin: KotlinArchivePlugin
            apply plugin: GroovyArchivePlugin
            apply plugin: JavaArchivePlugin

            tasks.named('war', War) {
                parameters.configure {
                    println("groovy dsl: " + (delegate instanceof WarParameters))
                }
                println("precompiled script: " + manifestContentCharset)
                println("static groovy: " + entryCompression)
                println("java: " + preserveFileTimestamps)
            }
            tasks.named('myZip', Zip) {
                parameters.configure {
                    println("groovy dsl zip: " + (delegate instanceof ZipParameters) + " " + (delegate instanceof org.gradle.jvm.tasks.JarParameters))
                }
                println("kotlin class zip: " + zip64)
            }
        """

        when:
        succeeds("war", "myZip")

        then:
        outputContains("groovy dsl: true")
        outputContains("groovy dsl zip: true false")
        outputContains("precompiled script: UTF-16")
        outputContains("static groovy: STORED")
        outputContains("java: true")
        outputContains("kotlin class zip: true")
        def war = new JarTestFixture(file("build/libs/root.war"), 'UTF-8', 'UTF-16')
        war.hasDescendants("WEB-INF/kotlin-class.txt", "WEB-INF/java.txt", "META-INF/static-groovy.txt", "WEB-INF/classes/Main.class")
        // java.util.jar.Manifest cannot read the UTF-16 manifest that the precompiled script plugin asked for
        war.content("META-INF/MANIFEST.MF").contains("From-Java: yes")
    }

    def "parameters.configure on a War through withType Jar in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { war }

            tasks.withType<Jar>().configureEach {
                parameters.configure {
                    val narrow: org.gradle.jvm.tasks.JarParameters = this
                    println("block on " + name + ": " + (this is WarParameters))
                    metadataCharset = "ISO-8859-1"
                }
            }
            tasks.war {
                parameters.configure {
                    val narrow: WarParameters = this
                }
                println("war: " + metadataCharset)
            }
        """

        when:
        succeeds("jar", "war", "--dry-run")

        then:
        outputContains("block on jar: false")
        outputContains("block on war: true")
        outputContains("war: ISO-8859-1")
    }

    def "a third-party subclass of Jar shares parameters and keeps its overrides"() {
        file("buildSrc/src/main/java/MyJar.java") << """
            import org.gradle.api.provider.Property;
            import org.gradle.api.tasks.Input;
            import org.gradle.api.tasks.bundling.Jar;

            public abstract class MyJar extends Jar {
                private final boolean ownZip64 = true;

                @Input
                public abstract Property<String> getFlavor();

                @Override
                @Input
                public boolean isZip64() {
                    return ownZip64;
                }
            }
        """
        buildFile """
            plugins { id 'base' }

            tasks.register('myJar', MyJar) {
                flavor = 'vanilla'
                parameters.configure {
                    zip64 = false
                    metadataCharset = 'ISO-8859-1'
                    archiveFileName = 'my.jar'
                }
                println("parameters type: " + (parameters instanceof org.gradle.jvm.tasks.JarParameters) + " " + (parameters instanceof WarParameters))
                println("shared storage: " + metadataCharset + " " + archiveFileName.is(parameters.archiveFileName))
                println("zip64: task " + zip64 + " parameters " + parameters.zip64.get() + " input " + inputs.properties.zip64)
                println("own property input: " + inputs.properties.flavor)
            }
        """

        when:
        succeeds("myJar")

        then:
        outputContains("parameters type: true false")
        outputContains("shared storage: ISO-8859-1 true")
        outputContains("zip64: task true parameters false input true")
        outputContains("own property input: vanilla")
        file("build/distributions/my.jar").exists()
    }

    def "the Shadow plugin compiled against Gradle 9 works with parameters"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        file("src/main/java/Main.java") << "public class Main {}"
        file("licenses/LICENSE.txt") << "license"
        buildFile """
            plugins {
                id 'java'
                id 'com.gradleup.shadow' version '9.6.1'
            }
            ${mavenCentralRepository()}

            tasks.named('shadowJar') {
                parameters.configure {
                    archiveClassifier = 'fat'
                    metaInf { from('licenses') }
                    manifest { attributes('From-Parameters': 'yes') }
                }
                println("shadow parameters: " + parameters.getClass().name + " " + (parameters instanceof org.gradle.jvm.tasks.JarParameters))
                println("shadow eager: " + archiveClassifier.get())
            }
        """

        when:
        succeeds("shadowJar", "--configuration-cache")

        then:
        outputContains("shadow parameters: ")
        outputContains("shadow eager: fat")
        def jar = new JarTestFixture(file("build/libs/root-fat.jar"))
        jar.hasDescendants("Main.class", "META-INF/LICENSE.txt")
        jar.manifest.mainAttributes.getValue("From-Parameters") == "yes"

        when:
        file("build/libs/root-fat.jar").delete()
        succeeds("shadowJar", "--configuration-cache")

        then:
        configurationCache.assertStateLoaded()
        new JarTestFixture(file("build/libs/root-fat.jar")).hasDescendants("Main.class", "META-INF/LICENSE.txt")
    }

    def "the Spring Boot plugin compiled against Gradle 9 works with parameters"() {
        file("src/main/java/Main.java") << "public class Main { public static void main(String[] args) {} }"
        file("licenses/LICENSE.txt") << "license"
        buildFile """
            plugins {
                id 'java'
                id 'war'
                id 'org.springframework.boot' version '4.2.0'
            }
            ${mavenCentralRepository()}

            tasks.named('bootJar') {
                parameters.configure {
                    archiveClassifier = 'boot'
                    metaInf { from('licenses') }
                    manifest { attributes('From-Parameters': 'jar') }
                }
                println("bootJar parameters: " + (parameters instanceof org.gradle.jvm.tasks.JarParameters) + " " + (parameters instanceof WarParameters))
            }
            tasks.named('bootWar') {
                parameters.configure {
                    archiveClassifier = 'boot'
                    webInf { from('licenses') }
                    manifest { attributes('From-Parameters': 'war') }
                }
                println("bootWar parameters: " + (parameters instanceof WarParameters))
            }
        """

        when:
        succeeds("bootJar", "bootWar", "--configuration-cache")

        then:
        outputContains("bootJar parameters: true false")
        outputContains("bootWar parameters: true")
        def bootJar = new JarTestFixture(file("build/libs/root-boot.jar"), 'UTF-8', null, false)
        bootJar.assertContainsFile("BOOT-INF/classes/Main.class")
        bootJar.assertContainsFile("META-INF/LICENSE.txt")
        bootJar.manifest.mainAttributes.getValue("From-Parameters") == "jar"
        def bootWar = new JarTestFixture(file("build/libs/root-boot.war"), 'UTF-8', null, false)
        bootWar.assertContainsFile("WEB-INF/classes/Main.class")
        bootWar.assertContainsFile("WEB-INF/LICENSE.txt")
        bootWar.manifest.mainAttributes.getValue("From-Parameters") == "war"

        when:
        file("build/libs/root-boot.jar").delete()
        succeeds("bootJar", "--configuration-cache")

        then:
        def reused = new JarTestFixture(file("build/libs/root-boot.jar"), 'UTF-8', null, false)
        reused.assertContainsFile("BOOT-INF/classes/Main.class")
        reused.assertContainsFile("META-INF/LICENSE.txt")
    }
}
