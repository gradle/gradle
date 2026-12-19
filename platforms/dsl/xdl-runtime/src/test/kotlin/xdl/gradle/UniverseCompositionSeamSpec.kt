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

package xdl.gradle

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.gradle.api.xdl.internal.UniverseComposition
import xdl.classpath.ProjectOwner
import xdl.classpath.SchemaRoot
import xdl.gradle.defaults.PluginContribution
import xdl.classpath.schemaDir
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type

/**
 * The rule of [UniverseComposition] on the types that its methods return, over its signatures and over the values of
 * a composition. Neither the compiler nor a test with one classloader checks the rule otherwise.
 */
class UniverseCompositionSeamSpec : FunSpec({

    val xdlApiPrefix = "org.gradle.api.xdl."
    val allowedPrefixes = listOf("java.", xdlApiPrefix)

    fun allowed(className: String) = allowedPrefixes.any { className.startsWith(it) } ||
        className in setOf("boolean", "int", "long", "void")

    fun referencedClassNames(type: Type): List<String> = when (type) {
        is Class<*> -> listOf((if (type.isArray) type.componentType else type).name)
        is ParameterizedType -> referencedClassNames(type.rawType) + type.actualTypeArguments.flatMap { referencedClassNames(it) }
        else -> emptyList()
    }

    fun checkSignatures(iface: Class<*>) {
        val offending = iface.methods.flatMap { method: Method ->
            (referencedClassNames(method.genericReturnType) +
                method.genericParameterTypes.flatMap { referencedClassNames(it) })
                .filterNot(::allowed)
                .map { "${iface.simpleName}.${method.name}: $it" }
        }
        offending shouldBe emptyList()
    }

    test("every interface signature of the composition references only java.* / org.gradle.api.xdl.* types") {
        checkSignatures(UniverseComposition::class.java)
        UniverseComposition::class.java.declaredClasses.forEach(::checkSignatures)
        checkSignatures(org.gradle.api.xdl.internal.UniverseCompositionHolder::class.java)
    }

    test("a composed value's reachable object graph holds only JDK values behind the shared interfaces") {
        val root = schemaDir("gradle-xdl-jvm-ecosystem-1.0.jar", mapOf(
            "META-INF/xdl/jvm.xdls" to "root Jvm { jvm { v: Int } }",
        ))
        val composition = UniverseComposer.compose(
            schemaRoots = listOf(SchemaRoot(root, "org.gradle:jvm:1.0", ProjectOwner(":b", ":"))),
            appliedBuilds = listOf(AppliedBuildRef(":b", ":")),
            pluginDefaults = listOf(PluginContribution("p", "d", listOf("q"), "pre")),
        )

        fun checkValue(value: Any?, path: String) {
            when (value) {
                null, is String, is Boolean, is File, is Number -> {}
                is List<*> -> value.forEachIndexed { i, item -> checkValue(item, "$path[$i]") }
                else -> {
                    val implemented = value.javaClass.interfaces.map { it.name }
                    (implemented.any { it.startsWith(xdlApiPrefix) }) shouldBe true
                    value.javaClass.methods
                        .filter { it.declaringClass.name.startsWith(xdlApiPrefix) && it.parameterCount == 0 }
                        .forEach { accessor -> checkValue(accessor.invoke(value), "$path.${accessor.name}") }
                }
            }
        }
        checkValue(composition, "composition")
    }
})
