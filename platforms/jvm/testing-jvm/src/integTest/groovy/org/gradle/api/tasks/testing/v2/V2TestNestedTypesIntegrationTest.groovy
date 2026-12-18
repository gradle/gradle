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

package org.gradle.api.tasks.testing.v2

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.BuildOperationsFixture
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture

class V2TestNestedTypesIntegrationTest extends AbstractIntegrationSpec {

    private static final String V2_IMPORT = "import org.gradle.api.tasks.testing.v2.Test as V2Test"

    def setup() {
        settingsFile "rootProject.name = 'test'"
        javaFile "src/test/java/FooTest.java", """
            public class FooTest {
                @org.junit.Test
                public void test() {}
            }
        """
    }

    def "prints the input properties of a test task configured with #framework"() {
        def operations = new BuildOperationsFixture(executer, testDirectoryProvider)
        file("suite.xml").text = "<suite/>"
        buildFile """
            plugins { id 'java' }
            ${mavenCentralRepository()}
            dependencies { testImplementation "$testJunitCoordinates" }
            abstract class OldTest extends Test {}
            tasks.register('oldTest', OldTest) {
                testClassesDirs = sourceSets.test.output.classesDirs
                classpath = sourceSets.test.runtimeClasspath
            }
            tasks.withType(Test).configureEach {
                $configuration
                reports.junitXml.outputPerTestCase = true
                reports.junitXml.mergeReruns = true
                testLogging.events("passed")
                doFirst { throw new StopExecutionException() }
            }
        """

        when:
        run "test", "oldTest"

        then:
        [":test", ":oldTest"].each { path ->
            def result = operations.only("Snapshot task inputs for $path").result
            result.inputValueHashes.sort().each { name, hash -> println("INPUT $path value $name=$hash") }
            result.inputFileProperties.sort().each { name, value -> println("INPUT $path file $name=${value.normalization}") }
            result.outputPropertyNames.sort().each { name -> println("INPUT $path output $name") }
        }
        true

        where:
        framework       | configuration
        "JUnit"         | "useJUnit { includeCategories('a'); excludeCategories('b') }"
        "JUnitPlatform" | "useJUnitPlatform { includeTags('a'); excludeTags('b'); includeEngines('e'); excludeEngines('f') }"
        "TestNG"        | "useTestNG { includeGroups('a'); excludeGroups('b'); suites('suite.xml'); suiteXmlBuilder().suite(name: 's') { test(name: 't') }; outputDirectory = file('ng') }"
    }

    private void testBuild(String script) {
        buildFile """
            $V2_IMPORT
            plugins { id 'java' }
            ${mavenCentralRepository()}
            dependencies { testImplementation "$testJunitCoordinates" }
            def eager = tasks.named('test', Test).get()
            def lazy = tasks.named('test', V2Test).get()
            $script
        """
    }

