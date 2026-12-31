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
package org.gradle.api.plugins

import org.gradle.integtests.fixtures.WellBehavedPluginTest
import org.gradle.integtests.fixtures.executer.ExecutionResult
import org.gradle.internal.jvm.Jvm
import org.gradle.internal.os.OperatingSystem
import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions
import org.gradle.test.preconditions.OsTestPreconditions
import org.gradle.test.preconditions.JdkVersionTestPreconditions

import spock.lang.Issue

import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream

class ApplicationPluginIntegrationTest extends WellBehavedPluginTest {
    @Override
    String getMainTask() {
        return "installDist"
    }

    def setup() {
        createSampleProjectSetup()
    }

    def "can generate start scripts even if mainClass is not configured"() {
        given:
        buildFile.text = """
            plugins {
              id("application")
            }
        """
        when:
        succeeds('startScripts')

        then:
        assertGeneratedUnixStartScript()
        assertGeneratedWindowsStartScript()
    }

    def "can generate start scripts with minimal user configuration"() {
        when:
        succeeds('startScripts')

        then:
        assertGeneratedUnixStartScript()
        assertGeneratedWindowsStartScript()
    }

    @Requires(JdkVersionTestPreconditions.Jdk9OrLater)
    def "can generate start scripts with module path"() {
        given:
        configureMainModule()

        when:
        succeeds('startScripts')

        then:
        assertGeneratedUnixStartScript()
        assertGeneratedWindowsStartScript()

        when:
        succeeds('installDist')
        then:
        runViaStartScript()
    }

    def "can generate starts script generation with custom user configuration"() {
        given:
        buildFile << """
        application {
            applicationName = 'myApp'
            applicationDefaultJvmArgs = ["-Dgreeting.language=en", "-DappId=\${project.name - ':'}"]
        }
        """

        when:
        succeeds('startScripts')

        then:
        assertGeneratedUnixStartScript('myApp').text.contains '-Dgreeting.language=en'
        assertGeneratedWindowsStartScript('myApp').text.contains '-Dgreeting.language=en'
    }

    def "can change template file for default start script generators"() {
        given:
        file('customUnixStartScript.txt') << '${applicationName} start up script for UN*X'
        file('customWindowsStartScript.txt') << '${applicationName} start up script for Windows'
        buildFile << """
startScripts {
    applicationName = 'myApp'
    unixStartScriptGenerator.template = resources.text.fromFile(file('customUnixStartScript.txt'))
    windowsStartScriptGenerator.template = resources.text.fromFile(file('customWindowsStartScript.txt'))
}
"""

        when:
        succeeds('startScripts')

        then:
        File unixStartScript = assertGeneratedUnixStartScript('myApp')
        unixStartScript.text == 'myApp start up script for UN*X'
        File windowsStartScript = assertGeneratedWindowsStartScript('myApp.bat')
        windowsStartScript.text == 'myApp start up script for Windows'
    }

    def "custom start script templates can reference exitEnvironmentVar"() {
        given:
        file('customWindowsStartScript.txt') << 'if not ""=="%${exitEnvironmentVar}%" exit 1'
        buildFile << """
startScripts {
    applicationName = 'myApp'
    windowsStartScriptGenerator.template = resources.text.fromFile(file('customWindowsStartScript.txt'))
}
"""

        when:
        succeeds('startScripts')

        then:
        assertGeneratedWindowsStartScript('myApp.bat').text == 'if not ""=="%MY_APP_EXIT_CONSOLE%" exit 1'
    }

