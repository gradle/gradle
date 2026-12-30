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

package org.gradle.api.internal.tasks.testing.results.serializable

import org.gradle.api.internal.tasks.testing.source.DefaultNoSource
import org.gradle.internal.serialize.kryo.KryoBackedDecoder
import org.gradle.internal.serialize.kryo.KryoBackedEncoder
import org.gradle.api.tasks.testing.TestResult
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

class SerializableTestResultStoreTest extends Specification {
    @TempDir
    Path tempDir

    def "rejects results written with an older store version"() {
        given:
        def encoder = new KryoBackedEncoder(Files.newOutputStream(tempDir.resolve("results-generic.bin")))
        encoder.writeSmallInt(1)
        encoder.writeSmallLong(1)
        encoder.close()
        Files.createFile(tempDir.resolve("output-events.bin"))
        def store = newStore()

        expect:
        !store.hasResultsSafe()

        when:
        store.hasResults()

        then:
        def e = thrown(UncheckedIOException)
        e.cause.message == "Unsupported version 1 of test results in '${tempDir.resolve("results-generic.bin")}', expected version 3. The results were probably written by a different Gradle version."
    }

    def "codec keeps whether a result is retried"() {
        given:
        def codec = new SerializableTestResult.Codec(tempDir.toAbsolutePath())
        def result = SerializableTestResult.builder()
            .name("flaky")
            .displayName("flaky()")
            .className("acme.FlakyTests")
            .source(DefaultNoSource.getInstance())
            .resultType(TestResult.ResultType.SUCCESS)
            .startTime(100)
            .endTime(200)
            .retried(retried)
            .build()
        def file = tempDir.resolve("result.bin")

        when:
        def encoder = new KryoBackedEncoder(Files.newOutputStream(file))
        codec.serialize(result, encoder)
        encoder.close()
        def decoder = new KryoBackedDecoder(Files.newInputStream(file))
        def read = codec.deserialize(decoder)
        decoder.close()

        then:
        read.retried == retried
        read.name == "flaky"
        read.displayName == "flaky()"
        read.resultType == TestResult.ResultType.SUCCESS
        read.endTime == 200

        where:
        retried << [true, false]
    }

    private SerializableTestResultStore newStore() {
        return new SerializableTestResultStore(tempDir, new SerializableTestResult.Codec(tempDir.toAbsolutePath()))
    }
}
