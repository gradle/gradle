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

package org.gradle.groovy.compile

import org.codehaus.groovy.control.CompilerConfiguration
import org.gradle.api.internal.tasks.compile.incremental.processing.IncrementalAnnotationProcessorType
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.CompilationOutputsFixture
import org.gradle.language.fixtures.AnnotationProcessorFixture
import org.gradle.language.fixtures.HelperProcessorFixture
import org.gradle.language.fixtures.NonIncrementalProcessorFixture
import org.gradle.language.fixtures.ServiceRegistryProcessorFixture
import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.OsTestPreconditions
import org.gradle.test.preconditions.TestExecutionPreconditions

import java.nio.file.Files

class IncrementalGroovyAnnotationProcessingIntegrationTest extends AbstractIntegrationSpec {

    CompilationOutputsFixture outputs
    TestFile annotationProjectDir
    TestFile libraryProjectDir
    TestFile processorProjectDir

    def setup() {
        outputs = new CompilationOutputsFixture(file("build/classes/groovy/main"))

        annotationProjectDir = testDirectory.file("annotation").createDir()
        libraryProjectDir = testDirectory.file("library").createDir()
        processorProjectDir = testDirectory.file("processor").createDir()

        settingsFile << """
            include "annotation", "library", "processor"
        """

        annotationProjectDir.file("build.gradle") << """
            plugins { id 'java' }
        """
        libraryProjectDir.file("build.gradle") << """
            plugins { id 'java' }
        """
        processorProjectDir.file("build.gradle") << """
            plugins { id 'java' }
            dependencies {
                implementation project(":annotation")
                implementation project(":library")
            }
        """

        buildFile << """
            plugins { id 'groovy' }
            dependencies {
                implementation localGroovy()
                compileOnly project(":annotation")
                annotationProcessor project(":processor")
            }
            tasks.withType(GroovyCompile).configureEach {
                options.incremental = true
            }
        """
    }

    private void withProcessor(AnnotationProcessorFixture processor) {
        processor.writeSupportLibraryTo(libraryProjectDir)
        processor.writeApiTo(annotationProjectDir)
        processor.writeAnnotationProcessorTo(processorProjectDir)
    }

    private void enableGroovyAnnotationProcessing() {
        buildFile << """
            compileGroovy.groovyOptions.javaAnnotationProcessing = true
        """
    }

    private TestFile groovySource(String name, String content) {
        def f = file("src/main/groovy/${name}.groovy")
        f.text = content
        f
    }

    private TestFile jointJavaSource(String name, String content) {
        def f = file("src/main/groovy/${name}.java")
        f.text = content
        f
    }

    private TestFile generatedSource(String path) {
        file("build/generated/sources/annotationProcessor/groovy/main/${path}")
    }

    private TestFile groovyClass(String path) {
        file("build/classes/groovy/main/${path}")
    }

    private Object evaluateCompiled(String script) {
        def config = new CompilerConfiguration()
        config.classpath.add(file("build/classes/groovy/main").absolutePath)
        new GroovyShell(config).evaluate(script)
    }

    // --- Tier 1: Pure Groovy (javaAnnotationProcessing == false, no joint .java files) ---

    def "pure Groovy stays incremental when a non-incremental Java annotation processor is configured"() {
        given:
        withProcessor(new NonIncrementalProcessorFixture())
        def a = groovySource("A", "class A { int value() { 1 } }")
        groovySource("B", "class B { int value() { 2 } }")
        file("src/main/java/JavaOnly.java").text = "@Thing public class JavaOnly {}"

        outputs.snapshot { succeeds "compileGroovy" }

        when:
        a.text = "class A { int value() { 10 } }"

        then:
        succeeds "compileGroovy"
        outputs.recompiledClasses("A")
        !generatedSource("AThing.java").exists()
    }

