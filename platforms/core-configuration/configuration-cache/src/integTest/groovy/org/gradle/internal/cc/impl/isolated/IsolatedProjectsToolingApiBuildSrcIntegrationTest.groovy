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

package org.gradle.internal.cc.impl.isolated

import org.gradle.tooling.model.kotlin.dsl.KotlinDslModelsParameters
import spock.lang.Issue

class IsolatedProjectsToolingApiBuildSrcIntegrationTest extends AbstractIsolatedProjectsToolingApiIntegrationTest {

    def setup() {
        settingsFile << """
            rootProject.name = 'root'
        """
        buildFile << """
            println("root build uses " + new Thing().name)
        """
        file("buildSrc/src/main/java/Thing.java") << """
            public class Thing {
                public String getName() { return "buildSrc class"; }
            }
        """
    }

    @Issue("https://github.com/gradle/gradle/issues/39908")
    def "can query model of buildSrc project before model of root project #description"() {
        given:
        file("buildSrc/build.gradle") << buildSrcBuildScript
        if (isolatedProjects) {
            withIsolatedProjects()
        }

        when:
        def models = runBuildAction(new FetchGradleProjectsInOrder([":buildSrc", ":"]))

        then:
        models.keySet() as List == [":buildSrc", ":"]
        // added by the buildSrc configuration actions, so they ran before the model was built
        models[":buildSrc"].contains("compileGroovy")
        outputContains("root build uses buildSrc class")

        where:
        description                                                      | isolatedProjects | buildSrcBuildScript
        "when buildSrc applies java plugin"                              | false            | "plugins { id('java') }"
        "when buildSrc relies on default plugins"                        | false            | ""
        "when buildSrc applies java plugin with isolated projects"       | true             | "plugins { id('java') }"
        "when buildSrc relies on default plugins with isolated projects" | true             | ""
    }

    @Issue("https://github.com/gradle/gradle/issues/39908")
    def "can query model of buildSrc project before model of root project in Kotlin DSL classpath mode"() {
        given:
        file("buildSrc/build.gradle") << "plugins { id('java') }"
        executer.withArgument("-D${KotlinDslModelsParameters.PROVIDER_MODE_SYSTEM_PROPERTY_NAME}=${KotlinDslModelsParameters.CLASSPATH_MODE_SYSTEM_PROPERTY_VALUE}")

        when:
        def models = runBuildAction(new FetchGradleProjectsInOrder([":buildSrc", ":"]))

        then:
        models.keySet() as List == [":buildSrc", ":"]
        outputContains("root build uses buildSrc class")
        file("buildSrc/build/source-roots/buildSrc/source-roots.txt").assertIsFile()
    }

    @Issue("https://github.com/gradle/gradle/issues/39908")
    def "can query model of buildSrc project after model of root project #description"() {
        given:
        if (isolatedProjects) {
            withIsolatedProjects()
        }

        when:
        def models = runBuildAction(new FetchGradleProjectsInOrder([":", ":buildSrc"]))

        then:
        models.keySet() as List == [":", ":buildSrc"]
        models[":buildSrc"].contains("compileGroovy")
        outputContains("root build uses buildSrc class")

        where:
        description              | isolatedProjects
        ""                       | false
        "with isolated projects" | true
    }
}
