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

package org.gradle.launcher.cli.converter

import org.gradle.cli.CommandLineParser
import org.gradle.initialization.layout.BuildLayout
import org.gradle.initialization.layout.BuildLayoutFactory
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.junit.Rule
import spock.lang.Specification

class AgentOutputLocationTest extends Specification {
    @Rule
    TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())
    def userHome = tmpDir.file("user-home")
    def rootDir = tmpDir.file("root")

    def "uses the default project cache directory of the build"() {
        given:
        rootDir.file("settings.gradle").createFile()

        when:
        def files = resolve("--project-dir", rootDir.absolutePath)

        then:
        isOutputFileIn(files, rootDir.file(".gradle"))
        files.basePath == rootDir
        files.relativize(files.logFile) ==~ /\.gradle\/agent\/builds\/[a-z2-7]{26}\/build-output\.log/
        files.relativize(files.summaryFile) ==~ /\.gradle\/agent\/builds\/[a-z2-7]{26}\/build-summary\.json/
    }

    def "uses the root directory when run from a subproject"() {
        given:
        rootDir.file("settings.gradle").createFile()
        def subDir = rootDir.createDir("sub")

        when:
        def files = resolve("--project-dir", subDir.absolutePath)

        then:
        isOutputFileIn(files, rootDir.file(".gradle"))
        files.basePath == rootDir
    }

    def "uses the project cache directory given on the command line"() {
        given:
        rootDir.file("settings.gradle").createFile()
        def cacheDir = tmpDir.file("custom-cache")

        when:
        def files = resolve("--project-dir", rootDir.absolutePath, "--project-cache-dir", cacheDir.absolutePath)

        then:
        isOutputFileIn(files, cacheDir)
        files.basePath == rootDir
        files.relativize(files.logFile) == files.logFile.absolutePath
    }

    def "uses the project cache directory given as a property"() {
        given:
        rootDir.file("settings.gradle").createFile()
        def cacheDir = tmpDir.file("custom-cache")

        expect:
        isOutputFileIn(resolve("--project-dir", rootDir.absolutePath, "-Dorg.gradle.projectcachedir=${cacheDir.absolutePath}"), cacheDir)
    }

    def "does not use the root directory when there is no build definition"() {
        given:
        def emptyDir = tmpDir.createDir("empty")
        def buildLayoutFactory = Stub(BuildLayoutFactory) {
            getLayoutFor(_) >> Stub(BuildLayout) {
                getRootDirectory() >> emptyDir
                isBuildDefinitionMissing() >> true
            }
        }

        when:
        def files = resolve(buildLayoutFactory, "--project-dir", emptyDir.absolutePath)

        then:
        def projectCacheDir = files.logFile.parentFile.parentFile.parentFile.parentFile
        projectCacheDir.parentFile == userHome.file("undefined-build")
        isOutputFileIn(files, projectCacheDir)
        files.basePath == emptyDir
    }

    def "uses a different directory for each invocation"() {
        given:
        rootDir.file("settings.gradle").createFile()

        when:
        def first = resolve("--project-dir", rootDir.absolutePath)
        def second = resolve("--project-dir", rootDir.absolutePath)

        then:
        first.logFile.parentFile != second.logFile.parentFile
        first.logFile.parentFile.parentFile == second.logFile.parentFile.parentFile
    }

    private static boolean isOutputFileIn(AgentOutputFiles files, File projectCacheDir) {
        def invocationDir = files.logFile.parentFile
        assert files.logFile.name == "build-output.log"
        assert files.summaryFile == new File(invocationDir, "build-summary.json")
        assert invocationDir.name ==~ /[a-z2-7]{26}/
        assert invocationDir.parentFile == new File(projectCacheDir, "agent/builds")
        true
    }

    private AgentOutputFiles resolve(String... args) {
        resolve(new BuildLayoutFactory(), args)
    }

    private AgentOutputFiles resolve(BuildLayoutFactory buildLayoutFactory, String... args) {
        def location = new AgentOutputLocation(buildLayoutFactory)
        def initialPropertiesConverter = new InitialPropertiesConverter()
        def buildLayoutConverter = new BuildLayoutConverter()
        def propertiesConverter = new LayoutToPropertiesConverter(new BuildLayoutFactory())

        def parser = new CommandLineParser()
        initialPropertiesConverter.configure(parser)
        buildLayoutConverter.configure(parser)
        location.configure(parser)

        def commandLine = parser.parse(args)
        def initialProperties = initialPropertiesConverter.convert(commandLine)
        def buildLayout = buildLayoutConverter.convert(initialProperties, commandLine, null) {
            it.gradleUserHomeDir = userHome // don't use the default
        }
        def properties = propertiesConverter.convert(initialProperties, buildLayout)

        return location.resolve(commandLine, properties.properties, buildLayout)
    }
}
