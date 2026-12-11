/*
 * Copyright 2020 the original author or authors.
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

package org.gradle.api.tasks.compile

import org.gradle.test.fixtures.AbstractProjectBuilderSpec

class GroovyCompileTest extends AbstractProjectBuilderSpec {

    def "incremental compilation is disabled and incrementalAfterFailure is enabled by default"() {
        def groovyCompile = project.tasks.create("compileGroovy", GroovyCompile)

        expect:
        !groovyCompile.options.incremental
        groovyCompile.options.incrementalAfterFailure.get() == true
    }

    def "allows incremental compilation when annotation processors are configured"() {
        def groovyCompile = project.tasks.create("compileGroovy", GroovyCompile)
        def srcDir = temporaryFolder.createDir("src/main/groovy")
        def processorJar = temporaryFolder.createFile("processor.jar")
        groovyCompile.source(srcDir)
        groovyCompile.destinationDirectory.set(temporaryFolder.createDir("build/classes"))
        groovyCompile.classpath = project.files()
        groovyCompile.groovyClasspath = project.files()
        groovyCompile.options.incremental = true
        groovyCompile.options.annotationProcessorPath = project.files(processorJar)

        when:
        def spec = groovyCompile.createSpec()

        then:
        spec.incrementalCompilationEnabled()
        spec.annotationProcessingConfigured()
        spec.annotationProcessorPath == [processorJar]
    }
}