    def "can use custom start script generators"() {
        given:
        buildFile << '''
startScripts {
    applicationName = 'myApp'
    unixStartScriptGenerator = new CustomUnixStartScriptGenerator()
    windowsStartScriptGenerator = new CustomWindowsStartScriptGenerator()
}

class CustomUnixStartScriptGenerator implements ScriptGenerator {
    void generateScript(JavaAppStartScriptGenerationDetails details, Writer destination) {
        destination << "\${details.applicationName} start up script for UN*X"
    }
}

class CustomWindowsStartScriptGenerator implements ScriptGenerator {
    void generateScript(JavaAppStartScriptGenerationDetails details, Writer destination) {
        destination << "\${details.applicationName} start up script for Windows"
    }
}
'''

        when:
        succeeds('startScripts')

        then:
        File unixStartScript = assertGeneratedUnixStartScript('myApp')
        unixStartScript.text == 'myApp start up script for UN*X'
        File windowsStartScript = assertGeneratedWindowsStartScript('myApp.bat')
        windowsStartScript.text == 'myApp start up script for Windows'
    }

    @Requires(OsTestPreconditions.Unix)
    def "can execute generated Unix start script"() {
        when:
        succeeds('installDist')

        then:
        file('build/install/sample').exists()

        when:
        runViaStartScript()

        then:
        outputContains('Hello World!')
    }

    @Requires(OsTestPreconditions.Unix)
    def "can execute generated Unix start script using JAVA_HOME with spaces"() {
        given:
        def testJavaHome = file("javahome/java home with spaces")
        testJavaHome.createLink(Jvm.current().javaHome)

        when:
        succeeds('installDist')

        then:
        file('build/install/sample').exists()

        when:
        runViaUnixStartScriptWithJavaHome(testJavaHome.absolutePath)

        then:
        outputContains('Hello World!')

        cleanup:
        testJavaHome.usingNativeTools().deleteDir() //remove symlink
    }

    @Requires(OsTestPreconditions.Unix)
    def "java PID equals script PID"() {
        given:
        succeeds('installDist')
        def binFile = file('build/install/sample/bin/sample')
        binFile.text = """#!/usr/bin/env sh
echo Script PID: \$\$

$binFile.text
"""

        when:
        runViaStartScript()
        def pids = result.output.findAll(/PID: \d+/)

        then:
        assert pids.size() == 2
        assert pids[0] == pids[1]
    }

    @Requires(OsTestPreconditions.Windows)
    def "can execute generated Windows start script"() {
        when:
        succeeds('installDist')

        then:
        file('build/install/sample').exists()

        when:
        runViaStartScript()

        then:
        outputContains('Hello World!')
    }

    @Requires(OsTestPreconditions.Windows)
    def "start script does not leak CLASSPATH on Windows"() {
        given:
        generateMainClass("""
System.out.println("CLASSPATH: " + System.getenv("CLASSPATH"));
""")

        when:
        succeeds('installDist')
        runViaStartScript()

        then:
        // Should be empty string, so just the space and newline
        outputContains('CLASSPATH: \n')
    }

    @Requires(OsTestPreconditions.Windows)
    @Issue("https://github.com/gradle/gradle/issues/38082")
    def "Windows start script fails cleanly when JAVA_HOME is invalid"() {
        given:
        def startScriptDir = file('build/install/sample/bin')
        def outputFile = file('script-output.txt')
        def invalidJavaHome = file('invalid-java-home')

        when:
        succeeds('installDist')
        runViaWindowsStartScript(startScriptDir, [JAVA_OPTS: '', JAVA_HOME: invalidJavaHome.canonicalPath], outputFile)

        then:
        def scriptOutput = outputFile.text
        scriptOutput.readLines().contains("ERROR: JAVA_HOME is set to an invalid directory: ${invalidJavaHome.canonicalPath}".toString())
        // The script must stop after the error rather than falling through to :execute and
        // trying to launch the missing java.exe, which prints "cannot find the path/file
        // specified".
        !scriptOutput.contains('cannot find the')
    }

