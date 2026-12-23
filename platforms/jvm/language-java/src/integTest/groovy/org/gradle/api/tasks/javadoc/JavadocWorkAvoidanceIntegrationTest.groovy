/*
 * Copyright 2017 the original author or authors.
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

package org.gradle.api.tasks.javadoc

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.test.fixtures.archive.ZipTestFixture
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions
import spock.lang.Issue

@Requires(TestExecutionPreconditions.NotParallelExecutor)
class JavadocWorkAvoidanceIntegrationTest extends AbstractIntegrationSpec {
    def setup() {
        settingsFile """
            include 'a', 'b'

            gradle.lifecycle.beforeProject {
                apply plugin: 'java'
            }
        """

        file('a/build.gradle') << '''
            dependencies {
                implementation project(':b')
            }
        '''

        file('a/src/main/java/A.java') << '''
            public class A {
                public void foo() {
                }
            }
        '''
        file('a/src/main/resources/A.properties') << '''
            aprop=avalue
        '''

        file('b/src/main/java/B.java') << '''
            public class B {
                public int truth() { return 0; }
            }
        '''
        file('b/src/main/resources/B.properties') << '''
            bprop=bvalue
        '''
    }

    def "does not regenerate javadoc when the upstream jar is just rebuilt without changes"() {
        given:
        succeeds(":a:javadoc")
        def bJar = file("b/build/libs/b.jar")
        bJar.setLastModified(0L)
        def oldTimestamp = bJar.lastModified()

        when:
        succeeds(":b:clean")
        succeeds(":a:javadoc")
        assert bJar.lastModified() > oldTimestamp

        then:
        result.assertTasksExecuted(":b:compileJava", ":b:processResources", ":b:classes", ":b:jar")
        result.assertTasksSkipped(":a:compileJava", ":a:processResources", ":a:classes", ":a:javadoc")
    }

    def "order of upstream jar entries does not matter"() {
        given:
        projectADependsOnExternalJarBuiltBy("orderedJar")
        buildFile << """
            task orderedJar(type: Jar) {
                def reverse = Boolean.getBoolean("reverse")
                inputs.property("reverse", reverse)
                if (reverse) {
                    from("external/d")
                    from("external/c")
                    from("external/b")
                    from("external/a")
                } else {
                    from("external/a")
                    from("external/b")
                    from("external/c")
                    from("external/d")
                }

                archiveFileName = "external.jar"
            }
        """
        ['a', 'b', 'c', 'd'].each {
            file("external/$it").touch()
        }
        // Generate external jar with entries in alphabetical order
        def externalJar = file('build/libs/external.jar')
        succeeds(":a:javadoc", "-Dreverse=false")
        outputContains("external jar: $externalJar")
        new ZipTestFixture(externalJar).hasDescendantsInOrder('META-INF/MANIFEST.MF', 'a', 'b', 'c', 'd')

        when:
        // Re-generate external jar with entries in reverse alphabetical order
        succeeds(":a:javadoc", "-Dreverse=true")
        then:
        // javadoc should still be up-to-date even though the upstream external.jar changed
        new ZipTestFixture(externalJar).hasDescendantsInOrder('META-INF/MANIFEST.MF', 'd', 'c', 'b', 'a')
        result.assertTasksSkipped(":b:compileJava", ":b:processResources", ":b:classes", ":b:jar",
            ":a:compileJava", ":a:processResources", ":a:classes", ":a:javadoc")
    }

    def "timestamp of upstream jar entries does not matter"() {
        given:
        projectADependsOnExternalJarBuiltBy("timedJar")
        buildFile << """
            task timedJar(type: Jar) {
                from("external/a")
                from("external/b")
                from("external/c")
                from("external/d")

                archiveFileName = "external.jar"
                preserveFileTimestamps = Boolean.getBoolean("oldTime")
            }
        """
        def externalJar = file("build/libs/external.jar")
        ['a', 'b', 'c', 'd'].each {
            file("external/$it").touch()
        }
        // Generate external jar with entries with a current timestamp
        succeeds(":a:javadoc", "-DoldTime=false")
        outputContains("external jar: $externalJar")
        def oldHash = externalJar.md5Hash
        when:
        // Re-generate external jar with entries with a different/fixed timestamp
        succeeds(":a:javadoc", "-DoldTime=true")
        then:
        // check that the upstream jar definitely changed
        oldHash != externalJar.md5Hash
        result.assertTasksSkipped(":b:compileJava", ":b:processResources", ":b:classes", ":b:jar",
            ":a:compileJava", ":a:processResources", ":a:classes", ":a:javadoc")
    }

    def "duplicates in an upstream jar are not ignored"() {
        given:
        projectADependsOnExternalJarBuiltBy("duplicate")
        buildFile << """
            task duplicate(type: Jar) {
                duplicatesStrategy = DuplicatesStrategy.INCLUDE
                from("external/a")
                from("external/b")
                from("external/c")
                from("external/d")
                from("duplicate/a")
                archiveFileName = "external.jar"
            }
        """
        def externalJar = file("build/libs/external.jar")
        ['a', 'b', 'c', 'd'].each {
            file("external/$it").text = "original"
        }
        def original = file("external/a")
        def duplicate = file("duplicate/a")
        duplicate.text = "duplicate"

        // Generate external jar with entries with a duplicate 'a' file
        succeeds("duplicate", ":a:javadoc")
        outputContains("external jar: $externalJar")
        def oldHash = externalJar.md5Hash

        when:
        // change the second duplicate
        duplicate.text = "changed to something else"
        succeeds("duplicate")
        then:
        // check that the upstream jar definitely changed
        oldHash != externalJar.md5Hash

        when:
        succeeds(":a:javadoc")
        then:
        result.assertTasksExecuted(":a:javadoc")
        result.assertTasksSkipped(":b:compileJava", ":b:processResources", ":b:classes", ":b:jar",
            ":a:compileJava", ":a:processResources", ":a:classes", ":duplicate")
        when:
        // change the first duplicate
        original.text = "changed to something else"
        succeeds("duplicate")
        then:
        // check that the upstream jar definitely changed
        oldHash != externalJar.md5Hash

        when:
        succeeds(":a:javadoc")
        then:
        result.assertTasksExecuted(":a:javadoc")
        result.assertTasksSkipped(":b:compileJava", ":b:processResources", ":b:classes", ":b:jar",
            ":a:compileJava", ":a:processResources", ":a:classes", ":duplicate")
    }

    @Issue("https://github.com/gradle/gradle/issues/6168")
    def "removes stale outputs from last execution"() {
        def aaJava = file('a/src/main/java/AA.java')
        aaJava << '''
            public class AA {
                public void foo() {
                }
            }
        '''

        when:
        succeeds(":a:javadoc")
        then:
        file("a/build/docs/javadoc/A.html").isFile()
        file("a/build/docs/javadoc/AA.html").isFile()

        when:
        assert aaJava.delete()
        succeeds(":a:javadoc")
        then:
        executedAndNotSkipped(":a:javadoc")
        file("a/build/docs/javadoc/A.html").isFile()
        !file("a/build/docs/javadoc/AA.html").isFile()
    }

    // The tests below cover classpath content that javadoc reads, but that ABI extraction
    // (as used for @CompileClasspath) discards. Each of them changes the output of javadoc
    // while the compile classpath of 'a' keeps its fingerprint, so 'a:compileJava' stays up-to-date.

    @Issue("https://github.com/gradle/gradle/issues/14228")
    def "regenerates javadoc when a package.html on the classpath changes"() {
        given:
        documentedPackageInA()
        def packageHtml = file("a/src/main/resources/docs/package.html")
        packageHtml.text = "<html><body>First package comment.</body></html>"
        succeeds(":a:javadoc")
        assert file("a/build/docs/javadoc/docs/package-summary.html").text.contains("First package comment.")

        when:
        packageHtml.text = "<html><body>Second package comment.</body></html>"
        succeeds(":a:javadoc")

        then:
        executedAndNotSkipped(":a:javadoc")
        file("a/build/docs/javadoc/docs/package-summary.html").text.contains("Second package comment.")
    }

    @Issue("https://github.com/gradle/gradle/issues/14228")
    def "regenerates javadoc when doc-files on the classpath change"() {
        given:
        documentedPackageInA()
        def docFile = file("a/src/main/resources/docs/doc-files/note.txt")
        docFile.text = "first"
        succeeds(":a:javadoc")
        assert file("a/build/docs/javadoc/docs/doc-files/note.txt").text == "first"

        when:
        docFile.text = "second"
        succeeds(":a:javadoc")

        then:
        executedAndNotSkipped(":a:javadoc")
        file("a/build/docs/javadoc/docs/doc-files/note.txt").text == "second"
    }

    @Issue("https://github.com/gradle/gradle/issues/14228")
    def "regenerates javadoc when a source file in a jar on the classpath changes"() {
        given:
        // Some libraries ship their sources in the main jar, which javadoc reads,
        // as Gradle does not set a source path for javadoc
        settingsFile """
            include 'c'
        """
        buildFile "c/build.gradle", """
            tasks.register('bundledJar', Jar) {
                archiveClassifier = 'bundled'
                from(sourceSets.main.output)
                from(sourceSets.main.java)
            }
        """
        def cJava = file("c/src/main/java/c/C.java")
        cJava.text = upstreamClassWithComment("First upstream comment.")
        buildFile "a/build.gradle", """
            dependencies {
                implementation files(isolated.rootProject.projectDirectory.file('c/build/libs/c-bundled.jar')) {
                    builtBy ':c:bundledJar'
                }
            }
        """
        javaFile "a/src/main/java/docs/Sub.java", """
            package docs;

            /** Sub. */
            public class Sub extends c.C {
                /** Creates a Sub. */
                public Sub() {}

                @Override
                public int value() { return 1; }
            }
        """
        succeeds(":a:javadoc")
        assert file("a/build/docs/javadoc/docs/Sub.html").text.contains("First upstream comment.")

        when:
        cJava.text = upstreamClassWithComment("Second upstream comment.")
        succeeds(":a:javadoc")

        then:
        executedAndNotSkipped(":c:bundledJar", ":a:javadoc")
        skipped(":a:compileJava")
        file("a/build/docs/javadoc/docs/Sub.html").text.contains("Second upstream comment.")
    }

    @Issue("https://github.com/gradle/gradle/issues/14228")
    def "regenerates javadoc when an upstream private member referenced by a doc comment is removed"() {
        given:
        def bJava = file("b/src/main/java/B.java")
        bJava.text = """
            public class B {
                public int truth() { return 0; }
                private void secret() {}
            }
        """
        javaFile "a/src/main/java/Linking.java", """
            /** See {@link B#secret()}. */
            public class Linking {
                /** Creates a Linking. */
                public Linking() {}
            }
        """
        succeeds(":a:javadoc")

        when:
        bJava.text = """
            public class B {
                public int truth() { return 0; }
            }
        """
        fails(":a:javadoc")

        then:
        executedAndNotSkipped(":b:compileJava")
        skipped(":a:compileJava")
        failure.assertHasCause("Javadoc generation failed.")
        failure.assertHasErrorOutput("reference not found")
    }

    @Issue("https://github.com/gradle/gradle/issues/14228")
    def "regenerates javadoc when the value of an upstream private constant referenced by a doc comment changes"() {
        given:
        def bJava = file("b/src/main/java/B.java")
        bJava.text = upstreamClassWithPrivateConstant(1)
        javaFile "a/src/main/java/Valued.java", """
            /** The value is {@value B#LIMIT}. */
            public class Valued {
                /** Creates a Valued. */
                public Valued() {}
            }
        """
        succeeds(":a:javadoc")
        assert file("a/build/docs/javadoc/Valued.html").text.contains("The value is 1.")

        when:
        bJava.text = upstreamClassWithPrivateConstant(2)
        succeeds(":a:javadoc")

        then:
        executedAndNotSkipped(":b:compileJava", ":a:javadoc")
        skipped(":a:compileJava")
        file("a/build/docs/javadoc/Valued.html").text.contains("The value is 2.")
    }

    private void documentedPackageInA() {
        javaFile "a/src/main/java/docs/Documented.java", """
            package docs;

            /** Documented. */
            public class Documented {
                /** Creates a Documented. */
                public Documented() {}
            }
        """
    }

    private static String upstreamClassWithComment(String comment) {
        // Only the comment differs, so the class files stay the same
        """
            package c;

            /** C. */
            public class C {
                /** Creates a C. */
                public C() {}

                /** ${comment} @return a value */
                public int value() { return 0; }
            }
        """
    }

    private static String upstreamClassWithPrivateConstant(int value) {
        """
            public class B {
                private static final int LIMIT = ${value};
                public int truth() { return 0; }
            }
        """
    }

    private void projectADependsOnExternalJarBuiltBy(String jarTaskName) {
        buildFile "a/build.gradle", """
            dependencies {
                implementation files(isolated.rootProject.projectDirectory.file('build/libs/external.jar')) {
                    builtBy ':${jarTaskName}'
                }
            }
        """
        buildFile """
            tasks.named { it == '${jarTaskName}' }.configureEach {
                doFirst {
                    println "external jar: \${archiveFile.get().asFile}"
                }
            }
        """
    }
}
