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

import org.gradle.internal.classpath.ClassPath
import org.gradle.kotlin.dsl.PluginDependenciesSpecScope
import org.gradle.model.internal.asm.AsmConstants.ASM_LEVEL
import org.gradle.plugin.use.PluginDependenciesSpec
import org.jetbrains.org.objectweb.asm.ClassReader
import org.jetbrains.org.objectweb.asm.ClassVisitor
import org.jetbrains.org.objectweb.asm.MethodVisitor
import org.jetbrains.org.objectweb.asm.Opcodes.ACC_PUBLIC
import org.jetbrains.org.objectweb.asm.Opcodes.ACC_STATIC
import org.jetbrains.org.objectweb.asm.Type
import java.io.File
import java.util.jar.JarFile


/**
 * Tells whether the root package of [classPath] declares an extension property that applies to [PluginDependenciesSpec].
 *
 * Build scripts are in the root package, so such a property takes precedence over a core plugin accessor of the same name.
 * Besides [PluginDependenciesSpec] itself, this includes [PluginDependenciesSpecScope], the receiver of the `plugins` block,
 * and receivers that erase to `Object`, such as `Any`, `Any?` or an unbounded type parameter.
 */
internal
fun declaresRootPackagePluginAccessors(classPath: ClassPath): Boolean =
    classPath.asFiles.any { entry ->
        when {
            entry.isDirectory -> declaresRootPackagePluginAccessorsInDirectory(entry)
            entry.isFile && entry.extension.lowercase() in setOf("jar", "zip") -> declaresRootPackagePluginAccessorsInJar(entry)
            else -> false
        }
    }


private
fun declaresRootPackagePluginAccessorsInDirectory(dir: File): Boolean =
    dir.listFiles().orEmpty().any { file ->
        file.isFile && file.name.endsWith(".class") && declaresPluginAccessor(file.readBytes())
    }


private
fun declaresRootPackagePluginAccessorsInJar(jar: File): Boolean =
    JarFile(jar, false).use { jarFile ->
        jarFile.entries().asSequence().any { entry ->
            !entry.isDirectory && '/' !in entry.name && entry.name.endsWith(".class")
                && declaresPluginAccessor(jarFile.getInputStream(entry).use { it.readBytes() })
        }
    }


private
fun declaresPluginAccessor(classBytes: ByteArray): Boolean =
    PluginAccessorClassVisitor().also {
        ClassReader(classBytes).accept(it, ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
    }.found


private
class PluginAccessorClassVisitor : ClassVisitor(ASM_LEVEL) {

    var found = false

    override fun visitMethod(access: Int, name: String?, descriptor: String, signature: String?, exceptions: Array<out String>?): MethodVisitor? {
        if (isVisibleStaticMethod(access) && isPluginAccessorGetterDescriptor(descriptor)) {
            found = true
        }
        return null
    }

    /**
     * Only public methods can be the getter of an extension property that a build script sees.
     * Synthetic ones count too: `@get:JvmSynthetic` and inline getters with a reified type parameter are synthetic, and Kotlin still resolves to them.
     */
    private
    fun isVisibleStaticMethod(access: Int): Boolean =
        access and ACC_STATIC != 0 && access and ACC_PUBLIC != 0

    private
    fun isPluginAccessorGetterDescriptor(descriptor: String): Boolean =
        !descriptor.endsWith(")V") && pluginAccessorDescriptorPrefixes.any(descriptor::startsWith)
}


private
val pluginAccessorDescriptorPrefixes = listOf(PluginDependenciesSpec::class.java, PluginDependenciesSpecScope::class.java, Any::class.java).map { receiver ->
    "(${Type.getDescriptor(receiver)})"
}
