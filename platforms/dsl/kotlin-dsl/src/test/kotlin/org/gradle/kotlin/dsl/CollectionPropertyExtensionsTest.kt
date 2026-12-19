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

package org.gradle.kotlin.dsl

import org.gradle.api.internal.provider.Providers
import org.gradle.util.TestUtil
import org.junit.Test
import kotlin.test.assertEquals


class CollectionPropertyExtensionsTest {

    private
    val objects = TestUtil.objectFactory()

    @Test
    fun `plusAssign adds to a list property without a value`() {
        val list = objects.listProperty(String::class.java)

        list += "a"

        assertEquals(listOf("a"), list.get())
    }

    @Test
    fun `plusAssign adds to the explicit value of a list property`() {
        val list = objects.listProperty(String::class.java).value(listOf("a"))

        list += "b"

        assertEquals(listOf("a", "b"), list.get())
    }

    @Test
    fun `plusAssign keeps the convention of a list property`() {
        val list = objects.listProperty(String::class.java).convention(listOf("a"))

        list += "b"
        list += Providers.of("c")
        list += listOf("d")
        list += arrayOf("e")
        list += Providers.of(listOf("f"))

        assertEquals(listOf("a", "b", "c", "d", "e", "f"), list.get())
    }

    @Test
    fun `plusAssign keeps the convention of a set property`() {
        val set = objects.setProperty(String::class.java).convention(setOf("a"))

        set += "b"

        assertEquals(setOf("a", "b"), set.get())
    }

    @Test
    fun `plusAssign and indexed assignment keep the convention of a map property`() {
        val map = objects.mapProperty(String::class.java, Int::class.javaObjectType).convention(mapOf("a" to 1))

        map += "b" to 2
        map += Providers.of("c" to 3)
        map += mapOf("d" to 4)
        map += Providers.of(mapOf("e" to 5))
        map["f"] = 6
        map["g"] = Providers.of(7)

        assertEquals(mapOf("a" to 1, "b" to 2, "c" to 3, "d" to 4, "e" to 5, "f" to 6, "g" to 7), map.get())
    }

    @Test
    fun `indexed access returns the mapped value`() {
        val map = objects.mapProperty(String::class.java, Int::class.javaObjectType).value(mapOf("a" to 1))

        assertEquals(1, map["a"].get())
        assertEquals(false, map["b"].isPresent)
    }
}
