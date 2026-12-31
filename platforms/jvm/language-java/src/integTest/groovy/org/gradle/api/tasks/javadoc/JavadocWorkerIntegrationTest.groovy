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

package org.gradle.api.tasks.javadoc

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.AvailableJavaHomes
import org.gradle.integtests.fixtures.jvm.JavaToolchainFixture
import org.gradle.internal.jvm.Jvm
import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.InstalledJdkTestPreconditions

class JavadocWorkerIntegrationTest extends AbstractIntegrationSpec implements JavaToolchainFixture {

    private static final String WORKER_STARTED = "Started Gradle worker daemon"
    private static final String RUNS_IN_WORKER = "Running javadoc in a worker process"
    private static final String RUNS_EXTERNALLY = "Running javadoc in a new process"

    def setup() {
        executer.requireDaemon()
        executer.requireIsolatedDaemons()
    }

    def "generates the same documentation in a worker as the javadoc executable"() {
        buildFile """
            plugins { id 'java' }
            javadoc {
                options {
                    noTimestamp = true
                    windowTitle = "Worker test"
                    linksOffline "https://example.com/offline/", "offline"
                    overview = "src/overview.html"
                    tags "apiNote:a:API Note:"
                    addBooleanOption("Xdoclint:none", true)
                }
            }
        """
        file("offline/package-list") << "com.example.offline\n"
        file("src/overview.html") << "<html><body>Overview of the worker test.</body></html>"
        writeLibrary()

        when:
        run "javadoc", "--info"

        then:
        outputContains(RUNS_IN_WORKER)
        def workerDocs = documentation()
        workerDocs["index.html"] != null
        workerDocs.values().any { it.contains("Overview of the worker test.") }

        when:
        file("build/docs/javadoc").deleteDir()
        runJavadocExecutable()

        then:
        documentation() == workerDocs
    }

    def "writes relative paths of known options to the options file as absolute paths"() {
        buildFile """
            plugins { id 'java' }
            javadoc {
                options {
                    overview = "src/overview.html"
                    linksOffline "https://example.com/offline/", "offline"
                    addStringOption("sourcepath", "src/main/java")
                    addStringOption("bottom", "src/not-a-path")
                }
            }
        """
        file("offline/package-list") << "com.example.offline\n"
        file("src/overview.html") << "<html><body>Overview.</body></html>"
        writeLibrary()

        when:
        run "javadoc"

        then:
        def options = file("build/tmp/javadoc/javadoc.options").text
        options.contains("-overview '${escaped(file("src/overview.html"))}'")
        options.contains("-linkoffline 'https://example.com/offline/' '${escaped(file("offline"))}'")
        options.contains("-sourcepath '${escaped(file("src/main/java"))}'")
        options.contains("-bottom 'src/not-a-path'")
    }

    def "reuses the worker for later javadoc tasks of the build"() {
        settingsFile """
            rootProject.name = 'root'
            include 'a', 'b', 'c'
        """
        buildFile """
            apply plugin: 'java'
            sourceSets { taglet }

            subprojects {
                apply plugin: 'java'
                javadoc {
                    dependsOn rootProject.tasks.named('tagletClasses')
                    options {
                        taglets 'WorkerInfoTaglet'
                        tagletPath rootProject.sourceSets.taglet.output.classesDirs.files as List
                    }
                }
            }
        """
        writeWorkerInfoTaglet()
        ['a', 'b', 'c'].each { name ->
            file("$name/src/main/java/${name}/Api.java") << """
                package ${name};

                /** Runs in {@workerInfo}. */
                public class Api {}
            """
        }

        when:
        // One worker at a time, so that later tasks find the worker of earlier tasks idle
        run "javadoc", "--info", "--max-workers=1"

        then:
        // The taglet loads in a new class loader for every run, so its static state does not leak between tasks
        def firstBuild = ['a', 'b', 'c'].collect { workerInfo(it) }
        firstBuild*.invocation == [1, 1, 1]
        firstBuild*.pid.unique().size() == 1
        output.count(WORKER_STARTED) == 1

        when:
        run "javadoc", "--rerun-tasks", "--info", "--max-workers=1"

        then:
        // Workers of the Worker API stop at the end of the build
        def secondBuild = ['a', 'b', 'c'].collect { workerInfo(it) }
        secondBuild*.pid.unique().size() == 1
        secondBuild[0].pid != firstBuild[0].pid
        secondBuild*.invocation == [1, 1, 1]
        output.count(WORKER_STARTED) == 1

        when:
        runJavadocExecutable("a/build/tmp/javadoc/javadoc.options")

        then:
        def executable = workerInfo('a')
        executable.pid != firstBuild[0].pid
        // The worker has the default encoding that the javadoc launcher has
        executable.encoding == firstBuild[0].encoding
    }

