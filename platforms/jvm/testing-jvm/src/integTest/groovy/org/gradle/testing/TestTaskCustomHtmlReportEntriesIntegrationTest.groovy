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

package org.gradle.testing

import org.gradle.api.internal.tasks.testing.report.VerifiesGenericTestReportResults
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.test.fixtures.dsl.GradleDsl
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions

class TestTaskCustomHtmlReportEntriesIntegrationTest extends AbstractIntegrationSpec implements VerifiesGenericTestReportResults {

    private static final String LEAF_PAGE = "example.MyTest/passes().html"

    def setup() {
        file("src/test/java/example/MyTest.java") << """
            package example;
            import org.junit.jupiter.api.*;
            public class MyTest {
                @Test void passes() {}
            }
        """
    }

    private String javaProject() {
        return """
            plugins {
                id("java")
            }
            ${mavenCentralRepository()}
            testing.suites.test.useJUnitJupiter()
        """
    }

    private static String ownerContributor(String name = "OwnerContributor") {
        return """
            abstract class ${name} implements TestReportEntryContributor<${name}.Parameters> {
                interface Parameters extends TestReportEntryContributorParameters {
                    @Input
                    Property<String> getTeam()
                }

                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    if (context.testDescriptor.composite) {
                        return TestReportEntryContribution.empty()
                    }
                    TestReportEntryContribution.html { htmlOut -> htmlOut.append("<p class='owner'>" + parameters.team.get() + "</p>") }
                }
            }
        """
    }

    private static final String CONTRIBUTOR_IMPORTS = """
        import org.gradle.api.tasks.testing.TestReportEntryContributorParameters
    """

    def "HTML test report contains an entry registered on the reports"() {
        given:
        buildFile """
            $CONTRIBUTOR_IMPORTS
            ${javaProject()}
            ${ownerContributor()}

            tasks.named("test", Test) {
                reports {
                    customHtmlReportEntries.register("owner", OwnerContributor) {
                        team = "Team Testing"
                    }
                }
            }
        """

        when:
        succeeds("test")

        then:
        def results = resultsFor()
        results.getAllTabNames(LEAF_PAGE).contains("owner")
        results.assertHtml(LEAF_PAGE, ".custom-entry > template > p.owner") {
            assert it*.text() == ["Team Testing"]
        }
        !results.getAllTabNames("example.MyTest/index.html").contains("owner")
    }

    def "HTML test report contains an entry registered with reports.configure"() {
        given:
        buildFile """
            $CONTRIBUTOR_IMPORTS
            ${javaProject()}
            ${ownerContributor()}

            tasks.named("test", Test) {
                reports.configure {
                    customHtmlReportEntries.register("owner", OwnerContributor) {
                        team = "Team Testing"
                    }
                }
            }
        """

        when:
        succeeds("test")

        then:
        resultsFor().assertHtml(LEAF_PAGE, ".custom-entry > template > p.owner") {
            assert it*.text() == ["Team Testing"]
        }
    }

    def "HTML test report contains entries registered from the Kotlin DSL"() {
        given:
        file("buildSrc/build.gradle.kts") << """
            plugins {
                `java-library`
            }
        """
        file("buildSrc/src/main/java/OwnerContributor.java") << """
            import org.gradle.api.provider.Property;
            import org.gradle.api.tasks.Input;
            import org.gradle.api.tasks.testing.*;

            public abstract class OwnerContributor implements TestReportEntryContributor<OwnerContributor.Parameters> {
                public interface Parameters extends TestReportEntryContributorParameters {
                    @Input
                    Property<String> getTeam();
                }

                @Override
                public TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    if (context.getTestDescriptor().isComposite()) {
                        return TestReportEntryContribution.empty();
                    }
                    return TestReportEntryContribution.html(htmlOut -> htmlOut.append("<p class='owner'>" + getParameters().getTeam().get() + "</p>"));
                }
            }
        """
        file("buildSrc/src/main/java/NoParametersContributor.java") << """
            import org.gradle.api.tasks.testing.*;

            public abstract class NoParametersContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                @Override
                public TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    return TestReportEntryContribution.html(htmlOut -> htmlOut.append("<p class='none'>none</p>"));
                }
            }
        """
        buildKotlinFile """
            plugins {
                java
            }
            ${mavenCentralRepository(GradleDsl.KOTLIN)}
            testing.suites.named<JvmTestSuite>("test") {
                useJUnitJupiter()
            }

            tasks.test {
                reports {
                    customHtmlReportEntries.register("owner", OwnerContributor::class.java) {
                        team = "Team Testing"
                    }
                    customHtmlReportEntries.register("none", NoParametersContributor::class.java)
                }
            }
        """

        when:
        succeeds("test")

        then:
        def results = resultsFor()
        results.getAllTabNames(LEAF_PAGE).containsAll(["owner", "none"])
        results.assertHtml(LEAF_PAGE, ".custom-entry > template > p.owner") {
            assert it*.text() == ["Team Testing"]
        }
        results.assertHtml(LEAF_PAGE, ".custom-entry > template > p.none") {
            assert it*.text() == ["none"]
        }
    }

