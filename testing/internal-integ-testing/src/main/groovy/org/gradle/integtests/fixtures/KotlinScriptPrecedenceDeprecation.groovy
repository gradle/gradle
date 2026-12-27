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

package org.gradle.integtests.fixtures

import groovy.transform.SelfType

/**
 * Apply this trait to tests that emit the deprecation introduced for issue #34110,
 * when a directory contains both a Groovy DSL and a Kotlin DSL script with the same name
 * and Gradle runs the Groovy DSL script.
 *
 * <p>See {@code org.gradle.initialization.scripts.KotlinScriptPrecedenceDeprecation}
 * for the production emitter. The expected message here must stay in sync with it.
 */
@SelfType(HasGradleExecutor)
trait KotlinScriptPrecedenceDeprecation {

    /**
     * Expects the deprecation for {@code <basename>.gradle} and {@code <basename>.gradle.kts} in the given directory.
     *
     * @param basename the script name without extension, e.g. "build", "settings" or "init"
     */
    void expectKotlinScriptIgnoredDeprecation(File directory, String basename) {
        executer.expectDocumentedDeprecationWarning(
            kotlinScriptIgnoredDeprecationSummary(directory, basename) + " " +
                "Starting with Gradle 10, Gradle will run '${basename}.gradle.kts'. " +
                "Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_9.html#kotlin_dsl_script_precedence"
        )
    }

    /**
     * The first sentences of the deprecation, which are also the contextual label of the reported problem.
     */
    static String kotlinScriptIgnoredDeprecationSummary(File directory, String basename) {
        "Directory '${directory}' contains both '${basename}.gradle' and '${basename}.gradle.kts'. Gradle runs '${basename}.gradle'. " +
            "This behavior has been deprecated."
    }
}
