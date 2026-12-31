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

import common.EXCHANGE_WORKLOAD_IDENTITY_TOKEN_STEP_NAME
import common.Os
import common.VersionedSettingsBranch
import common.applyWorkloadIdentity
import configurations.OsAwareBaseGradleBuildType
import jetbrains.buildServer.configs.kotlin.BuildType
import jetbrains.buildServer.configs.kotlin.DslContext
import jetbrains.buildServer.configs.kotlin.Project
import model.CIBuildModel
import model.DefaultFunctionalTestBucketProvider
import model.JsonBasedGradleSubprojectProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import projects.CheckProject
import java.io.File

class WorkloadIdentityTest {
    init {
        DslContext.initForTest()
    }

    @Test
    fun `only CheckLinks on master opts in`() {
        assertEquals(listOf("CheckLinks"), optedIn("master").map { it.name })
        assertEquals(emptyList<BuildType>(), optedIn("release"))
    }

    @Test
    fun `the pilot exchanges the token first, on EC2 agents`() {
        val pilot = optedIn("master").single()
        val params = pilot.params.params.associate { it.name to it.value }

        assertEquals(
            EXCHANGE_WORKLOAD_IDENTITY_TOKEN_STEP_NAME,
            pilot.steps.items
                .first()
                .name,
        )
        assertTrue(pilot.steps.items.any { it.name == "GRADLE_RUNNER" })
        assertEquals(
            "develocity.gradle.org",
            pilot.features.items
                .single { it.type == "oidcTokenOnDemand" }
                .params
                .single { it.name == "audiences" }
                .value,
        )
        assertEquals("%gbt.develocity.workload.identity.enabled%", params["env.WORKLOAD_IDENTITY_ENABLED"])
        assertEquals("usw2-edge.gradle.org", params["env.WORKLOAD_IDENTITY_HOST"])
        assertEquals("develocity.gradle.org", params["env.WORKLOAD_IDENTITY_AUDIENCE"])
        assertEquals("3", params["env.WORKLOAD_IDENTITY_EXPIRES_IN_HOURS"])
        assertEquals("false", params["env.DEVELOCITY_EDGE_DISCOVERY"])
        assertTrue(pilot.requirements.items.any { it.param == "teamcity.agent.name" && it.value == "^(ec|EC)2-.*$" })
    }

    @Test
    fun `rejects builds that are not Linux or have no execution timeout`() {
        assertRejected("only supported on Linux", Os.WINDOWS, timeout = 30)
        assertRejected("needs an execution timeout", Os.LINUX, timeout = 0)
    }

    private fun assertRejected(
        reason: String,
        os: Os,
        timeout: Int,
    ) {
        val build = OsAwareBaseGradleBuildType(os) { failureConditions { executionTimeoutMin = timeout } }
        val failure = assertThrows(IllegalArgumentException::class.java) { build.applyWorkloadIdentity("dv.example.com") }
        assertTrue(failure.message!!.contains(reason), failure.message)
    }

    private fun optedIn(branch: String): List<BuildType> {
        val subprojects = JsonBasedGradleSubprojectProvider(File("../.teamcity/subprojects.json"))
        val model = CIBuildModel(VersionedSettingsBranch(branch), "Check", buildScanTags = listOf("Check"), subprojects = subprojects)
        val project = CheckProject(model, DefaultFunctionalTestBucketProvider(model, File("./test-buckets.json").absoluteFile))
        return allBuildTypes(project).filter { build -> build.features.items.any { it.type == "oidcTokenOnDemand" } }
    }

    private fun allBuildTypes(project: Project): List<BuildType> = project.buildTypes + project.subProjects.flatMap { allBuildTypes(it) }
}
