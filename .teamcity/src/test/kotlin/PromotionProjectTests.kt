/*
 * Copyright 2022 the original author or authors.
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

import common.VersionedSettingsBranch
import common.toCapitalized
import jetbrains.buildServer.configs.kotlin.AbsoluteId
import jetbrains.buildServer.configs.kotlin.BuildStep
import jetbrains.buildServer.configs.kotlin.DslContext
import jetbrains.buildServer.configs.kotlin.ParameterSpecPassword
import jetbrains.buildServer.configs.kotlin.buildSteps.GradleBuildStep
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import promotion.PromotionProject
import common.PLUGINS_PORTAL_URL_OVERRIDE as pluginPortalUrlOverride

class PromotionProjectTests {
    init {
        DslContext.initForTest()
    }

    @Test
    fun `promotion project has expected build types for master branch`() {
        val model = setupModelFor("master")

        assertEquals("Promotion", model.name)
        assertEquals(10, model.buildTypes.size)
        assertEquals(
            listOf(
                "SanityCheck",
                "Nightly Snapshot",
                "Nightly Snapshot (from QuickFeedback)",
                "Nightly Snapshot (from QuickFeedback) - Check Ready",
                "Nightly Snapshot (from QuickFeedback) - Upload",
                "Nightly Snapshot (from QuickFeedback) - Promote",
                "Publish Branch Snapshot (from Quick Feedback)",
                "Release - Milestone",
                "Start Release Cycle",
                "Start Release Cycle Test",
            ),
            model.buildTypes.map { it.name },
        )
    }

    @Test
    fun `promotion project has expected build types for other branches`() {
        val model = setupModelFor("release", mergeTargetBranch = "master")

        assertEquals("Promotion", model.name)
        assertEquals(12, model.buildTypes.size)
        assertEquals(
            listOf(
                "SanityCheck",
                "Nightly Snapshot",
                "Nightly Snapshot (from QuickFeedback)",
                "Nightly Snapshot (from QuickFeedback) - Check Ready",
                "Nightly Snapshot (from QuickFeedback) - Upload",
                "Nightly Snapshot (from QuickFeedback) - Promote",
                "Publish Branch Snapshot (from Quick Feedback)",
                "Release - Milestone",
                "Release - Release Candidate",
                "Release - Final",
                "Merge Release into Master",
                "Nightly Documentation",
            ),
            model.buildTypes.map { it.name },
        )
    }

    @Test
    fun `promotion sanity check runs 'gradle tasks'`() {
        val model = setupModelFor("release")

        val sanityCheck = model.findBuildTypeByName("SanityCheck")
        val steps = sanityCheck.steps.items
        val gradleBuildStep = gradleStep(steps, 0)
        gradleBuildStep.assertTasks("tasks")
    }

    @Test
    fun `nightly promotion build type runs three gradle invocations`() {
        val model = setupModelFor("release")
        val nightlySnapshot = model.findBuildTypeByName("Nightly Snapshot")

        val steps = nightlySnapshot.steps.items
        assertEquals(3, steps.size)

        val expectedGradleParams =
            """
            -PcommitId=%dep.Gradle_Release_Check_Stage_ReadyforNightly_Trigger.build.vcs.number% 
            "-PgitUserName=bot-gradle"
            "-PgitUserEmail=bot-gradle@gradle.com"
            $pluginPortalUrlOverride
            -PenablePredictiveTestSelection=false
            %additional.gradle.parameters%
            """.trimIndent().replace("\n", " ")

        val checkReady = gradleStep(steps, 0)
        checkReady.assertTasks("prepReleaseNightly checkNeedToPromote")
        assertEquals(expectedGradleParams, checkReady.gradleParams)

        val upload = gradleStep(steps, 1)
        upload.assertTasks("prepReleaseNightly uploadAll")
        assertEquals(expectedGradleParams, upload.gradleParams)

        val promote = gradleStep(steps, 2)
        promote.assertTasks("prepReleaseNightly promoteReleaseNightly")
        assertEquals(expectedGradleParams, promote.gradleParams)
    }

    @Test
    fun `start release cycle promotion build type runs one gradle invocation`() {
        val model = setupModelFor("master")
        val startReleaseCycle = model.findBuildTypeByName("Start Release Cycle")

        val steps = startReleaseCycle.steps.items
        assertEquals(1, steps.size)

        val step = gradleStep(steps, 0)
        step.assertTasks("clean promoteStartReleaseCycle")
        assertEquals(
            """-PcommitId=%dep.Gradle_Master_Check_Stage_ReadyforNightly_Trigger.build.vcs.number% -PconfirmationCode=%confirmationCode% "-PgitUserName=%gitUserName%" "-PgitUserEmail=%gitUserEmail%" $pluginPortalUrlOverride -PenablePredictiveTestSelection=false %additional.gradle.parameters%""",
            step.gradleParams,
        )
    }

    @Test
    fun `start release cycle test promotion build type runs one gradle invocation`() {
        val model = setupModelFor("master")
        val startReleaseCycle = model.findBuildTypeByName("Start Release Cycle Test")

        val steps = startReleaseCycle.steps.items
        assertEquals(1, steps.size)

        val step = gradleStep(steps, 0)
        step.assertTasks("clean promoteStartReleaseCycle")
        assertTrue(step.gradleParams!!.startsWith("""-PconfirmationCode=startCycle -PtestRun=1"""))
    }

    @Test
    fun `nightly promotion from quick feedback build type runs three gradle invocations`() {
        val model = setupModelFor("release")
        val nightlySnapshot = model.findBuildTypeByName("Nightly Snapshot (from QuickFeedback)")

        val steps = nightlySnapshot.steps.items
        assertEquals(3, steps.size)

        val expectedGradleParams =
            """
            -PcommitId=%dep.Gradle_Release_Check_Stage_QuickFeedback_Trigger.build.vcs.number% 
            "-PgitUserName=bot-gradle"
            "-PgitUserEmail=bot-gradle@gradle.com"
            $pluginPortalUrlOverride
            -PenablePredictiveTestSelection=false
            %additional.gradle.parameters%
            """.trimIndent().replace("\n", " ")

        val checkReady = gradleStep(steps, 0)
        checkReady.assertTasks("prepReleaseNightly checkNeedToPromote")
        assertEquals(expectedGradleParams, checkReady.gradleParams)

        val upload = gradleStep(steps, 1)
        upload.assertTasks("prepReleaseNightly uploadAll")
        assertEquals(expectedGradleParams, upload.gradleParams)

        val promote = gradleStep(steps, 2)
        promote.assertTasks("prepReleaseNightly promoteReleaseNightly")
        assertEquals(expectedGradleParams, promote.gradleParams)
    }

    @Test
    fun `publish branch snapshot build type runs three gradle invocations`() {
        val model = setupModelFor("release")
        val nightlySnapshot = model.findBuildTypeByName("Publish Branch Snapshot (from Quick Feedback)")

        val steps = nightlySnapshot.steps.items
        assertEquals(3, steps.size)

        val expectedGradleParams =
            """
            -PcommitId=%dep.Gradle_Master_Check_Stage_QuickFeedback_Trigger.build.vcs.number%
            -PpromotedBranch=%branch.qualifier%
            "-PgitUserName=bot-gradle"
            "-PgitUserEmail=bot-gradle@gradle.com"
            $pluginPortalUrlOverride
            -PenablePredictiveTestSelection=false
            %additional.gradle.parameters%
            """.trimIndent().replace("\n", " ")

        val checkReady = gradleStep(steps, 0)
        checkReady.assertTasks("prepSnapshot checkNeedToPromote")
        assertEquals(expectedGradleParams, checkReady.gradleParams)

        val upload = gradleStep(steps, 1)
        upload.assertTasks("prepSnapshot uploadAll")
        assertEquals(expectedGradleParams, upload.gradleParams)

        val promote = gradleStep(steps, 2)
        promote.assertTasks("prepSnapshot promoteSnapshot")
        assertEquals(expectedGradleParams, promote.gradleParams)
    }

    @Test
    fun `nightly promotion from quick feedback step 1 build type runs two gradle invocations`() {
        val model = setupModelFor("release")
        val nightlySnapshot = model.findBuildTypeByName("Nightly Snapshot (from QuickFeedback) - Upload")

        val steps = nightlySnapshot.steps.items
        assertEquals(2, steps.size)

        val expectedParams =
            """
            -PcommitId=%dep.Gradle_Release_Check_Stage_QuickFeedback_Trigger.build.vcs.number% 
            "-PgitUserName=bot-gradle"
            "-PgitUserEmail=bot-gradle@gradle.com"
            $pluginPortalUrlOverride
            -PenablePredictiveTestSelection=false
            %additional.gradle.parameters%
            """.trimIndent().replace("\n", " ")

        val checkReady = gradleStep(steps, 0)
        checkReady.assertTasks("prepReleaseNightly checkNeedToPromote")
        assertEquals(expectedParams, checkReady.gradleParams)

        val upload = gradleStep(steps, 1)
        upload.assertTasks("prepReleaseNightly uploadAll")
        assertEquals(expectedParams, upload.gradleParams)
    }

    @Test
    fun `nightly promotion from quick feedback step 2 build type runs two gradle invocations`() {
        val model = setupModelFor("release")
        val nightlySnapshot = model.findBuildTypeByName("Nightly Snapshot (from QuickFeedback) - Promote")

        val steps = nightlySnapshot.steps.items
        assertEquals(2, steps.size)

        val expectedGradleParams =
            """
            -PcommitId=%dep.Gradle_Release_Check_Stage_QuickFeedback_Trigger.build.vcs.number% 
            "-PgitUserName=bot-gradle"
            "-PgitUserEmail=bot-gradle@gradle.com"
            $pluginPortalUrlOverride
            -PenablePredictiveTestSelection=false
            %additional.gradle.parameters%
            """.trimIndent().replace("\n", " ")

        val checkReady = gradleStep(steps, 0)
        checkReady.assertTasks("prepReleaseNightly checkNeedToPromote")
        assertEquals(expectedGradleParams, checkReady.gradleParams)

        val upload = gradleStep(steps, 1)
        upload.assertTasks("prepReleaseNightly promoteReleaseNightly")
        assertEquals(expectedGradleParams, upload.gradleParams)
    }

    @Test
    fun `publish final release build type runs three gradle invocations`() {
        val model = setupModelFor("release")
        val nightlySnapshot = model.findBuildTypeByName("Release - Final")

        val steps = nightlySnapshot.steps.items
        assertEquals(3, steps.size)

        val expectedGradleParams =
            """
            -PcommitId=%dep.Gradle_Release_Check_Stage_ReadyforRelease_Trigger.build.vcs.number%
            -PconfirmationCode=%confirmationCode%
            "-PgitUserName=%gitUserName%"
            "-PgitUserEmail=%gitUserEmail%"
            $pluginPortalUrlOverride
            -PenablePredictiveTestSelection=false
            %additional.gradle.parameters%
            """.trimIndent().replace("\n", " ")

        val checkReady = gradleStep(steps, 0)
        checkReady.assertTasks("prepFinalRelease checkNeedToPromote")
        assertEquals(expectedGradleParams, checkReady.gradleParams)

        val upload = gradleStep(steps, 1)
        upload.assertTasks("prepFinalRelease uploadAll")
        assertEquals(expectedGradleParams, upload.gradleParams)

        val promote = gradleStep(steps, 2)
        promote.assertTasks("prepFinalRelease promoteFinalRelease")
        assertEquals(expectedGradleParams, promote.gradleParams)
    }

    @Test
    fun `publish rc build type runs three gradle invocations`() {
        val model = setupModelFor("release")
        val nightlySnapshot = model.findBuildTypeByName("Release - Release Candidate")

        val steps = nightlySnapshot.steps.items
        assertEquals(3, steps.size)

        val expectedGradleParams =
            """
            -PcommitId=%dep.Gradle_Release_Check_Stage_ReadyforRelease_Trigger.build.vcs.number%
            -PconfirmationCode=%confirmationCode%
            "-PgitUserName=%gitUserName%"
            "-PgitUserEmail=%gitUserEmail%"
            $pluginPortalUrlOverride
            -PenablePredictiveTestSelection=false
            %additional.gradle.parameters%
            """.trimIndent().replace("\n", " ")

        val checkReady = gradleStep(steps, 0)
        checkReady.assertTasks("prepRc checkNeedToPromote")
        assertEquals(expectedGradleParams, checkReady.gradleParams)

        val upload = gradleStep(steps, 1)
        upload.assertTasks("prepRc uploadAll")
        assertEquals(expectedGradleParams, upload.gradleParams)

        val promote = gradleStep(steps, 2)
        promote.assertTasks("prepRc promoteRc")
        assertEquals(expectedGradleParams, upload.gradleParams)
    }

    @ParameterizedTest
    @CsvSource(
        value = [
            "master,  promoteMilestone",
            "release, promoteReleaseMilestone",
        ],
    )
    fun `publish milestone build type runs three gradle invocations`(
        branch: String,
        promoteTaskName: String,
    ) {
        val model = setupModelFor(branch)
        val nightlySnapshot = model.findBuildTypeByName("Release - Milestone")

        val steps = nightlySnapshot.steps.items
        assertEquals(3, steps.size)

        val expectedGradleParams =
            """
            -PcommitId=%dep.Gradle_${branch.toCapitalized()}_Check_Stage_ReadyforRelease_Trigger.build.vcs.number%
            -PconfirmationCode=%confirmationCode%
            "-PgitUserName=%gitUserName%"
            "-PgitUserEmail=%gitUserEmail%"
            $pluginPortalUrlOverride
            -PenablePredictiveTestSelection=false
            %additional.gradle.parameters%
            """.trimIndent().replace("\n", " ")

        val checkReady = gradleStep(steps, 0)
        checkReady.assertTasks("prepMilestone checkNeedToPromote")
        assertEquals(expectedGradleParams, checkReady.gradleParams)

        val upload = gradleStep(steps, 1)
        upload.assertTasks("prepMilestone uploadAll")
        assertEquals(expectedGradleParams, upload.gradleParams)

        val promote = gradleStep(steps, 2)
        promote.assertTasks("prepMilestone $promoteTaskName")
        assertEquals(expectedGradleParams, upload.gradleParams)
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "release   | master    | Merge Release into Master      | MergeReleaseIntoMaster      | true",
            "release9x | release   | Merge Release9x into Release   | MergeRelease9xIntoRelease   | false",
            "release8x | release9x | Merge Release8x into Release9x | MergeRelease8xIntoRelease9x | false",
        ],
    )
    fun `merge build type merges into the configured target`(
        branch: String,
        target: String,
        name: String,
        id: String,
        triggered: Boolean,
    ) {
        val model = setupModelFor(branch, target)
        val merge = model.findBuildTypeByName(name)

        assertEquals("Gradle_${branch.toCapitalized()}_Promotion_$id", merge.id.toString())
        gradleStep(merge.steps.items, 0).assertTasks(
            "updateReleaseVersionsOnMaster gitMergeReleaseToMaster createPreTestCommitPullRequestMergeReleaseIntoMaster " +
                "-PtriggeredBy=\"%teamcity.build.triggeredBy%\" -PmergeSourceBranch=$branch -PmergeTargetBranch=$target",
        )
        assertEquals(triggered, merge.triggers.items.isNotEmpty())
    }

    @ParameterizedTest
    @ValueSource(strings = ["release", "release9x"])
    fun `no merge build type without mergeTargetBranch`(branch: String) {
        val model = setupModelFor(branch)

        assertTrue(model.buildTypes.none { it.name.startsWith("Merge ") })
    }

    @Test
    fun `DEVELOCITY_ACCESS_KEY is a password parameter`() {
        assertTrue(
            setupModelFor("master")
                .params.params
                .single { it.name == "env.DEVELOCITY_ACCESS_KEY" }
                .spec is ParameterSpecPassword,
        )
    }

    private fun setupModelFor(
        branchName: String,
        mergeTargetBranch: String? = null,
    ): PromotionProject {
        // Set the project id here, so we can use methods on the DslContext
        DslContext.projectId = AbsoluteId("Gradle_${branchName.toCapitalized()}")
        DslContext.addParameters("branch" to branchName)
        return PromotionProject(VersionedSettingsBranch(branchName, mergeTargetBranch))
    }

    private fun gradleStep(
        steps: List<BuildStep>,
        index: Int,
    ): GradleBuildStep {
        assertTrue(steps.size > index)
        return steps[index] as GradleBuildStep
    }

    private fun GradleBuildStep.assertTasks(expectedTasks: String) = assertEquals(expectedTasks, this.tasks)

    private fun PromotionProject.findBuildTypeByName(name: String) = this.buildTypes.find { it.name == name }!!
}