    def "#kind set through one type is visible through the other"() {
        testBuild script

        when:
        run "help"

        then:
        outputContains expected

        where:
        kind                       | script                                                                                                                                                                  | expected
        "test logging"             | "eager.testLogging.events('passed'); lazy.testLogging.showCauses = false; println('values: ' + lazy.testLogging.events.get().sort() + ' ' + eager.testLogging.showCauses)" | "values: [PASSED, FAILED] false"
        "per-level test logging"   | "eager.testLogging.info.events = ['started']; lazy.testLogging.debug.minGranularity = 3; println('values: ' + lazy.testLogging.info.events.get() + ' ' + eager.testLogging.debug.minGranularity)" | "values: [STARTED] 3"
        "standard streams"         | "eager.testLogging.showStandardStreams = true; println('values: ' + lazy.testLogging.events.get().sort() + ' ' + lazy.testLogging.showStandardStreams.get() + ' ' + eager.testLogging.showStandardStreams)" | "values: [FAILED] true true"
        "exception format"         | "println('before: ' + lazy.testLogging.exceptionFormat.get() + ' ' + lazy.testLogging.info.exceptionFormat.get()); eager.testLogging.exceptionFormat = 'full'; println('values: ' + lazy.testLogging.exceptionFormat.get())" | "before: SHORT FULL\nvalues: FULL"
        "stack trace filters"      | "eager.testLogging.stackTraceFilters('groovy'); lazy.testLogging.debug.stackTraceFilters.add(org.gradle.api.tasks.testing.logging.TestStackTraceFilter.ENTRY_POINT); println('values: ' + lazy.testLogging.stackTraceFilters.get().sort() + ' ' + eager.testLogging.debug.stackTraceFilters)" | "values: [TRUNCATE, GROOVY] [ENTRY_POINT]"
        "JUnit XML report"         | "eager.reports.junitXml.outputPerTestCase = true; lazy.reports.junitXml.mergeReruns = true; println('values: ' + lazy.reports.junitXml.outputPerTestCase.get() + ' ' + eager.reports.junitXml.mergeReruns.get() + ' ' + eager.reports.html.is(lazy.reports.html))" | "values: true true true"
        "enabled reports"          | "eager.reports.html.required = false; println('values: ' + lazy.reports.enabledReports.keySet() + ' ' + eager.reports.enabledReports.keySet())" | "values: [junitXml] [junitXml]"
        "JUnit options"            | "eager.useJUnit { includeCategories 'A' }; lazy.options.excludeCategories.add('B'); println('values: ' + lazy.options.includeCategories.get() + ' ' + eager.options.excludeCategories)" | "values: [A] [B]"
        "JUnit Platform options"   | "eager.useJUnitPlatform { includeTags 'a' }; lazy.useJUnitPlatform { excludeTags('b'); includeEngines('e') }; println('values: ' + lazy.options.includeTags.get() + ' ' + eager.options.excludeTags + ' ' + eager.options.includeEngines)" | "values: [a] [b] [e]"
        "TestNG options"           | "eager.useTestNG { includeGroups 'a'; suiteName = 'S'; parallel = 'methods'; threadCount = 3; listeners << 'L'; useDefaultListeners() }; lazy.options.preserveOrder = true; lazy.options.excludeGroups.add('b'); println('values: ' + [lazy.options.includeGroups.get(), lazy.options.suiteName.get(), lazy.options.parallel.get(), lazy.options.threadCount.get(), lazy.options.listeners.get(), lazy.options.useDefaultListeners.get(), eager.options.preserveOrder, eager.options.excludeGroups])" | "values: [[a], S, methods, 3, [L], true, true, [b]]"
        "TestNG output directory"  | "eager.useTestNG(); println('before: ' + (eager.options.outputDirectory == lazy.reports.html.outputLocation.get().asFile)); eager.options.outputDirectory = file('ng'); println('set: ' + lazy.options.outputDirectory.get().asFile.name); eager.options.outputDirectory = null; println('unset: ' + (lazy.options.outputDirectory.get() == lazy.reports.html.outputLocation.get()))" | "before: true\nset: ng\nunset: true"
        "TestNG suite XML builder" | "eager.useTestNG { suiteXmlBuilder().suite(name: 'built') { test(name: 't') } }; println('values: ' + lazy.options.suiteXml.get().replaceAll('\\\\s', ''))" | "values: <suitename='built'><testname='t'/></suite>"
        "TestNG suite files"       | "eager.useTestNG { suites('a.xml'); suiteXmlFiles << file('b.xml') }; lazy.options.suiteXmlFiles.add(file('c.xml')); println('values: ' + eager.options.suiteXmlFiles*.name + ' ' + lazy.options.suiteXmlFiles.get()*.name)" | "values: [a.xml, b.xml, c.xml] [a.xml, b.xml, c.xml]"
    }

    def "a provider set on the v2 side stays lazy when the old side is used"() {
        testBuild """
            def tag = 'early'
            def perTestCase = false
            lazy.useJUnitPlatform()
            lazy.options.includeTags.add(provider { tag })
            lazy.reports.junitXml.outputPerTestCase = provider { perTestCase }
            lazy.testLogging.info.events.add(provider { org.gradle.api.tasks.testing.logging.TestLogEvent.PASSED })
            eager.options.excludeTags.add('x')
            eager.testLogging.info.events('started')
            tag = 'late'
            perTestCase = true
            println('values: ' + eager.options.includeTags + ' ' + eager.reports.junitXml.outputPerTestCase + ' ' + eager.testLogging.info.events.sort())
        """

        when:
        run "help"

        then:
        // add() on the v2 side dropped the convention of the INFO events, so only the added events remain
        outputContains "values: [late] true [STARTED, PASSED]"
    }

