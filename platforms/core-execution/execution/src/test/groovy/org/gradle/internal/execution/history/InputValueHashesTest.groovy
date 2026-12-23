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

package org.gradle.internal.execution.history

import org.gradle.internal.hash.HashCode
import org.gradle.internal.hash.Hashing
import org.gradle.internal.hash.TestHashCodes
import org.gradle.internal.snapshot.impl.BooleanValueSnapshot
import org.gradle.internal.snapshot.impl.IntegerValueSnapshot
import org.gradle.internal.snapshot.impl.NullValueSnapshot
import org.gradle.internal.snapshot.impl.StringValueSnapshot
import spock.lang.Specification

class InputValueHashesTest extends Specification {

    def "hash of #snapshot equals its hashable hash"() {
        expect:
        InputValueHashes.hash(snapshot) == Hashing.hashHashable(snapshot)

        where:
        snapshot << [
            NullValueSnapshot.INSTANCE,
            BooleanValueSnapshot.TRUE,
            BooleanValueSnapshot.FALSE,
            new BooleanValueSnapshot(true),
            new BooleanValueSnapshot(false),
            new IntegerValueSnapshot(1),
            new StringValueSnapshot("true")
        ]
    }

    def "hash of #snapshot is shared"() {
        expect:
        InputValueHashes.hash(snapshot).is(InputValueHashes.hash(sameValue))

        where:
        snapshot                   | sameValue
        NullValueSnapshot.INSTANCE | NullValueSnapshot.INSTANCE
        BooleanValueSnapshot.TRUE  | new BooleanValueSnapshot(true)
        BooleanValueSnapshot.FALSE | new BooleanValueSnapshot(false)
    }

    def "intern returns the shared hash of #snapshot"() {
        def shared = InputValueHashes.hash(snapshot)
        def copy = HashCode.fromBytes(shared.toByteArray())

        expect:
        !copy.is(shared)
        InputValueHashes.intern(copy).is(shared)

        where:
        snapshot << [NullValueSnapshot.INSTANCE, BooleanValueSnapshot.TRUE, BooleanValueSnapshot.FALSE]
    }

    def "intern returns other hashes unchanged"() {
        expect:
        InputValueHashes.intern(hash).is(hash)

        where:
        hash << [
            TestHashCodes.hashCodeFrom(1),
            Hashing.hashHashable(new IntegerValueSnapshot(1)),
            Hashing.hashHashable(new StringValueSnapshot("true"))
        ]
    }
}