    def "adding a joint Java file with a non-incremental processor triggers processing and falls back to full rebuild"() {
        given:
        withProcessor(new NonIncrementalProcessorFixture())
        def a = groovySource("A", "class A {}")
        groovySource("B", "class B {}")

        outputs.snapshot { succeeds "compileGroovy" }

        when: "a joint Java file is added"
        jointJavaSource("J", "@Thing public class J {}")
        outputs.snapshot { succeeds "compileGroovy" }

        then:
        generatedSource("JThing.java").exists()
        groovyClass("JThing.class").exists()

        when: "a Groovy file is modified afterwards"
        a.text = "class A { int x }"
        succeeds "compileGroovy", "--info"

        then:
        outputContains("Full recompilation is required because ThingProcessor is not incremental.")
        outputs.recompiledClasses("A", "B", "J", "JThing")
    }

    def "explicit -proc:none skips annotation processing and compiles Groovy incrementally"() {
        given:
        withProcessor(new NonIncrementalProcessorFixture())
        enableGroovyAnnotationProcessing()
        buildFile << """
            compileGroovy.options.compilerArgs << '-proc:none'
        """
        def a = groovySource("A", "@Thing class A {}")
        groovySource("B", "@Thing class B {}")

        outputs.snapshot { succeeds "compileGroovy" }

        when:
        a.text = "@Thing class A { int x }"

        then:
        succeeds "compileGroovy"
        outputs.recompiledClasses("A")
        !generatedSource("AThing.java").exists()
        !generatedSource("BThing.java").exists()
    }

    // --- Tier 1: Joint Groovy + Java (javaAnnotationProcessing == false) ---

    def "joint Groovy and Java compilation is incremental with isolating annotation processor"() {
        given:
        def processor = new HelperProcessorFixture().withDeclaredType(IncrementalAnnotationProcessorType.ISOLATING)
        withProcessor(processor)
        def g = groovySource("G", "class G { int v() { 1 } }")
        def j1 = jointJavaSource("J1", "@Helper public class J1 {}")
        jointJavaSource("J2", "@Helper public class J2 {}")

        outputs.snapshot { succeeds "compileGroovy" }

        expect:
        generatedSource("J1Helper.java").exists()
        generatedSource("J2Helper.java").exists()

        when: "unrelated Groovy file changes"
        g.text = "class G { int v() { 2 } }"
        succeeds "compileGroovy"

        then:
        outputs.recompiledClasses("G")

        when: "annotated Java file changes"
        outputs.snapshot()
        j1.text = "@Helper public class J1 { int x; }"
        succeeds "compileGroovy"

        then:
        outputs.recompiledClasses("J1", "J1Helper")

        when: "annotated Java file is deleted"
        outputs.snapshot()
        assert j1.delete()
        succeeds "compileGroovy"

        then:
        outputs.noneRecompiled()
        outputs.deletedClasses("J1", "J1Helper")
        !generatedSource("J1Helper.java").exists()
        groovyClass("J2Helper.class").exists()
    }

    def "joint Groovy and Java compilation is incremental with aggregating processor when Groovy consumes generated class"() {
        given:
        withProcessor(new ServiceRegistryProcessorFixture())
        def g = groovySource("G", "class G { int v() { 1 } }")
        groovySource("UsesAgg", "class UsesAgg { ServiceRegistry reg() { new ServiceRegistry() } }")
        def aggA = jointJavaSource("AggA", "@Service public class AggA {}")
        def aggB = jointJavaSource("AggB", "@Service public class AggB {}")

        outputs.snapshot { succeeds "compileGroovy" }

        expect:
        groovyClass("ServiceRegistryResource.txt").readLines() as Set == ["AggA", "AggB"] as Set

        when: "unrelated Groovy file changes while UsesAgg references ServiceRegistry"
        g.text = "class G { int v() { 2 } }"
        succeeds "compileGroovy"

        then:
        // javac runs inside JavaAwareCompilationUnit before Groovy compiles UsesAgg
        outputs.recompiledClasses("G", "UsesAgg", "ServiceRegistry", "ServiceRegistryResource")
        groovyClass("ServiceRegistryResource.txt").readLines() as Set == ["AggA", "AggB"] as Set

        when: "one annotated Java file is deleted"
        outputs.snapshot()
        assert aggA.delete()
        succeeds "compileGroovy"

        then:
        outputs.recompiledClasses("UsesAgg", "ServiceRegistry", "ServiceRegistryResource")
        outputs.deletedClasses("AggA")
        groovyClass("ServiceRegistryResource.txt").readLines() as Set == ["AggB"] as Set

        when: "last annotated Java file is deleted"
        outputs.snapshot()
        assert aggB.delete()
        groovySource("UsesAgg", "class UsesAgg {}")
        succeeds "compileGroovy"

        then:
        outputs.recompiledClasses("UsesAgg")
        outputs.deletedClasses("AggB", "ServiceRegistry", "ServiceRegistryResource")
        !generatedSource("ServiceRegistry.java").exists()
    }

