/*
 * Copyright 2025 the original author or authors.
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

package org.gradle.integtests.fixtures

import groovy.transform.CompileStatic
import org.gradle.test.fixtures.file.TestFile

@CompileStatic
trait CommonTestFilesFixture {

    /**
     * The root test directory, in which common test files are located,
     * such as the settings script, root project build script.
     */
    abstract TestFile getUserActionRootDir()

    /**
     * Default Groovy build script file - {@code build.gradle}
     * <p>
     * IDEA highlights the code in {@code buildFile << """..."""} and in
     * {@link LanguageSpecificTestFileFixture#buildFile(String)} and its overloads.
     */
    BuildGradleTestFile getBuildFile() {
        new BuildGradleTestFile(userActionRootDir, "build.gradle")
    }

    /**
     * Default Groovy settings script file - {@code settings.gradle}
     * <p>
     * IDEA highlights the code in {@code settingsFile << """..."""} and in
     * {@link LanguageSpecificTestFileFixture#settingsFile(String)} and its overloads.
     */
    SettingsGradleTestFile getSettingsFile() {
        new SettingsGradleTestFile(userActionRootDir, "settings.gradle")
    }

    /**
     * An init script file - {@code init.gradle}
     * <p>
     * IDEA highlights the code in {@code initScriptFile << """..."""} and in
     * {@link LanguageSpecificTestFileFixture#initScriptFile(String)} and its overloads.
     */
    InitGradleTestFile getInitScriptFile() {
        new InitGradleTestFile(userActionRootDir, "init.gradle")
    }

    /**
     * Root build properties file - {@code gradle.properties}
     * <p>
     * IDEA highlights the code in {@code propertiesFile << """..."""} and in
     * {@link LanguageSpecificTestFileFixture#propertiesFile(String)} and its overloads.
     */
    GradlePropertiesTestFile getPropertiesFile() {
        new GradlePropertiesTestFile(userActionRootDir, "gradle.properties")
    }

    /**
     * Default version catalog file - {@code gradle/libs.versions.toml}
     * <p>
     * IDEA highlights the code in {@code versionCatalogFile << """..."""} and in
     * {@link LanguageSpecificTestFileFixture#versionCatalogFile(String)} and its overloads.
     */
    VersionCatalogTestFile getVersionCatalogFile() {
        new VersionCatalogTestFile(userActionRootDir, "gradle/libs.versions.toml")
    }
}
