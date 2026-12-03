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

package org.gradle.initialization;

import org.gradle.internal.deprecation.DeprecationLogger;
import org.gradle.internal.scripts.ScriptResolutionResult;

import java.io.File;

/**
 * Emits a deprecation warning when Gradle runs the Groovy DSL script of a directory that also contains a Kotlin DSL script with the same base name.
 * Starting with Gradle 10, Gradle runs the Kotlin DSL script in that case.
 */
public final class KotlinScriptPrecedenceDeprecation {

    private static final String GROOVY_EXTENSION = ".gradle";
    private static final String KOTLIN_EXTENSION = ".gradle.kts";

    private KotlinScriptPrecedenceDeprecation() {
    }

    /**
     * Nags when the resolution selected the Groovy DSL script and ignored a Kotlin DSL script with the same base name.
     */
    public static void nagIfKotlinScriptIsIgnored(ScriptResolutionResult result) {
        File selectedCandidate = result.getSelectedCandidate();
        if (selectedCandidate == null || !selectedCandidate.getName().equals(result.getBasename() + GROOVY_EXTENSION)) {
            return;
        }
        String kotlinScriptName = result.getBasename() + KOTLIN_EXTENSION;
        if (result.getIgnoredCandidates().stream().anyMatch(candidate -> candidate.getName().equals(kotlinScriptName))) {
            nag(result.getDirectory(), selectedCandidate.getName(), kotlinScriptName);
        }
    }

    /**
     * Nags when the given script is a Groovy DSL script with the given base name and its directory also contains the Kotlin DSL script with that base name.
     */
    public static void nagIfKotlinScriptIsIgnored(File selectedScript, String basename) {
        if (!selectedScript.getName().equals(basename + GROOVY_EXTENSION)) {
            return;
        }
        File directory = selectedScript.getParentFile();
        String kotlinScriptName = basename + KOTLIN_EXTENSION;
        if (new File(directory, kotlinScriptName).isFile()) {
            nag(directory, selectedScript.getName(), kotlinScriptName);
        }
    }

    private static void nag(File directory, String groovyScriptName, String kotlinScriptName) {
        DeprecationLogger.deprecateBehaviour(
                String.format(
                    "Directory '%s' contains both '%s' and '%s'. Gradle runs '%s'.",
                    directory,
                    groovyScriptName,
                    kotlinScriptName,
                    groovyScriptName
                )
            )
            .withProblemName("Groovy DSL script runs instead of Kotlin DSL script")
            .startingWithGradle10(String.format("Gradle will run '%s'", kotlinScriptName))
            .withUpgradeGuideSection(9, "kotlin_dsl_script_precedence")
            .nagUser();
    }
}