    @Requires(OsTestPreconditions.Windows)
    @Issue("https://github.com/gradle/gradle/issues/38082")
    def "Windows start script fails cleanly when no 'java' command can be found"() {
        given:
        def startScriptDir = file('build/install/sample/bin')
        def outputFile = file('script-output.txt')

        when:
        succeeds('installDist')
        runViaWindowsStartScript(startScriptDir, [JAVA_OPTS: '', JAVA_HOME: '', PATH: ''], outputFile)

        then:
        def scriptOutput = outputFile.text
        scriptOutput.contains("ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH")
        // The script must stop here, not fall through to :findJavaFromJavaHome (which would print
        // the invalid-directory message) and then :execute.
        !scriptOutput.contains('ERROR: JAVA_HOME is set to an invalid directory')
        !scriptOutput.contains('cannot find the')
    }

    @Requires(OsTestPreconditions.Windows)
    @Issue("https://github.com/gradle/gradle/issues/10463")
    def "Windows start script exit code drives conditional operators on success"() {
        given:
        def startScriptDir = file('build/install/sample/bin')
        def outputFile = file('script-output.txt')

        when:
        succeeds('installDist')
        runViaWindowsStartScript(
            startScriptDir,
            [JAVA_OPTS: ''],
            outputFile,
            'sample.bat && echo OPERATOR-SAW-SUCCESS || echo OPERATOR-SAW-FAILURE'
        )

        then:
        def scriptOutput = outputFile.text
        scriptOutput.contains('OPERATOR-SAW-SUCCESS')
        !scriptOutput.contains('OPERATOR-SAW-FAILURE')
    }

    @Requires(OsTestPreconditions.Windows)
    @Issue("https://github.com/gradle/gradle/issues/10463")
    def "Windows start script exit code drives conditional operators on failure"() {
        given:
        def startScriptDir = file('build/install/sample/bin')
        def outputFile = file('script-output.txt')
        def invalidJavaHome = file('invalid-java-home')

        when:
        succeeds('installDist')
        runViaWindowsStartScript(
            startScriptDir,
            [JAVA_OPTS: '', JAVA_HOME: invalidJavaHome.canonicalPath],
            outputFile,
            'sample.bat && echo OPERATOR-SAW-SUCCESS || echo OPERATOR-SAW-FAILURE'
        )

        then:
        def scriptOutput = outputFile.text
        scriptOutput.contains('OPERATOR-SAW-FAILURE')
        !scriptOutput.contains('OPERATOR-SAW-SUCCESS')
    }

    ExecutionResult runViaUnixStartScript(TestFile startScriptDir) {
        buildFile << """
task execStartScript(type: Exec) {
    workingDir '$startScriptDir.canonicalPath'
    commandLine './sample'
    environment JAVA_OPTS: ''
}
"""
        return succeeds('execStartScript')
    }

    ExecutionResult runViaUnixStartScriptWithJavaHome(String javaHome) {
        TestFile startScriptDir = file('build/install/sample/bin')

        buildFile << """
task execStartScript(type: Exec) {
    workingDir '$startScriptDir.canonicalPath'
    commandLine './sample'
    environment JAVA_HOME: "$javaHome"
    environment JAVA_OPTS: ''
}
"""
        return succeeds('execStartScript')
    }

    ExecutionResult runViaWindowsStartScript(
        TestFile startScriptDir,
        Map<String, String> environment = [JAVA_OPTS: ''],
        TestFile outputFile = null,
        String command = 'sample.bat'
    ) {
        String envLines = environment.collect { name, value ->
            value.isEmpty()
                ? "environment.keySet().removeIf { it.equalsIgnoreCase('${name}') }"
                : "environment '${name}', '${escapeForGroovy(value)}'"
        }.join('\n')
        // When an output file is given we expect a possibly non-zero exit, so ignore it and
        // redirect the script's combined output to a file the test can read back.
        String captureLines = outputFile == null ? '' :
            """
            ignoreExitValue = true
            standardOutput = new FileOutputStream(file('${outputFile.name}'))
            errorOutput = standardOutput
            """
        buildFile <<
            """
            task execStartScript(type: Exec) {
                workingDir '${escapeForGroovy(startScriptDir.canonicalPath)}'
                commandLine '${escapeForGroovy(resolveCmdExe())}', '/d', '/c', '${escapeForGroovy(command)}'
                $envLines
                $captureLines
            }
            """
        return succeeds('execStartScript')
    }

