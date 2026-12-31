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

package org.gradle.groovy.scripts.internal

import org.codehaus.groovy.ast.ClassHelper
import org.codehaus.groovy.ast.ClassNode
import org.codehaus.groovy.ast.InnerClassNode
import org.gradle.api.internal.file.TestFiles
import org.gradle.api.internal.project.ProjectScript
import org.gradle.api.problems.Problems
import org.gradle.configuration.ImportsReader
import org.gradle.groovy.scripts.TextResourceScriptSource
import org.gradle.internal.file.Deleter
import org.gradle.internal.resource.StringTextResource
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.util.TestUtil
import org.junit.Rule
import spock.lang.Specification

class SubsetScriptTransformerSpec extends Specification {

    @Rule
    public TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def importsReader = Mock(ImportsReader) {
        getImportPackages() >> ([] as String[])
        getSimpleNameToFullClassNamesMapping() >> [:]
    }

    final DefaultScriptCompilationHandler scriptCompilationHandler = new DefaultScriptCompilationHandler(
        importsReader
    ) {
        @Override
        protected Deleter getDeleter() {
            return TestFiles.deleter()
        }

        @Override
        protected Problems getProblemsService() {
            return TestUtil.problemsService()
        }
    }

    def "strips inner and anonymous classes from script class during subset compilation"() {
        given:
        def script = """
            keepMe()
            class Helper {
                static class Nested {}
            }
            def anon = new Object() {
                String label() { 'anon' }
            }
        """
        def source = new TextResourceScriptSource(new StringTextResource("test script", script))
        def scriptCacheDir = tmpDir.createDir("cache")
        def metadataCacheDir = tmpDir.createDir("metadata")
        def transformer = new SubsetScriptTransformer({ sourceUnit, statement ->
            statement.text.contains("keepMe") ? statement : null
        } as StatementTransformer)
        def operation = new DefaultCompileOperation("id", "stage", transformer)

        when:
        scriptCompilationHandler.compileToDir(source, getClass().classLoader, scriptCacheDir, metadataCacheDir, operation, ProjectScript)

        then:
        def generatedClasses = scriptCacheDir.listFiles()?.collect { it.name } ?: []
        generatedClasses.any { it.endsWith(".class") && !it.contains('$') }
        !generatedClasses.any { it.contains('$') }
    }

    def "falls back to clearing innerClasses reflectively when iterator is unmodifiable"() {
        given:
        def outer = new ClassNode("TestScript", 0, ClassHelper.OBJECT_TYPE) {
            @Override
            Iterator<InnerClassNode> getInnerClasses() {
                def innerList = []
                def delegate = super.getInnerClasses()
                while (delegate.hasNext()) {
                    innerList << delegate.next()
                }
                return Collections.unmodifiableList(innerList).iterator()
            }
        }
        new InnerClassNode(outer, "TestScript\$Nested", 0, ClassHelper.OBJECT_TYPE)

        expect:
        outer.getInnerClasses().hasNext()

        when:
        SubsetScriptTransformer.clearInnerClasses(outer)

        then:
        !outer.getInnerClasses().hasNext()
    }
}
