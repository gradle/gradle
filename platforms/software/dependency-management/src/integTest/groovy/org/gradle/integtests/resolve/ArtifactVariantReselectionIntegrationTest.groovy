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
import org.gradle.test.fixtures.server.http.BlockingHttpServer
import org.gradle.test.fixtures.server.http.BlockingHttpServer.ExpectedRequest
import org.junit.Rule

/**
 * Tests variant reselection. i.e. anything of the form:
 * <pre>
 *     someConf.incoming.artifactView {
 *         withVariantReselection()
 *     }
 * </pre>
 */
class ArtifactVariantReselectionIntegrationTest extends AbstractIntegrationSpec {

    @Rule
    BlockingHttpServer server = new BlockingHttpServer()

    def "variant reselection excludes artifacts for dependency with explicit artifact"() {
        mavenRepo.module("com", "foo").artifact(classifier: "sources").artifact(classifier: "cls").publish()
        buildFile << """
            plugins {
                id("java-library")
            }

            repositories { maven { url = "${mavenRepo.uri}" } }

            dependencies {
                implementation 'com:foo:1.0'
                implementation 'com:foo:1.0:cls'
            }

            task resolve {
                def normal = configurations.runtimeClasspath.incoming.files
                def reselected = configurations.runtimeClasspath.incoming.artifactView {
                    withVariantReselection()
                    attributes {
                        attribute(Usage.USAGE_ATTRIBUTE, named(Usage, Usage.JAVA_RUNTIME))
                        attribute(Category.CATEGORY_ATTRIBUTE, named(Category, Category.DOCUMENTATION))
                        attribute(Bundling.BUNDLING_ATTRIBUTE, named(Bundling, Bundling.EXTERNAL))
                        attribute(DocsType.DOCS_TYPE_ATTRIBUTE, named(DocsType, DocsType.SOURCES))
                    }
                }.files
                doLast {
                    assert normal*.name == ["foo-1.0.jar", "foo-1.0-cls.jar"]

                    // Does not include artifacts from dependency with explicit artifact request.
                    assert reselected*.name == ["foo-1.0-sources.jar"]
                }
            }
        """

        expect:
        succeeds(":resolve")
    }

    def "variant reselection selects among variants with same attributes and different capabilities"() {
        given:
        settingsFile << "include 'producer'"
        file("producer/build.gradle") << multiFeatureProducer()

        buildFile << """
            plugins {
                id("java-library")
            }

            dependencies {
                implementation(project(":producer")) {
                    capabilities {
                        requireCapability("com.example:producer-${featureName}:1.0")
                    }
                }
            }

            task resolve {
                def normal = configurations.runtimeClasspath.incoming.files
                def reselected = configurations.runtimeClasspath.incoming.artifactView {
                    withVariantReselection()
                    attributes {
                        attribute(Usage.USAGE_ATTRIBUTE, named(Usage, Usage.JAVA_RUNTIME))
                        attribute(Category.CATEGORY_ATTRIBUTE, named(Category, Category.DOCUMENTATION))
                        attribute(Bundling.BUNDLING_ATTRIBUTE, named(Bundling, Bundling.EXTERNAL))
                        attribute(DocsType.DOCS_TYPE_ATTRIBUTE, named(DocsType, DocsType.SOURCES))
                    }
                }.files
                doLast {
                    assert normal*.name == ["producer-1.0-${featureName}.jar"]
                    assert reselected*.name == ${expectedArtifacts}
                }
            }
        """

        expect:
        succeeds(":resolve")

        where:
        featureName      | expectedArtifacts
        // We request sources for a variant that does not have sources.
        // We should not fail, since variant reselection allows no matching variants.
        "without-sources" | "[]"
        // We request sources for a variant that has sources and expect those sources to be reselected.
        "with-sources"    | "[\"producer-1.0-with-sources-sources.jar\"]"
    }

