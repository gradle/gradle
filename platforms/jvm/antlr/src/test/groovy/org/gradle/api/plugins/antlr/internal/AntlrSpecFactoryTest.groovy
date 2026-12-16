/*
 * Copyright 2015 the original author or authors.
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

package org.gradle.api.plugins.antlr.internal

import org.gradle.api.InvalidUserDataException
import org.gradle.api.file.FileCollection
import org.gradle.api.plugins.antlr.AntlrTask
import org.gradle.util.TestUtil
import spock.lang.Specification

class AntlrSpecFactoryTest extends Specification {

    private AntlrSpecFactory factory = new AntlrSpecFactory()
    private FileCollection sourceSetDirectories = Mock()

    def tracePropertiesAddedToArgumentList() {
        when:
        sourceSetDirectoriesAreEmptySet()
        AntlrTask task = Mock()

        _ * task.outputDirectory >> destFile()
        _ * task.getArguments() >> []
        _ * task.isTrace() >> true
        _ * task.isTraceLexer() >> true
        _ * task.isTraceParser() >> true
        _ * task.isTraceTreeWalker() >> true
        _ * task.getPackageName() >> TestUtil.objectFactory().property(String)

        def spec = factory.create(task, [] as Set, sourceSetDirectories)

        then:
        spec.arguments.contains("-trace")
        spec.arguments.contains("-traceLexer")
        spec.arguments.contains("-traceParser")
        spec.arguments.contains("-traceTreeWalker")
    }

    def sourceSetDirectoriesNull() {
        when:
        AntlrTask task = Mock()

        _ * task.outputDirectory >> destFile()
        _ * task.getArguments() >> []
        _ * task.isTrace() >> true
        _ * task.isTraceLexer() >> true
        _ * task.isTraceParser() >> true
        _ * task.isTraceTreeWalker() >> true
        _ * task.getPackageName() >> TestUtil.objectFactory().property(String)

        def spec = factory.create(task, [] as Set, null)

        then:
        spec.inputDirectories.isEmpty()
    }

    def customTraceArgumentsOverrideProperties() {
        when:
        sourceSetDirectoriesAreEmptySet()
        AntlrTask task = Mock()
        _ * task.outputDirectory >> destFile()
        _ * task.getArguments() >> ["-trace", "-traceLexer", "-traceParser", "-traceTreeWalker"]
        _ * task.getPackageName() >> TestUtil.objectFactory().property(String)

        def spec = factory.create(task, [] as Set, sourceSetDirectories)

        then:
        spec.arguments.contains("-trace")
        spec.arguments.contains("-traceLexer")
        spec.arguments.contains("-traceParser")
        spec.arguments.contains("-traceTreeWalker")
    }

    def traceArgumentsDoNotDuplicateTrueTraceProperties() {
        when:
        sourceSetDirectoriesAreEmptySet()
        AntlrTask task = Mock()
        _ * task.outputDirectory >> destFile()
        _ * task.getArguments() >> ["-trace", "-traceLexer", "-traceParser", "-traceTreeWalker"]
        _ * task.isTrace() >> true
        _ * task.isTraceLexer() >> true
        _ * task.isTraceParser() >> true
        _ * task.isTraceTreeWalker() >> true
        _ * task.getPackageName() >> TestUtil.objectFactory().property(String)

        def spec = factory.create(task, [] as Set, sourceSetDirectories)

        then:
        spec.arguments.count { it == "-trace" } == 1
        spec.arguments.count { it == "-traceLexer" } == 1
        spec.arguments.count { it == "-traceParser" } == 1
        spec.arguments.count { it == "-traceTreeWalker" } == 1
    }

    def "package argument added when packageName is set"() {
        when:
        sourceSetDirectoriesAreEmptySet()
        AntlrTask task = Mock()
        _ * task.outputDirectory >> new File("/path/to/output")
        _ * task.getArguments() >> []
        _ * task.getPackageName() >> TestUtil.objectFactory().property(String).value("com.example")

        def spec = factory.create(task, [] as Set, sourceSetDirectories)

        then:
        spec.arguments.contains("-package")
        spec.arguments.contains("com.example")
        spec.outputDirectory == new File("/path/to/output/com/example")
    }

    def "cannot set package argument directly"() {
        when:
        AntlrTask task = Mock()
        _ * task.outputDirectory >> new File("/path/to/output")
        _ * task.getArguments() >> ["-package", "foo.bar"]
        _ * task.getPackageName() >> TestUtil.objectFactory().property(String).value(packageName)

        factory.create(task, [] as Set, sourceSetDirectories)

        then:
        def e = thrown(InvalidUserDataException)
        e.message == "Setting the '-package' argument directly on AntlrTask is not supported."
        e.resolutions.size() == 2
        e.resolutions[0] == "Use the 'packageName' property of the AntlrTask to specify the package name instead."
        e.resolutions[1].contains("/dsl/org.gradle.api.plugins.antlr.AntlrTask.html#org.gradle.api.plugins.antlr.AntlrTask:packageName")

        where:
        packageName << [null, "com.example"]
    }

    private void sourceSetDirectoriesAreEmptySet() {
        1 * sourceSetDirectories.getFiles() >> []
    }

    def destFile() {
        new File("/output")
    }
}
