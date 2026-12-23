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

package org.gradle.internal.serialize

import org.gradle.internal.serialize.kryo.KryoBackedDecoder
import org.gradle.internal.serialize.kryo.KryoBackedEncoder
import spock.lang.Specification

import java.nio.file.Path
import java.nio.file.Paths

class RelocatableFileSerializerTest extends Specification {
    // Absolute on every platform
    private static final Path ROOT = new File("").absoluteFile.toPath().root
    private static final Path WRITTEN_BASE = ROOT.resolve("written").resolve("build")
    private static final Path READ_BASE = ROOT.resolve("relocated").resolve("build")

    def "relocates #description to the deserializer's base directory"() {
        expect:
        roundTrip(file) == expected

        where:
        description                    | file                                         | expected
        "a file in the base directory" | WRITTEN_BASE.resolve("src/Test.kt").toFile() | READ_BASE.resolve("src/Test.kt").toFile()
        "the base directory itself"    | WRITTEN_BASE.toFile()                        | READ_BASE.toFile()
    }

    def "keeps #description as it is"() {
        expect:
        roundTrip(file) == file

        where:
        description                                          | file
        "a file outside the base directory"                  | WRITTEN_BASE.resolveSibling("other/Test.kt").toFile()
        "a file outside the base directory via '..'"         | WRITTEN_BASE.resolve("../other/Test.kt").toFile()
        "a file in a sibling directory with the same prefix" | WRITTEN_BASE.resolveSibling("build-other/Test.kt").toFile()
        "a relative file"                                    | new File("src/Test.kt")
    }

    def "rejects relative base directory"() {
        when:
        new RelocatableFileSerializer(Paths.get("base"))

        then:
        def e = thrown(IllegalArgumentException)
        e.message == "Base directory must be absolute, but was: base"
    }

    private static File roundTrip(File file) {
        def bytes = new ByteArrayOutputStream()
        try (KryoBackedEncoder encoder = new KryoBackedEncoder(bytes)) {
            new RelocatableFileSerializer(WRITTEN_BASE).write(encoder, file)
        }
        try (KryoBackedDecoder decoder = new KryoBackedDecoder(new ByteArrayInputStream(bytes.toByteArray()))) {
            return new RelocatableFileSerializer(READ_BASE).read(decoder)
        }
    }
}