    /**
     * Do a full resolution of {@code cmd.exe} to avoid any issues with the PATH environment variable being modified by the test.
     *
     * @return the full path to {@code cmd.exe}
     */
    private static String resolveCmdExe() {
        String comSpec = System.getenv('ComSpec')
        if (comSpec) {
            return comSpec
        }
        String systemRoot = System.getenv('SystemRoot') ?: 'C:\\Windows'
        return "$systemRoot\\System32\\cmd.exe"
    }

    private static String escapeForGroovy(String path) {
        return path.replaceAll('\\\\', '\\\\\\\\')
    }

    def "compile only dependencies are not included in distribution"() {
        given:
        mavenRepo.module('org.gradle.test', 'compile', '1.0').publish()
        mavenRepo.module('org.gradle.test', 'compileOnly', '1.0').publish()

        and:
        buildFile << """
repositories {
    maven { url = '$mavenRepo.uri' }
}

dependencies {
    implementation 'org.gradle.test:compile:1.0'
    compileOnly 'org.gradle.test:compileOnly:1.0'
}
"""

        when:
        run "installDist"

        then:
        file('build/install/sample/lib').allDescendants() == ['sample.jar', 'compile-1.0.jar', 'sample-classpath.jar'] as Set
    }

    def "executables can be placed at the root of the distribution"() {
        given:
        buildFile << """
application.executableDir = ''
"""
        when:
        run "installDist"

        then:
        file('build/install/sample/sample').exists()
        file('build/install/sample/sample.bat').exists()

        when:
        runViaStartScript(file('build/install/sample'))

        then:
        outputContains("Hello World")
    }

    def "executables can be placed in a custom directory"() {
        given:
        buildFile << """
application.executableDir = 'foo/bar'
"""
        when:
        run "installDist"

        then:
        file('build/install/sample/foo/bar/sample').exists()
        file('build/install/sample/foo/bar/sample.bat').exists()

        when:
        runViaStartScript(file('build/install/sample/foo/bar'))

        then:
        outputContains("Hello World")
    }

    def "includes transitive implementation dependencies in distribution"() {
        given:
        mavenRepo.module('org.gradle.test', 'implementation', '1.0').publish()
        createDirs("utils", "core")
        settingsFile << """
            include 'utils', 'core'
            gradle.lifecycle.beforeProject {
                repositories {
                    maven { url = '$mavenRepo.uri' }
                }
            }
        """
        buildFile << '''
            apply plugin: 'java'
            apply plugin: 'application'

            dependencies {
               implementation project(':utils')
            }
        '''
        file('utils/build.gradle') << '''
            apply plugin: 'java-library'

            dependencies {
                api project(':core')
            }
        '''
        file('core/build.gradle') << '''
            apply plugin: 'java-library'

            dependencies {
                implementation 'org.gradle.test:implementation:1.0'
            }
        '''

        when:
        run "installDist"

        then:
        file('build/install/sample/lib').allDescendants() == ['sample-classpath.jar', 'sample.jar', 'utils.jar', 'core.jar', 'implementation-1.0.jar'] as Set

        and:
        unixClasspath('sample') == ['sample.jar', 'utils.jar', 'core.jar', 'implementation-1.0.jar'] as Set
        windowsClasspath('sample') == ['sample-classpath.jar'] as Set
    }

    def "Windows launcher uses the full classpath when the classpath jar convention is unset"() {
        given:
        buildFile << """
            startScripts {
                windowsClasspathJar.unsetConvention()
            }
        """

        when:
        succeeds("installDist")

        then:
        file('build/install/sample/lib').allDescendants() == ['sample.jar'] as Set
        windowsClasspath('sample') == ['sample.jar'] as Set
    }

