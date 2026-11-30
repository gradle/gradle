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

package org.gradle.smoketests

import org.gradle.integtests.fixtures.versions.KotlinGradlePluginVersions
import org.gradle.internal.reflect.validation.ValidationMessageChecker
import org.gradle.util.internal.VersionNumber

/**
 * Validation problems reported for the Kotlin Gradle plugin, which other plugins and builds apply too.
 */
trait WithKotlinGradlePluginValidationProblems implements ValidationMessageChecker {

    List<String> kotlinGradlePluginValidationWarnings(VersionNumber kotlinVersion) {
        if (kotlinVersion < KotlinGradlePluginVersions.KOTLIN_2_0_20) {
            return ['includeBridgeDirectory', 'includeKotlinRuntimeDirectory', 'syntheticInterfacesPath'].collect { propertyName ->
                incorrectUseOfFileAnnotation {
                    type('org.jetbrains.kotlin.gradle.plugin.mpp.apple.swiftexport.CopySwiftExportIntermediatesForConsumer').property(propertyName)
                        .annotation('InputDirectory').propertyType('RegularFileProperty').represents('a regular file').expects('a directory')
                        .solution('Annotate with @InputFile for regular files')
                        .solution('Change the property type to hold directories, for example DirectoryProperty or ListProperty<Directory>')
                        .includeLink()
                }
            }
        }
        // https://youtrack.jetbrains.com/issue/KT-92209
        List<String> setupTasks
        if (kotlinVersion < KotlinGradlePluginVersions.KOTLIN_2_1_0) {
            setupTasks = []
        } else if (kotlinVersion < KotlinGradlePluginVersions.KOTLIN_2_2_0) {
            setupTasks = ['js.AbstractSetupTask', 'js.binaryen.BinaryenSetupTask', 'js.d8.D8SetupTask', 'js.nodejs.NodeJsSetupTask', 'js.yarn.YarnSetupTask']
        } else if (kotlinVersion < KotlinGradlePluginVersions.KOTLIN_2_3_0) {
            setupTasks = ['js.AbstractSetupTask', 'js.nodejs.NodeJsSetupTask', 'js.yarn.YarnSetupTask', 'wasm.binaryen.BinaryenSetupTask', 'wasm.d8.D8SetupTask']
        } else if (kotlinVersion < KotlinGradlePluginVersions.KOTLIN_2_4_0) {
            setupTasks = ['js.AbstractSetupTask', 'js.nodejs.NodeJsSetupTask', 'js.swc.SwcSetupTask', 'js.yarn.YarnSetupTask', 'wasm.binaryen.BinaryenSetupTask', 'wasm.d8.D8SetupTask']
        } else {
            setupTasks = ['js.AbstractSetupTask', 'js.nodejs.NodeJsSetupTask', 'js.swc.SwcSetupTask', 'js.yarn.YarnSetupTask', 'wasm.binaryen.BinaryenSetupTask', 'wasm.d8.D8SetupTask', 'wasm.wasmtime.WasmtimeSetupTask']
        }
        setupTasks.collect { setupTask ->
            incorrectUseOfFileAnnotation {
                type("org.jetbrains.kotlin.gradle.targets.$setupTask").property('destinationProvider')
                    .annotation('OutputDirectory').propertyType('RegularFileProperty').represents('a regular file').expects('a directory')
                    .solution('Annotate with @OutputFile for regular files')
                    .solution('Change the property type to hold directories, for example DirectoryProperty or ListProperty<Directory>')
                    .includeLink()
            }
        }
    }

    /**
     * The Kotlin Gradle plugin version that the Android Gradle plugin depends on and applies.
     */
    VersionNumber kotlinVersionOfAndroidGradlePlugin(String androidGradlePluginVersion) {
        VersionNumber.parse(androidGradlePluginVersion).baseVersion >= VersionNumber.parse('9.6.0')
            ? VersionNumber.parse('2.4.20')
            : VersionNumber.parse('2.2.10')
    }
}