    def "variant reselection selects multiple dependencies from the same project with differing capabilities"() {
        given:
        settingsFile << "include 'producer'"
        file("producer/build.gradle") << multiFeatureProducer()

        buildFile << """
            plugins {
                id("java-library")
            }

            dependencies {
                implementation(project(":producer")) {
                    capabilities {
                        requireCapability("com.example:producer-without-sources:1.0")
                    }
                }
                implementation(project(":producer")) {
                    capabilities {
                        requireCapability("com.example:producer-with-sources:1.0")
                    }
                }
                implementation(project(":producer")) {
                    capabilities {
                        requireCapability("com.example:producer-with-sources2:1.0")
                    }
                }
            }

            task resolve {
                def normal = configurations.runtimeClasspath.incoming.files
                def reselected = configurations.runtimeClasspath.incoming.artifactView {
                    withVariantReselection()
                    attributes {
                        attribute(Usage.USAGE_ATTRIBUTE, named(Usage, Usage.JAVA_RUNTIME))
                        attribute(Category.CATEGORY_ATTRIBUTE, named(Category, Category.DOCUMENTATION))
                        attribute(Bundling.BUNDLING_ATTRIBUTE, named(Bundling, Bundling.EXTERNAL))
                        attribute(DocsType.DOCS_TYPE_ATTRIBUTE, named(DocsType, DocsType.SOURCES))
                    }
                }.files
                doLast {
                    assert normal*.name == ["producer-1.0-without-sources.jar", "producer-1.0-with-sources.jar", "producer-1.0-with-sources2.jar"]
                    assert reselected*.name == ["producer-1.0-with-sources-sources.jar", "producer-1.0-with-sources2-sources.jar"]
                }
            }
        """

        expect:
        succeeds(":resolve")
    }

    def "withVariantReselection does not follow available-at pointers, since variant reselection picks variants only from components already in the graph"() {
        // 'foo:a:1.0' has an "original" variant with its own file and a "reselected" variant
        // that delegates (via available-at) to 'foo:a-reselected:1.0'.
        // 'foo:b:1.0' has two variants, both with their own files.
        //
        // A configuration whose request attributes already select the "reselected" variant
        // triggers full graph resolution. Graph resolution follows the available-at pointer,
        // adding foo:a-reselected:1.0 to the graph; that component's artifact appears in the
        // result.
        //
        // An ArtifactView built on a configuration that requested the "original" variant and
        // reselects via withVariantReselection() does NOT re-run graph resolution. It picks a
        // different variant of each component already in the graph. The "reselected" variant of
        // foo:a:1.0 is an external variant with no files of its own; since reselection cannot
        // follow the available-at pointer, foo:a-reselected:1.0 never enters the result and the
        // view returns only foo:b:1.0's reselected artifact.
        given:
        mavenRepo.module("foo", "a", "1.0")
            .withModuleMetadata()
            .withoutDefaultVariants()
            .variant("originalElements", [attr: "original"]) {
                artifact("a-1.0.jar")
            }
            .variant("reselectedElements", [attr: "reselected"]) {
                availableAt("../../a-reselected/1.0/a-reselected-1.0.module", "foo", "a-reselected", "1.0")
            }
            .publish()

        mavenRepo.module("foo", "a-reselected", "1.0")
            .withModuleMetadata()
            .withoutDefaultVariants()
            .variant("reselectedElements", [attr: "reselected"]) {
                artifact("a-reselected-1.0.jar")
            }
            .publish()

        mavenRepo.module("foo", "b", "1.0")
            .withModuleMetadata()
            .withoutDefaultVariants()
            .variant("originalElements", [attr: "original"]) {
                artifact("b-1.0.jar")
            }
            .variant("reselectedElements", [attr: "reselected"]) {
                artifact("b-1.0.jar")
            }
            .publish()

        buildFile << """
            def attr = Attribute.of("attr", String)

            repositories { maven { url = "${mavenRepo.uri}" } }

            configurations {
                originalDependency {
                    canBeConsumed = false
                    attributes { attribute(attr, "original") }
                }
                reselectedDependency {
                    canBeConsumed = false
                    attributes { attribute(attr, "reselected") }
                }
            }

            dependencies {
                originalDependency "foo:a:1.0"
                originalDependency "foo:b:1.0"
                reselectedDependency "foo:a:1.0"
                reselectedDependency "foo:b:1.0"
            }

            task resolve {
                def reselectedConfFiles = configurations.reselectedDependency.incoming.files
                def reselectedViewFiles = configurations.originalDependency.incoming.artifactView {
                    withVariantReselection()
                    attributes { attribute(attr, "reselected") }
                }.files
                doLast {
                    // Full graph resolution follows the available-at pointer.
                    assert reselectedConfFiles*.name.toSet() == ["a-reselected-1.0.jar", "b-1.0.jar"].toSet()
                    // Variant reselection does not: the foo:a-reselected:1.0 artifact is absent.
                    assert reselectedViewFiles*.name.toSet() == ["b-1.0.jar"].toSet()
                }
            }
        """

        expect:
        succeeds(":resolve")
    }