    @Issue("https://github.com/gradle/gradle/issues/39732")
    def "Windows launcher uses a relative manifest classpath beyond the batch command length limit"() {
        given:
        def names = (1..200).collect { "dependency-number-#$it-with-a-very-long-name.jar".toString() }
        names.each { name ->
            file(name).withOutputStream { stream ->
                new JarOutputStream(stream).withCloseable { jar ->
                    if (name == names.last()) {
                        jar.putNextEntry(new JarEntry("last.txt"))
                    }
                }
            }
        }
        file("extra-classes").mkdirs()
        buildFile << """
            dependencies {
                runtimeOnly files(${names.inspect()}, "extra-classes")
            }
        """

        when:
        succeeds("installDist")

        then:
        windowsClasspath('sample') == ['sample-classpath.jar'] as Set
        def jar = file('build/install/sample/lib/sample-classpath.jar')
        def entries = new JarFile(jar).withCloseable { archive ->
            assert archive.size() == 1
            archive.manifest.mainAttributes.getValue('Class-Path')
        }
        entries.length() > 8191
        entries.split(' ').collect { new URI(it).path } == ['sample.jar'] + names + ['extra-classes/']
        // ensure classpath is all there: find last.txt
        def jarClassLoader = new URLClassLoader([jar.toURI().toURL()] as URL[], (ClassLoader) null)
        def resource = jarClassLoader.withCloseable { loader ->
            loader.getResource('last.txt')
        }
        resource != null

        when:
        runViaStartScript()

        then:
        outputContains("Hello World!")
    }

    def "includes transitive runtime dependencies in runtime classpath"() {
        given:
        mavenRepo.module('org.gradle.test', 'implementation', '1.0').publish()
        createDirs("utils", "core", "foo", "bar")
        settingsFile << """
            include 'utils', 'core', 'foo', 'bar'
            gradle.lifecycle.beforeProject {
                apply plugin: 'java'
                repositories {
                    maven { url = '$mavenRepo.uri' }
                }
            }
        """
        buildFile << '''
            apply plugin: 'java'
            apply plugin: 'application'

            dependencies {
               implementation project(':utils')
            }

            task printRunClasspath {
                def runClasspath = run.classpath
                doLast {
                    println runClasspath.collect{ it.name }.join(',')
                }
            }

        '''
        file('utils/build.gradle') << '''
            apply plugin: 'java-library'

            dependencies {
               api project(':core')
               runtimeOnly project(':foo')
            }
        '''
        file('core/build.gradle') << '''
apply plugin: 'java-library'

dependencies {
    implementation 'org.gradle.test:implementation:1.0'
    runtimeOnly project(':bar')
}
        '''

        when:
        run "printRunClasspath"

        then:
        outputContains('utils.jar,core.jar,foo.jar,implementation-1.0.jar,bar.jar')
    }

    def "includes transitive implementation dependencies in test runtime classpath"() {
        given:
        mavenRepo.module('org.gradle.test', 'implementation', '1.0').publish()
        createDirs("utils", "core", "foo", "bar")
        settingsFile << """
            include 'utils', 'core', 'foo', 'bar'
            gradle.lifecycle.beforeProject {
                apply plugin: 'java'
                repositories {
                    maven { url = '$mavenRepo.uri' }
                }
            }
        """
        buildFile << '''
            apply plugin: 'java'
            apply plugin: 'application'

            dependencies {
               implementation project(':utils')
            }

            task printTestClasspath {
                def testClasspath = test.classpath
                doLast {
                    println testClasspath.collect{ it.name }.join(',')
                }
            }

        '''
        file('utils/build.gradle') << '''
            apply plugin: 'java-library'

            dependencies {
                api project(':core')
                runtimeOnly project(':foo')
            }
        '''
        file('core/build.gradle') << '''
apply plugin: 'java-library'

dependencies {
    implementation 'org.gradle.test:implementation:1.0'
    runtimeOnly project(':bar')
}
        '''

        when:
        run "printTestClasspath"

        then:
        outputContains('utils.jar,core.jar,foo.jar,implementation-1.0.jar,bar.jar')
    }