    def "the nested objects of the old type are the same instances on each call"() {
        testBuild """
            def logging = eager.testLogging
            def info = eager.testLogging.info
            def reports = eager.reports
            def junitXml = eager.reports.junitXml
            eager.useJUnitPlatform()
            def options = eager.options
            eager.useJUnitPlatform()
            eager.useJUnitPlatform { includeTags 'a' }
            lazy.useJUnitPlatform()
            println('same: ' + [logging.is(eager.testLogging), info.is(eager.testLogging.info), reports.is(eager.reports), junitXml.is(eager.reports.junitXml), options.is(eager.options), lazy.options.is(lazy.options), lazy.testLogging.is(lazy.testLogging)])
            println('options: ' + options.includeTags)
            eager.useTestNG()
            println('after switch: ' + options.is(eager.options) + ' ' + eager.options.class.simpleName.replace('_Decorated', ''))
        """

        when:
        run "help"

        then:
        outputContains "same: [true, true, true, true, true, true, true]"
        outputContains "options: [a]"
        outputContains "after switch: false TestNGOptionsAdapter"
    }

    def "conventions: #description"() {
        testBuild script

        when:
        run "help"

        then:
        outputContains expected

        where:
        description                                     | script                                                                                                                                  | expected
        "defaults of each level"                        | "println('values: ' + [lazy.testLogging.events.get(), lazy.testLogging.exceptionFormat.get(), lazy.testLogging.info.events.get().sort(), lazy.testLogging.debug.minGranularity.get(), lazy.testLogging.debug.stackTraceFilters.get(), lazy.testLogging.warn.events.get(), lazy.testLogging.warn.displayGranularity.get()])" | "values: [[FAILED], SHORT, [SKIPPED, FAILED, STANDARD_OUT, STANDARD_ERROR], 0, [], [], 2]"
        "old events() adds to the default"              | "eager.testLogging.events('passed'); println('values: ' + eager.testLogging.events.sort())"                                            | "values: [PASSED, FAILED]"
        "old events.add() adds to the default"          | "eager.testLogging.events.add(org.gradle.api.tasks.testing.logging.TestLogEvent.PASSED); println('values: ' + eager.testLogging.events.sort())" | "values: [PASSED, FAILED]"
        "old events = replaces the default"             | "eager.testLogging.events = ['passed']; println('values: ' + eager.testLogging.events)"                                                 | "values: [PASSED]"
        "old setShowStandardStreams(false) keeps others" | "eager.testLogging.info.showStandardStreams = false; println('values: ' + eager.testLogging.info.events.sort())"                       | "values: [SKIPPED, FAILED]"
        "v2 events.add() drops the default"             | "lazy.testLogging.events.add(org.gradle.api.tasks.testing.logging.TestLogEvent.PASSED); println('values: ' + lazy.testLogging.events.get())" | "values: [PASSED]"
        "v2 events.set(get() + x) keeps the default"   | "lazy.testLogging.events.set(lazy.testLogging.events.get() + [org.gradle.api.tasks.testing.logging.TestLogEvent.PASSED]); println('values: ' + lazy.testLogging.events.get().sort())" | "values: [PASSED, FAILED]"
        "old stackTraceFilters() adds to the default"   | "eager.testLogging.stackTraceFilters('groovy'); println('values: ' + eager.testLogging.stackTraceFilters.sort())"                       | "values: [TRUNCATE, GROOVY]"
        "v2 TestNG defaults"                            | "lazy.useTestNG(); println('values: ' + [lazy.options.suiteName.get(), lazy.options.testName.get(), lazy.options.configFailurePolicy.get(), lazy.options.threadCount.get(), lazy.options.suiteThreadPoolSize.get(), lazy.options.parallel.orNull, eager.options.suiteThreadPoolSize.get()])" | "values: [Gradle suite, Gradle test, skip, -1, 1, null, 1]"
    }

