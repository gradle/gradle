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

package org.gradle.ide.fixtures

import org.gradle.integtests.fixtures.executer.GradleDistribution
import org.gradle.integtests.fixtures.executer.GradleExecuter
import org.gradle.internal.os.OperatingSystem
import org.gradle.test.fixtures.file.TestFile

/**
 * Runs builds from a distribution inside the Gradle user home, where the wrapper installs it.
 * <p>
 * Generated IDE files reference the project's {@code gradlew} only for such a distribution,
 * so tests of that reference need it.
 */
class DistributionInGradleUserHome {

    static void runBuildsFromGradleUserHome(GradleExecuter executer, GradleDistribution distribution) {
        executer.requireOwnGradleUserHomeDir("The wrapper installs distributions into the Gradle user home")
        executer.requireIsolatedDaemons()

        TestFile installation = executer.gradleUserHomeDir.file("wrapper/dists/gradle-under-test")
        distribution.gradleHomeDir.copyTo(installation)
        TestFile launcher = installation.file(OperatingSystem.current().getScriptName("bin/gradle"))
        executer.beforeExecute {
            usingExecutable(launcher.absolutePath)
        }
    }
}