    def "joint Groovy and Java compilation falls back to full rebuild with non-incremental processor"() {
        given:
        withProcessor(new NonIncrementalProcessorFixture())
        def g = groovySource("G", "class G {}")
        jointJavaSource("J", "@Thing public class J {}")

        outputs.snapshot { succeeds "compileGroovy" }

        when:
        g.text = "class G { int x }"
        succeeds "compileGroovy", "--info"

        then:
        outputContains("Full recompilation is required because ThingProcessor is not incremental.")
        outputs.recompiledClasses("G", "J", "JThing")
    }

    // --- Tier 2: Groovy Stubs (javaAnnotationProcessing == true) ---

    def "Groovy stub compilation is incremental with isolating annotation processor"() {
        given:
        def processor = new HelperProcessorFixture()
        processor.writeResources = true
        withProcessor(processor)
        enableGroovyAnnotationProcessing()

        def a = groovySource("A", """
            @Helper
            class A {
                static class Inner {}
            }
        """)
        def b = groovySource("B", "@Helper class B {}")
        def usesHelper = groovySource("UsesHelper", """
            class UsesHelper {
                String greet() { new AHelper().getValue() }
            }
        """)
        def unrelated = groovySource("Unrelated", "class Unrelated { int x = 1 }")

        outputs.snapshot { succeeds "compileGroovy" }

        expect:
        generatedSource("AHelper.java").exists()
        groovyClass("AHelper.class").exists()
        groovyClass("AHelperResource.txt").text == "greetings"
        groovyClass("BHelperResource.txt").text == "greetings"

        when: "unrelated Groovy class changes"
        unrelated.text = "class Unrelated { int x = 2 }"
        succeeds "compileGroovy"

        then:
        outputs.recompiledClasses("Unrelated")

        when: "annotated Groovy class changes"
        outputs.snapshot()
        a.text = """
            @Helper
            class A {
                int field = 42
                static class Inner {}
            }
        """
        succeeds "compileGroovy"

        then:
        outputs.recompiledClasses("A", "A\$Inner", "AHelper", "AHelperResource")

        when: "annotated Groovy class is deleted"
        outputs.snapshot()
        assert b.delete()
        succeeds "compileGroovy"

        then:
        outputs.noneRecompiled()
        outputs.deletedClasses("B", "BHelper", "BHelperResource")
        !generatedSource("BHelper.java").exists()
        usesHelper.exists()
    }