    def "replacing a log level of the old type keeps the given object"() {
        testBuild """
            def custom = new org.gradle.api.internal.tasks.testing.logging.DefaultTestLogging()
            custom.events('passed')
            eager.testLogging.info = custom
            custom.events('skipped')
            println('same: ' + eager.testLogging.info.is(custom))
            println('lazy: ' + lazy.testLogging.info.events.get().sort())
            eager.testLogging.quiet = eager.testLogging.debug
            println('quiet: ' + lazy.testLogging.quiet.minGranularity.get())
        """

        when:
        run "help"

        then:
        outputContains "same: true"
        outputContains "lazy: [PASSED, SKIPPED]"
        outputContains "quiet: 0"
    }

    def "old option classes work on their own and copy from and to the eager view"() {
        testBuild """
            def standalone = objects.newInstance(org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions)
            standalone.includeTags('s')
            eager.useJUnitPlatform { includeTags('v') }
            def copy = objects.newInstance(org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions)
            copy.copyFrom(eager.options)
            println('copied from view: ' + copy.includeTags)
            eager.options.copyFrom(standalone)
            println('copied to view: ' + lazy.options.includeTags.get())

            def ng = objects.newInstance(org.gradle.api.tasks.testing.testng.TestNGOptions)
            ng.includeGroups('g')
            ng.suiteName = 'standalone'
            ng.suiteXmlBuilder().suite(name: 'x')
            println('standalone testng: ' + ng.includeGroups + ' ' + ng.suiteName + ' ' + ng.suiteXmlWriter.toString().contains('x') + ' ' + ng.getSuites(file('build/tmp/suites').tap { mkdirs() }).size())
            eager.useTestNG()
            eager.options.copyFrom(ng)
            println('copied testng: ' + lazy.options.includeGroups.get() + ' ' + lazy.options.suiteName.get())

            def junit = objects.newInstance(org.gradle.api.tasks.testing.junit.JUnitOptions)
            junit.includeCategories('c')
            println('standalone junit: ' + junit.includeCategories)
        """

        when:
        run "help"

        then:
        outputContains "copied from view: [v]"
        outputContains "copied to view: [s]"
        outputContains "standalone testng: [g] standalone true 1"
        outputContains "copied testng: [g] standalone"
        outputContains "standalone junit: [c]"
    }

    def "Groovy DSL: #framework options through the #type type"() {
        buildFile """
            plugins { id 'java' }
            tasks.named('test', $type) {
                $configuration
            }
            def lazy = tasks.named('test', org.gradle.api.tasks.testing.v2.Test).get()
            println('values: ' + ($read))
        """

        when:
        run "help"

        then:
        outputContains expected

        where:
        framework       | type                                    | configuration                                                   | read                                                                 | expected
        "JUnit Platform" | "Test"                                 | "useJUnitPlatform { includeTags('a'); excludeEngines 'x' }"     | "lazy.options.includeTags.get() + lazy.options.excludeEngines.get()" | "values: [a, x]"
        "JUnit Platform" | "org.gradle.api.tasks.testing.v2.Test" | "useJUnitPlatform { includeTags('a'); excludeEngines 'x' }"     | "lazy.options.includeTags.get() + lazy.options.excludeEngines.get()" | "values: [a, x]"
        "TestNG"         | "Test"                                 | "useTestNG { includeGroups('g'); suiteName = 's' }"             | "lazy.options.includeGroups.get() + [lazy.options.suiteName.get()]" | "values: [g, s]"
        "TestNG"         | "org.gradle.api.tasks.testing.v2.Test" | "useTestNG { includeGroups('g'); suiteName = 's' }"             | "lazy.options.includeGroups.get() + [lazy.options.suiteName.get()]" | "values: [g, s]"
        "logging"        | "Test"                                 | "testLogging { info { events 'passed' }; exceptionFormat = 'full' }" | "lazy.testLogging.info.events.get().sort() + [lazy.testLogging.exceptionFormat.get()]" | "values: [PASSED, SKIPPED, FAILED, STANDARD_OUT, STANDARD_ERROR, FULL]"
        "logging"        | "org.gradle.api.tasks.testing.v2.Test" | "testLogging { info { events.add(org.gradle.api.tasks.testing.logging.TestLogEvent.PASSED) }; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }" | "lazy.testLogging.info.events.get().sort() + [lazy.testLogging.exceptionFormat.get()]" | "values: [PASSED, FULL]"
    }