    def "withVariantReselection does not traverse dependencies declared on the reselected variant, but a separate configuration does"() {
        // 'foo:main:1.0' has a "main" variant with its own file and a "docs" variant that has its
        // own file AND declares a dependency on 'foo:extra-docs:1.0'.
        // 'foo:extra-docs:1.0' has a "docs" variant with its own file.
        //
        // A separate configuration whose request attributes already select the "docs" variant
        // triggers full graph resolution. Graph resolution traverses the docs variant's
        // dependency, adding foo:extra-docs:1.0 to the graph; both docs artifacts appear.
        //
        // An ArtifactView built on a configuration that requested the "main" variant and
        // re-selects via withVariantReselection() does NOT re-run graph resolution. It re-picks a
        // different variant of each component already in the graph. The "docs" variant of
        // foo:main:1.0 is selected and its own artifact appears, but the docs variant's
        // dependency on foo:extra-docs:1.0 is never traversed, so that component's artifact is
        // absent from the view.
        given:
        mavenRepo.module("foo", "main", "1.0")
            .withModuleMetadata()
            .withoutDefaultVariants()
            .variant("mainElements", [attr: "main"]) {
                artifact("main-1.0.jar")
            }
            .variant("docsElements", [attr: "docs"]) {
                artifact("main-1.0-docs.jar")
                dependsOn("foo:extra-docs:1.0")
            }
            .publish()

        mavenRepo.module("foo", "extra-docs", "1.0")
            .withModuleMetadata()
            .withoutDefaultVariants()
            .variant("docsElements", [attr: "docs"]) {
                artifact("extra-docs-1.0.jar")
            }
            .publish()

        buildFile << """
            def attr = Attribute.of("attr", String)

            repositories { maven { url = "${mavenRepo.uri}" } }

            configurations {
                mainConf {
                    canBeConsumed = false
                    attributes { attribute(attr, "main") }
                }
                docsConf {
                    canBeConsumed = false
                    attributes { attribute(attr, "docs") }
                }
            }

            dependencies {
                mainConf "foo:main:1.0"
                docsConf "foo:main:1.0"
            }

            task resolve {
                def mainFiles = configurations.mainConf.incoming.files
                def reselectedViewFiles = configurations.mainConf.incoming.artifactView {
                    withVariantReselection()
                    attributes { attribute(attr, "docs") }
                }.files
                def docsConfFiles = configurations.docsConf.incoming.files

                doLast {
                    // Baseline: the main variant's artifact.
                    assert mainFiles*.name.toSet() == ["main-1.0.jar"].toSet()

                    // Variant reselection picks the docs variant on foo:main:1.0 but does not
                    // traverse the docs variant's dependency on foo:extra-docs:1.0.
                    assert reselectedViewFiles*.name.toSet() == ["main-1.0-docs.jar"].toSet()

                    // A separate configuration whose attributes already select the docs variant
                    // runs full graph resolution and traverses the docs variant's dependency.
                    assert docsConfFiles*.name.toSet() == ["main-1.0-docs.jar", "extra-docs-1.0.jar"].toSet()
                }
            }
        """

        expect:
        succeeds(":resolve")
    }

