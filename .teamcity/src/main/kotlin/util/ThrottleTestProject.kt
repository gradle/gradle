package util

import common.Os
import common.VersionedSettingsBranch
import common.requiresOs
import jetbrains.buildServer.configs.kotlin.BuildFeatures
import jetbrains.buildServer.configs.kotlin.BuildType
import jetbrains.buildServer.configs.kotlin.CheckoutMode
import jetbrains.buildServer.configs.kotlin.Project
import jetbrains.buildServer.configs.kotlin.ReuseBuilds
import jetbrains.buildServer.configs.kotlin.buildSteps.script
import vcsroots.useAbsoluteVcs

private const val THROTTLE_RESOURCE = "BTSecuritySThrottleTest"

private fun BuildFeatures.throttleReadLock() {
    feature {
        type = "JetBrains.SharedResources"
        param("locks-param", "$THROTTLE_RESOURCE readLock")
    }
}

class ThrottleTestLeaf(
    index: Int,
) : BuildType({
        id("Util_ThrottleTest_Leaf$index")
        name = "Throttle Test Leaf $index"

        vcs {
            useAbsoluteVcs(VersionedSettingsBranch.fromDslContext().vcsRootId())
            checkoutMode = CheckoutMode.MANUAL
        }

        steps {
            script {
                name = "Sleep"
                scriptContent = "sleep 60"
            }
        }

        features {
            throttleReadLock()
        }

        requirements {
            requiresOs(Os.LINUX)
        }

        failureConditions {
            executionTimeoutMin = 5
        }
    })

class ThrottleTestComposite(
    leaves: List<ThrottleTestLeaf>,
    locked: Boolean,
) : BuildType({
        val suffix = if (locked) "Locked" else "Unlocked"
        id("Util_ThrottleTest_All$suffix")
        name = "Throttle Test All ($suffix)"
        type = Type.COMPOSITE

        vcs {
            useAbsoluteVcs(VersionedSettingsBranch.fromDslContext().vcsRootId())
        }

        if (locked) {
            features {
                throttleReadLock()
            }
        }

        dependencies {
            leaves.forEach {
                snapshot(it) {
                    reuseBuilds = ReuseBuilds.NO
                }
            }
        }
    })

object ThrottleTestProject : Project({
    id("Util_ThrottleTest")
    name = "Throttle Test"

    val leaves = (1..6).map { ThrottleTestLeaf(it) }
    leaves.forEach { buildType(it) }
    buildType(ThrottleTestComposite(leaves, locked = false))
    buildType(ThrottleTestComposite(leaves, locked = true))
})