    def "test task is out of date when #change"() {
        given:
        buildFile """
            $CONTRIBUTOR_IMPORTS
            ${javaProject()}
            ${ownerContributor("FirstContributor")}
            ${ownerContributor("SecondContributor")}

            def swapped = providers.gradleProperty("swapped").isPresent()
            def team = providers.gradleProperty("team").getOrElse("Team Testing")
            tasks.named("test", Test) {
                reports {
                    if (swapped) {
                        customHtmlReportEntries.register("second", SecondContributor) { it.team = team }
                        customHtmlReportEntries.register("first", FirstContributor) { it.team = team }
                    } else {
                        customHtmlReportEntries.register("first", FirstContributor) { it.team = team }
                        customHtmlReportEntries.register("second", SecondContributor) { it.team = team }
                    }
                }
            }
        """

        when:
        succeeds("test")
        succeeds("test")

        then:
        skipped(":test")

        when:
        succeeds("test", *arguments)

        then:
        executedAndNotSkipped(":test")

        where:
        change                         | arguments
        "a parameter changes"          | ["-Pteam=Team Reporting"]
        "the order of entries changes" | ["-Pswapped"]
    }

    def "test task is out of date when the contributor implementation changes"() {
        given:
        def contributor = file("buildSrc/src/main/java/OwnerContributor.java")
        contributor << contributorSource("first")
        buildFile """
            ${javaProject()}

            tasks.named("test", Test) {
                reports {
                    customHtmlReportEntries.register("owner", OwnerContributor)
                }
            }
        """

        when:
        succeeds("test")
        succeeds("test")

        then:
        skipped(":test")

        when:
        contributor.text = contributorSource("second")
        succeeds("test")

        then:
        executedAndNotSkipped(":test")
        resultsFor().assertHtml(LEAF_PAGE, ".custom-entry > template > p.owner") {
            assert it*.text() == ["second"]
        }
    }

    private static String contributorSource(String text) {
        return """
            import org.gradle.api.tasks.testing.*;

            public abstract class OwnerContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                @Override
                public TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    return TestReportEntryContribution.html(htmlOut -> htmlOut.append("<p class='owner'>${text}</p>"));
                }
            }
        """
    }

    def "test task depends on the producer of a file parameter and is out of date when its contents change"() {
        given:
        buildFile """
            $CONTRIBUTOR_IMPORTS
            ${javaProject()}

            abstract class FileContributor implements TestReportEntryContributor<FileContributor.Parameters> {
                interface Parameters extends TestReportEntryContributorParameters {
                    @InputFile
                    @PathSensitive(PathSensitivity.NONE)
                    RegularFileProperty getTeamFile()
                }

                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    if (context.testDescriptor.composite) {
                        return TestReportEntryContribution.empty()
                    }
                    def team = parameters.teamFile.get().asFile.text
                    TestReportEntryContribution.html { htmlOut -> htmlOut.append("<p class='owner'>" + team + "</p>") }
                }
            }

            abstract class WriteTeam extends DefaultTask {
                @Input
                abstract Property<String> getTeam()

                @OutputFile
                abstract RegularFileProperty getTeamFile()

                @TaskAction
                void write() {
                    teamFile.get().asFile.text = team.get()
                }
            }

            def writeTeam = tasks.register("writeTeam", WriteTeam) {
                team = providers.gradleProperty("team").orElse("Team Testing")
                teamFile = layout.buildDirectory.file("team.txt")
            }

            tasks.named("test", Test) {
                reports {
                    customHtmlReportEntries.register("owner", FileContributor) {
                        teamFile = writeTeam.flatMap { it.teamFile }
                    }
                }
            }
        """

        when:
        succeeds("test")

        then:
        executedAndNotSkipped(":writeTeam", ":test")
        resultsFor().assertHtml(LEAF_PAGE, ".custom-entry > template > p.owner") {
            assert it*.text() == ["Team Testing"]
        }

        when:
        succeeds("test", "-Pteam=Team Reporting")

        then:
        executedAndNotSkipped(":writeTeam", ":test")
        resultsFor().assertHtml(LEAF_PAGE, ".custom-entry > template > p.owner") {
            assert it*.text() == ["Team Reporting"]
        }
    }