    def "Groovy stub compilation is incremental with aggregating annotation processor"() {
        given:
        withProcessor(new ServiceRegistryProcessorFixture())
        enableGroovyAnnotationProcessing()

        def serviceA = groovySource("ServiceA", "@Service class ServiceA {}")
        def serviceB = groovySource("ServiceB", "@Service class ServiceB {}")
        def unrelated = groovySource("Unrelated", "class Unrelated { int x = 1 }")
        groovySource("Other", "class Other { int y = 1 }")

        outputs.snapshot { succeeds "compileGroovy" }

        expect:
        groovyClass("ServiceRegistryResource.txt").readLines() as Set == ["ServiceA", "ServiceB"] as Set

        when: "unrelated Groovy file changes"
        unrelated.text = "class Unrelated { int x = 2 }"
        succeeds "compileGroovy"

        then:
        // ServiceA and ServiceB are recompiled/re-stubbed for consistent stub processing while Other stays untouched
        outputs.recompiledClasses("Unrelated", "ServiceA", "ServiceB", "ServiceRegistry", "ServiceRegistryResource")
        groovyClass("ServiceRegistryResource.txt").readLines() as Set == ["ServiceA", "ServiceB"] as Set

        when: "one annotated Groovy file is deleted"
        outputs.snapshot()
        assert serviceA.delete()
        succeeds "compileGroovy"

        then:
        outputs.recompiledClasses("ServiceB", "ServiceRegistry", "ServiceRegistryResource")
        outputs.deletedClasses("ServiceA")
        groovyClass("ServiceRegistryResource.txt").readLines() as Set == ["ServiceB"] as Set

        when: "last annotated Groovy file is deleted"
        outputs.snapshot()
        assert serviceB.delete()
        succeeds "compileGroovy"

        then:
        outputs.noneRecompiled()
        outputs.deletedClasses("ServiceB", "ServiceRegistry", "ServiceRegistryResource")
        !generatedSource("ServiceRegistry.java").exists()
    }

    def "Groovy stub compilation falls back to full rebuild with non-incremental processor"() {
        given:
        withProcessor(new NonIncrementalProcessorFixture())
        enableGroovyAnnotationProcessing()

        def a = groovySource("A", "@Thing class A {}")
        groovySource("B", "@Thing class B {}")

        outputs.snapshot { succeeds "compileGroovy" }

        when:
        a.text = "@Thing class A { int x }"
        succeeds "compileGroovy", "--info"

        then:
        outputContains("Full recompilation is required because ThingProcessor is not incremental.")
        outputs.recompiledClasses("A", "B", "AThing", "BThing")
    }

    def "incremental Groovy stub compilation cleans stale stubs when keepStubs is enabled"() {
        given:
        withProcessor(new HelperProcessorFixture().withDeclaredType(IncrementalAnnotationProcessorType.ISOLATING))
        enableGroovyAnnotationProcessing()
        buildFile << """
            compileGroovy.groovyOptions.keepStubs = true
        """

        groovySource("Stable", """
            @Helper
            class Stable {
                static String compute() { "real-groovy-bytecode" }
            }
        """)
        def changing = groovySource("Changing", "@Helper class Changing { int x = 1 }")

        outputs.snapshot { succeeds "compileGroovy" }

        when: "only Changing is modified"
        changing.text = "@Helper class Changing { int x = 2 }"
        succeeds "compileGroovy"

        then: "Stable was not recompiled or overwritten by its stale stub"
        outputs.recompiledClasses("Changing", "ChangingHelper")
        evaluateCompiled("Stable.compute()") == "real-groovy-bytecode"
    }

