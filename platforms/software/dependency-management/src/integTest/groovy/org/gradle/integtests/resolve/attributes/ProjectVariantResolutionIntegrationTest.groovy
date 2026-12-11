/*
 * Copyright 2022 the original author or authors.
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

package org.gradle.integtests.resolve.attributes

import org.gradle.api.tasks.TasksWithInputsAndOutputs
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.resolve.VariantAwareDependencyResolutionTestFixture

class ProjectVariantResolutionIntegrationTest extends AbstractIntegrationSpec implements VariantAwareDependencyResolutionTestFixture, TasksWithInputsAndOutputs {
    def "does not realize tasks that produce outgoing artifacts that are not required"() {
        settingsFile << """
            include 'a', 'b'
        """

        file("b/build.gradle") << """
            def color = Attribute.of('color', String)
            configurations {
                dependencyScope("implementation")
                consumable("outgoing") {
                    attributes.attribute(color, 'blue')
                    extendsFrom(implementation)
                }
            }

            ${fileProducerTask()}

            def p = tasks.register("producer", FileProducer) {
                output = file(project.name + ".txt")
            }
            def b = tasks.register("broken", FileProducer) {
                throw new RuntimeException("broken task")
            }

            configurations {
                broken {
                    assert canBeConsumed
                    canBeResolved = false
                    attributes.attribute(color, 'orange')
                    outgoing {
                        artifact(b.flatMap { it.output })
                        artifact(b.flatMap { throw new RuntimeException("broken outgoing artifact") })
                        variants {
                            create("broken") {
                                artifact(b.flatMap { it.output })
                                artifact(b.flatMap { throw new RuntimeException("broken variant artifact") })
                            }
                        }
                    }
                }
            }

            artifacts {
                implementation p.flatMap { it.output }
                broken b.flatMap { it.output }
                broken b.flatMap { throw new RuntimeException("broken artifact") }
            }
        """

        file("a/build.gradle") << """
            def color = Attribute.of('color', String)
            configurations {
                dependencyScope("implementation")
                resolvable("resolver") {
                    attributes.attribute(color, 'blue')
                    extendsFrom(implementation)
                }
            }

            dependencies {
                implementation project(':b')
            }

            ${showFileCollectionTask()}

            tasks.register("resolve", ShowFileCollection) {
                def view = configurations.resolver.incoming.artifactView {
                    attributes.attribute(color, 'green')
                }.files
                files.from(view)
            }
        """

        when:
        run(":a:resolve")

        then:
        noExceptionThrown()
    }

    def "does not realize tasks that produce artifacts of secondary variants that are not selected when #description"() {
        settingsFile << """
            include 'a', 'b'
        """

        file("b/build.gradle") << """
            def color = Attribute.of('color', String)
            def kind = Attribute.of('kind', String)

            ${fileProducerTask()}

            def p = tasks.register("producer", FileProducer) {
                output = file(project.name + ".txt")
            }
            def report = tasks.register("report", FileProducer) {
                throw new RuntimeException("report task should not be realized")
            }

            configurations {
                consumable("outgoing") {
                    attributes.attribute(color, 'blue')
                    outgoing {
                        artifact(p.flatMap { it.output })
                        variants {
                            create("report") {
                                attributes.attribute(kind, 'report')
                                artifact(report.flatMap { it.output }) {
                                    ${artifactConfig}
                                }
                            }
                        }
                    }
                }
            }
        """

        file("a/build.gradle") << """
            def color = Attribute.of('color', String)
            configurations {
                dependencyScope("implementation")
                resolvable("resolver") {
                    attributes.attribute(color, 'blue')
                    extendsFrom(implementation)
                }
            }

            dependencies {
                implementation project(':b')
                ${artifactTypes}
            }

            ${showFileCollectionTask()}

            tasks.register("resolve", ShowFileCollection) {
                files.from(configurations.resolver)
            }
        """

        when:
        run(":a:resolve")

        then:
        outputContains("result = [b.txt]")

        where:
        description                                          | artifactConfig                       | artifactTypes
        "only the artifact type is known"                    | "type = 'report'"                    | ""
        "type and extension are known and types are mapped"  | "type = 'report'; extension = 'txt'" | "artifactTypes { create('txt') }"
    }

    def "realizes and runs the task that produces a lazy secondary variant artifact when that variant is selected"() {
        settingsFile << """
            include 'a', 'b'
        """

        file("b/build.gradle") << """
            def color = Attribute.of('color', String)
            def kind = Attribute.of('kind', String)

            ${fileProducerTask()}

            def p = tasks.register("producer", FileProducer) {
                output = file(project.name + ".txt")
            }
            def report = tasks.register("report", FileProducer) {
                output = layout.buildDirectory.file("report.txt")
            }

            configurations {
                consumable("outgoing") {
                    attributes.attribute(color, 'blue')
                    outgoing {
                        artifact(p.flatMap { it.output })
                        variants {
                            create("report") {
                                attributes.attribute(kind, 'report')
                                artifact(report.flatMap { it.output }) {
                                    type = 'report'
                                    extension = 'txt'
                                }
                            }
                        }
                    }
                }
            }
        """

        file("a/build.gradle") << """
            def color = Attribute.of('color', String)
            def kind = Attribute.of('kind', String)
            configurations {
                dependencyScope("implementation")
                resolvable("resolver") {
                    attributes.attribute(color, 'blue')
                    extendsFrom(implementation)
                }
            }

            dependencies {
                implementation project(':b')
            }

            ${showFileCollectionTask()}

            tasks.register("resolve", ShowFileCollection) {
                files.from(configurations.resolver.incoming.artifactView {
                    attributes.attribute(kind, 'report')
                }.files)
            }
        """

        when:
        run(":a:resolve")

        then:
        executedAndNotSkipped(":b:report")
        notExecuted(":b:producer")
        outputContains("result = [report.txt]")
    }

    def "does not realize tasks that produce artifacts of secondary variants whose artifact type does not match when artifact types are mapped and #description"() {
        settingsFile << """
            include 'a', 'b'
        """

        file("b/build.gradle") << """
            def color = Attribute.of('color', String)
            def kind = Attribute.of('kind', String)

            ${fileProducerTask()}

            def p = tasks.register("producer", FileProducer) {
                output = file(project.name + ".txt")
            }
            def report = tasks.register("report", FileProducer) {
                throw new RuntimeException("report task should not be realized")
            }

            configurations {
                consumable("outgoing") {
                    attributes.attribute(color, 'blue')
                    outgoing {
                        artifact(p.flatMap { it.output })
                        variants {
                            create("report") {
                                attributes.attribute(kind, 'report')
                                artifact(report.flatMap { it.output }) {
                                    type = 'report'
                                }
                            }
                        }
                    }
                }
            }
        """

        file("a/build.gradle") << """
            def color = Attribute.of('color', String)
            def artifactType = Attribute.of('artifactType', String)
            configurations {
                dependencyScope("implementation")
                resolvable("resolver") {
                    attributes.attribute(color, 'blue')
                    extendsFrom(implementation)
                }
            }

            abstract class AppendSuffix implements TransformAction<org.gradle.api.artifacts.transform.TransformParameters.None> {
                @InputArtifact
                abstract Provider<FileSystemLocation> getInputArtifact()

                void transform(TransformOutputs outputs) {
                    def input = inputArtifact.get().asFile
                    outputs.file(input.name + ".out").text = input.text
                }
            }

            dependencies {
                implementation project(':b')
                artifactTypes { create('txt') }
                registerTransform(AppendSuffix) {
                    from.attribute(artifactType, 'report')
                    to.attribute(artifactType, 'summary')
                }
                registerTransform(AppendSuffix) {
                    from.attribute(artifactType, 'txt')
                    to.attribute(artifactType, 'processed')
                }
            }

            ${showFileCollectionTask()}

            tasks.register("resolve", ShowFileCollection) {
                files.from(configurations.resolver.incoming.artifactView {
                    attributes.attribute(artifactType, '${requested}')
                }.files)
            }
        """

        when:
        run(":a:resolve")

        then:
        outputContains("result = [${result}]")

        where:
        description                                  | requested   | result
        "the requested type is produced directly"    | "txt"       | "b.txt"
        "the requested type is produced by transform" | "processed" | "b.txt.out"
    }

    def "realizes the task that produces a lazy secondary variant artifact when a transform from its artifact type is selected"() {
        settingsFile << """
            include 'a', 'b'
        """

        file("b/build.gradle") << """
            def color = Attribute.of('color', String)
            def kind = Attribute.of('kind', String)

            ${fileProducerTask()}

            def p = tasks.register("producer", FileProducer) {
                output = file(project.name + ".txt")
            }
            def report = tasks.register("report", FileProducer) {
                output = layout.buildDirectory.file("report.txt")
            }

            configurations {
                consumable("outgoing") {
                    attributes.attribute(color, 'blue')
                    outgoing {
                        artifact(p.flatMap { it.output })
                        variants {
                            create("report") {
                                attributes.attribute(kind, 'report')
                                artifact(report.flatMap { it.output }) {
                                    type = 'report'
                                }
                            }
                        }
                    }
                }
            }
        """

        file("a/build.gradle") << """
            def color = Attribute.of('color', String)
            def artifactType = Attribute.of('artifactType', String)
            configurations {
                dependencyScope("implementation")
                resolvable("resolver") {
                    attributes.attribute(color, 'blue')
                    extendsFrom(implementation)
                }
            }

            abstract class AppendSuffix implements TransformAction<org.gradle.api.artifacts.transform.TransformParameters.None> {
                @InputArtifact
                abstract Provider<FileSystemLocation> getInputArtifact()

                void transform(TransformOutputs outputs) {
                    def input = inputArtifact.get().asFile
                    outputs.file(input.name + ".out").text = input.text
                }
            }

            dependencies {
                implementation project(':b')
                artifactTypes { create('txt') }
                registerTransform(AppendSuffix) {
                    from.attribute(artifactType, 'report')
                    to.attribute(artifactType, 'summary')
                }
                registerTransform(AppendSuffix) {
                    from.attribute(artifactType, 'txt')
                    to.attribute(artifactType, 'processed')
                }
            }

            ${showFileCollectionTask()}

            tasks.register("resolve", ShowFileCollection) {
                files.from(configurations.resolver.incoming.artifactView {
                    attributes.attribute(artifactType, 'summary')
                }.files)
            }
        """

        when:
        run(":a:resolve")

        then:
        executedAndNotSkipped(":b:report")
        notExecuted(":b:producer")
        outputContains("result = [report.txt.out]")
    }

    def "does not realize tasks that produce artifacts of secondary variants that are not selected in an included build"() {
        settingsFile << """
            includeBuild 'producer'
        """

        file("producer/settings.gradle") << """
            rootProject.name = 'producer'
        """
        file("producer/build.gradle") << """
            group = 'org.test'
            version = '1.0'

            def color = Attribute.of('color', String)
            def kind = Attribute.of('kind', String)

            ${fileProducerTask()}

            def p = tasks.register("producer", FileProducer) {
                output = file(project.name + ".txt")
            }
            def report = tasks.register("report", FileProducer) {
                throw new RuntimeException("report task should not be realized")
            }

            configurations {
                consumable("outgoing") {
                    attributes.attribute(color, 'blue')
                    outgoing {
                        artifact(p.flatMap { it.output })
                        variants {
                            create("report") {
                                attributes.attribute(kind, 'report')
                                artifact(report.flatMap { it.output }) {
                                    type = 'report'
                                    extension = 'txt'
                                }
                            }
                        }
                    }
                }
            }
        """

        buildFile << """
            def color = Attribute.of('color', String)
            configurations {
                dependencyScope("implementation")
                resolvable("resolver") {
                    attributes.attribute(color, 'blue')
                    extendsFrom(implementation)
                }
            }

            dependencies {
                implementation 'org.test:producer:1.0'
                artifactTypes { create('txt') }
            }

            ${showFileCollectionTask()}

            tasks.register("resolve", ShowFileCollection) {
                files.from(configurations.resolver)
            }
        """

        when:
        run(":resolve")

        then:
        outputContains("result = [producer.txt]")
    }

    def "reports failure to realize tasks that produce outgoing artifacts"() {
        settingsFile << """
            include 'a', 'b'
        """

        file("b/build.gradle") << """
            def color = Attribute.of('color', String)
            configurations {
                dependencyScope("implementation")
                consumable("outgoing") {
                    attributes.attribute(color, 'blue')
                    extendsFrom(implementation)
                }
            }

            configurations {
                parent { }
                implementation { extendsFrom parent }
            }

            ${fileProducerTask()}

            def p = tasks.register("producer", FileProducer) {
                throw new RuntimeException("broken")
            }

            $registerExpression
        """

        file("a/build.gradle") << """
            def color = Attribute.of('color', String)
            configurations {
                dependencyScope("implementation")
                resolvable("resolver") {
                    attributes.attribute(color, 'blue')
                    extendsFrom(implementation)
                }
            }

            dependencies {
                implementation project(':b')
            }

            ${showFileCollectionTask()}

            tasks.register("resolve", ShowFileCollection) {
                def view = configurations.resolver.incoming.artifactView {
                    attributes.attribute(color, 'green')
                }.files
                files.from(view)
            }
        """

        when:
        fails(":a:resolve")

        then:
        failure.assertHasDescription("Could not determine the dependencies of task ':a:resolve'.")
        failure.assertHasCause("Could not resolve all dependencies for configuration ':a:resolver'.")
        failure.assertHasCause("Could not create task ':b:producer'.")
        failure.assertHasCause("broken")

        where:
        registerExpression                                                          | _
        "artifacts.implementation(p.flatMap { it.output })"                         | _
        "configurations.outgoing.outgoing.artifact(p.flatMap { it.output })"        | _
        "artifacts.parent(p.flatMap { it.output })"                                 | _
    }
}
