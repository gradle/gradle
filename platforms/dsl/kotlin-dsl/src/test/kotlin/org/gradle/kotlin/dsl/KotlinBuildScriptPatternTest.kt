/*
 * Copyright 2021 the original author or authors.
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

package org.gradle.kotlin.dsl

import org.gradle.util.internal.TextUtil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import kotlin.io.path.Path
import kotlin.io.path.pathString
import kotlin.reflect.KClass
import kotlin.reflect.full.findAnnotation
import kotlin.script.experimental.annotations.KotlinScript
import kotlin.script.experimental.api.ScriptCompilationConfiguration
import kotlin.script.experimental.util.PropertiesCollection


class KotlinBuildScriptPatternTest {
    enum class ScriptType {
        BUILD,
        INIT,
        SETTINGS
    }

    data class Script(val name: String, val type: ScriptType)

    companion object {
        @JvmStatic
        fun scripts(): Iterable<Script> = listOf(
            Script("settings.gradle.kts", ScriptType.SETTINGS),
            Script("my.settings.gradle.kts", ScriptType.SETTINGS),
            Script("init.gradle.kts", ScriptType.INIT),
            Script("my.init.gradle.kts", ScriptType.INIT),
            Script("build.gradle.kts", ScriptType.BUILD),
            Script("no-settings.gradle.kts", ScriptType.BUILD),
            Script("no-init.gradle.kts", ScriptType.BUILD),
            Script("anything.gradle.kts", ScriptType.BUILD),
        )
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scripts")
    fun `recognizes build scripts from script templates`(script: Script) {
        checkScriptRecognizedBy(script, KotlinProjectScriptTemplate::class, ScriptType.BUILD)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scripts")
    fun `recognizes settings scripts from script templates`(script: Script) {
        checkScriptRecognizedBy(script, KotlinSettingsScriptTemplate::class, ScriptType.SETTINGS)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scripts")
    fun `recognizes init scripts from script templates`(script: Script) {
        checkScriptRecognizedBy(script, KotlinGradleScriptTemplate::class, ScriptType.INIT)
    }

    private
    fun checkScriptRecognizedBy(script: Script, scriptParserClass: KClass<*>, supportedScriptType: ScriptType) {
        // Matching happens against a full path in IntelliJ
        val filePath = TextUtil.normaliseFileSeparators(Path("/some/path/to", script.name).pathString)
        assertScriptFilePatternMatches(script, filePathPatternFrom(scriptParserClass), supportedScriptType, filePath)
    }

    private
    fun filePathPatternFrom(scriptParserClass: KClass<*>): String {
        val kotlinScriptAnnotation = scriptParserClass.findAnnotation<KotlinScript>()!!
        val compilationConfigClass = kotlinScriptAnnotation.compilationConfiguration
        val compilationConfigConstructor = compilationConfigClass.java.constructors.single().apply {
            isAccessible = true
        }
        val compilationConfig = compilationConfigConstructor.newInstance() as ScriptCompilationConfiguration
        return compilationConfig[PropertiesCollection.Key<String>("filePathPattern")]!!
    }

    private
    fun assertScriptFilePatternMatches(script: Script, scriptFilePattern: String, supportedScriptType: ScriptType, filePathOrName: String) {
        val shouldMatch = script.type == supportedScriptType
        assertEquals(
            shouldMatch,
            filePathOrName.matches(scriptFilePattern.toRegex()),
            "$filePathOrName should${if (shouldMatch) "" else " not"} match $scriptFilePattern"
        )
    }
}