    def "Kotlin DSL: #framework options through the #type type"() {
        buildKotlinFile """
            plugins { java }
            tasks.named<$type>("test") {
                $configuration
            }
            val lazy = tasks.named("test", org.gradle.api.tasks.testing.v2.Test::class.java).get()
            println("values: " + ($read))
        """

        when:
        run "help"

        then:
        outputContains expected

        where:
        framework        | type                                    | configuration                                                                   | read                                                                                 | expected
        "JUnit Platform" | "Test"                                  | "useJUnitPlatform { includeTags(\"a\"); excludeEngines(\"x\") }"            | "(lazy.options as org.gradle.api.tasks.testing.v2.JUnitPlatformOptions).run { includeTags.get() + excludeEngines.get() }" | "values: [a, x]"
        "JUnit Platform" | "org.gradle.api.tasks.testing.v2.Test"  | "useJUnitPlatform { includeTags(\"a\"); excludeEngines.add(\"x\") }"        | "(lazy.options as org.gradle.api.tasks.testing.v2.JUnitPlatformOptions).run { includeTags.get() + excludeEngines.get() }" | "values: [a, x]"
        "TestNG"         | "Test"                                  | "useTestNG { includeGroups(\"g\"); suiteName = \"s\" }"                      | "(lazy.options as org.gradle.api.tasks.testing.v2.TestNGOptions).run { includeGroups.get() + suiteName.get() }" | "values: [g, s]"
        "TestNG"         | "org.gradle.api.tasks.testing.v2.Test"  | "useTestNG { includeGroups(\"g\"); suiteName = \"s\" }"                      | "(lazy.options as org.gradle.api.tasks.testing.v2.TestNGOptions).run { includeGroups.get() + suiteName.get() }" | "values: [g, s]"
        "logging"        | "Test"                                  | "testLogging { info { events(\"passed\") }; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }" | "lazy.testLogging.info.events.get().map { it.name }.sorted() + lazy.testLogging.exceptionFormat.get().name" | "values: [FAILED, PASSED, SKIPPED, STANDARD_ERROR, STANDARD_OUT, FULL]"
        "logging"        | "org.gradle.api.tasks.testing.v2.Test"  | "testLogging { info { events.add(org.gradle.api.tasks.testing.logging.TestLogEvent.PASSED) }; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }" | "lazy.testLogging.info.events.get().map { it.name }.sorted() + lazy.testLogging.exceptionFormat.get().name" | "values: [PASSED, FULL]"
    }

    def "JUnit Platform tags set through #type select the tests that run, also from the configuration cache"() {
        javaFile "src/test/java/TaggedTest.java", """
            public class TaggedTest {
                @org.junit.jupiter.api.Test @org.junit.jupiter.api.Tag("fast") public void fast() {}
                @org.junit.jupiter.api.Test @org.junit.jupiter.api.Tag("slow") public void slow() {}
            }
        """
        file("src/test/java/FooTest.java").delete()
        buildFile """
            plugins { id 'java' }
            ${mavenCentralRepository()}
            testing.suites.test { useJUnitJupiter() }
            tasks.named('test', $type) {
                useJUnitPlatform { includeTags('fast') }
                testLogging { $logging }
                reports.junitXml.$perTestCase
            }
        """
        def configurationCache = new ConfigurationCacheFixture(this)

        when:
        run "test", "--configuration-cache"
        file("build/test-results").deleteDir()
        run "test", "--configuration-cache"

        then:
        configurationCache.assertStateLoaded()
        outputContains "TaggedTest > fast() PASSED"
        def xml = file("build/test-results/test/TEST-TaggedTest.xml").text
        xml.contains('name="fast()"')
        !xml.contains('name="slow()"')

        where:
        type                                    | logging                                                                             | perTestCase
        "Test"                                  | "events 'passed'"                                                                   | "outputPerTestCase = true"
        "org.gradle.api.tasks.testing.v2.Test"  | "events.add(org.gradle.api.tasks.testing.logging.TestLogEvent.PASSED)"              | "outputPerTestCase.set(true)"
    }