    private Set<String> unixClasspath(String baseName) {
        String[] lines = file("build/install/$baseName/bin/$baseName")
        (lines.find { it.startsWith 'CLASSPATH=' } - 'CLASSPATH=').split(':').collect([] as Set) { it - '$APP_HOME/lib/' }
    }

    private Set<String> windowsClasspath(String baseName) {
        String[] lines = file("build/install/$baseName/bin/${baseName}.bat")
        (lines.find { it.startsWith 'set CLASSPATH=' } - 'set CLASSPATH=').split(';').collect([] as Set) { it - '%APP_HOME%\\lib\\' }
    }

    @Issue("https://github.com/gradle/gradle/issues/21505")
    def "run task honors applicationDefaultJvmArgs"() {
        given:
        buildFile """
            application.applicationDefaultJvmArgs = ['-DFOO=42']
        """
        when:
        succeeds 'run'

        then:
        outputContains 'FOO: 42'
    }

    def "can use APP_HOME in DEFAULT_JVM_OPTS with custom start script"() {
        given:
        buildFile << """
application.applicationDefaultJvmArgs = ["-DappHomeSystemProp=REPLACE_THIS_WITH_APP_HOME"]

startScripts {
    doLast {
        unixScript.text = unixScript.text.replace("REPLACE_THIS_WITH_APP_HOME", "'\\\$APP_HOME'")
        windowsScript.text = windowsScript.text.replace("REPLACE_THIS_WITH_APP_HOME", '%APP_HOME%')
    }
}
"""

        when:
        succeeds('installDist')

        and:
        runViaStartScript()

        then:
        outputContains("App Home: ${file('build/install/sample').absolutePath}")
    }

    ExecutionResult runViaStartScript(TestFile startScriptDir = file('build/install/sample/bin')) {
        OperatingSystem.current().isWindows() ? runViaWindowsStartScript(startScriptDir) : runViaUnixStartScript(startScriptDir)
    }

    @Requires(OsTestPreconditions.NotWindows)
    // This test already fails silently on Windows, but adding an explicit check for the existence of xargs made it fail explicitly.
    def "can run under posix sh environment"() {
        buildFile << """
task execStartScript(type: Exec) {
    workingDir 'build/install/sample/bin'
    commandLine 'sh', 'sample'
}
"""
        when:
        succeeds('installDist')
        then:
        succeeds("execStartScript")
    }

    // Paths to cygpath are only available when running under the embedded executor
    @Requires([OsTestPreconditions.Windows, TestExecutionPreconditions.IsEmbeddedExecutor])
    def "can pass absolute Unix-like paths to script on Windows"() {
        file("run.sh") << '''#!/bin/sh
# convert paths into absolute Unix-like paths
BUILD_FILE=$(cygpath --absolute --unix build.gradle)
SRC_DIR=$(cygpath --absolute --unix src)
# pass them to the generated start script
build/install/sample/bin/sample "$BUILD_FILE" "$SRC_DIR"
'''
        buildFile << """
task execStartScript(type: Exec) {
    commandLine 'cmd.exe', '/d', '/c', 'sh', 'run.sh'
}
"""
        when:
        succeeds('installDist')

        then:
        succeeds("execStartScript")

        and:
        // confirm that the arguments were converted back to Windows-like paths (using forward slashes instead of backslashes)
        outputContains("Args: [${buildFile.absolutePath.replace('\\', '/')}, ${file("src").absolutePath.replace('\\', '/')}]")
    }

    private void createSampleProjectSetup() {
        createMainClass()
        populateBuildFile()
        populateSettingsFile()
    }

