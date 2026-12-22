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

package org.gradle.api.internal.changedetection.state

import org.gradle.cache.internal.GradleUserHomeCleanupFixture
import org.gradle.cache.internal.btree.BTreePersistentIndexedCache
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.internal.serialize.BaseSerializerFactory
import org.gradle.internal.serialize.Decoder
import org.gradle.internal.serialize.Encoder
import org.gradle.internal.serialize.Serializer
import org.gradle.test.fixtures.file.TestFile
import org.gradle.util.GradleVersion

import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

class ExecutionHistoryExpiryIntegrationTest extends AbstractIntegrationSpec implements GradleUserHomeCleanupFixture {
    private static final int CLOCK_MAGIC = 0x45585059
    private static final int EXPIRY_DAYS = 30

    def setup() {
        requireOwnGradleUserHomeDir("configures cache cleanup in an init script")
        buildFile << """
            ["a", "b"].each { name ->
                tasks.register(name) {
                    def out = layout.buildDirectory.file(name + ".txt")
                    inputs.property("version", providers.gradleProperty("version").orElse("1"))
                    outputs.file(out)
                    doLast { out.get().asFile.text = name }
                }
            }
        """
    }

    def "daily cleanup removes expired execution history"() {
        given:
        succeeds("a", "b")
        // Both entries are stamped with cache day 1
        moveHistoryClockToCacheDay(EXPIRY_DAYS + 2)
        ageGcFile(25)

        when:
        // Stores new history for b: history that is only read can come from memory and keep its old stamp
        succeeds("b", "-Pversion=2")

        then:
        !hasHistory(":a")
        hasHistory(":b")
        isGcFileFresh()
    }

    def "cleanup at the end of every build removes expired execution history when cleanup is always due"() {
        given:
        alwaysCleanupCaches()
        succeeds("a", "b")
        moveHistoryClockToCacheDay(EXPIRY_DAYS + 2)

        when:
        succeeds("b", "-Pversion=2")

        then:
        !hasHistory(":a")
        hasHistory(":b")
    }

    def "expired execution history is kept until the daily cleanup is due"() {
        given:
        succeeds("a", "b")
        moveHistoryClockToCacheDay(EXPIRY_DAYS + 2)
        ageGcFile(23)

        when:
        succeeds("b", "-Pversion=2")

        then:
        hasHistory(":a")
        hasHistory(":b")
    }

    def "expired execution history is kept when cleanup is disabled"() {
        given:
        disableCacheCleanupViaDsl()
        succeeds("a", "b")
        moveHistoryClockToCacheDay(EXPIRY_DAYS + 2)
        ageGcFile(25)

        when:
        succeeds("b", "-Pversion=2")

        then:
        hasHistory(":a")
        hasHistory(":b")
    }

    private TestFile getHistoryDir() {
        file(".gradle/${GradleVersion.current().version}/executionHistory")
    }

    private TestFile historyGcFile() {
        getGcFile(historyDir)
    }

    private void ageGcFile(int hours) {
        historyGcFile().assertIsFile()
        historyGcFile().lastModified = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(hours)
    }

    private boolean isGcFileFresh() {
        System.currentTimeMillis() - historyGcFile().lastModified() < TimeUnit.HOURS.toMillis(1)
    }

    /**
     * Rewrites the stored expiry clock so that the next build runs on {@code cacheDay}, and nothing was swept since day 1.
     */
    private void moveHistoryClockToCacheDay(int cacheDay) {
        def historyFile = historyDir.file("executionHistory.bin")
        byte[] content = historyFile.bytes
        int clock = -1
        for (int i = 0; i + 4 <= content.length; i++) {
            if (ByteBuffer.wrap(content, i, 4).getInt() == CLOCK_MAGIC) {
                assert clock == -1
                clock = i
            }
        }
        assert clock > 0
        def buffer = ByteBuffer.wrap(content)
        buffer.putInt(clock + 4, currentEpochDay() - 1)
        buffer.putInt(clock + 8, cacheDay - 1)
        buffer.putInt(clock + 12, 1)
        buffer.putInt(clock + 16, 1)
        historyFile.bytes = content
    }

    private static int currentEpochDay() {
        (int) Math.floorDiv(System.currentTimeMillis(), TimeUnit.DAYS.toMillis(1))
    }

    private boolean hasHistory(String taskPath) {
        def historyFile = historyDir.file("executionHistory.bin")
        // Read-only, so opening neither advances the clock nor touches entries
        assert historyFile.setWritable(false)
        try {
            def cache = new BTreePersistentIndexedCache<String, Boolean>(historyFile, BaseSerializerFactory.STRING_SERIALIZER, new PresenceSerializer(), EXPIRY_DAYS)
            try {
                return cache.get(taskPath) != null
            } finally {
                cache.close()
            }
        } finally {
            assert historyFile.setWritable(true)
        }
    }

    @Override
    TestFile getGradleUserHomeDir() {
        return executer.gradleUserHomeDir
    }

    private static class PresenceSerializer implements Serializer<Boolean> {
        @Override
        Boolean read(Decoder decoder) {
            return true
        }

        @Override
        void write(Encoder encoder, Boolean value) {
            throw new UnsupportedOperationException()
        }
    }
}
