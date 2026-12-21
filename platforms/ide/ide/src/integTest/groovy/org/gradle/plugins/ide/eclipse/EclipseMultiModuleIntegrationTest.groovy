/*
 * Copyright 2011 the original author or authors.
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
package org.gradle.plugins.ide.eclipse

import org.gradle.integtests.fixtures.TestResources
import org.gradle.plugins.ide.AbstractIdeIntegrationTest
import org.gradle.test.fixtures.lifecycle.Fixture
import org.junit.jupiter.api.Test

class EclipseMultiModuleIntegrationTest extends AbstractIdeIntegrationTest {
    @Fixture
    public final TestResources testResources = new TestResources(testDirectoryProvider)

    @Test
    void dealsWithDuplicatedModuleNames() {
      /*
      This is the multi-module project structure the integration test works with:
      -root
        -api
        -shared
          -api
          -model
        -services
          -utilities (renamed by user to 'util'
        -util
        -contrib
          -services
            -util
      */

        def settingsFile = file("settings.gradle")
        createDirs("shared", "shared/api", "services", "util", "contrib", "contrib/services", "contrib/services/util")
        settingsFile << """
            rootProject.name = 'root'
            include 'api'
            include 'shared:api', 'shared:model'
            include 'services:utilities'
            include 'util'
            include 'contrib:services:util'

            gradle.lifecycle.beforeProject { project ->
                project.apply plugin: 'java'
                project.apply plugin: 'eclipse'
            }
        """

        buildFile "api/build.gradle", """
            dependencies {
                implementation project(':shared:api'), project(':shared:model')
            }
        """

        buildFile "shared/model/build.gradle", """
            eclipse {
                project.name = 'very-cool-model'
            }
        """

        buildFile "services/utilities/build.gradle", """
            dependencies {
                implementation project(':util'), project(':contrib:services:util'), project(':shared:api'), project(':shared:model')
            }
            eclipse {
                project.name = 'util'
            }
        """

        //when
        expectTaskDeprecations("eclipse", "eclipseClasspath", "eclipseJdt", "eclipseProject")
        executer.withTasks("eclipse").run()

        //then
        assertApiProjectContainsCorrectDependencies()
        assertServicesUtilProjectContainsCorrectDependencies()
    }

    def assertServicesUtilProjectContainsCorrectDependencies() {
        List deps = parseEclipseProjectDependencies(project: 'services/utilities')

        assert deps.contains("/very-cool-model")
        assert deps.contains("/root-util")
        assert deps.contains("/shared-api")
        assert deps.contains("/services-util")
    }

    def assertApiProjectContainsCorrectDependencies() {
        def deps = parseEclipseProjectDependencies(project: 'api')

        assert deps.contains("/very-cool-model")
        assert deps.contains("/shared-api")
    }

    @Test
    void shouldCreateCorrectClasspathEvenIfUserReconfiguresTheProjectName() {
        //use case from the mailing list
        def settingsFile = file("settings.gradle")
        createDirs("nonEclipse")
        settingsFile << """
            rootProject.name = "master"
            include 'api', 'shared:model', 'nonEclipse'

            gradle.lifecycle.beforeProject { project ->
                project.apply plugin: 'java'
                if (project.name != 'nonEclipse') {
                    project.apply plugin: 'eclipse'
                }
            }
        """

        def eclipseProjectName = """
            eclipse {
                project {
                    name = rootProject.name + path.replace(':', '-')
                }
            }
        """
        buildFile "shared/build.gradle", eclipseProjectName
        buildFile "shared/model/build.gradle", eclipseProjectName
        buildFile "api/build.gradle", eclipseProjectName + """
            dependencies {
                //let's add a nonEclipse project to stress the test
                implementation project(':shared:model'), project(':nonEclipse')
            }
        """

        //when
        expectTaskDeprecations("eclipse", "eclipseClasspath", "eclipseJdt", "eclipseProject")
        executer.withTasks("eclipse").run()

        //then
        def deps = parseEclipseProjectDependencies(project: 'api')

        assert deps.contains("/master-shared-model")
        assert deps.contains("/nonEclipse")
    }

    @Test
    void shouldCreateCorrectClasspathEvenIfUserReconfiguresTheProjectNameAndRootProjectDoesNotApplyEclipsePlugin() {
        file("settings.gradle") << """
            rootProject.name = "master"
            include 'api', 'shared:model'
        """

        def javaEclipseProject = """
            apply plugin: 'java'
            apply plugin: 'eclipse'

            eclipse {
                project {
                    name = rootProject.name + path.replace(':', '-')
                }
            }
        """
        buildFile "shared/build.gradle", javaEclipseProject
        buildFile "shared/model/build.gradle", javaEclipseProject
        buildFile "api/build.gradle", javaEclipseProject + """
            dependencies {
                implementation project(':shared:model')
            }
        """

        //when
        expectTaskDeprecations("eclipse", "eclipseClasspath", "eclipseJdt", "eclipseProject")
        executer.withTasks("eclipse").run()

        //then
        def deps = parseEclipseProjectDependencies(project: 'api')

        assert deps.contains("/master-shared-model")
    }

    List parseEclipseProjectDependencies(def options) {
        def eclipseClasspathFile = parseFile(options, ".classpath")
        def deps = eclipseClasspathFile.classpathentry.findAll { it.@kind.text() == 'src' }.collect { it.@path.text() }
        return deps
    }
}