    private void createMainClass() {
        generateMainClass """
            System.out.println("Args: " + java.util.Arrays.asList(args));
            System.out.println("App Home: " + System.getProperty("appHomeSystemProp"));
            System.out.println("App PID: " + java.lang.management.ManagementFactory.getRuntimeMXBean().getName().split("@")[0]);
            System.out.println("FOO: " + System.getProperty("FOO"));
            System.out.println("Hello World!");
        """
    }

    private void generateMainClass(String mainMethodBody) {
        file('src/main/java/org/gradle/test/Main.java').text = """
package org.gradle.test;

public class Main {
    public static void main(String[] args) {
        $mainMethodBody
    }
}
"""
    }

    private void populateBuildFile() {
        buildFile << """
apply plugin: 'application'

application {
    mainClass = 'org.gradle.test.Main'
}
"""
    }

    private void configureMainModule() {
        file("src/main/java/module-info.java") << "module org.gradle.test.main { requires java.management; }"
        buildFile << """
application {
    mainModule.set('org.gradle.test.main')
}
"""
    }

    private void populateSettingsFile() {
        settingsFile << """
rootProject.name = 'sample'
"""
    }

    private File assertGeneratedUnixStartScript(String filename = 'sample') {
        File startScript = getGeneratedStartScript(filename)
        assert startScript.exists()
        assert startScript.canRead()
        assert startScript.canExecute()
        startScript
    }

    private File assertGeneratedWindowsStartScript(String filename = 'sample.bat') {
        File startScript = getGeneratedStartScript(filename)
        assert startScript.exists()
        startScript
    }

    private File getGeneratedStartScript(String filename) {
        File scriptOutputDir = file('build/scripts')
        new File(scriptOutputDir, filename)
    }

    @Issue("https://github.com/gradle/gradle/issues/1923")
    def "not up-to-date if classpath changes"() {
        given:
        succeeds("startScripts")

        when:
        buildFile << """
            // Set a version so the jar is created with a different name
            // This should cause us to regenerated the script
            version = "3.0"
        """

        and:
        succeeds("startScripts")

        then:
        executedAndNotSkipped(":startScripts")

        and:
        succeeds("startScripts")

        then:
        skipped(":startScripts")
    }

    def "start script generation depends on jar creation"() {
        when:
        succeeds('startScripts')

        then:
        executed ":processResources", ":classes", ":jar"
    }

    @Issue("https://github.com/gradle/gradle/issues/4627")
    @Requires(OsTestPreconditions.NotWindows)
    def "distribution not in root directory has correct permissions set"() {
        given:
        buildFile << """
            distributions {
                main {
                    contents {
                        into "/not-the-root"
                    }
                }
            }
        """

        when:
        succeeds("installDist")

        then:
        file('build/install/sample/').allDescendants() == ["not-the-root/bin/sample", "not-the-root/bin/sample.bat", "not-the-root/lib/sample.jar", "not-the-root/lib/sample-classpath.jar"] as Set
        assert file("build/install/sample/not-the-root/bin/sample").permissions == "rwxr-xr-x"
    }

    def "runs the classes folder for traditional applications"() {
        when:
        succeeds("run")

        then:
        executed(':compileJava', ':processResources', ':classes', ':run')
    }

    @Requires(JdkVersionTestPreconditions.Jdk9OrLater)
    def "runs the jar for modular applications"() {
        given:
        configureMainModule()

        when:
        succeeds("run")

        then:
        executed(':compileJava', ':processResources', ':classes', ':jar', ':run')
    }

