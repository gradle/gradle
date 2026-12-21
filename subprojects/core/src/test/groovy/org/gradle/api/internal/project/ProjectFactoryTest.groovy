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

package org.gradle.api.internal.project

import org.gradle.api.internal.GradleInternal
import org.gradle.api.internal.initialization.ClassLoaderScope
import org.gradle.groovy.scripts.TextResourceScriptSource
import org.gradle.internal.build.BuildState
import org.gradle.internal.management.DependencyResolutionManagementInternal
import org.gradle.internal.project.ImmutableProjectDescriptor
import org.gradle.internal.reflect.Instantiator
import org.gradle.internal.resource.DefaultTextFileResourceLoader
import org.gradle.internal.resource.EmptyFileTextResource
import org.gradle.internal.scripts.ProjectScopedScriptResolution
import org.gradle.internal.service.ServiceRegistry
import org.gradle.internal.service.scopes.ServiceRegistryFactory
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.test.fixtures.lifecycle.Fixture
import org.gradle.util.Path
import spock.lang.Specification

class ProjectFactoryTest extends Specification {
    @Fixture
    TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())
    def instantiator = Mock(Instantiator)
    def buildId = Path.ROOT
    def buildFile = tmpDir.file("build.gradle")
    def projectDir = tmpDir.file("project")
    def projectIdentity = ProjectIdentity.forRootProject(buildId, "name")
    def projectDescriptor = Stub(ImmutableProjectDescriptor) {
        getIdentity() >> projectIdentity
        getProjectDir() >> projectDir
        getBuildFile() >> buildFile
    }
    def serviceRegistryFactory = Stub(ServiceRegistryFactory)
    def project = Stub(DefaultProject)
    def projectState = Stub(ProjectState) {
        getIdentity() >> projectIdentity
    }
    def scriptResolution = Stub(ProjectScopedScriptResolution) {
        resolveScriptsForProject(_, _) >> { project, action -> action.get() }
    }
    def factory = new ProjectFactory(instantiator, new DefaultTextFileResourceLoader(), scriptResolution)
    def rootProjectScope = Mock(ClassLoaderScope)
    def baseScope = Mock(ClassLoaderScope)
    def dependencyResolutionManagement = Mock(DependencyResolutionManagementInternal)
    def serviceRegistry = Mock(ServiceRegistry) {
        get(DependencyResolutionManagementInternal) >> dependencyResolutionManagement
    }
    def gradle = Stub(GradleInternal) {
        getServices() >> serviceRegistry
    }
    def buildState = Stub(BuildState) {
        getMutableModel() >> gradle
    }

    def setup() {
        projectDir.createDir()
    }

    def "creates a project with build script"() {
        given:
        buildFile.createFile()

        when:
        def result = factory.createProject(buildState, projectDescriptor, projectState, serviceRegistryFactory, rootProjectScope, baseScope)

        then:
        result == project
        1 * instantiator.newInstance(DefaultProject, buildFile, { it instanceof TextResourceScriptSource }, projectState, serviceRegistryFactory, rootProjectScope, baseScope) >> project
        1 * dependencyResolutionManagement.configureProject(project)
    }

    def "creates a project with missing build script"() {
        given:
        assert !buildFile.exists()

        when:
        def result = factory.createProject(buildState, projectDescriptor, projectState, serviceRegistryFactory, rootProjectScope, baseScope)

        then:
        result == project
        1 * instantiator.newInstance(DefaultProject, buildFile, { it.resource instanceof EmptyFileTextResource }, projectState, serviceRegistryFactory, rootProjectScope, baseScope) >> project
    }

}
