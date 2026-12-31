/*
 * Copyright 2026 Gradle and contributors.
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

package org.gradle.api.internal.tasks.compile.incremental.classpath

import org.gradle.api.internal.cache.StringInterner
import org.gradle.api.internal.file.TestFiles
import org.gradle.api.internal.tasks.compile.incremental.analyzer.DefaultClassDependenciesAnalyzer
import org.gradle.api.internal.tasks.compile.incremental.deps.ClassSetAnalysisData
import org.gradle.cache.Cache
import org.gradle.internal.hash.HashCode
import org.gradle.internal.hash.TestHashCodes
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import spock.lang.Specification
import spock.lang.TempDir

import java.util.function.Function

class DefaultClassSetAnalyzerTest extends Specification {

    @TempDir
    File temporaryFolder

    Map<HashCode, HashCode> abiHashes = [:]
    Cache<HashCode, HashCode> abiHashCache = new Cache<HashCode, HashCode>() {
        @Override
        HashCode get(HashCode key, Function<? super HashCode, ? extends HashCode> factory) {
            abiHashes.computeIfAbsent(key, factory)
        }

        @Override
        HashCode getIfPresent(HashCode key) {
            abiHashes.get(key)
        }

        @Override
        void put(HashCode key, HashCode value) {
            abiHashes.put(key, value)
        }
    }

    def analyzer = new DefaultClassSetAnalyzer(
        TestFiles.fileHasher(),
        TestFiles.streamHasher(),
        new DefaultClassDependenciesAnalyzer(new StringInterner()),
        TestFiles.fileOperations(temporaryFolder),
        abiHashCache
    )

    def "a classpath class whose method body changed is not changed"() {
        given:
        def before = classDir('before', 'Foo', 1)
        def after = classDir('after', 'Foo', 2)

        expect:
        changedClasses(analyzer.analyzeClasspathEntry(after), analyzer.analyzeClasspathEntry(before)).empty
    }

    def "an output class whose method body changed is changed"() {
        given:
        def before = classDir('before', 'Foo', 1)
        def after = classDir('after', 'Foo', 2)

        expect:
        changedClasses(analyzer.analyzeOutputFolder(after), analyzer.analyzeOutputFolder(before)) == ['Foo'] as Set
    }

    def "a classpath class whose ABI changed is changed"() {
        given:
        def before = classDir('before', 'Foo', 1)
        def after = classDir('after', 'Foo', 1, 'added')

        expect:
        changedClasses(analyzer.analyzeClasspathEntry(after), analyzer.analyzeClasspathEntry(before)) == ['Foo'] as Set
    }

    def "a classpath class that has no ABI is compared by its class file"() {
        given:
        // the name of a local class, from which no ABI is extracted
        def before = classDir('before', 'Foo$1Local', 1)
        def after = classDir('after', 'Foo$1Local', 2)

        expect:
        changedClasses(analyzer.analyzeClasspathEntry(after), analyzer.analyzeClasspathEntry(before)) == ['Foo$1Local'] as Set
    }

    def "caches the ABI hash of a classpath class by the hash of its class file"() {
        given:
        def before = classDir('before', 'Foo', 1)
        def after = classDir('after', 'Foo', 2)
        def classFileHashBefore = TestFiles.fileHasher().hash(new File(before, 'Foo.class'))
        def classFileHashAfter = TestFiles.fileHasher().hash(new File(after, 'Foo.class'))

        when:
        analyzer.analyzeClasspathEntry(before)

        then:
        abiHashes.keySet() == [classFileHashBefore] as Set
        abiHashes[classFileHashBefore] != classFileHashBefore

        when:
        // the cached hash is used: this class file would have the ABI hash of the other one
        abiHashes[classFileHashAfter] = TestHashCodes.hashCodeFrom(1234)

        then:
        changedClasses(analyzer.analyzeClasspathEntry(after), analyzer.analyzeClasspathEntry(before)) == ['Foo'] as Set
    }

    def "does not record an ABI hash for the classes of an output folder"() {
        when:
        analyzer.analyzeOutputFolder(classDir('output', 'Foo', 1))

        then:
        abiHashes.isEmpty()
    }

    private static Set<String> changedClasses(ClassSetAnalysisData current, ClassSetAnalysisData previous) {
        current.getChangedClassesSince(previous).allDependentClasses
    }

    /**
     * A directory with a public class that has a public method returning the given constant, and the given further public methods.
     */
    private File classDir(String dirName, String className, int returnedValue, String... furtherMethods) {
        def writer = new ClassWriter(ClassWriter.COMPUTE_MAXS)
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, className, null, 'java/lang/Object', null)
        (['value'] + furtherMethods.toList()).each { String methodName ->
            def method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, methodName, '()I', null, null)
            method.visitCode()
            method.visitLdcInsn(returnedValue)
            method.visitInsn(Opcodes.IRETURN)
            method.visitMaxs(0, 0)
            method.visitEnd()
        }
        writer.visitEnd()
        def dir = new File(temporaryFolder, dirName)
        dir.mkdirs()
        new File(dir, "${className}.class").bytes = writer.toByteArray()
        return dir
    }
}