    def "uses max memory of the task as max heap size of the worker"() {
        buildFile """
            plugins { id 'java' }
            javadoc {
                maxMemory = '234m'
            }
        """
        writeLibrary()

        when:
        run "javadoc", "--info"

        then:
        outputContains(RUNS_IN_WORKER)
        outputContains("-J-Xmx234m")
        output.find(/${WORKER_STARTED} .* with fork options DaemonForkOptions\{.*maxHeapSize=234m.*/)
    }

    def "passes -J flags to the worker as JVM arguments"() {
        buildFile """
            plugins { id 'java' }
            sourceSets { taglet }
            javadoc {
                dependsOn tagletClasses
                options {
                    jFlags "-Dworker.test.property=from-j-flag"
                    taglets 'WorkerInfoTaglet'
                    tagletPath sourceSets.taglet.output.classesDirs.files as List
                }
            }
        """
        writeWorkerInfoTaglet()
        writeLibrary("/** Runs in {@workerInfo}. */")

        when:
        run "javadoc", "--info"

        then:
        outputContains(RUNS_IN_WORKER)
        file("build/docs/javadoc/com/example/Library.html").text.contains("property=from-j-flag")
    }

    @Requires(InstalledJdkTestPreconditions.JavaHomeWithDifferentVersionAvailable)
    def "runs the worker with the javadoc toolchain"() {
        def otherJdk = AvailableJavaHomes.differentVersion
        buildFile """
            plugins { id 'java' }
            java {
                toolchain {
                    languageVersion = JavaLanguageVersion.of(${otherJdk.javaVersionMajor})
                }
            }
        """
        writeLibrary()

        when:
        withInstallations(otherJdk).run("javadoc", "--info")

        then:
        outputContains(RUNS_IN_WORKER)
        workerJavaHome() == otherJdk.javaHome.canonicalFile
    }

    def "runs the worker with a Java #jdk.javaVersionMajor javadoc toolchain"() {
        buildFile """
            plugins { id 'java' }
            java {
                toolchain {
                    languageVersion = JavaLanguageVersion.of(${jdk.javaVersionMajor})
                }
            }
        """
        writeLibrary()

        when:
        withInstallations(jdk).run("javadoc", "--info")

        then:
        outputContains(RUNS_IN_WORKER)
        file("build/docs/javadoc/com/example/Library.html").text.contains("Some API documentation.")
        workerJavaHome() == jdk.javaHome.canonicalFile

        where:
        jdk << AvailableJavaHomes.supportedWorkerJdks
    }

    def "a Java #jdk.javaVersionMajor javadoc worker does not keep classpath jars open or stale"() {
        settingsFile """
            include 'dep', 'app'
        """
        file("gradle.properties") << """
            # Put the jar of 'dep' on the javadoc classpath of 'app', not its classes directory
            systemProp.org.gradle.java.compile-classpath-packaging=true
        """
        buildFile """
            subprojects {
                apply plugin: 'java-library'
                java {
                    toolchain {
                        languageVersion = JavaLanguageVersion.of(${jdk.javaVersionMajor})
                    }
                }
            }
            project(':app') {
                dependencies {
                    implementation project(':dep')
                }
                tasks.register('deleteDepJar', Delete) {
                    delete rootProject.file('dep/build/libs/dep.jar')
                    mustRunAfter 'javadoc'
                }
            }
        """
        javaFile "dep/src/main/java/dep/Base.java", """
            package dep;

            /** Base class. */
            public class Base {
                /** First method. */
                public void firstMethod() {}
            }
        """
        javaFile "app/src/main/java/app/Api.java", """
            package app;

            /** Extends {@link dep.Base}. */
            public class Api extends dep.Base {}
        """
        def depJar = file("dep/build/libs/dep.jar")
        def apiDocs = file("app/build/docs/javadoc/app/Api.html")

        when:
        // The worker is still alive when the jar is deleted. Windows cannot delete a file that another process has open.
        withInstallations(jdk).run(":app:javadoc", ":app:deleteDepJar", "--info")

        then:
        outputContains(RUNS_IN_WORKER)
        apiDocs.text.contains("firstMethod")
        !depJar.exists()

        when:
        file("dep/src/main/java/dep/Base.java").text = """
            package dep;

            /** Base class. */
            public class Base {
                /** Second method. */
                public void secondMethod() {}
            }
        """
        withInstallations(jdk).run(":app:javadoc", "--info")

        then:
        outputContains(RUNS_IN_WORKER)
        apiDocs.text.contains("secondMethod")
        !apiDocs.text.contains("firstMethod")

        where:
        jdk << AvailableJavaHomes.supportedWorkerJdks
    }

    def "runs a custom doclet and taglet of a Java #jdk.javaVersionMajor toolchain in the worker"() {
        settingsFile """
            include 'ext', 'app'
        """
        buildFile """
            subprojects {
                apply plugin: 'java'
                java {
                    toolchain {
                        languageVersion = JavaLanguageVersion.of(${jdk.javaVersionMajor})
                    }
                }
            }
            project(':app') {
                javadoc {
                    dependsOn ':ext:jar'
                    options {
                        doclet = 'CustomDoclet'
                        docletpath = [rootProject.file('ext/build/libs/ext.jar')]
                        taglets 'CustomTaglet'
                        tagletPath rootProject.file('ext/build/libs/ext.jar')
                    }
                }
                tasks.register('deleteExtJar', Delete) {
                    delete rootProject.file('ext/build/libs/ext.jar')
                    mustRunAfter 'javadoc'
                }
            }
        """
        writeCustomDocletAndTaglet(1)
        javaFile "app/src/main/java/app/Api.java", """
            package app;

            /** Uses {@custom}. */
            public class Api {}
        """
        def extJar = file("ext/build/libs/ext.jar")
        def apiDocs = file("app/build/docs/javadoc/app/Api.html")

        when:
        // The worker is still alive when the jar is deleted. Windows cannot delete a file that another process has open.
        withInstallations(jdk).run(":app:javadoc", ":app:deleteExtJar", "--info")

        then:
        outputContains(RUNS_IN_WORKER)
        outputContains("custom doclet 1")
        apiDocs.text.contains("custom taglet 1")
        !extJar.exists()

        when:
        writeCustomDocletAndTaglet(2)
        withInstallations(jdk).run(":app:javadoc", "--info", "--rerun")

        then:
        outputContains(RUNS_IN_WORKER)
        outputContains("custom doclet 2")
        !output.contains("custom doclet 1")
        apiDocs.text.contains("custom taglet 2")

        where:
        jdk << AvailableJavaHomes.supportedWorkerJdks.findAll { it.javaVersion.java9Compatible }
    }

    def "reports a doclet that exits the worker"() {
        buildFile """
            plugins { id 'java' }
            sourceSets { doclet }
            javadoc {
                dependsOn tasks.named('docletClasses')
                options {
                    doclet = 'ExitingDoclet'
                    docletpath = sourceSets.doclet.output.classesDirs.files as List
                }
            }
        """
        javaFile "src/doclet/java/ExitingDoclet.java", """
            import jdk.javadoc.doclet.DocletEnvironment;
            import jdk.javadoc.doclet.StandardDoclet;

            public class ExitingDoclet extends StandardDoclet {
                @Override
                public boolean run(DocletEnvironment environment) {
                    System.exit(3);
                    return true;
                }
            }
        """
        writeLibrary()

        when:
        fails "javadoc", "--info"

        then:
        outputContains(RUNS_IN_WORKER)
        failure.assertHasDescription("Execution failed for task ':javadoc' (registered by plugin 'org.gradle.java').")
        failure.assertHasCause("Javadoc generation failed. Generated Javadoc options file (useful for troubleshooting): '${file("build/tmp/javadoc/javadoc.options")}'")
        outputContains("exited unexpectedly with exit code 3")

        when:
        buildFile.text = """
            plugins { id 'java' }
        """
        run "javadoc", "--info"

        then:
        outputContains(RUNS_IN_WORKER)
        file("build/docs/javadoc/com/example/Library.html").text.contains("Some API documentation.")
    }

    @Requires(InstalledJdkTestPreconditions.Java8HomeAvailable)
    def "runs Java 8 javadoc in a new process when it loads code from a #option"() {
        def jdk = AvailableJavaHomes.jdk8
        buildFile """
            plugins { id 'java' }
            java {
                toolchain {
                    languageVersion = JavaLanguageVersion.of(8)
                }
            }
            javadoc {
                options {
                    ${configuration}
                }
            }
        """
        file("path").createDir()
        writeLibrary()

        when:
        withInstallations(jdk).run("javadoc", "--info")

        then:
        outputContains("${RUNS_EXTERNALLY}: Java 8 javadoc does not release the doclet path and taglet path after the run")
        file("build/docs/javadoc/com/example/Library.html").text.contains("Some API documentation.")

        where:
        option        | configuration
        "doclet path" | "docletpath = [file('path')]"
        "taglet path" | "tagletPath file('path')"
    }

    @Requires(InstalledJdkTestPreconditions.UnsupportedWorkerJavaHomeAvailable)
    def "runs javadoc in a new process for a toolchain that cannot run a worker"() {
        def jdk = AvailableJavaHomes.unsupportedWorkerJdks.first()
        buildFile """
            plugins { id 'java' }
            javadoc {
                javadocTool = javaToolchains.javadocToolFor {
                    languageVersion = JavaLanguageVersion.of(${jdk.javaVersionMajor})
                }
            }
        """
        writeLibrary()

        when:
        withInstallations(jdk).run("javadoc", "--info")

        then:
        outputContains("${RUNS_EXTERNALLY}: a Gradle worker process needs Java 8 or later")
        file("build/docs/javadoc/com/example/Library.html").text.contains("Some API documentation.")
    }

    def "runs javadoc in a new process when #reason"() {
        buildFile """
            plugins { id 'java' }
            javadoc {
                options {
                    ${configuration}
                }
            }
        """
        file("options.txt") << "-quiet\n"
        writeLibrary()

        when:
        run "javadoc", "--info"

        then:
        outputContains("${RUNS_EXTERNALLY}: ${reason}")
        !output.contains(RUNS_IN_WORKER)

        where:
        reason                                                        | configuration
        "the -J flag '-showversion' is not supported by javadoc workers" | "jFlags '-showversion'"
        "the -J flag '-Xlog:gc' is not supported by javadoc workers"     | "jFlags '-Xlog:gc'"
        "additional option files are used"                           | "optionFiles file('options.txt')"
    }

    def "reports javadoc errors from the worker"() {
        buildFile """
            plugins { id 'java' }
        """
        file("src/main/java/com/example/Broken.java") << """
            package com.example;

            /**
             * Refers to {@link DoesNotExist}.
             */
            public class Broken {}
        """

        when:
        fails "javadoc", "--info"

        then:
        outputContains(RUNS_IN_WORKER)
        failure.assertHasDescription("Execution failed for task ':javadoc' (registered by plugin 'org.gradle.java').")
        failure.assertHasCause("Javadoc generation failed. Generated Javadoc options file (useful for troubleshooting): '${file("build/tmp/javadoc/javadoc.options")}'")
        failure.assertHasErrorOutput("error: reference not found")
        outputContains("Problems generating Javadoc.")
        outputContains("Generated Javadoc options file has following contents:")
    }

    def "ignores javadoc errors from the worker when failOnError is false"() {
        buildFile """
            plugins { id 'java' }
            javadoc {
                failOnError = false
            }
        """
        file("src/main/java/com/example/Broken.java") << """
            package com.example;

            /**
             * Refers to {@link DoesNotExist}.
             */
            public class Broken {}
        """

        when:
        run "javadoc", "--info"

        then:
        outputContains(RUNS_IN_WORKER)
        result.assertHasErrorOutput("error: reference not found")
    }

    def "writes javadoc warnings and notices to the same outputs as the javadoc executable"() {
        buildFile """
            plugins { id 'java' }
            javadoc {
                options {
                    outputLevel = JavadocOutputLevel.VERBOSE
                    addBooleanOption("Xdoclint:all", true)
                }
            }
        """
        file("src/main/java/com/example/Undocumented.java") << """
            package com.example;

            public class Undocumented {}
        """
        def messages = ["warning: no comment", "Undocumented.java", "Generating"]

        when:
        run "javadoc", "--info"

        then:
        outputContains(RUNS_IN_WORKER)
        def worker = messages.collectEntries { [it, [output: result.output.contains(it), error: result.error.contains(it)]] }

        when:
        def executable = runJavadocExecutable()

        then:
        def expected = messages.collectEntries { [it, [output: executable.output.contains(it), error: executable.error.contains(it)]] }
        expected["warning: no comment"] == [output: false, error: true]
        expected.values().every { it.output || it.error }
        worker == expected
    }

    private void writeLibrary(String classComment = "/** Some API documentation. */") {
        javaFile "src/main/java/com/example/Library.java", """
            package com.example;

            ${classComment}
            public class Library {
                /**
                 * Does something.
                 *
                 * @param value the value
                 * @return the result
                 */
                public String doSomething(String value) {
                    return value;
                }
            }
        """
    }

    private void writeWorkerInfoTaglet() {
        javaFile "src/taglet/java/WorkerInfoTaglet.java", """
            import com.sun.source.doctree.DocTree;
            import java.util.EnumSet;
            import java.util.List;
            import java.util.Set;
            import javax.lang.model.element.Element;
            import jdk.javadoc.doclet.Taglet;

            public class WorkerInfoTaglet implements Taglet {
                private static int invocations;

                @Override
                public Set<Location> getAllowedLocations() {
                    return EnumSet.allOf(Location.class);
                }

                @Override
                public boolean isInlineTag() {
                    return true;
                }

                @Override
                public String getName() {
                    return "workerInfo";
                }

                @Override
                public String toString(List<? extends DocTree> tags, Element element) {
                    invocations++;
                    return "pid=" + ProcessHandle.current().pid() + ";invocation=" + invocations + ";property=" + System.getProperty("worker.test.property") + ";encoding=" + System.getProperty("file.encoding") + ";";
                }
            }
        """
    }

    private void writeCustomDocletAndTaglet(int version) {
        // Replace the sources of an earlier version
        file("ext/src/main/java").deleteDir()
        javaFile "ext/src/main/java/CustomDoclet.java", """
            import jdk.javadoc.doclet.DocletEnvironment;
            import jdk.javadoc.doclet.StandardDoclet;

            public class CustomDoclet extends StandardDoclet {
                @Override
                public boolean run(DocletEnvironment environment) {
                    System.out.println("custom doclet ${version}");
                    return super.run(environment);
                }
            }
        """
        javaFile "ext/src/main/java/CustomTaglet.java", """
            import com.sun.source.doctree.DocTree;
            import java.util.EnumSet;
            import java.util.List;
            import java.util.Set;
            import javax.lang.model.element.Element;
            import jdk.javadoc.doclet.Taglet;

            public class CustomTaglet implements Taglet {
                @Override
                public Set<Location> getAllowedLocations() {
                    return EnumSet.allOf(Location.class);
                }

                @Override
                public boolean isInlineTag() {
                    return true;
                }

                @Override
                public String getName() {
                    return "custom";
                }

                @Override
                public String toString(List<? extends DocTree> tags, Element element) {
                    return "custom taglet ${version}";
                }
            }
        """
    }

    /**
     * Runs the javadoc executable of the JVM that runs the build, which is the default javadoc toolchain, with the options file that Gradle generated.
     */
    private Map<String, String> runJavadocExecutable(String optionsFile = "build/tmp/javadoc/javadoc.options") {
        def process = new ProcessBuilder(Jvm.current().javadocExecutable.absolutePath, "@" + file(optionsFile).absolutePath)
            .directory(testDirectory)
            .start()
        def output = new StringBuilder()
        def error = new StringBuilder()
        process.waitForProcessOutput(output, error)
        assert process.exitValue() == 0: error
        return [output: output.toString(), error: error.toString()]
    }

    private Map<String, Object> workerInfo(String project) {
        def html = file("$project/build/docs/javadoc/$project/Api.html").text
        def matcher = html =~ /pid=(\d+);invocation=(\d+);property=[^;]*;encoding=([^;]*);/
        assert matcher.find()
        return [pid: matcher.group(1) as long, invocation: matcher.group(2) as int, encoding: matcher.group(3)]
    }

    private Map<String, String> documentation() {
        def docs = file("build/docs/javadoc")
        def result = [:]
        docs.eachFileRecurse { File f ->
            if (f.isFile()) {
                result[docs.toPath().relativize(f.toPath()).toString()] = f.text
            }
        }
        return result
    }

    private File workerJavaHome() {
        def matcher = output =~ /${RUNS_IN_WORKER} with Java installation '([^']+)'/
        assert matcher.find()
        return new File(matcher.group(1)).canonicalFile
    }

    private static String escaped(TestFile file) {
        // The options file doubles backslashes
        return file.absolutePath.replace("\\", "\\\\")
    }
}
