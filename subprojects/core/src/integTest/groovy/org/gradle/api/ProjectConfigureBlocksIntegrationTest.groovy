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

package org.gradle.api

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions

class ProjectConfigureBlocksIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        settingsFile """
            rootProject.name = 'root'
            include 'lib'
        """
        buildFile "lib/build.gradle", """
            plugins { id 'java-library' }
        """
    }

    def "Groovy DSL configure blocks configure the project"() {
        buildFile """
            plugins { id 'java-library' }

            def scriptLevelVersion = '1'

            repositories {
                maven {
                    name = 'groovy'
                    url = 'https://example.com/groovy'
                }
            }

            configurations {
                groovyConf {
                    description = 'configured by Groovy closure'
                }
            }

            dependencies {
                implementation 'org:string:1'
                implementation "org:script-variable:\${scriptLevelVersion}"
                implementation project(':lib')
                implementation platform('org:platform:1')
                implementation('org:with-closure:1') { transitive = false }
                constraints {
                    implementation 'org:constraint:1'
                }
            }

            project.dependencies({ DependencyHandler handler ->
                handler.add('implementation', 'org:explicit-action:1')
            } as Action<DependencyHandler>)

            ${printBlocksTask}
        """

        when:
        run "printBlocks"

        then:
        outputContains(": repository groovy")
        outputContains(": configuration groovyConf configured by Groovy closure")
        outputContains(":implementation org:string:1")
        outputContains(":implementation org:script-variable:1")
        outputContains(":implementation root:lib:unspecified")
        outputContains(":implementation org:platform:1")
        outputContains(":implementation org:with-closure:1")
        outputContains(":implementation constraint org:constraint:1")
        outputContains(":implementation org:explicit-action:1")
    }

    @Requires(value = TestExecutionPreconditions.NotIsolatedProjects, reason = "Configures subprojects through the lifecycle-aware project wrapper")
    def "Java plugin can configure the project with actions"() {
        javaFile "buildSrc/src/main/java/ConfigureBlocksPlugin.java", """
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;

            public class ConfigureBlocksPlugin implements Plugin<Project> {
                @Override
                public void apply(Project project) {
                    project.getPluginManager().apply("java-library");
                    project.repositories(repositories -> repositories.maven(repository -> {
                        repository.setName("fromAction");
                        repository.setUrl("https://example.com/from-action");
                    }));
                    project.configurations(configurations ->
                        configurations.create("confFromAction", configuration -> configuration.setDescription("configured by action"))
                    );
                    project.dependencies(dependencies -> {
                        dependencies.add("implementation", "org:from-action:1");
                        dependencies.constraints(constraints -> constraints.add("implementation", "org:constraint-from-action:1"));
                    });
                    project.subprojects(subproject -> {
                        subproject.buildscript(buildscript ->
                            buildscript.dependencies(dependencies -> dependencies.add("classpath", subproject.files("marker")))
                        );
                        subproject.repositories(repositories -> repositories.maven(repository -> {
                            repository.setName("subprojectFromAction");
                            repository.setUrl("https://example.com/subproject-from-action");
                        }));
                        subproject.getPluginManager().withPlugin("java-library", plugin ->
                            subproject.dependencies(dependencies -> dependencies.add("implementation", "org:subproject-from-action:1"))
                        );
                    });
                }
            }
        """
        file("lib/marker/placeholder.txt").touch()
        buildFile """
            apply plugin: ConfigureBlocksPlugin

            allprojects {
                ${printBlocksTask}
            }
        """

        when:
        run "printBlocks"

        then:
        outputContains(": repository fromAction")
        outputContains(": configuration confFromAction configured by action")
        outputContains(":implementation org:from-action:1")
        outputContains(":implementation constraint org:constraint-from-action:1")
        outputContains(":lib: repository subprojectFromAction")
        outputContains(":lib: classpath marker")
        outputContains(":lib:implementation org:subproject-from-action:1")
    }

    private static String getPrintBlocksTask() {
        """
            tasks.register('printBlocks') {
                def prefix = project.path == ':' ? ':' : project.path + ':'
                def lines = repositories.collect { "\${prefix} repository \${it.name}".toString() }
                lines += configurations.toList().findAll { it.description?.startsWith('configured by') }.collect { "\${prefix} configuration \${it.name} \${it.description}".toString() }
                buildscript.configurations.classpath.dependencies.withType(FileCollectionDependency).each { dependency ->
                    lines += dependency.files.files.collect { "\${prefix} classpath \${it.name}".toString() }
                }
                def implementation = configurations.findByName('implementation')
                if (implementation != null) {
                    lines += implementation.dependencies.collect { "\${prefix}implementation \${it.group}:\${it.name}:\${it.version}".toString() }
                    lines += implementation.dependencyConstraints.collect { "\${prefix}implementation constraint \${it.group}:\${it.name}:\${it.version}".toString() }
                }
                doLast { lines.each { println it } }
            }
        """
    }
}
