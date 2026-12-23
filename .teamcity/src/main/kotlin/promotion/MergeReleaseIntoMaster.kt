/*
 * Copyright 2019 the original author or authors.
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

package promotion

import common.VersionedSettingsBranch
import common.gradleWrapper
import common.toCapitalized
import jetbrains.buildServer.configs.kotlin.AbsoluteId
import jetbrains.buildServer.configs.kotlin.triggers.finishBuildTrigger

class MergeReleaseIntoMaster(
    vcsBranch: VersionedSettingsBranch,
    target: String,
) : BasePromotionBuildType() {
    init {
        val source = vcsBranch.branchName
        id("Promotion_Merge${source.toCapitalized()}Into${target.toCapitalized()}")
        name = "Merge ${source.toCapitalized()} into ${target.toCapitalized()}"

        steps {
            gradleWrapper {
                tasks =
                    listOf(
                        "updateReleaseVersionsOnMaster",
                        "gitMergeReleaseToMaster",
                        "createPreTestCommitPullRequestMergeReleaseIntoMaster",
                        "-PtriggeredBy=\"%teamcity.build.triggeredBy%\"",
                        "-PmergeSourceBranch=$source",
                        "-PmergeTargetBranch=$target",
                    ).joinToString(" ")
                useGradleWrapper = true
            }
        }

        if (vcsBranch.isRelease) {
            triggers {
                finishBuildTrigger {
                    buildType =
                        "Gradle_${vcsBranch.branchName.uppercase()}_${NIGHTLY_SNAPSHOT_BUILD_ID}"
                    successfulOnly = true
                    branchFilter = "+:*"
                }
            }
        }

        dependencies {
            dependency(
                AbsoluteId("Gradle_${vcsBranch.branchName.uppercase()}_${NIGHTLY_SNAPSHOT_BUILD_ID}"),
            ) {
                artifacts {
                    buildRule = lastSuccessful()
                    artifactRules = "version-info.properties => ./"
                }
            }
        }
    }
}