    def "TestNG groups set through #type select the tests that run, also from the configuration cache"() {
        javaFile "src/test/java/GroupedTest.java", """
            public class GroupedTest {
                @org.testng.annotations.Test(groups = "fast") public void fast() {}
                @org.testng.annotations.Test(groups = "slow") public void slow() {}
            }
        """
        file("src/test/java/FooTest.java").delete()
        buildFile """
            plugins { id 'java' }
            ${mavenCentralRepository()}
            testing.suites.test { useTestNG() }
            tasks.named('test', $type) {
                useTestNG { includeGroups('fast'); suiteName = 'MySuite' }
            }
        """
        def configurationCache = new ConfigurationCacheFixture(this)

        when:
        run "test", "--configuration-cache"
        file("build/test-results").deleteDir()
        run "test", "--configuration-cache"

        then:
        configurationCache.assertStateLoaded()
        def xml = file("build/test-results/test/TEST-GroupedTest.xml").text
        xml.contains('name="fast"')
        !xml.contains('name="slow"')

        where:
        type << ["Test", "org.gradle.api.tasks.testing.v2.Test"]
    }

    def "a TestNG suite XML built through the #type type runs, also from the configuration cache"() {
        javaFile "src/test/java/SuiteTest.java", """
            public class SuiteTest {
                @org.testng.annotations.Test public void inSuite() {}
            }
        """
        file("src/test/java/FooTest.java").delete()
        buildFile """
            plugins { id 'java' }
            ${mavenCentralRepository()}
            testing.suites.test { useTestNG() }
            tasks.named('test', $type) {
                useTestNG {
                    def builder = suiteXmlBuilder()
                    builder.suite(name: 'built') {
                        test(name: 'fromBuilder') { delegate.classes { delegate.'class'(name: 'SuiteTest') } }
                    }
                }
            }
        """
        def configurationCache = new ConfigurationCacheFixture(this)

        when:
        run "test", "--configuration-cache"
        file("build/test-results").deleteDir()
        run "test", "--configuration-cache"

        then:
        configurationCache.assertStateLoaded()
        file("build/test-results/test").listFiles().find { it.name.endsWith(".xml") }.text.contains('name="inSuite"')

        where:
        type << ["Test", "org.gradle.api.tasks.testing.v2.Test"]
    }

    def "v2 helper: #description"() {
        testBuild script

        when:
        run "help"

        then:
        outputContains expected

        where:
        description                               | script                                                                                                                                                                                         | expected
        "events keeps the default events"         | "lazy.testLogging.events('passed', org.gradle.api.tasks.testing.logging.TestLogEvent.SKIPPED); println('values: ' + lazy.testLogging.events.get().sort())"                                    | "values: [PASSED, SKIPPED, FAILED]"
        "events on a level"                       | "lazy.testLogging.info.events('STARTED'); println('values: ' + lazy.testLogging.info.events.get().sort() + ' ' + eager.testLogging.info.events.sort())"                                     | "values: [STARTED, SKIPPED, FAILED, STANDARD_OUT, STANDARD_ERROR] [STARTED, SKIPPED, FAILED, STANDARD_OUT, STANDARD_ERROR]"
        "stackTraceFilters keeps the default"     | "lazy.testLogging.stackTraceFilters('groovy', org.gradle.api.tasks.testing.logging.TestStackTraceFilter.ENTRY_POINT); println('values: ' + lazy.testLogging.stackTraceFilters.get().sort())" | "values: [ENTRY_POINT, TRUNCATE, GROOVY]"
        "the container delegates to lifecycle"    | "lazy.testLogging.showStandardStreams = true; lazy.testLogging.events('passed'); println('values: ' + lazy.testLogging.lifecycle.showStandardStreams.get() + ' ' + lazy.testLogging.lifecycle.events.get().sort())" | "values: true [PASSED, FAILED]"
        "TestNG suites"                           | "lazy.useTestNG { suites('a.xml'); suites(file('b.xml')) }; println('values: ' + lazy.options.suiteXmlFiles.get().collect { relativePath(it) } + ' ' + eager.options.suiteXmlFiles*.name)"  | "values: [a.xml, b.xml] [a.xml, b.xml]"
        "TestNG useDefaultListeners"              | "lazy.useTestNG { useDefaultListeners() }; println('values: ' + lazy.options.useDefaultListeners.get() + ' ' + eager.options.useDefaultListeners); lazy.options.useDefaultListeners(false); println('then: ' + eager.options.useDefaultListeners)" | "values: true true\nthen: false"
        "TestNG suiteXmlBuilder writes lazily"    | "lazy.useTestNG { def builder = suiteXmlBuilder(); println('before: ' + lazy.options.suiteXml.get().isEmpty()); builder.suite(name: 'late') }; println('values: ' + lazy.options.suiteXml.get().replaceAll('\\\\s', '') + ' ' + eager.options.getSuites(file('build/tmp/suites').tap { mkdirs() }).size())" | "before: true\nvalues: <suitename='late'/> 1"
    }

