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

class ProjectDependenciesIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        settingsFile """
            rootProject.name = 'root'
            include 'lib'
        """
        buildFile "lib/build.gradle", """
            plugins { id 'java-library' }
        """
    }

    def "Groovy DSL dependencies block configures the dependency handler"() {
        buildFile """
            plugins { id 'java-library' }

            def scriptLevelVersion = '1'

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

            ${printDeclaredTask}
        """

        when:
        run "printDeclared"

        then:
        outputContains("implementation org:string:1")
        outputContains("implementation org:script-variable:1")
        outputContains("implementation root:lib:unspecified")
        outputContains("implementation org:platform:1")
        outputContains("implementation org:with-closure:1")
        outputContains("implementation constraint org:constraint:1")
        outputContains("implementation org:explicit-action:1")
    }

    @Requires(value = TestExecutionPreconditions.NotIsolatedProjects, reason = "Configures subprojects through the lifecycle-aware project wrapper")
    def "Java plugin can configure the dependencies of a project with an action"() {
        javaFile "buildSrc/src/main/java/DependenciesPlugin.java", """
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;

            public class DependenciesPlugin implements Plugin<Project> {
                @Override
                public void apply(Project project) {
                    project.getPluginManager().apply("java-library");
                    project.dependencies(dependencies -> {
                        dependencies.add("implementation", "org:from-action:1");
                        dependencies.constraints(constraints -> constraints.add("implementation", "org:constraint-from-action:1"));
                    });
                    project.subprojects(subproject ->
                        subproject.getPluginManager().withPlugin("java-library", plugin ->
                            subproject.dependencies(dependencies -> dependencies.add("implementation", "org:subproject-from-action:1"))
                        )
                    );
                }
            }
        """
        buildFile """
            apply plugin: DependenciesPlugin

            allprojects {
                ${printDeclaredTask}
            }
        """

        when:
        run "printDeclared"

        then:
        outputContains(":implementation org:from-action:1")
        outputContains(":implementation constraint org:constraint-from-action:1")
        outputContains(":lib:implementation org:subproject-from-action:1")
    }

    private static String getPrintDeclaredTask() {
        """
            tasks.register('printDeclared') {
                def prefix = project.path == ':' ? ':' : project.path + ':'
                def implementation = configurations.implementation
                def declared = implementation.dependencies.collect { "\${prefix}implementation \${it.group}:\${it.name}:\${it.version}".toString() } +
                    implementation.dependencyConstraints.collect { "\${prefix}implementation constraint \${it.group}:\${it.name}:\${it.version}".toString() }
                doLast { declared.each { println it } }
            }
        """
    }
}
