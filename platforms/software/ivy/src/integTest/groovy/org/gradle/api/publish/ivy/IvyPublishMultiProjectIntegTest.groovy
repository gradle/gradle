/*
 * Copyright 2013 the original author or authors.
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

package org.gradle.api.publish.ivy

class IvyPublishMultiProjectIntegTest extends AbstractIvyPublishIntegTest {
    def project1 = javaLibrary(ivyRepo.module("org.gradle.test", "project1", "1.0"))
    def project2 = javaLibrary(ivyRepo.module("org.gradle.test", "project2", "2.0"))
    def project3 = javaLibrary(ivyRepo.module("org.gradle.test", "project3", "3.0"))

    def "project dependencies are correctly bound to published project"() {
        createBuildScripts()

        when:
        run "publish"

        then:
        project1.assertPublishedAsJavaModule()
        project1.assertApiDependencies("org.gradle.test:project2:2.0", "org.gradle.test:project3:3.0")

        project2.assertPublishedAsJavaModule()
        project2.assertApiDependencies("org.gradle.test:project3:3.0")

        project3.assertPublishedAsJavaModule()
        project3.assertApiDependencies()

        and:
        resolveArtifacts(project1) { expectFiles 'project1-1.0.jar', 'project2-2.0.jar', 'project3-3.0.jar' }
    }

    def "project dependencies reference publication identity of dependent project"() {
        def project3 = javaLibrary(ivyRepo.module("changed.org", "changed-module", "changed"))

        createBuildScripts(project3: """
            publishing {
                publications.ivy {
                    organisation = "changed.org"
                    module = "changed-module"
                    revision = "changed"
                }
            }
        """)

        when:
        run "publish"

        then:
        project1.assertPublishedAsJavaModule()
        project1.assertApiDependencies("org.gradle.test:project2:2.0", "changed.org:changed-module:changed")

        project2.assertPublishedAsJavaModule()
        project2.assertApiDependencies("changed.org:changed-module:changed")

        project3.assertPublishedAsJavaModule()
        project3.assertApiDependencies()

        and:
        resolveArtifacts(project1) { expectFiles 'changed-module-changed.jar', 'project1-1.0.jar', 'project2-2.0.jar' }
    }

    def "reports failure when project dependency references a project with multiple conflicting publications"() {
        createBuildScripts(project2: """
            publishing {
                publications {
                    extraComponent(IvyPublication) {
                        from components.java
                        organisation = "extra.org"
                        module = "extra-module"
                        revision = "extra"
                    }
                    extra(IvyPublication) {
                        organisation = "extra.org"
                        module = "extra-module-2"
                        revision = "extra"
                    }
                }
            }
        """)

        when:
        fails "publish"

        then:
        failure.assertHasCause """Publishing is not able to resolve a dependency on a project with multiple publications that have different coordinates.
Found the following publications in project ':project2':
  - Ivy publication 'ivy' with coordinates org.gradle.test:project2:2.0
  - Ivy publication 'extraComponent' with coordinates extra.org:extra-module:extra
  - Ivy publication 'extra' with coordinates extra.org:extra-module-2:extra"""
    }

    def "referenced project can have additional non-component publications"() {
        createBuildScripts(project3: """
            publishing {
                publications {
                    extra(IvyPublication) {
                        organisation = "extra.org"
                        module = "extra-module-2"
                        revision = "extra"
                    }
                }
            }
        """)

        expect:
        succeeds "publish"
    }

    def "referenced project can have multiple additional publications that contain a child of some other publication"() {
        createBuildScripts(project3: """
            // TODO - replace this with a public API when available
            class ExtraComp implements org.gradle.api.internal.component.SoftwareComponentInternal, ComponentWithVariants {
                String name = 'extra'
                Set usages = []
                Set variants = []
            }

            def e1 = new ExtraComp(variants: [components.java])
            def e2 = new ExtraComp(variants: [e1, components.java])

            publishing {
                publications {
                    extra1(IvyPublication) {
                        from e1
                        organisation = "extra.org"
                        module = "extra-1"
                        revision = "extra"
                    }
                    extra2(IvyPublication) {
                        from e2
                        organisation = "custom"
                        module = "custom3"
                        revision = "456"
                    }
                }
            }
        """)

        when:
        succeeds "publish"

        then:
        project1.assertApiDependencies("org.gradle.test:project2:2.0", "custom:custom3:456")
    }

    def "ivy-publish plugin does not take archivesBaseName into account"() {
        createBuildScripts(project2: """
            base {
                archivesName = "changed"
            }
        """)

        when:
        run "publish"

        then:
        project1.assertPublishedAsJavaModule()
        project1.assertApiDependencies("org.gradle.test:project2:2.0", "org.gradle.test:project3:3.0")

        // published with the correct coordinates, even though artifact has different name
        project2.assertPublishedAsJavaModule()
        project2.assertApiDependencies("org.gradle.test:project3:3.0")

        project3.assertPublishedAsJavaModule()
        project3.parsedIvy.dependencies.isEmpty()
    }

    def "ivy-publish plugin uses target project name for project dependency when target project does not have ivy-publish plugin applied"() {
        given:
        settingsFile << """
            include "project1", "project2"
        """

        file("project1/build.gradle") << """
            plugins {
                id("java-library")
                id("ivy-publish")
            }

            group = "org.gradle.test"
            version = "1.0"

            dependencies {
                api project(":project2")
            }

            publishing {
                repositories {
                    ivy { url = "${ivyRepo.uri}" }
                }
                publications {
                    ivy(IvyPublication) {
                        from components.java
                    }
                }
            }
        """

        file("project2/build.gradle") << """
            plugins {
                id("java-library")
                id("ivy-publish")
            }

            base {
                archivesName = "changed"
            }

            group = "org.gradle.test"
            version = "1.0"

            publishing {
                publications {
                    ivy(IvyPublication) {
                        from components.java
                    }
                }
            }
        """

        when:
        run ":project1:publish"

        then:
        project1.assertPublishedAsJavaModule()
        project1.assertApiDependencies("org.gradle.test:project2:1.0")
    }

    def "ivy-publish plugin publishes project dependency excludes in descriptor"() {
        given:
        settingsFile << """
            include 'project1', 'project2'
        """

        file("project1/build.gradle") << """
            plugins {
                id("java-library")
                id("ivy-publish")
            }

            group = 'org.gradle.test'
            version = '1.0'

            ${mavenCentralRepository()}

            dependencies {
                implementation 'commons-logging:commons-logging:1.2'
            }

            publishing {
                publications {
                    ivy(IvyPublication) {
                        from components.java
                    }
                }
            }
        """

        file("project2/build.gradle") << """
            plugins {
                id("java-library")
                id("ivy-publish")
            }

            group = 'org.gradle.test'
            version = '2.0'

            ${mavenCentralRepository()}

            dependencies {
                implementation project(":project1"), {
                    exclude group: 'commons-logging', module: 'commons-logging'
                }
            }

            publishing {
                repositories {
                    ivy { url = "${ivyRepo.uri}" }
                }
                publications {
                    ivy(IvyPublication) {
                        from components.java
                    }
                }
            }
        """

        when:
        run ":project2:publish"

        then:
        project2.assertPublishedAsJavaModule()
        def dependency = project2.parsedIvy.expectDependency("org.gradle.test:project1:1.0")
        dependency.exclusions.size() == 1
        dependency.exclusions[0].org == 'commons-logging'
        dependency.exclusions[0].module == 'commons-logging'
    }

    private void createBuildScripts(Map<String, String> extra = [:]) {
        settingsFile """
            include "project1", "project2", "project3"
        """

        buildFile "project1/build.gradle", """
            ${publishedJavaLibrary("1.0")}

            dependencies {
                api project(":project2")
                api project(":project3")
            }

            ${extra.project1 ?: ""}
        """
        buildFile "project2/build.gradle", """
            ${publishedJavaLibrary("2.0")}

            dependencies {
                api project(":project3")
            }

            ${extra.project2 ?: ""}
        """
        buildFile "project3/build.gradle", """
            ${publishedJavaLibrary("3.0")}

            ${extra.project3 ?: ""}
        """
    }

    private String publishedJavaLibrary(String version) {
        """
            apply plugin: "java-library"
            apply plugin: "ivy-publish"

            group = "org.gradle.test"
            version = "${version}"

            publishing {
                repositories {
                    ivy { url = "${ivyRepo.uri}" }
                }
                publications {
                    ivy(IvyPublication) {
                        from components.java
                    }
                }
            }
        """
    }
}