    def "rolls back orphaned stub classes and AP outputs when Groovy compilation fails after javac succeeds"() {
        given:
        def processor = new HelperProcessorFixture().withDeclaredType(IncrementalAnnotationProcessorType.ISOLATING)
        processor.writeResources = true
        withProcessor(processor)
        enableGroovyAnnotationProcessing()

        def existing = groovySource("Existing", """
            @Helper
            class Existing {
                static String greeting() { "original" }
            }
        """)
        groovySource("Stable", "@Helper class Stable {}")

        outputs.snapshot { succeeds "compileGroovy" }

        when: "existing class and a brand-new class with inner class fail in Groovy semantic analysis after javac compiles their stubs"
        existing.text = """
            @Helper
            class Existing {
                static String greeting() { UnknownType x = null; "broken" }
            }
        """
        def brandNew = groovySource("BrandNew", """
            @Helper
            class BrandNew {
                static class Inner {}
                void fail() { AnotherUnknown y = null }
            }
        """)
        fails "compileGroovy"

        then: "existing class is restored and brand-new stub classes and AP outputs are cleaned up"
        groovyClass("Existing.class").exists()
        evaluateCompiled("Existing.greeting()") == "original"
        groovyClass("ExistingHelper.class").exists()
        !groovyClass("BrandNew.class").exists()
        !groovyClass("BrandNew\$Inner.class").exists()
        !groovyClass("BrandNewHelper.class").exists()
        !groovyClass("BrandNewHelperResource.txt").exists()
        !generatedSource("BrandNewHelper.java").exists()

        when: "fixing both files compiles incrementally without recompiling Stable"
        existing.text = """
            @Helper
            class Existing {
                static String greeting() { "fixed" }
            }
        """
        brandNew.text = """
            @Helper
            class BrandNew {
                static class Inner {}
            }
        """
        succeeds "compileGroovy"

        then:
        outputs.recompiledClasses("Existing", "ExistingHelper", "ExistingHelperResource", "BrandNew", "BrandNew\$Inner", "BrandNewHelper", "BrandNewHelperResource")
        evaluateCompiled("Existing.greeting()") == "fixed"
    }

    // --- Execution Modes & Caching ---

    def "incremental Groovy annotation processing works when groovyOptions.fork is false"() {
        given:
        withProcessor(new ServiceRegistryProcessorFixture())
        enableGroovyAnnotationProcessing()
        buildFile << """
            compileGroovy.groovyOptions.fork = false
        """

        groovySource("ServiceA", "@Service class ServiceA {}")
        def unrelated = groovySource("Unrelated", "class Unrelated { int x = 1 }")
        groovySource("Other", "class Other { int y = 1 }")

        outputs.snapshot { succeeds "compileGroovy" }

        expect:
        groovyClass("ServiceRegistryResource.txt").readLines() as Set == ["ServiceA"] as Set

        when:
        unrelated.text = "class Unrelated { int x = 2 }"
        succeeds "compileGroovy"

        then:
        outputs.recompiledClasses("Unrelated", "ServiceA", "ServiceRegistry", "ServiceRegistryResource")
        groovyClass("ServiceRegistryResource.txt").readLines() as Set == ["ServiceA"] as Set
    }

    def "incremental edit after build cache hit only recompiles affected Groovy classes"() {
        given:
        withProcessor(new HelperProcessorFixture().withDeclaredType(IncrementalAnnotationProcessorType.ISOLATING))
        enableGroovyAnnotationProcessing()
        settingsFile << """
            buildCache {
                local {
                    directory = file("local-cache")
                }
            }
        """

        def a = groovySource("A", "@Helper class A { int x = 1 }")
        groovySource("B", "@Helper class B { int x = 2 }")

        when: "populating the build cache"
        succeeds "compileGroovy", "--build-cache"

        and: "cleaning and restoring from build cache"
        succeeds "clean"
        outputs.snapshot { succeeds "compileGroovy", "--build-cache" }

        then:
        result.assertTaskSkipped(":compileGroovy")

        when: "modifying A after cache hit"
        a.text = "@Helper class A { int x = 3 }"
        succeeds "compileGroovy", "--build-cache"

        then:
        result.assertTaskExecuted(":compileGroovy")
        outputs.recompiledClasses("A", "AHelper")
    }

    @Requires(value = TestExecutionPreconditions.NotConfigCached, reason = "explicitly tests configuration cache")
    def "incremental Groovy annotation processing works with configuration cache"() {
        given:
        def configurationCache = newConfigurationCacheFixture()
        withProcessor(new HelperProcessorFixture().withDeclaredType(IncrementalAnnotationProcessorType.ISOLATING))
        enableGroovyAnnotationProcessing()

        def a = groovySource("A", "@Helper class A { int x = 1 }")
        groovySource("B", "@Helper class B { int x = 2 }")

        when:
        outputs.snapshot { succeeds "compileGroovy", "--configuration-cache" }

        then:
        configurationCache.assertStateStored()

        when:
        a.text = "@Helper class A { int x = 2 }"
        succeeds "compileGroovy", "--configuration-cache"

        then:
        configurationCache.assertStateLoaded()
        outputs.recompiledClasses("A", "AHelper")
    }

