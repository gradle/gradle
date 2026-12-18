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

package org.gradle.internal.cc.impl.serialize

import com.esotericsoftware.kryo.KryoException
import org.gradle.internal.serialize.kryo.KryoBackedDecoder
import org.gradle.internal.serialize.kryo.KryoBackedEncoder
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.MatcherAssert.assertThat
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread


class ChainedStringTablesTest {

    private
    val tables = mutableListOf<ByteArrayOutputStream>()

    private
    fun newTable(): () -> ByteArrayOutputStream = { ByteArrayOutputStream().also { tables.add(it) } }

    @Test
    fun `parallel writers get one id per string and a reader gets the same strings`() {
        val encoder = ChainedStringEncoder.first(newTable())
        val start = CountDownLatch(1)
        val outputs = (0 until 8).map { ByteArrayOutputStream() }
        val writers = outputs.mapIndexed { writer, output ->
            thread {
                start.await()
                KryoBackedEncoder(output).use { kryo ->
                    // Each writer writes the shared strings in its own order
                    (0 until 500).map { "shared-${(it * (writer + 1)) % 500}" }.forEach { encoder.writeString(kryo, it) }
                    encoder.writeString(kryo, "own-$writer")
                }
            }
        }
        start.countDown()
        writers.forEach { it.join() }
        encoder.close()

        assertThat(tables.size, equalTo(1))
        ChainedStringDecoder(tables.map { ByteArrayInputStream(it.toByteArray()) }).use { decoder ->
            assertThat(decoder.allStrings().size, equalTo(508))
            assertThat(decoder.allStrings().toSet().size, equalTo(508))
            outputs.forEachIndexed { writer, output ->
                val kryo = KryoBackedDecoder(ByteArrayInputStream(output.toByteArray()))
                (0 until 500).forEach { assertThat(decoder.readString(kryo), equalTo("shared-${(it * (writer + 1)) % 500}")) }
                assertThat(decoder.readString(kryo), equalTo("own-$writer"))
            }
        }
    }

    @Test
    fun `a later table continues the ids and writes only new strings`() {
        val first = ChainedStringEncoder.first(newTable())
        val firstData = encode(first, "a", "b", "", null)
        first.close()

        val stored = ChainedStringDecoder(listOf(ByteArrayInputStream(tables[0].toByteArray()))).use { it.allStrings() }
        assertThat(stored, equalTo(listOf("a", "b")))

        val unchanged = ChainedStringEncoder.after(stored, newTable())
        encode(unchanged, "b", "a")
        unchanged.close()
        assertFalse(unchanged.isWritten)

        val second = ChainedStringEncoder.after(stored, newTable())
        val secondData = encode(second, "b", "c", "a", "c")
        second.close()
        assertTrue(second.isWritten)
        assertThat(tables.size, equalTo(2))

        ChainedStringDecoder(tables.map { ByteArrayInputStream(it.toByteArray()) }).use { decoder ->
            assertThat(decoder.allStrings(), equalTo(listOf("a", "b", "c")))
            assertThat(decode(decoder, firstData, 4), equalTo(listOf("a", "b", "", null)))
            assertThat(decode(decoder, secondData, 4), equalTo(listOf("b", "c", "a", "c")))
        }
    }

    @Test
    fun `the next table of a store continues the ids of the first one`() {
        val first = ChainedStringEncoder.first(newTable())
        val firstData = encode(first, "a")
        first.close()
        val next = first.next(newTable())
        val nextData = encode(next, "a", "b")
        next.close()

        ChainedStringDecoder(tables.map { ByteArrayInputStream(it.toByteArray()) }).use { decoder ->
            assertThat(decode(decoder, firstData, 1), equalTo(listOf("a")))
            assertThat(decode(decoder, nextData, 2), equalTo(listOf("a", "b")))
        }
    }

    @Test
    fun `a reader that needs no string of a later table does not depend on it`() {
        val first = ChainedStringEncoder.first(newTable())
        val data = encode(first, "a", "b")
        first.close()

        val brokenTable = object : InputStream() {
            override fun read(): Int = throw IOException("broken table")
        }
        ChainedStringDecoder(listOf(ByteArrayInputStream(tables[0].toByteArray()), brokenTable)).use { decoder ->
            assertThat(decode(decoder, data, 2), equalTo(listOf("a", "b")))
            val failure = assertThrows(IllegalStateException::class.java) { decoder.allStrings() }
            assertTrue(failure.cause is KryoException)
            // An id of the missing table fails instead of waiting
            val laterId = ByteArrayOutputStream().also { out -> KryoBackedEncoder(out).use { it.writeSmallInt(ParallelStringEncoder.FIRST_STRING_ID + 2) } }
            assertThrows(IllegalStateException::class.java) { decoder.readString(KryoBackedDecoder(ByteArrayInputStream(laterId.toByteArray()))) }
        }
    }

    @Test
    fun `the first table is written even without strings`() {
        val first = ChainedStringEncoder.first(newTable())
        first.close()
        assertTrue(first.isWritten)
        ChainedStringDecoder(tables.map { ByteArrayInputStream(it.toByteArray()) }).use { decoder ->
            assertThat(decoder.allStrings(), equalTo(emptyList()))
        }
    }

    private
    fun encode(encoder: ChainedStringEncoder, vararg strings: String?): ByteArray =
        ByteArrayOutputStream().also { out ->
            KryoBackedEncoder(out).use { kryo -> strings.forEach { encoder.writeNullableString(kryo, it) } }
        }.toByteArray()

    private
    fun decode(decoder: ChainedStringDecoder, data: ByteArray, count: Int): List<String?> {
        val kryo = KryoBackedDecoder(ByteArrayInputStream(data))
        return List(count) { decoder.readNullableString(kryo) }
    }
}