    @Issue("https://github.com/gradle/gradle-private/issues/3386")
    @Requires(OsTestPreconditions.Unix)
    def "does not execute code in user-set environment variable"() {
        when:
        succeeds('installDist')

        then:
        file('build/install/sample').exists()

        when:
        def exploit = file("i-do-whatever-i-want")
        assert !exploit.exists()

        buildFile << """
            task execStartScript(type: Exec) {
                workingDir 'build/install/sample/bin'
                commandLine './sample'
                environment ${envVar}: '`\$(touch "${exploit.absolutePath}")`'
            }
        """
        fails('execStartScript')

        then:
        result.assertTaskScheduled(":execStartScript")
        !exploit.exists()

        where:
        envVar << ["JAVA_OPTS", "SAMPLE_OPTS"]
    }

    @Requires(OsTestPreconditions.Unix)
    def "environment variables can have spaces in their values"() {
        when:
        succeeds('installDist')

        then:
        file('build/install/sample').exists()

        when:
        buildFile << """
            task execStartScript(type: Exec) {
                workingDir 'build/install/sample/bin'
                commandLine './sample'
                environment ${envVar}: '-DFOO="with a space"'
            }
        """
        succeeds('execStartScript')

        then:
        outputContains("FOO: with a space")

        where:
        envVar << ["JAVA_OPTS", "SAMPLE_OPTS"]
    }

    @Requires(OsTestPreconditions.Unix)
    def "environment variables can have spaces in their values that should be treated as separate tokens"() {
        when:
        succeeds('installDist')

        then:
        file('build/install/sample').exists()

        when:
        buildFile << """
            task execStartScript(type: Exec) {
                workingDir 'build/install/sample/bin'
                commandLine './sample'
                environment ${envVar}: '-DNOTFOO "-DFOO=with a space"'
            }
        """
        succeeds('execStartScript')

        then:
        outputContains("FOO: with a space")

        where:
        envVar << ["JAVA_OPTS", "SAMPLE_OPTS"]
    }

    @Requires(OsTestPreconditions.Unix)
    def "environment variables that do not have spaces in their values that should be treated as separate tokens"() {
        when:
        succeeds('installDist')

        then:
        file('build/install/sample').exists()

        when:
        buildFile << """
            task execStartScript(type: Exec) {
                workingDir 'build/install/sample/bin'
                commandLine './sample'
                environment ${envVar}: '-DNOTFOO -DFOO="withoutspaces"'
            }
        """
        succeeds('execStartScript')

        then:
        outputContains("FOO: withoutspaces")

        where:
        envVar << ["JAVA_OPTS", "SAMPLE_OPTS"]
    }

    @Requires(OsTestPreconditions.Unix)
    def "environment variables that do not have spaces in their values that should be treated as one token"() {
        when:
        succeeds('installDist')

        then:
        file('build/install/sample').exists()

        when:
        buildFile << """
            task execStartScript(type: Exec) {
                workingDir 'build/install/sample/bin'
                commandLine './sample'
                environment ${envVar}: '-DFOO=withoutspaces'
            }
        """
        succeeds('execStartScript')

        then:
        outputContains("FOO: withoutspaces")

        where:
        envVar << ["JAVA_OPTS", "SAMPLE_OPTS"]
    }

    @Issue("https://github.com/gradle/gradle/issues/34069")
    def "Treat template as input for incremental build"() {
        given:
        buildFile.delete()
        buildKotlinFile << """
            tasks.register<CreateStartScripts>("foo") {
                applicationName = "foo"
                outputDir = temporaryDir
                (unixStartScriptGenerator as TemplateBasedScriptGenerator).template = resources.text.fromFile("foo.txt")
                (windowsStartScriptGenerator as TemplateBasedScriptGenerator).template = resources.text.fromFile("foo.txt")
            }
        """
        when:
        file('foo.txt') << '42'
        succeeds('foo')

        then:
        file('build/tmp/foo/foo').text=='42'
        file('build/tmp/foo/foo.bat').text=='42'

        when:
        file('foo.txt').text = '43'
        succeeds('foo')

        then:
        file('build/tmp/foo/foo').text=='43'
        file('build/tmp/foo/foo.bat').text=='43'
    }
}