    def "test task fails when a parameter of a contributor is not annotated"() {
        given:
        buildFile """
            $CONTRIBUTOR_IMPORTS
            ${javaProject()}

            abstract class UnannotatedContributor implements TestReportEntryContributor<UnannotatedContributor.Parameters> {
                interface Parameters extends TestReportEntryContributorParameters {
                    Property<String> getTeam()
                }

                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.empty()
                }
            }

            tasks.named("test", Test) {
                reports {
                    customHtmlReportEntries.register("owner", UnannotatedContributor) {
                        team = "Team Testing"
                    }
                }
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasDescription("A problem was found with the configuration of task ':test' (type 'Test').")
        failure.assertHasErrorOutput(
            "Type 'org.gradle.api.tasks.testing.Test' property 'reports.customHtmlReportEntries.\$0.parameters.team' is missing an input or output annotation"
        )
    }

    def "test task with custom entries is loaded from the build cache"() {
        given:
        buildFile """
            $CONTRIBUTOR_IMPORTS
            ${javaProject()}
            ${ownerContributor()}

            tasks.named("test", Test) {
                reports {
                    customHtmlReportEntries.register("owner", OwnerContributor) {
                        team = "Team Testing"
                    }
                }
            }
        """

        when:
        withBuildCache().run("test")
        file("build").deleteDir()
        withBuildCache().run("test")

        then:
        skipped(":test")
        resultsFor().assertHtml(LEAF_PAGE, ".custom-entry > template > p.owner") {
            assert it*.text() == ["Team Testing"]
        }
    }

    @Requires(value = TestExecutionPreconditions.NotConfigCached, reason = "Classes from an unknown classloader can't be stored in the configuration cache")
    def "test task fails when a contributor is loaded by an unknown classloader"() {
        given:
        buildFile """
            ${javaProject()}

            def contributorType = new GroovyClassLoader(getClass().classLoader).parseClass('''
                import org.gradle.api.tasks.testing.*

                abstract class UnknownContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                    TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                        TestReportEntryContribution.empty()
                    }
                }
            ''')
            tasks.named("test", Test) {
                reports {
                    customHtmlReportEntries.register("unknown", contributorType)
                }
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasDescription("A problem was found with the configuration of task ':test' (type 'Test').")
        failure.assertHasErrorOutput(
            "Property 'reports.customHtmlReportEntries.\$0.contributorType' was loaded with an unknown classloader (class 'UnknownContributor')."
        )
    }

    def "test task fails when it has custom entries and a custom test reporter"() {
        given:
        enableProblemsApiCheck()
        buildFile """
            $CONTRIBUTOR_IMPORTS
            ${javaProject()}
            ${ownerContributor()}

            tasks.named("test", Test) {
                testReporter = { resultsProvider, reportDir -> } as org.gradle.api.internal.tasks.testing.report.TestReporter
                reports {
                    customHtmlReportEntries.register("owner", OwnerContributor) {
                        team = "Team Testing"
                    }
                }
            }
        """

        when:
        fails("test")

        then:
        def expectedMessage = "Cannot add custom entries to the HTML test report of task ':test', as it uses a custom TestReporter."
        failure.assertHasCause("Custom test report entries cannot be used with a custom TestReporter\n  ${expectedMessage}")
        verifyAll(receivedProblem) {
            fqid == "Verification:Testing:Custom test report entries cannot be used with a custom TestReporter"
            contextualLabel == expectedMessage
            solutions == ["Remove the custom TestReporter.", "Remove the custom entries of the HTML report."]
        }
    }

    def "JUnit XML report is written when a contributor #scenario"() {
        given:
        buildFile """
            $CONTRIBUTOR_IMPORTS
            ${javaProject()}

            abstract class BrokenContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    $contributionFor
                }
            }

            tasks.named("test", Test) {
                reports {
                    customHtmlReportEntries.register("broken", BrokenContributor)
                }
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasCause("Could not render custom test report entry 'broken' with BrokenContributor.")
        file("build/test-results/test/TEST-example.MyTest.xml").assertIsFile()

        where:
        scenario                | contributionFor
        "throws"                | 'throw new RuntimeException("broken contributor")'
        "returns null"          | 'return null'
        "writes a template tag" | 'return TestReportEntryContribution.html { htmlOut -> htmlOut.append("<template>") }'
    }

    def "TestReport task contains an entry registered on it"() {
        given:
        buildFile """
            $CONTRIBUTOR_IMPORTS
            ${javaProject()}
            ${ownerContributor()}

            def team = providers.gradleProperty("team").getOrElse("Team Testing")
            def testReport = tasks.register("testReport", TestReport) {
                destinationDirectory = layout.buildDirectory.dir("reports/tests/aggregated")
                testResults.from(tasks.named("test", Test).flatMap { it.binaryResultsDirectory })
                customHtmlReportEntries.register("owner", OwnerContributor) {
                    it.team = team
                }
            }
        """

        when:
        succeeds("testReport")

        then:
        def results = resultsFor("tests/aggregated")
        results.assertHtml(LEAF_PAGE, ".custom-entry > template > p.owner") {
            assert it*.text() == ["Team Testing"]
        }
        // The test task's own report has no entries, so no page for the passing test
        !file("build/reports/tests/test/${LEAF_PAGE}").exists()

        when:
        succeeds("testReport")

        then:
        skipped(":testReport")

        when:
        succeeds("testReport", "-Pteam=Team Reporting")

        then:
        executedAndNotSkipped(":testReport")
        resultsFor("tests/aggregated").assertHtml(LEAF_PAGE, ".custom-entry > template > p.owner") {
            assert it*.text() == ["Team Reporting"]
        }
    }
}