    def "downloads optional sources and javadoc artifacts of derived variants in parallel"() {
        given:
        server.start()
        executer.requireOwnGradleUserHomeDir("So that artifacts cached by previous executions do not interfere with the expected requests")

        def modules = (1..4).collect {
            mavenRepo.module("test", "test$it", "1.0").artifact(classifier: "sources").artifact(classifier: "javadoc").publish()
        }

        buildFile << """
            plugins {
                id("java-library")
            }

            repositories {
                maven { url = "${server.uri}" }
            }

            dependencies {
                implementation("test:test1:1.0")
                implementation("test:test2:1.0")
                implementation("test:test3:1.0")
                implementation("test:test4:1.0")
            }

            tasks.register("resolve") {
                def classpath = configurations.runtimeClasspath.incoming.files
                def sources = configurations.runtimeClasspath.incoming.artifactView {
                    withVariantReselection()
                    attributes {
                        attribute(Usage.USAGE_ATTRIBUTE, named(Usage, Usage.JAVA_RUNTIME))
                        attribute(Category.CATEGORY_ATTRIBUTE, named(Category, Category.DOCUMENTATION))
                        attribute(Bundling.BUNDLING_ATTRIBUTE, named(Bundling, Bundling.EXTERNAL))
                        attribute(DocsType.DOCS_TYPE_ATTRIBUTE, named(DocsType, DocsType.SOURCES))
                    }
                }.files
                def javadoc = configurations.runtimeClasspath.incoming.artifactView {
                    withVariantReselection()
                    attributes {
                        attribute(Usage.USAGE_ATTRIBUTE, named(Usage, Usage.JAVA_RUNTIME))
                        attribute(Category.CATEGORY_ATTRIBUTE, named(Category, Category.DOCUMENTATION))
                        attribute(Bundling.BUNDLING_ATTRIBUTE, named(Bundling, Bundling.EXTERNAL))
                        attribute(DocsType.DOCS_TYPE_ATTRIBUTE, named(DocsType, DocsType.JAVADOC))
                    }
                }.files
                if ($declaredDependencies) {
                    dependsOn(classpath, sources, javadoc)
                }
                doLast {
                    println("classpath: " + classpath*.name.sort())
                    println("sources: " + sources*.name.sort())
                    println("javadoc: " + javadoc*.name.sort())
                }
            }
        """

        // POMs are downloaded in parallel during graph resolution
        server.expectConcurrent(modules.collect { m -> server.get(m.pom.path).sendFile(m.pom.file) } as ExpectedRequest[])

        // Each artifact set is resolved separately, and the artifacts of each set are downloaded in parallel.
        // The order in which the sets are resolved is not important.
        server.expectInAnyOrder(
            server.concurrent(modules.collect { m -> m.artifact.path } as String[]),
            server.concurrent(modules.collect { m -> m.getArtifact(classifier: "sources").path } as String[]),
            server.concurrent(modules.collect { m -> m.getArtifact(classifier: "javadoc").path } as String[])
        )

        when:
        executer.withArguments("--max-workers", "4")
        succeeds(":resolve")

        then:
        outputContains("classpath: [test1-1.0.jar, test2-1.0.jar, test3-1.0.jar, test4-1.0.jar]")
        outputContains("sources: [test1-1.0-sources.jar, test2-1.0-sources.jar, test3-1.0-sources.jar, test4-1.0-sources.jar]")
        outputContains("javadoc: [test1-1.0-javadoc.jar, test2-1.0-javadoc.jar, test3-1.0-javadoc.jar, test4-1.0-javadoc.jar]")

        where:
        declaredDependencies << [false, true]
    }