    @Requires(OsTestPreconditions.NotWindows)
    def "keeps unrelated files and symlinked directories in a user-configured stubDir"() {
        given:
        buildFile << """
            compileGroovy.groovyOptions.stubDir = file("shared-stubs")
        """
        groovySource("A", "class A {}")
        file("shared-stubs/notes.txt").text = "notes"
        file("shared-stubs/keep/Keep.java").text = "class Keep {}"
        file("outside/data.txt").text = "data"
        Files.createSymbolicLink(file("shared-stubs/link").toPath(), file("outside").toPath())

        when:
        succeeds "compileGroovy"

        then:
        file("shared-stubs/notes.txt").exists()
        file("shared-stubs/keep/Keep.java").exists()
        file("outside/data.txt").exists()
    }

    @Requires(OsTestPreconditions.NotWindows)
    def "does not compile a locked kept stub over an unchanged Groovy class"() {
        given:
        withProcessor(new HelperProcessorFixture().withDeclaredType(IncrementalAnnotationProcessorType.ISOLATING))
        enableGroovyAnnotationProcessing()
        buildFile << """
            compileGroovy.groovyOptions.keepStubs = true
        """
        file("src/main/groovy/pkg/Widget.groovy").text = """
            package pkg
            class Widget {
                static String compute() { "real-groovy-bytecode" }
            }
        """
        def changing = groovySource("Changing", "class Changing { int x = 1 }")
        succeeds "compileGroovy"

        def stubPackageDir = file("build/tmp/compileGroovy/groovy-java-stubs/pkg")
        assert stubPackageDir.file("Widget.java").isFile()
        assert stubPackageDir.setWritable(false)

        when:
        changing.text = "class Changing { int x = 2 }"
        succeeds "compileGroovy"

        then:
        evaluateCompiled("pkg.Widget.compute()") == "real-groovy-bytecode"

        cleanup:
        stubPackageDir?.setWritable(true)
    }

    def "rolls back processor outputs when a new annotated Java class fails to compile"() {
        given:
        def processor = new HelperProcessorFixture().withDeclaredType(IncrementalAnnotationProcessorType.ISOLATING)
        processor.writeResources = true
        withProcessor(processor)

        jointJavaSource("A", "@Helper public class A {}")
        groovySource("G", "class G {}")
        succeeds "compileGroovy"

        when:
        jointJavaSource("Broken", "@Helper public class Broken { int x = \"no\"; }")
        fails "compileGroovy"

        then:
        !groovyClass("BrokenHelper.class").exists()
        !groovyClass("BrokenHelperResource.txt").exists()
        !generatedSource("BrokenHelper.java").exists()
    }

    def "restores previous class files when groovyc fails while writing a new stubbed class"() {
        given:
        withProcessor(new HelperProcessorFixture().withDeclaredType(IncrementalAnnotationProcessorType.ISOLATING))
        enableGroovyAnnotationProcessing()

        def existing = groovySource("Existing", """
            @Helper
            class Existing {
                static class Nested {}
                static String greeting() { "original" }
            }
        """)
        succeeds "compileGroovy"

        when:
        existing.text = """
            @Helper
            class Existing {
                static class Nested {}
                static String greeting() { "changed" }
            }
        """
        groovySource("NewWithClosure", """
            @Helper
            class NewWithClosure {
                static class Nested {}
                def c = { 1 }
            }
        """)
        groovyClass("NewWithClosure\$_closure1.class").mkdirs()
        fails "compileGroovy"

        then:
        evaluateCompiled("Existing.greeting()") == "original"
        groovyClass("Existing\$Nested.class").exists()
        !groovyClass("NewWithClosure.class").exists()
        !groovyClass("NewWithClosure\$Nested.class").exists()
        !groovyClass("NewWithClosureHelper.class").exists()
    }
}