    def "showStandardStreams and events through both types: #description"() {
        testBuild script + """
            println('values: ' + eager.testLogging.${level}events.sort() + ' ' + eager.testLogging.${level}showStandardStreams + ' ' + lazy.testLogging.${level}showStandardStreams.orNull)
        """

        when:
        run "help"

        then:
        outputContains "values: $expected"

        where:
        description                                       | level   | script                                                                                                                       | expected
        "old false, then old events adds standard out"    | ""      | "eager.testLogging.showStandardStreams = false; eager.testLogging.events('standard_out')"                                    | "[FAILED, STANDARD_OUT] false null"
        "old false, then old events.add adds standard out" | ""     | "eager.testLogging.showStandardStreams = false; eager.testLogging.events.add(org.gradle.api.tasks.testing.logging.TestLogEvent.STANDARD_OUT)" | "[FAILED, STANDARD_OUT] false null"
        "old true is visible from v2"                     | ""      | "eager.testLogging.showStandardStreams = true"                                                                               | "[FAILED, STANDARD_OUT, STANDARD_ERROR] true true"
        "old true, then old events.remove"                | ""      | "eager.testLogging.showStandardStreams = true; eager.testLogging.events.remove(org.gradle.api.tasks.testing.logging.TestLogEvent.STANDARD_OUT)" | "[FAILED, STANDARD_ERROR] false null"
        "old true, then old events ="                     | ""      | "eager.testLogging.showStandardStreams = true; eager.testLogging.events = ['passed']"                                        | "[PASSED] false null"
        "v2 true is visible from the old type"            | ""      | "lazy.testLogging.showStandardStreams = true"                                                                                | "[FAILED, STANDARD_OUT, STANDARD_ERROR] true true"
        "v2 false on a level"                             | "info." | "lazy.testLogging.info.showStandardStreams = false"                                                                          | "[SKIPPED, FAILED] false false"
        "v2 false wins over v2 events"                    | ""      | "lazy.testLogging.showStandardStreams = false; lazy.testLogging.events('standard_out', 'standard_error')"                     | "[FAILED] false false"
        "v2 true, then old events keeps the streams"      | ""      | "lazy.testLogging.showStandardStreams = true; eager.testLogging.events('passed')"                                            | "[PASSED, FAILED, STANDARD_OUT, STANDARD_ERROR] true null"
        "old false, then v2 events"                       | ""      | "eager.testLogging.showStandardStreams = false; lazy.testLogging.events('standard_out')"                                     | "[FAILED] false false"
        "v2 provider"                                     | ""      | "def show = false; lazy.testLogging.showStandardStreams = provider { show }; show = true"                                    | "[FAILED, STANDARD_OUT, STANDARD_ERROR] true true"
    }

    def "Kotlin DSL: events and showStandardStreams through the #type type"() {
        buildKotlinFile """
            plugins { java }
            tasks.named<$type>("test") {
                testLogging {
                    events("passed")
                    showStandardStreams = true
                }
            }
            val lazy = tasks.named("test", org.gradle.api.tasks.testing.v2.Test::class.java).get()
            val eager = tasks.named("test", Test::class.java).get()
            println("values: " + lazy.testLogging.events.get().sorted() + " " + lazy.testLogging.showStandardStreams.get() + " " + eager.testLogging.events.sorted())
        """

        when:
        run "help"

        then:
        outputContains expected

        where:
        type                                   | expected
        "Test"                                 | "values: [PASSED, FAILED] true [PASSED, FAILED, STANDARD_OUT, STANDARD_ERROR]"
        "org.gradle.api.tasks.testing.v2.Test" | "values: [PASSED, FAILED] true [PASSED, FAILED, STANDARD_OUT, STANDARD_ERROR]"
    }

