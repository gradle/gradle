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

package org.gradle.integtests.fixtures.problems

/**
 * Checks the problem that Gradle reports when a directory holds several scripts with the same base name.
 */
trait MultipleScriptFilesProblemFixture {

    /**
     * Checks that the problem names the selected script and the ignored scripts of the directory.
     *
     * @param basename the base name of the scripts: {@code settings}, {@code build} or {@code init}
     * @param selectedExtension the extension of the script that runs, such as {@code .gradle.kts}
     * @param ignoredExtensions the extensions of the other scripts, in lookup order
     */
    void assertMultipleScriptFilesProblem(ReceivedProblem problem, String basename, File directory, String selectedExtension, String... ignoredExtensions) {
        String ignoredList = ignoredExtensions.collect { "'$basename$it'" }.join(', ')
        String label = "Multiple $basename script files were found in directory '$directory'"
        assert problem.definition.id.fqid == 'Gradle:Build Definition:Multiple script files in one directory'
        assert problem.definition.id.displayName == 'Multiple script files in one directory'
        assert problem.contextualLabel == label
        assert problem.details == "$label. Selected '$basename$selectedExtension', and ignoring ${ignoredList}.".toString()
        assert problem.solutions == ["Delete the files $ignoredList in directory '$directory'".toString()]
    }
}