    def "does not apply transforms to reselected optional artifacts that do not exist"() {
        given:
        mavenRepo.module("test", "with-sources", "1.0").artifact(classifier: "sources").publish()
        mavenRepo.module("test", "without-sources", "1.0").publish()

        buildFile << """
            import org.gradle.api.artifacts.transform.TransformParameters

            plugins {
                id("java-library")
            }

            ${mavenTestRepository()}

            dependencies {
                implementation("test:with-sources:1.0")
                implementation("test:without-sources:1.0")
            }

            abstract class FileSizer implements TransformAction<TransformParameters.None> {
                @InputArtifact
                abstract Provider<FileSystemLocation> getInputArtifact()

                void transform(TransformOutputs outputs) {
                    def input = inputArtifact.get().asFile
                    def output = outputs.file(input.name + ".txt")
                    println("Transforming \${input.name} to \${output.name}")
                    output.text = String.valueOf(input.length())
                }
            }

            def artifactType = Attribute.of("artifactType", String)
            dependencies {
                registerTransform(FileSizer) {
                    from.attribute(artifactType, "jar")
                    to.attribute(artifactType, "size")
                }
            }

            tasks.register("resolve") {
                def sizedSources = configurations.runtimeClasspath.incoming.artifactView {
                    withVariantReselection()
                    attributes {
                        attribute(Usage.USAGE_ATTRIBUTE, named(Usage, Usage.JAVA_RUNTIME))
                        attribute(Category.CATEGORY_ATTRIBUTE, named(Category, Category.DOCUMENTATION))
                        attribute(Bundling.BUNDLING_ATTRIBUTE, named(Bundling, Bundling.EXTERNAL))
                        attribute(DocsType.DOCS_TYPE_ATTRIBUTE, named(DocsType, DocsType.SOURCES))
                        attribute(artifactType, "size")
                    }
                }.files
                doLast {
                    println("sources: " + sizedSources*.name.sort())
                }
            }
        """

        when:
        succeeds(":resolve")

        then:
        outputContains("sources: [with-sources-1.0-sources.jar.txt]")
        output.count("Transforming") == 1
        outputContains("Transforming with-sources-1.0-sources.jar to with-sources-1.0-sources.jar.txt")
    }

    def "variant reselection selects nothing from ivy modules without variants"() {
        given:
        mavenRepo.module("test", "maven-module", "1.0").artifact(classifier: "sources").publish()
        ivyRepo.module("test", "ivy-module", "1.0").publish()

        buildFile << """
            plugins {
                id("java-library")
            }

            repositories {
                maven { url = "${mavenRepo.uri}" }
                ivy { url = "${ivyRepo.uri}" }
            }

            dependencies {
                implementation("test:maven-module:1.0")
                implementation("test:ivy-module:1.0")
            }

            tasks.register("resolve") {
                def sources = configurations.runtimeClasspath.incoming.artifactView {
                    withVariantReselection()
                    attributes {
                        attribute(Category.CATEGORY_ATTRIBUTE, named(Category, Category.DOCUMENTATION))
                        attribute(DocsType.DOCS_TYPE_ATTRIBUTE, named(DocsType, DocsType.SOURCES))
                    }
                }.files
                doLast {
                    println("sources: " + sources*.name)
                }
            }
        """

        when:
        succeeds(":resolve")

        then:
        outputContains("sources: [maven-module-1.0-sources.jar]")
    }

    private static String multiFeatureProducer() {
        """
            plugins {
                id 'java-library'
            }

            group = "com.example"
            version = "1.0"

            java {
                withSourcesJar()
            }

            java {
                sourceSets {
                    withoutSources
                }
                registerFeature("without-sources") {
                    usingSourceSet(sourceSets.withoutSources)
                }
            }

            java {
                sourceSets {
                    withSources
                }
                registerFeature("with-sources") {
                    usingSourceSet(sourceSets.withSources)
                    withSourcesJar()
                }
            }

            java {
                sourceSets {
                    withSources2
                }
                registerFeature("with-sources2") {
                    usingSourceSet(sourceSets.withSources2)
                    withSourcesJar()
                }
            }
        """
    }
}
