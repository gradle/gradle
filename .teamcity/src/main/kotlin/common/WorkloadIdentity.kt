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

package common

import configurations.OsAwareBaseGradleBuildType
import jetbrains.buildServer.configs.kotlin.buildSteps.script
import model.SpecificBuild

/** The audience of the OIDC tokens: the Develocity server that holds the Workload Identity rules, not the Edge the build talks to. */
const val WORKLOAD_IDENTITY_AUDIENCE = "develocity.gradle.org"

/** The host `DEVELOCITY_SERVER_URL` names on EC2 agents. */
const val WORKLOAD_IDENTITY_HOST = "usw2-edge.gradle.org"

const val EXCHANGE_WORKLOAD_IDENTITY_TOKEN_STEP_NAME = "EXCHANGE_WORKLOAD_IDENTITY_TOKEN"

/** The builds that authenticate to Develocity with Workload Identity, in the master pipeline only. */
private val workloadIdentityBuilds = setOf(SpecificBuild.CheckLinks)

fun usesWorkloadIdentity(
    branch: VersionedSettingsBranch,
    build: SpecificBuild,
) = branch.isMaster && build in workloadIdentityBuilds

/**
 * Makes the build replace its long-lived Develocity access key for [host] with a short-lived token before any other step.
 * Call it once the build's steps and execution timeout are set.
 */
fun OsAwareBaseGradleBuildType.applyWorkloadIdentity(host: String) {
    val timeout = failureConditions.executionTimeoutMin
    require(os == Os.LINUX) { "$name: Workload Identity is only supported on Linux" }
    require(timeout > 0) { "$name: Workload Identity needs an execution timeout" }

    requirements {
        requiresEc2Agent()
    }
    features {
        // The on-demand feature of the JetBrains OIDC plugin, which has no typed DSL here. One audience per line.
        feature {
            type = "oidcTokenOnDemand"
            param("audiences", WORKLOAD_IDENTITY_AUDIENCE)
        }
    }
    params {
        // The kill switch, defined on the server outside the versioned settings.
        param("env.WORKLOAD_IDENTITY_ENABLED", "%gbt.develocity.workload.identity.enabled%")
        param("env.WORKLOAD_IDENTITY_HOST", host)
        param("env.WORKLOAD_IDENTITY_AUDIENCE", WORKLOAD_IDENTITY_AUDIENCE)
        // The timeout rounded up to hours, plus one, so the token outlives the build.
        param("env.WORKLOAD_IDENTITY_EXPIRES_IN_HOURS", "${(timeout + 59) / 60 + 1}")
        // The token is only for this host, so the build must not discover another Edge.
        param("env.DEVELOCITY_EDGE_DISCOVERY", "false")
    }
    steps {
        script {
            name = EXCHANGE_WORKLOAD_IDENTITY_TOKEN_STEP_NAME
            // The build's credentials are passed here rather than as parameters, so that no other step sees them.
            scriptContent =
                """
                export TEAMCITY_SERVER_URL='%teamcity.serverUrl%'
                export TEAMCITY_BUILD_CREDENTIALS='%system.teamcity.auth.userId%:%system.teamcity.auth.password%'
                .teamcity/scripts/exchange-workload-identity-token.sh
                """.trimIndent()
            skipConditionally(this@applyWorkloadIdentity)
        }
        items.add(0, items.removeAt(items.lastIndex))
    }
}
