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

package org.gradle.initialization.buildsrc

import org.gradle.api.Action
import org.gradle.api.internal.GradleInternal
import org.gradle.api.internal.SettingsInternal
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.internal.project.ProjectState
import org.gradle.initialization.BuildLoader
import org.gradle.internal.build.BuildState
import org.gradle.internal.build.BuildStateRegistry
import org.gradle.internal.build.StandAloneNestedBuild
import spock.lang.Specification

import java.util.function.Consumer

class BuildSrcConfiguringBuildLoaderTest extends Specification {

    def delegate = Mock(BuildLoader)
    def registry = Mock(BuildStateRegistry)
    def action = Mock(Action)
    def settings = Stub(SettingsInternal)
    def project = Stub(ProjectInternal)
    def projectState = Stub(ProjectState) {
        applyToMutableState(_) >> { Consumer consumer -> consumer.accept(project) }
    }
    def gradle = Stub(GradleInternal) {
        getOwner() >> Stub(BuildState) {
            getRootProject() >> projectState
        }
    }
    def ownerBuild = Stub(BuildState)

    def "applies buildSrc configuration action to root project of buildSrc build after loading it"() {
        def buildSrc = Stub(StandAloneNestedBuild) {
            getOwner() >> ownerBuild
        }
        registry.getBuildSrcNestedBuild(ownerBuild) >> buildSrc

        when:
        new BuildSrcConfiguringBuildLoader(delegate, buildSrc, registry, action).load(settings, gradle)

        then:
        1 * delegate.load(settings, gradle)

        then:
        1 * action.execute(project)
    }

    def "does not apply buildSrc configuration action to #description"() {
        registry.getBuildSrcNestedBuild(ownerBuild) >> null

        when:
        new BuildSrcConfiguringBuildLoader(delegate, build, registry, action).load(settings, gradle)

        then:
        1 * delegate.load(settings, gradle)
        0 * action.execute(_)

        where:
        description                           | build
        "a build that is not nested"          | Stub(BuildState)
        "a nested build that is not buildSrc" | Stub(StandAloneNestedBuild) { getOwner() >> Stub(BuildState) }
    }
}
