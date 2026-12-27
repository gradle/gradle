/*
 * Copyright 2016 the original author or authors.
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

package org.gradle.integtests.fixtures.build

import org.gradle.integtests.fixtures.BuildGradleTestFile
import org.gradle.integtests.fixtures.GradlePropertiesTestFile
import org.gradle.integtests.fixtures.GroovyBuildScriptLanguage
import org.gradle.integtests.fixtures.SettingsGradleTestFile
import org.gradle.test.fixtures.file.TestFile

class BuildTestFile extends TestFile {
    private final String projectName

    BuildTestFile(TestFile rootDir, String projectName) {
        super(rootDir)
        this.projectName = projectName
    }

    String getRootProjectName() {
        projectName
    }

    BuildGradleTestFile getBuildFile() {
        new BuildGradleTestFile(this, "build.gradle")
    }

    void buildFile(@GroovyBuildScriptLanguage String script) {
        buildFile << script
    }

    SettingsGradleTestFile getSettingsFile() {
        new SettingsGradleTestFile(this, "settings.gradle")
    }

    GradlePropertiesTestFile getGradlePropertiesFile() {
        new GradlePropertiesTestFile(this, "gradle.properties")
    }

    void addChildDir(String name) {
        file(name).file("build.gradle") << "// Dummy child build"
    }

    BuildTestFile project(String name) {
        return new BuildTestFile(file(name), name)
    }
}
