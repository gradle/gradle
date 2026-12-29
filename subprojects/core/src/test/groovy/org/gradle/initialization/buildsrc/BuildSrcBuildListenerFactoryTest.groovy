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

package org.gradle.initialization.buildsrc

import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.DependencySet
import org.gradle.api.artifacts.dsl.DependencyHandler
import org.gradle.api.internal.GradleInternal
import org.gradle.api.internal.StartParameterInternal
import org.gradle.api.internal.artifacts.configurations.RoleBasedConfigurationContainerInternal
import org.gradle.api.internal.artifacts.dsl.dependencies.DependencyFactoryInternal
import org.gradle.api.internal.initialization.ScriptClassPathResolver
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.internal.project.ProjectState
import org.gradle.api.internal.tasks.TaskDependencyContainer
import org.gradle.execution.EntryTaskSelector
import org.gradle.execution.plan.ExecutionPlan
import org.gradle.internal.build.BuildState
import spock.lang.Specification

import java.util.function.Consumer
import java.util.function.Function

class BuildSrcBuildListenerFactoryTest extends Specification {

    def startParameter = Mock(StartParameterInternal)
    def projectState = Mock(ProjectState) {
        fromMutableState(_) >> { Function function -> function.apply(project) }
        applyToMutableState(_) >> { Consumer consumer -> consumer.accept(project) }
    }
    def classpathConfiguration = Mock(Configuration, additionalInterfaces: [TaskDependencyContainer]) {
        getDependencies() >> Stub(DependencySet)
    }
    def project = Mock(ProjectInternal) {
        getOwner() >> projectState
        getDependencies() >> Stub(DependencyHandler)
        getConfigurations() >> Stub(RoleBasedConfigurationContainerInternal) {
            resolvableDependencyScopeLocked("buildScriptClasspath") >> classpathConfiguration
        }
        getDependencyFactory() >> Stub(DependencyFactoryInternal)
    }
    def buildState = Mock(BuildState) {
        getRootProject() >> projectState
    }
    def gradle = Mock(GradleInternal) {
        getStartParameter() >> startParameter
        getOwner() >> buildState
    }
    def context = Stub(EntryTaskSelector.Context) {
        getGradle() >> gradle
    }
    def plan = Mock(ExecutionPlan)
    def listener = new BuildSrcBuildListenerFactory(Stub(ScriptClassPathResolver)).create()

    def "schedules buildSrc classpath when projects were loaded after the listener was added"() {
        when:
        listener.projectsLoaded(gradle)
        listener.applyTasksTo(context, plan)

        then:
        1 * startParameter.setTaskRequests([])
        1 * plan.addEntryWork(classpathConfiguration)
    }

    def "schedules buildSrc classpath when projects were loaded before the listener was added"() {
        when:
        listener.applyTasksTo(context, plan)

        then:
        1 * startParameter.setTaskRequests([])
        1 * plan.addEntryWork(classpathConfiguration)
    }
}
