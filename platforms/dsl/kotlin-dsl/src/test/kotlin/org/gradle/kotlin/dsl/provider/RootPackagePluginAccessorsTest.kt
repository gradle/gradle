/*
 * Copyright 2026 Gradle and contributors.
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

package org.gradle.kotlin.dsl.provider

import org.gradle.internal.classpath.DefaultClassPath
import org.gradle.kotlin.dsl.fixtures.TestWithTempFiles
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.MatcherAssert.assertThat
import org.jetbrains.org.objectweb.asm.ClassWriter
import org.jetbrains.org.objectweb.asm.Opcodes.ACC_PRIVATE
import org.jetbrains.org.objectweb.asm.Opcodes.ACC_PUBLIC
import org.jetbrains.org.objectweb.asm.Opcodes.ACC_STATIC
import org.jetbrains.org.objectweb.asm.Opcodes.V1_8
import org.junit.jupiter.api.Test
import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream


class RootPackagePluginAccessorsTest : TestWithTempFiles() {

    private
    val accessorDescriptor = "(Lorg/gradle/plugin/use/PluginDependenciesSpec;)Lorg/gradle/plugin/use/PluginDependencySpec;"

    @Test
    fun `finds accessor in the root package of a directory`() {
        assertThat(
            declaresRootPackagePluginAccessors(directoryWith("AccessorsKt.class" to classWithMethod(accessorDescriptor))),
            equalTo(true)
        )
    }

    @Test
    fun `finds accessor in the root package of a jar`() {
        assertThat(
            declaresRootPackagePluginAccessors(jarWith("AccessorsKt.class" to classWithMethod(accessorDescriptor))),
            equalTo(true)
        )
    }

    @Test
    fun `finds accessor on the plugins block receiver and on Object`() {
        listOf(
            "(Lorg/gradle/kotlin/dsl/PluginDependenciesSpecScope;)Lorg/gradle/plugin/use/PluginDependencySpec;",
            "(Ljava/lang/Object;)Lorg/gradle/plugin/use/PluginDependencySpec;"
        ).forEach { descriptor ->
            assertThat(
                descriptor,
                declaresRootPackagePluginAccessors(jarWith("AccessorsKt.class" to classWithMethod(descriptor))),
                equalTo(true)
            )
        }
    }

    @Test
    fun `ignores accessor in another package`() {
        val classFile = "org/acme/AccessorsKt.class" to classWithMethod(accessorDescriptor, "org/acme/AccessorsKt")
        assertThat(declaresRootPackagePluginAccessors(directoryWith(classFile)), equalTo(false))
        assertThat(declaresRootPackagePluginAccessors(jarWith(classFile)), equalTo(false))
    }

    @Test
    fun `ignores methods that cannot be the getter of an accessor`() {
        listOf(
            classWithMethod("(Ljava/lang/Object;)V"),
            classWithMethod("(Lorg/gradle/api/Project;)Lorg/gradle/plugin/use/PluginDependencySpec;"),
            classWithMethod("(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
            classWithMethod(accessorDescriptor, access = ACC_PRIVATE or ACC_STATIC),
            classWithMethod(accessorDescriptor, access = ACC_PUBLIC)
        ).forEach { classBytes ->
            assertThat(
                declaresRootPackagePluginAccessors(jarWith("HelpersKt.class" to classBytes)),
                equalTo(false)
            )
        }
    }

    private
    fun directoryWith(classFile: Pair<String, ByteArray>) =
        DefaultClassPath.of(
            newFolder().also { dir ->
                File(dir, classFile.first).apply { parentFile.mkdirs() }.writeBytes(classFile.second)
            }
        )

    private
    fun jarWith(classFile: Pair<String, ByteArray>) =
        DefaultClassPath.of(
            File(newFolder(), "classes.jar").also { jar ->
                JarOutputStream(jar.outputStream()).use { output ->
                    output.putNextEntry(JarEntry(classFile.first))
                    output.write(classFile.second)
                    output.closeEntry()
                }
            }
        )

    private
    fun classWithMethod(descriptor: String, className: String = "AccessorsKt", access: Int = ACC_PUBLIC or ACC_STATIC): ByteArray =
        ClassWriter(0).run {
            visit(V1_8, ACC_PUBLIC, className, null, "java/lang/Object", null)
            visitMethod(access, "getPlugin", descriptor, null, null).visitEnd()
            visitEnd()
            toByteArray()
        }
}
