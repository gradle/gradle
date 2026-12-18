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

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.plugins.antlr.AntlrTask
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.test.fixtures.ExpectDeprecation
import org.gradle.util.TestUtil
import spock.lang.Specification

class AntlrSpecFactoryTest extends Specification {

    private AntlrSpecFactory factory = new AntlrSpecFactory()
    private FileCollection sourceSetDirectories = Mock()

    def tracePropertiesAddedToArgumentList() {
        when:
        sourceSetDirectoriesAreEmptySet()
        AntlrTask task = Mock()

        _ * task.outputDirectory >> directory(destFile())
        _ * task.getArguments() >> arguments([])
        _ * task.getTrace() >> flag(true)
        _ * task.getTraceLexer() >> flag(true)
        _ * task.getTraceParser() >> flag(true)
        _ * task.getTraceTreeWalker() >> flag(true)
        _ * task.getPackageName() >> TestUtil.objectFactory().property(String)
        _ * task.getMaxHeapSize() >> TestUtil.objectFactory().property(String)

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

        _ * task.outputDirectory >> directory(destFile())
        _ * task.getArguments() >> arguments([])
        _ * task.getTrace() >> flag(true)
        _ * task.getTraceLexer() >> flag(true)
        _ * task.getTraceParser() >> flag(true)
        _ * task.getTraceTreeWalker() >> flag(true)
        _ * task.getPackageName() >> TestUtil.objectFactory().property(String)
        _ * task.getMaxHeapSize() >> TestUtil.objectFactory().property(String)

        def spec = factory.create(task, [] as Set, null)

        then:
        spec.inputDirectories.isEmpty()
    }

    def customTraceArgumentsOverrideProperties() {
        when:
        sourceSetDirectoriesAreEmptySet()
        AntlrTask task = Mock()
        _ * task.outputDirectory >> directory(destFile())
        _ * task.getArguments() >> arguments(["-trace", "-traceLexer", "-traceParser", "-traceTreeWalker"])
        _ * task.getTrace() >> flag(false)
        _ * task.getTraceLexer() >> flag(false)
        _ * task.getTraceParser() >> flag(false)
        _ * task.getTraceTreeWalker() >> flag(false)
        _ * task.getPackageName() >> TestUtil.objectFactory().property(String)
        _ * task.getMaxHeapSize() >> TestUtil.objectFactory().property(String)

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
        _ * task.outputDirectory >> directory(destFile())
        _ * task.getArguments() >> arguments(["-trace", "-traceLexer", "-traceParser", "-traceTreeWalker"])
        _ * task.getTrace() >> flag(true)
        _ * task.getTraceLexer() >> flag(true)
        _ * task.getTraceParser() >> flag(true)
        _ * task.getTraceTreeWalker() >> flag(true)
        _ * task.getPackageName() >> TestUtil.objectFactory().property(String)
        _ * task.getMaxHeapSize() >> TestUtil.objectFactory().property(String)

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
        def outputDirectory = directory(new File("/path/to/output"))
        _ * task.outputDirectory >> outputDirectory
        _ * task.getArguments() >> arguments([])
        _ * task.getTrace() >> flag(false)
        _ * task.getTraceLexer() >> flag(false)
        _ * task.getTraceParser() >> flag(false)
        _ * task.getTraceTreeWalker() >> flag(false)
        _ * task.getPackageName() >> TestUtil.objectFactory().property(String).value("com.example")
        _ * task.getMaxHeapSize() >> TestUtil.objectFactory().property(String)

        def spec = factory.create(task, [] as Set, sourceSetDirectories)

        then:
        spec.arguments.contains("-package")
        spec.arguments.contains("com.example")
        spec.outputDirectory == new File(outputDirectory.get().asFile, "com/example")
    }

    @ExpectDeprecation("Setting the \'-package\' argument directly on AntlrTask has been deprecated.")
    def "cannot add package argument when packageName is set"() {
        when:
        AntlrTask task = Mock()
        _ * task.outputDirectory >> directory(new File("/path/to/output"))
        _ * task.getArguments() >> arguments(["-package", "foo.bar"])
        _ * task.getTrace() >> flag(false)
        _ * task.getTraceLexer() >> flag(false)
        _ * task.getTraceParser() >> flag(false)
        _ * task.getTraceTreeWalker() >> flag(false)
        _ * task.getPackageName() >> TestUtil.objectFactory().property(String).value("com.example")
        _ * task.getMaxHeapSize() >> TestUtil.objectFactory().property(String)

        def spec = factory.create(task, [] as Set, sourceSetDirectories)

        then:
        def e = thrown(IllegalStateException)
        e.message == "The package has been set both in the arguments (i.e. '-package') and via the 'packageName' property.  Please set the package only using the 'packageName' property."
    }


    private void sourceSetDirectoriesAreEmptySet() {
        1 * sourceSetDirectories.getFiles() >> []
    }

    def destFile() {
        new File("/output")
    }

    private static DirectoryProperty directory(File dir) {
        TestUtil.objectFactory().directoryProperty().fileValue(dir)
    }

    private static ListProperty<String> arguments(List<String> values) {
        TestUtil.objectFactory().listProperty(String).value(values)
    }

    private static Property<Boolean> flag(boolean value) {
        TestUtil.objectFactory().property(Boolean).value(value)
    }
}
