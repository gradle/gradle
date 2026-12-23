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

package org.gradle.api.internal.tasks.testing.report.generic

import org.gradle.api.internal.tasks.testing.DecoratingTestDescriptor
import org.gradle.api.internal.tasks.testing.DefaultTestDescriptor
import org.gradle.api.internal.tasks.testing.DefaultTestSuiteDescriptor
import org.gradle.api.internal.tasks.testing.TestCompleteEvent
import org.gradle.api.internal.tasks.testing.TestStartEvent
import org.gradle.api.internal.tasks.testing.results.DefaultTestResult
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResult
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResultStore
import org.gradle.api.internal.tasks.testing.source.DefaultFilePosition
import org.gradle.api.internal.tasks.testing.source.DefaultFileSource
import org.gradle.api.internal.tasks.testing.source.DefaultMethodSource
import org.gradle.api.tasks.testing.TestResult
import org.gradle.api.tasks.testing.source.FileSource
import org.gradle.api.tasks.testing.source.MethodSource
import org.gradle.api.tasks.testing.source.NoSource
import org.gradle.api.tasks.testing.source.TestSource
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Path

class DefaultTestReportEntryContextTest extends Specification {
    @TempDir
    Path tempDir

    def "descriptor has the stored source, with file paths relative to the base directory of the reading store"() {
        given:
        def storedBase = tempDir.resolve("stored").toAbsolutePath()
        def relocatedBase = tempDir.resolve("relocated").toAbsolutePath()
        def storeDir = tempDir.resolve("store")
        writeStore(store(storeDir, storedBase), [
            fileTest  : new DefaultFileSource(storedBase.resolve("src/MyTest.feature").toFile(), new DefaultFilePosition(7, 2)),
            methodTest: new DefaultMethodSource("com.example.MyTest", "methodTest"),
        ])
        def model = TestTreeModel.loadModelFromStores([store(storeDir, relocatedBase)])

        when:
        def fileSource = sourceOf(model, "fileTest")
        def methodSource = sourceOf(model, "methodTest")
        def rootSource = context(model).testDescriptor.source

        then:
        fileSource instanceof FileSource
        (fileSource as FileSource).file == relocatedBase.resolve("src/MyTest.feature").toFile()
        (fileSource as FileSource).position.line == 7
        (fileSource as FileSource).position.column == 2

        methodSource instanceof MethodSource
        (methodSource as MethodSource).className == "com.example.MyTest"
        (methodSource as MethodSource).methodName == "methodTest"

        rootSource instanceof NoSource
    }

    private static SerializableTestResultStore store(Path storeDir, Path sourceBaseDir) {
        return new SerializableTestResultStore(storeDir, new SerializableTestResult.Codec(sourceBaseDir))
    }

    private static void writeStore(SerializableTestResultStore store, Map<String, TestSource> sourcesByTestName) {
        def writer = store.openWriter(0)
        try {
            def root = new DefaultTestSuiteDescriptor(1, "root")
            writer.started(root, new TestStartEvent(100))
            long id = 2
            sourcesByTestName.each { name, source ->
                def test = new DecoratingTestDescriptor(new DefaultTestDescriptor(id++, "com.example.MyTest", name, source), root)
                writer.started(test, new TestStartEvent(100))
                writer.completed(test, successResult(), new TestCompleteEvent(200))
            }
            writer.completed(root, successResult(), new TestCompleteEvent(200))
        } finally {
            writer.close()
        }
    }

    private static TestSource sourceOf(TestTreeModel root, String testName) {
        def test = root.children.find { it.path.name == testName }
        assert test != null: "No test named $testName in ${root.children*.path}"
        return context(test).testDescriptor.source
    }

    private static DefaultTestReportEntryContext context(TestTreeModel model) {
        def info = model.perRootInfo[0][0]
        return DefaultTestReportEntryContext.create(info, TestResult.ResultType.SUCCESS)
    }

    private static TestResult successResult() {
        return new DefaultTestResult(TestResult.ResultType.SUCCESS, 100, 200, 1, 1, 0, [], null)
    }
}
