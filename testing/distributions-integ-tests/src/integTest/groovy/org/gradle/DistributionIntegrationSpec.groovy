/*
 * Copyright 2010 the original author or authors.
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

package org.gradle

import groovy.json.JsonSlurper
import org.apache.commons.io.IOUtils
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.test.fixtures.archive.JarTestFixture
import org.gradle.test.fixtures.file.TestFile
import org.gradle.util.GradleVersion
import org.gradle.util.internal.GUtil
import spock.lang.Shared

import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

import static org.hamcrest.CoreMatchers.containsString
import static org.hamcrest.CoreMatchers.equalTo
import static org.hamcrest.MatcherAssert.assertThat

abstract class DistributionIntegrationSpec extends AbstractIntegrationSpec {

    protected static final NATIVE_PLATFORM_BINARIES = 16
    // 143 stock third-party jars + the six org.gradle.xdl toolkit jars on the core runtime, the -jvm jars of
    // xdl-conventions, xdl-data, xdl-defaults, xdl-eval, xdl-schema and xdl-text.
    protected static final THIRD_PARTY_LIB_COUNT = 143 + 6

    @Shared
    String baseVersion = GradleVersion.current().baseVersion.version

    /**
     * The version recorded in the metadata of a Gradle jar - the manifest's
     * {@code Implementation-Version} and the Maven {@code pom.properties}. This is the full
     * Gradle version, so permanently published milestones and RCs stay identifiable, except that
     * the per-build timestamp of nightly/snapshot builds is replaced with "SNAPSHOT" to keep the
     * jars reproducible. Jar file names use {@link #baseVersion} instead.
     */
    @Shared
    String jarMetadataVersion = GradleVersion.current().snapshot
        ? GradleVersion.current().version.replaceFirst(/\d{14}([-+]\d{4})?/, "SNAPSHOT")
        : GradleVersion.current().version

    def coreLibsModules = [
        "ant",
        "ant-api",
        "base-asm",
        "base-diagnostics",
        "base-services",
        "base-services-groovy",
        "build-cache",
        "build-cache-base",
        "build-cache-core",
        "build-cache-local",
        "build-cache-packaging",
        "build-cache-spi",
        "build-configuration",
        "build-discovery",
        "build-discovery-impl",
        "build-discovery-reporting",
        "build-init-specs",
        "build-init-specs-api",
        "build-operations",
        "build-operations-trace",
        "build-option",
        "build-process-services",
        "build-state",
        "classloaders",
        "classpath",
        "cli",
        "client-services",
        "collections",
        "concurrent",
        "configuration-problems-base",
        "core",
        "core-api",
        "core-flow-services-api",
        "core-kotlin-extensions",
        "credentials",
        "credentials-api",
        "daemon-logging",
        "daemon-main",
        "daemon-messaging",
        "daemon-protocol",
        "daemon-server",
        "daemon-services",
        "declarative-dsl-api",
        "declarative-dsl-core",
        "declarative-dsl-evaluator",
        "declarative-dsl-provider",
        "declarative-dsl-tooling-models",
        "domain-object-collections",
        "enterprise-logging",
        "enterprise-operations",
        "enterprise-workers",
        "execution",
        "file-collections",
        "file-operations",
        "file-temp",
        "file-watching",
        "files",
        "functional",
        "gradle-cli",
        "gradle-cli-main",
        "groovy-dsl",
        "groovy-loader",
        "hashing",
        "hashing-services",
        "input-tracking",
        "installation-beacon",
        "instrumentation-agent-services",
        "instrumentation-reporting",
        "internal-instrumentation-api",
        "io",
        "java-api-extractor",
        "jvm-services",
        "launcher",
        "logging",
        "logging-api",
        "messaging",
        "model-core",
        "model-groovy",
        "model-reflect",
        "native",
        "normalization",
        "normalization-api",
        "normalization-java",
        "persistent-cache",
        "problems",
        "problems-api",
        "problems-rendering",
        "problems-reporting",
        "process-memory-services",
        "process-services",
        "process-services-api",
        "process-services-base",
        "project-features",
        "project-features-api",
        "report-rendering",
        "request-handler-worker",
        "resources",
        "resources-http",
        "runtime-api-info",
        "scoped-persistent-cache",
        "serialization",
        "service-lookup",
        "service-provider",
        "service-registry-builder",
        "service-registry-impl",
        "snapshots",
        "start-parameter",
        "stdlib-java-extensions",
        "stdlib-kotlin-extensions",
        "time",
        "toolchains-jvm-shared",
        "tooling-api",
        "tooling-api-provider",
        "versioned-cache",
        "worker-main",
        "worker-process-services",
        "worker-shared",
        "wrapper-shared",
        "xdl-api",
        "xdl-provider",
        "xdl-runtime",
    ]

    /**
     * The programs in tools/bin, each with a start script for Unix and one for Windows.
     */
    def toolsPrograms = [
        "xdl-fmt",
        "xdl-gradle-sync",
        "xdl-lsp",
        "xdl-lsp-client",
    ]

    /**
     * The jars in tools/lib that this build produces, by module name.
     */
    def toolsGradleModules = [
        "gradle-tooling-api-shaded",
        "gradle-xdl-lsp-extension",
        "gradle-xdl-sync",
        "gradle-xdl-tooling-models",
    ]

    /**
     * The plugins of the agent skills in tools/skills, each in the directory of its name: the Gradle skills and the
     * plugin of the XDL languages that they layer on.
     */
    def toolsSkillPlugins = [
        "xdl-gradle-lang",
        "xdl-lang",
    ]

    def forbiddenLibraries = [
        // Testing libraries are provided by the user during runtime
        // and should not be included as part of the distribution.
        "junit",
        "hamcrest",
        "ant-junit",
        "testng",
        "bsh",
        "junit-platform-launcher",
        "junit-platform-engine",
        "junit-platform-commons",
    ]

    abstract String getDistributionLabel()

    abstract int getDistributionSizeMiB()

    /**
     * Change this whenever you add or remove subprojects for distribution core modules (lib/).
     */
    int getCoreLibJarsCount() {
        coreLibsModules.size()
    }

    /**
     * Change this whenever you add or remove subprojects for distribution-packaged plugins (lib/plugins).
     */
    int getPackagedPluginsJarCount() {
        // 100 stock plugins + the XDL code generator (xdl-plugins), the built-in XDL ecosystem library
        // and carriers (xdl-common-ecosystem, xdl-plugin-development, xdl-plugin-development-plugin), and the
        // model builders of the XDL sync with their models (xdl-tooling-builders, xdl-tooling-models).
        100 + 6
    }

    /**
     * Change this whenever you add or remove subprojects for distribution java agents (lib/agents).
     */
    int getAgentJarsCount() {
        1
    }

    /**
     * Change this whenever you add or remove subprojects for distribution API jars (lib/api).
     */
    int getApiJarsCount() {
        1
    }

    /**
     * Change this if you added or removed dependencies.
     */
    int getThirdPartyLibJarsCount() {
        THIRD_PARTY_LIB_COUNT
    }

    int getLibJarsCount() {
        coreLibJarsCount + packagedPluginsJarCount + agentJarsCount + apiJarsCount + thirdPartyLibJarsCount + NATIVE_PLATFORM_BINARIES
    }

    /**
     * Change this whenever the modules of the XDL toolkit on the classpaths of the programs of tools/ change.
     */
    int getToolsXdlLibJarsCount() {
        // xdl-lsp, xdl-lsp-core, xdl-lsp-planner, xdl-lsp-editor, xdl-editor-core, xdl-editor-model, xdl-fmt-cli,
        // xdl-lsp-client, xdl-format, xdl-lsp-manifest, xdl-json, and the six libraries that lib/ holds too
        // (xdl-conventions, xdl-text, xdl-schema, xdl-data, xdl-eval, xdl-defaults).
        17
    }

    /**
     * Change this whenever the third-party libraries on the classpaths of the programs of tools/ change.
     */
    int getToolsThirdPartyLibJarsCount() {
        // LSP4J and its JSON-RPC, Gson with error_prone_annotations, the Kotlin standard library with the JetBrains
        // annotations, slf4j-api, and slf4j-nop, the binding of the sync.
        8
    }

    def "distribution size should not change too much"() {
        expect:
        def actualKB = (int) Math.ceil((double) getZip().size() / 1024)
        def expectedKB = getDistributionSizeMiB() * 1024

        int margin = buildContext.version.isSnapshot() ? 1024 : 4096 // Allow 1 MiB margin for current dev, 4 MiB for more stable releases (promotion builds)
        def message = "content needs to be verified. Current size: ${(int) (actualKB / 1024)} MiB (${actualKB} KiB). Expected size: ${getDistributionSizeMiB()} ± ${margin / 1024} MiB."

        assert actualKB <= expectedKB + margin: "Distribution is unexpectedly larger, $message"
        assert actualKB >= expectedKB - margin: "Distribution is unexpectedly smaller, $message"
    }

    def "no duplicate jar entries in distribution"() {
        given:
        def entriesByPath = zipEntries.groupBy { it.name }
        def dupes = entriesByPath.findAll { it.value.size() > 1 }

        when:
        def dupesWithCount = dupes.collectEntries { [it.key, it.value.size()] }

        then:
        dupesWithCount.isEmpty()
    }

    def "all files under lib directory are jars and properties files"() {
        given:
        def entries = libZipEntries

        when:
        def unexpectedEntries = entries.findAll { !it.name.endsWith(".jar") && !it.name.endsWith(".properties") }
        def jarNames = entries.collect { it.name }.findAll { it.endsWith(".jar") }
        def propertiesNames = entries.collect { it.name }.findAll { it.endsWith(".properties") }

        and:
        def jarsWithoutProperties = new HashSet<>(jarNames)
        for (String propertiesFile : propertiesNames) {
            String moduleName = propertiesFile - ".properties"
            String jarName = jarNames.findAll { it.startsWith(moduleName) }.min { it.size() }
            if (jarName != null) {
                // Some properties files don't have a corresponding jar, like those representing
                // platforms/BOMs, or those representing parent components of KMP multi-platform components.
                jarsWithoutProperties.remove(jarName)
            }
        }

        then:
        unexpectedEntries.isEmpty()
        jarsWithoutProperties.isEmpty()
    }

    def "no additional jars are added to the distribution"() {
        when:
        def jarLibEntries = libZipEntries.findAll { it.name.endsWith(".jar") }

        then:
        //ME: This is not a foolproof way of checking that additional jars have not been accidentally added to the distribution
        //but should be good enough. If this test fails for you and you did not intend to add new jars to the distribution
        //then there is something to be fixed. If you intentionally added new jars to the distribution and this is now failing please
        //accept my sincere apologies that you have to manually bump the numbers here.
        assert jarLibEntries.size() == libJarsCount, """
            Expected ${libJarsCount} jars in lib directory but found ${jarLibEntries.size()}.
            Please review the jar entries and update the expectation.
            Jar entries found:
            ${jarLibEntries.collect { it.name }}
        """
    }

    def "does not contain forbidden libs"() {
        when:
        def jarLibEntries = libZipEntries.findAll { it.name.endsWith(".jar") }

        then:
        def forbiddenLibs = jarLibEntries.findAll { entry ->
            def name = entry.name.substring(entry.name.lastIndexOf('/') + 1)
            forbiddenLibraries.any { name.startsWith(it) }
        }
        assert forbiddenLibs.isEmpty() : """
            Found forbidden libraries in the distribution:
            ${forbiddenLibs.collect { it.name }}
        """
    }

    protected List<? extends ZipEntry> getLibZipEntries() {
        zipEntries.findAll { !it.isDirectory() && it.name.tokenize("/")[1] == "lib" }
    }

    protected List<? extends ZipEntry> getZipEntries() {
        ZipFile zipFile = new ZipFile(zip)
        try {
            zipFile.entries().toList()
        } finally {
            zipFile.close()
        }
    }

    protected TestFile unpackDistribution(type = getDistributionLabel(), TestFile into = testDirectory) {
        TestFile zip = getZip(type)
        zip.usingNativeTools().unzipTo(into)
        assert into.listFiles().size() == 1
        into.listFiles()[0]
    }

    protected TestFile getZip(String type = getDistributionLabel()) {
        switch (type) {
            case 'bin':
                buildContext.binDistribution
                break
            case 'all':
                buildContext.allDistribution
                break
            case 'docs':
                buildContext.docsDistribution
                break
            case 'src':
                buildContext.srcDistribution
                break
            default:
                throw new RuntimeException("Unknown distribution type '$type'")
        }
    }

    protected void checkMinimalContents(TestFile contentsDir) {
        // Check it can be executed

        def directory = executer.inDirectory(contentsDir)
        directory.usingExecutable('bin/gradle').withTasks("help").run()

        // Scripts
        contentsDir.file('bin/gradle').assertIsFile()
        contentsDir.file('bin/gradle.bat').assertIsFile()

        // Top level files
        contentsDir.file('LICENSE').assertIsFile()

        // Core libs
        def coreLibs = contentsDir.file("lib").listFiles().findAll {
            it.name.startsWith("gradle-")
                && !it.name.startsWith("gradle-api-metadata")
                && !it.name.startsWith("gradle-kotlin-dsl")
                && !it.name.startsWith("gradle-fileevents")
                && it.name.endsWith(".jar")
        }

        def prefixedCoreLibNames = coreLibsModules.collect { "gradle-$it" }
        def expectedCoreLibs = prefixedCoreLibNames.toSet()
        def actualCoreLibs = coreLibs.collect { it.name - "-${baseVersion}.jar" }.toSet()

        def unknownCoreLibs = (actualCoreLibs - expectedCoreLibs).sort()
        def missingCoreLibs = (expectedCoreLibs - actualCoreLibs).sort()

        verifyAll {
            unknownCoreLibs == []
            missingCoreLibs == []
        }

        assert (prefixedCoreLibNames.clone().sort() == prefixedCoreLibNames) : "coreLibsFileNames has be sorted"
        coreLibs.each { assertIsGradleJar(it) }

        def toolingApiJar = contentsDir.file("lib/gradle-tooling-api-${baseVersion}.jar")
        toolingApiJar.assertIsFile()
        assert toolingApiJar.length() < 610 * 1024 // tooling api jar is the small plain tooling api jar version and not the fat jar.

        // Kotlin DSL
        assertIsGradleJar(contentsDir.file("lib/gradle-kotlin-dsl-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/gradle-kotlin-dsl-extensions-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/gradle-kotlin-dsl-shared-runtime-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/gradle-kotlin-dsl-tooling-models-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-kotlin-dsl-provider-plugins-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-kotlin-dsl-tooling-builders-${baseVersion}.jar"))

        // XDL sync
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-xdl-tooling-models-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-xdl-tooling-builders-${baseVersion}.jar"))

        // Plugins
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-dependency-management-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-version-control-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-ide-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-scala-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-code-quality-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-antlr-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-maven-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-signing-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-ear-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-platform-native-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-ide-native-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-language-native-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-platform-jvm-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-language-jvm-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-language-java-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-language-groovy-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-enterprise-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-ant-impl-${baseVersion}.jar"))
        assertIsGradleJar(contentsDir.file("lib/plugins/gradle-ant-worker-${baseVersion}.jar"))

        // Agents
        assertIsGradleJar(contentsDir.file("lib/agents/gradle-instrumentation-agent-${baseVersion}.jar"))

        // Public API
        assertIsGradleJar(contentsDir.file("lib/api/gradle-public-api-legacy-${baseVersion}.jar"))

        // Docs
        contentsDir.file('README').assertIsFile()

        // Others
        assertIsGradleApiMetadataJar(contentsDir.file("lib/gradle-api-metadata-${baseVersion}.jar"))

        // Jars that must not be shipped
        assert !contentsDir.file("lib/tools.jar").exists()
        assert !contentsDir.file("lib/plugins/tools.jar").exists()

        checkToolsContents(contentsDir)
    }

    /**
     * Checks tools/, the programs that editors and agents run outside Gradle: their start scripts in tools/bin, executable
     * in the zip, and their classpaths in tools/lib, which the programs share and where each jar is once.
     */
    protected void checkToolsContents(TestFile contentsDir) {
        def binDir = contentsDir.file("tools/bin")
        def libDir = contentsDir.file("tools/lib")

        // Start scripts
        assert binDir.list().toList().sort() == toolsPrograms.collectMany { [it, "${it}.bat".toString()] }.sort()
        def rootFolder = contentsDir.name
        def zipModes = unixModesOfZipEntries()
        toolsPrograms.each { program ->
            ["tools/bin/$program", "tools/bin/${program}.bat"].each { path ->
                def mode = zipModes["$rootFolder/$path".toString()]
                assert mode != null && (mode & 0111) == 0111: "$path is not executable in the zip (mode ${mode == null ? 'none' : Integer.toOctalString(mode)})"
            }
        }

        // Jars
        def jarNames = libDir.list().toList()
        assert jarNames.every { it.endsWith(".jar") }
        def gradleJarNames = jarNames.findAll { it.startsWith("gradle-") }
        def xdlJarNames = (jarNames - gradleJarNames).findAll { isXdlToolkitJar(libDir.file(it)) }
        def thirdPartyJarNames = jarNames - gradleJarNames - xdlJarNames
        verifyAll {
            gradleJarNames.collect { it - "-${baseVersion}.jar" }.sort() == toolsGradleModules
            xdlJarNames.size() == toolsXdlLibJarsCount
            thirdPartyJarNames.size() == toolsThirdPartyLibJarsCount
        }
        gradleJarNames.each { assertIsGradleJar(libDir.file(it)) }

        // Each program's start scripts list jars of tools/lib, and every jar of tools/lib is on a program's classpath
        Map<String, List<String>> classpaths = toolsPrograms.collectEntries { program ->
            def unixClasspath = startScriptClasspath(binDir.file(program), 'CLASSPATH=', ':', '$APP_HOME/lib/')
            def windowsClasspath = startScriptClasspath(binDir.file("${program}.bat"), 'set CLASSPATH=', ';', '%APP_HOME%\\lib\\')
            assert unixClasspath == windowsClasspath
            [program, unixClasspath]
        }
        assert classpaths.values().flatten().toSet() == jarNames.toSet()

        // The language server finds its extensions on its classpath with ServiceLoader
        def serverExtensions = ["xdl-lsp-planner", "xdl-lsp-editor", "gradle-xdl-lsp-extension"]
        assert serverExtensions.every { extension -> classpaths["xdl-lsp"].any { it.startsWith("${extension}-") } }
        // Only the sync takes the Tooling API, as its shaded jar, and binds slf4j
        assert classpaths.findAll { program, jars -> jars.any { it.startsWith("gradle-tooling-api") } }.keySet() == ["xdl-gradle-sync"] as Set
        assert classpaths.findAll { program, jars -> jars.any { it.startsWith("slf4j-nop-") } }.keySet() == ["xdl-gradle-sync"] as Set

        checkToolsSkills(contentsDir, zipModes)
    }

    /**
     * Checks tools/skills, the agent skills that use the programs of tools/: one marketplace file that lists the plugins of
     * the directory, each plugin with its manifest, and no evals, which hold the expected answers of the skills' evals.
     */
    protected void checkToolsSkills(TestFile contentsDir, Map<String, Integer> zipModes) {
        def skillsDir = contentsDir.file("tools/skills")
        def json = new JsonSlurper()

        // The marketplace file lists exactly the plugins of the directory, each at its directory
        assert skillsDir.list().toList().sort() == ([".claude-plugin"] + toolsSkillPlugins).sort()
        def marketplace = json.parse(skillsDir.file(".claude-plugin/marketplace.json")) as Map
        assert marketplace.name == "xdl-gradle"
        def entries = marketplace.plugins as List<Map>
        assert entries.collect { it.name }.sort() == toolsSkillPlugins
        entries.each { entry -> assert entry.source == "./${entry.name}".toString() }

        // Each plugin has its manifest, under the name of its marketplace entry
        Map<String, Map> manifests = toolsSkillPlugins.collectEntries { plugin ->
            def manifest = json.parse(skillsDir.file("$plugin/.claude-plugin/plugin.json")) as Map
            assert manifest.name == plugin
            [plugin, manifest]
        }
        // The Gradle skills depend on xdl-lang, which the marketplace resolves among its own plugins
        assert manifests["xdl-gradle-lang"].dependencies == ["xdl-lang"]

        // The two Gradle skills, and no evals in any plugin
        assert skillsDir.file("xdl-gradle-lang/skills").list().toList().sort() == ["xdl-gradle-authoring", "xdl-gradle-plugin-authoring"]
        ["xdl-gradle-authoring", "xdl-gradle-plugin-authoring"].each { skill ->
            skillsDir.file("xdl-gradle-lang/skills/$skill/SKILL.md").assertIsFile()
        }
        def evalsPaths = skillsDir.allDescendants().findAll { it.tokenize("/").contains("evals") }
        assert evalsPaths.isEmpty()

        // xdl-lang, with its skill, its license and the hooks that start the language server, executable in the zip
        skillsDir.file("xdl-lang/skills/xdl-authoring/SKILL.md").assertIsFile()
        skillsDir.file("xdl-lang/LICENSE").assertIsFile()
        skillsDir.file("xdl-lang/hooks/hooks.json").assertIsFile()
        def hookScripts = skillsDir.file("xdl-lang/hooks").list().findAll { it.endsWith(".sh") }
        assert !hookScripts.isEmpty()
        def rootFolder = contentsDir.name
        hookScripts.each { script ->
            def path = "tools/skills/xdl-lang/hooks/$script"
            def mode = zipModes["$rootFolder/$path".toString()]
            assert mode != null && (mode & 0111) == 0111: "$path is not executable in the zip (mode ${mode == null ? 'none' : Integer.toOctalString(mode)})"
        }
    }

    protected static List<String> startScriptClasspath(TestFile script, String prefix, String separator, String libDirPrefix) {
        def line = script.readLines().find { it.startsWith(prefix) }
        assert line != null: "no classpath in $script"
        (line - prefix).split(separator).collect { entry ->
            assert entry.startsWith(libDirPrefix): "$script lists $entry outside tools/lib"
            entry - libDirPrefix
        }
    }

    /**
     * A jar of the XDL toolkit, whose classes are in the package {@code xdl} or below it.
     */
    protected static boolean isXdlToolkitJar(File jar) {
        new ZipFile(jar).withCloseable { zip ->
            zip.entries().toList().any { it.name.startsWith("xdl/") && it.name.endsWith(".class") }
        }
    }

    protected Map<String, Integer> unixModesOfZipEntries() {
        def zipFile = new org.apache.tools.zip.ZipFile(zip)
        try {
            zipFile.entries.toList().collectEntries { [it.name, it.unixMode] }
        } finally {
            zipFile.close()
        }
    }

    protected static void assertDocsExist(TestFile contentsDir, String version) {
        // Javadoc
        contentsDir.file('docs/javadoc/index.html').assertIsFile()
        contentsDir.file('docs/javadoc/index.html').assertContents(containsString("Gradle API ${GradleVersion.version(version).baseVersion.version}"))
        contentsDir.file('docs/javadoc/org/gradle/api/Project.html').assertIsFile()

        // Userguide
        contentsDir.file('docs/userguide/userguide.html').assertIsFile()
        contentsDir.file('docs/userguide/userguide.html').assertContents(containsString("Gradle User Manual</h1>"))
        contentsDir.file('docs/userguide/userguide_single.html').assertIsFile()
        contentsDir.file('docs/userguide/userguide_single.html').assertContents(containsString("<h1>Gradle User Manual: Version ${version}</h1>"))

        // DSL reference
        contentsDir.file('docs/dsl/index.html').assertIsFile()
        contentsDir.file('docs/dsl/index.html').assertContents(containsString("<title>Gradle DSL Version ${version}</title>"))
    }

    /**
     * The Maven groupId a distribution jar declares, in both its manifest and its pom.properties.
     * Almost every jar is built by a project under {@code org.gradle}. The public API ABI jar is
     * the exception: {@code :distributions-full} takes it from {@code :public-api}, which uses
     * {@code org.gradle.experimental} - the group naming the capability that dependency requests.
     */
    protected static String expectedGroupFor(String artifactId) {
        artifactId == 'gradle-public-api-legacy' ? 'org.gradle.experimental' : 'org.gradle'
    }

    protected void assertIsGradleJar(TestFile jar) {
        jar.assertIsFile()
        def artifactId = jar.name - "-${baseVersion}.jar"
        assertThat(jar.name, jar.manifest.mainAttributes.getValue('Implementation-Version'), equalTo(jarMetadataVersion))
        assertThat(jar.name, jar.manifest.mainAttributes.getValue('Implementation-Title'), equalTo('Gradle'))
        // Vendor evidence, so scanners reading only the manifest can identify the artifact.
        assertThat(jar.name, jar.manifest.mainAttributes.getValue('Implementation-Vendor'), equalTo('Gradle, Inc.'))
        assertThat(jar.name, jar.manifest.mainAttributes.getValue('Implementation-Vendor-Id'), equalTo(expectedGroupFor(artifactId)))
    }

    private static void assertIsGradleApiMetadataJar(TestFile jar) {
        new JarTestFixture(jar.canonicalFile).with {
            def apiDeclaration = GUtil.loadProperties(IOUtils.toInputStream(content("gradle-api-declaration.properties"), StandardCharsets.UTF_8))
            assert apiDeclaration.size() == 2
            assert apiDeclaration.getProperty("includes").contains(":org/gradle/api/**:")
            assert apiDeclaration.getProperty("excludes").split(":").size() == 1
        }
    }
}
