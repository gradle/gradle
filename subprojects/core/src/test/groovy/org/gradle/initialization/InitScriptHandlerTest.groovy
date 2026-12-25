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
package org.gradle.initialization


import org.gradle.api.internal.GradleInternal
import org.gradle.api.internal.StartParameterInternal
import org.gradle.api.problems.Problems
import org.gradle.configuration.InitScriptProcessor
import org.gradle.groovy.scripts.TextResourceScriptSource
import org.gradle.internal.build.BuildState
import org.gradle.internal.operations.ProgressDisplayName
import org.gradle.internal.operations.TestBuildOperationRunner
import org.gradle.internal.resource.TextFileResourceLoader
import org.gradle.internal.resource.TextResource
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.test.fixtures.lifecycle.Rule
import spock.lang.Issue
import spock.lang.Specification

import java.util.function.Consumer

class InitScriptHandlerTest extends Specification {

    @Rule TestNameTestDirectoryProvider testDirectoryProvider = new TestNameTestDirectoryProvider(getClass())

    def processor = Mock(InitScriptProcessor)
    def executor = new TestBuildOperationRunner()
    def gradle = Mock(GradleInternal)
    def startParameter = Stub(StartParameterInternal)
    def resourceLoader = Stub(TextFileResourceLoader) {
        loadFile(_, _) >> { String description, File file -> Stub(TextResource) { getFile() >> file } }
    }
    def handler = new InitScriptHandler(processor, executor, resourceLoader, Stub(Problems))
    BuildState gradleOwner = null

    def setup() {
        _ * gradle.startParameter >> startParameter
        _ * gradle.owner >> { gradleOwner }
    }

    def "does nothing when there are no init scripts"() {
        given:
        startParameter.allInitScripts >> []

        when:
        handler.executeScripts(gradle)

        then:
        0 * executor._
        0 * processor._
    }

    def "finds and processes init scripts"() {
        File script1 = testDirectoryProvider.createFile("script1.gradle")
        File script2 = testDirectoryProvider.createFile("script2.gradle")

        given:
        startParameter.allInitScripts >> [script1, script2]

        when:
        handler.executeScripts(gradle)

        then:
        1 * processor.process({ TextResourceScriptSource source -> source.resource.file == script1 }, gradle)
        1 * processor.process({ TextResourceScriptSource source -> source.resource.file == script2 }, gradle)
        0 * executor._
        0 * processor._
    }

    @Issue("https://github.com/gradle/gradle/issues/34110")
    def "asks for the resolution of the user home init script in #build"() {
        File reported = testDirectoryProvider.createFile("reported.gradle")
        File silent = testDirectoryProvider.createFile("silent.gradle")

        given:
        _ * gradle.rootBuild >> rootBuild
        startParameter.getAllInitScripts(_ as Consumer) >> [reported]
        startParameter.getAllInitScripts() >> [silent]

        when:
        handler.executeScripts(gradle)

        then:
        1 * processor.process({ TextResourceScriptSource source -> source.resource.file == (rootBuild ? reported : silent) }, gradle)
        0 * processor._

        where:
        build              | rootBuild
        "the root build"   | true
        "any other build"  | false
    }

    @Issue("https://github.com/gradle/gradle/issues/39634")
    def "shows the init scripts of the #build on a worker line"() {
        given:
        startParameter.allInitScripts >> [testDirectoryProvider.createFile("init.gradle")]
        gradleOwner = Stub(BuildState) {
            getOwnerToShow() >> ownerToShow
        }

        when:
        handler.executeScripts(gradle)

        then:
        executor.operations.get(0).displayName == displayName
        executor.operations.get(0).progressDisplayName == ProgressDisplayName.of(ownerToShow, "Running init scripts")

        where:
        build            | ownerToShow | displayName
        "root build"     | null        | "Run init scripts"
        "included build" | ":lib"      | "Run init scripts (:lib)"
    }
}