    def "standard output is logged when #description, also from the configuration cache"() {
        file("src/test/java/FooTest.java").delete()
        javaFile "src/test/java/FooTest.java", """
            public class FooTest {
                @org.junit.Test
                public void test() { System.out.println("hello from test"); }
            }
        """
        testBuild script
        def configurationCache = new ConfigurationCacheFixture(this)

        when:
        run "test", "--configuration-cache"

        then:
        result.output.contains("hello from test") == logged

        when:
        run "test", "--configuration-cache", "--rerun-tasks"

        then:
        configurationCache.assertStateLoaded()
        result.output.contains("hello from test") == logged

        where:
        description                                        | script                                                                                     | logged
        "v2 showStandardStreams is true"                   | "lazy.testLogging.showStandardStreams = true"                                              | true
        "old showStandardStreams is false, then old events" | "eager.testLogging.showStandardStreams = false; eager.testLogging.events('standard_out')" | true
        "v2 showStandardStreams is false, then v2 events"  | "lazy.testLogging.showStandardStreams = false; lazy.testLogging.events('standard_out')"    | false
        "v2 events"                                        | "lazy.testLogging.events('standard_out')"                                                  | true
    }

    def "a subclass of the old type runs with its nested objects, also from the configuration cache"() {
        javaFile "src/test/java/TaggedTest.java", """
            public class TaggedTest {
                @org.junit.jupiter.api.Test @org.junit.jupiter.api.Tag("fast") public void fast() {}
                @org.junit.jupiter.api.Test @org.junit.jupiter.api.Tag("slow") public void slow() {}
            }
        """
        file("src/test/java/FooTest.java").delete()
        buildFile """
            plugins { id 'java' }
            ${mavenCentralRepository()}
            testing.suites.test { useJUnitJupiter() }
            abstract class MyTest extends Test {}
            tasks.register('myTest', MyTest) {
                testClassesDirs = sourceSets.test.output.classesDirs
                classpath = sourceSets.test.runtimeClasspath
                useJUnitPlatform { includeTags('fast') }
                testLogging.lifecycle.events('passed')
                reports.junitXml.outputPerTestCase = true
            }
            tasks.named('myTest', org.gradle.api.tasks.testing.v2.Test) {
                testLogging.lifecycle.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        """
        def configurationCache = new ConfigurationCacheFixture(this)

        when:
        run "myTest", "--configuration-cache"
        file("build/test-results").deleteDir()
        run "myTest", "--configuration-cache"

        then:
        configurationCache.assertStateLoaded()
        outputContains "TaggedTest > fast() PASSED"
        def xml = file("build/test-results/myTest/TEST-TaggedTest.xml").text
        xml.contains('name="fast()"')
        !xml.contains('name="slow()"')
    }

    def "test logging of a non-JVM test task works through the eager adapter"() {
        buildFile """
            abstract class MyTestTask extends AbstractTestTask {
                protected org.gradle.api.internal.tasks.testing.TestExecuter createTestExecuter() { null }
                protected org.gradle.api.internal.tasks.testing.TestExecutionSpec createTestExecutionSpec() { null }
            }
            tasks.register('t', MyTestTask) {
                binaryResultsDirectory = layout.buildDirectory.dir('results')
                testLogging.events('passed')
                testLogging.info.showStandardStreams = false
                reports.junitXml.outputPerTestCase = true
                def firstLogging = it.testLogging
                def firstReports = it.reports
                println('values: ' + testLogging.events.sort() + ' ' + testLogging.info.events.sort() + ' ' + it.reports.junitXml.outputPerTestCase + ' ' + firstLogging.is(it.testLogging) + ' ' + firstReports.is(it.reports))
            }.get()
        """

        when:
        run "help"

        then:
        outputContains "values: [PASSED, FAILED] [SKIPPED, FAILED] true true true"
    }
}
