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
package org.gradle.integtests

import org.gradle.integtests.fixtures.TargetVersions

@TargetVersions("9.9+")
class JavaForkOptionsPropertyUpgradesCrossVersionSpec extends AbstractPropertyUpgradesBinaryCompatibilityCrossVersionSpec {

    def "upgraded #taskType returns the JVM default charset as default character encoding to a Java plugin compiled with a previous Gradle version"() {
        given:
        prepareJavaPluginTest """
            project.getTasks().register("myTask", ${taskType}.class, it -> {
                String encoding = it.getDefaultCharacterEncoding();
                System.out.println("defaultCharacterEncoding=" + encoding);
                System.out.println("jvmDefaultCharset=" + java.nio.charset.Charset.defaultCharset().name());
            });
        """
        buildFile << """
            tasks.named("myTask").get()
        """

        when:
        def result = succeedsWithPluginCompiledWithPreviousVersion()

        then:
        def jvmDefaultCharset = (result.output =~ /jvmDefaultCharset=(.*)/)[0][1].trim()
        result.assertOutputContains("defaultCharacterEncoding=${jvmDefaultCharset}")

        where:
        taskType << ["JavaExec", "Test"]
    }
}
