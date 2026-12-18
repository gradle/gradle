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

import com.esotericsoftware.kryo.io.Input
import com.esotericsoftware.kryo.io.Output
import org.gradle.internal.cc.impl.serialize.ParallelStringEncoder.Companion.EMPTY_STRING_ID
import org.gradle.internal.cc.impl.serialize.ParallelStringEncoder.Companion.FIRST_STRING_ID
import org.gradle.internal.cc.impl.serialize.ParallelStringEncoder.Companion.NULL_STRING_ID
import org.gradle.internal.serialize.Decoder
import org.gradle.internal.serialize.Encoder
import org.gradle.internal.serialize.graph.StringDecoder
import org.gradle.internal.serialize.graph.StringEncoder
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread


/**
 * Writes the strings of one table of a chain, see [ChainedStringDecoder].
 *
 * Like [ParallelStringEncoder], but it starts with the strings and the next id of the tables before it,
 * so it only writes the strings those tables do not have.
 * A table that no new string needs is not created, unless [isRequired].
 */
internal
class ChainedStringEncoder(
    private val strings: ConcurrentHashMap<String, Int>,
    firstId: Int,
    private val isRequired: Boolean,
    private val openTable: () -> OutputStream
) : StringEncoder {

    companion object {
        fun first(openTable: () -> OutputStream) =
            ChainedStringEncoder(ConcurrentHashMap(), FIRST_STRING_ID, true, openTable)

        /** An encoder for the table after the given ones, which are in the order of their ids. */
        fun after(tables: List<String>, openTable: () -> OutputStream): ChainedStringEncoder {
            val strings = ConcurrentHashMap<String, Int>(tables.size * 2)
            tables.forEachIndexed { index, string -> strings[string] = FIRST_STRING_ID + index }
            return ChainedStringEncoder(strings, FIRST_STRING_ID + tables.size, false, openTable)
        }
    }

    private
    val lock = Any()

    private
    var nextId = firstId

    private
    var output: Output? = null

    private
    var isClosed = false

    /** Whether this encoder wrote a table file. */
    val isWritten: Boolean
        get() = synchronized(lock) { output != null }

    override fun writeNullableString(encoder: Encoder, string: CharSequence?) {
        if (string == null) {
            encoder.writeSmallInt(NULL_STRING_ID)
        } else {
            writeString(encoder, string)
        }
    }

    override fun writeString(encoder: Encoder, string: CharSequence) {
        encoder.writeSmallInt(
            if (string.isEmpty()) EMPTY_STRING_ID
            else strings.computeIfAbsent(string.toString(), ::doWriteString)
        )
    }

    /** An encoder for the next table, to use after this one is closed. */
    fun next(openTable: () -> OutputStream): ChainedStringEncoder =
        synchronized(lock) {
            check(isClosed) { "The string table must be closed before the next one starts." }
            ChainedStringEncoder(strings, nextId, false, openTable)
        }

    override fun close() {
        synchronized(lock) {
            if (isClosed) {
                return
            }
            isClosed = true
            if (output == null && isRequired) {
                output = Output(openTable())
            }
            output?.run {
                writeString("") // EOF
                close()
            }
        }
    }

    private
    fun doWriteString(string: String): Int =
        synchronized(lock) {
            check(!isClosed) { "The string table is closed." }
            val out = output ?: Output(openTable()).also { output = it }
            out.writeString(string)
            nextId++
        }
}


/** Opens a stream for each element, and closes the opened ones when one fails. */
internal
fun <T> List<T>.openAll(open: (T) -> InputStream): List<InputStream> {
    val streams = mutableListOf<InputStream>()
    try {
        forEach { streams.add(open(it)) }
    } catch (e: Throwable) {
        streams.forEach { it.close() }
        throw e
    }
    return streams
}


/**
 * Reads the string tables of a chain in order, in the background, so that the ids continue from one table to the next.
 * The tables are opened by the caller, so that they are opened while the caller holds the lock of the entry.
 * Each table is a sequence of non-empty strings followed by an empty string, as [ParallelStringEncoder] writes it.
 * A string is available as soon as it is read, so a reader does not wait for the tables after it.
 */
internal
class ChainedStringDecoder(tables: List<InputStream>) : StringDecoder, AutoCloseable {

    private
    class FutureString {

        private
        val latch = CountDownLatch(1)

        @Volatile
        private
        var string: String? = null

        @Volatile
        private
        var failure: Throwable? = null

        fun complete(s: String) {
            string = s
            latch.countDown()
        }

        fun fail(t: Throwable) {
            if (string == null) {
                failure = t
                latch.countDown()
            }
        }

        fun get(): String {
            if (!latch.await(1, TimeUnit.MINUTES)) {
                throw TimeoutException("Timeout while waiting for string")
            }
            return string ?: throw IllegalStateException("Could not read the string tables.", failure)
        }
    }

    private
    val strings = ConcurrentHashMap<Int, Any>()

    @Volatile
    private
    var isDone = false

    @Volatile
    private
    var failure: Throwable? = null

    @Volatile
    private
    var count = 0

    /** How long reading all tables took. */
    @Volatile
    var readNanos = 0L
        private set

    private
    val reader = thread(isDaemon = true, name = "string tables reader") {
        val start = System.nanoTime()
        var nextId = FIRST_STRING_ID
        try {
            for (table in tables) {
                Input(table).use { input ->
                    while (true) {
                        val string = input.readString()
                        if (string.isEmpty()) {
                            break
                        }
                        strings.compute(nextId++) { _, value ->
                            when (value) {
                                is FutureString -> value.complete(string)
                                else -> require(value == null)
                            }
                            string
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            failure = t
        } finally {
            tables.forEach { it.close() }
            count = nextId - FIRST_STRING_ID
            readNanos = System.nanoTime() - start
            isDone = true
            // A string that no table has, or that a failed table would have had, must not keep its reader waiting
            val missing = failure ?: IllegalStateException("The string tables have no such string.")
            strings.values.forEach { if (it is FutureString) it.fail(missing) }
        }
    }

    override fun readNullableString(decoder: Decoder): String? =
        when (val id = decoder.readSmallInt()) {
            NULL_STRING_ID -> null
            else -> doReadString(id)
        }

    override fun readString(decoder: Decoder): String =
        doReadString(decoder.readSmallInt())

    /**
     * All strings in the order of their ids, after all tables are read.
     */
    fun allStrings(): List<String> {
        reader.join()
        failure?.let { throw IllegalStateException("Could not read the string tables.", it) }
        return List(count) { strings[FIRST_STRING_ID + it] as String }
    }

    private
    fun doReadString(id: Int): String {
        if (id == EMPTY_STRING_ID) {
            return ""
        }
        return when (val stringOrFutureString = strings.computeIfAbsent(id) { FutureString() }) {
            is String -> stringOrFutureString
            is FutureString -> {
                if (isDone) {
                    // The reader finished before this id was requested, so no table has it
                    stringOrFutureString.fail(failure ?: IllegalStateException("The string tables have no string with id $id."))
                }
                stringOrFutureString.get()
            }
            else -> error("$stringOrFutureString is unexpected")
        }
    }

    override fun close() {
        reader.join(TimeUnit.MINUTES.toMillis(1))
    }
}
