/*
 * Copyright 2018 the original author or authors.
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

package org.gradle.integtests.fixtures.cache

import org.gradle.cache.internal.indexed.PersistentIndexedCache
import org.gradle.cache.internal.btree.BTreePersistentIndexedCache
import org.gradle.cache.internal.loghash.LogHashPersistentIndexedCache
import org.gradle.test.fixtures.file.TestFile

import static java.util.concurrent.TimeUnit.DAYS
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.CACHE_KEY
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.FILE_ACCESS_FILE_NAME
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.FILE_ACCESS_PROPERTIES_FILE_NAME
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.INCEPTION_TIMESTAMP_KEY
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.LEGACY_FILE_ACCESS_FILE_NAME
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME
import static org.gradle.internal.serialize.BaseSerializerFactory.FILE_SERIALIZER
import static org.gradle.internal.serialize.BaseSerializerFactory.LONG_SERIALIZER

trait FileAccessTimeJournalFixture extends CachingIntegrationFixture {
    /**
     * The journal of the current Gradle version.
     */
    TestFile getJournal() {
        userHomeCacheDir.file(CACHE_KEY, FILE_ACCESS_FILE_NAME)
    }

    TestFile getFileAccessPropertiesFile() {
        userHomeCacheDir.file(CACHE_KEY, FILE_ACCESS_PROPERTIES_FILE_NAME)
    }

    /**
     * The journal of Gradle versions before 10.0.
     */
    TestFile getLegacyJournal() {
        userHomeCacheDir.file(CACHE_KEY, LEGACY_FILE_ACCESS_FILE_NAME)
    }

    TestFile getLegacyFileAccessPropertiesFile() {
        userHomeCacheDir.file(CACHE_KEY, LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME)
    }

    void writeLastFileAccessTimeToJournal(File file, long millis) {
        withJournal(new LogHashPersistentIndexedCache<File, Long>(journal, FILE_SERIALIZER, LONG_SERIALIZER)) { it.put(file, millis) }
    }

    Long readLastFileAccessTimeFromJournal(File file) {
        withJournal(new LogHashPersistentIndexedCache<File, Long>(journal, FILE_SERIALIZER, LONG_SERIALIZER)) { it.get(file) }
    }

    void writeLastFileAccessTimeToLegacyJournal(File file, long millis) {
        withJournal(new BTreePersistentIndexedCache<File, Long>(legacyJournal, FILE_SERIALIZER, LONG_SERIALIZER)) { it.put(file, millis) }
    }

    Long readLastFileAccessTimeFromLegacyJournal(File file) {
        withJournal(new BTreePersistentIndexedCache<File, Long>(legacyJournal, FILE_SERIALIZER, LONG_SERIALIZER)) { it.get(file) }
    }

    void writeJournalInceptionTimestamp(long millis) {
        fileAccessPropertiesFile.text = "${INCEPTION_TIMESTAMP_KEY} = $millis"
    }

    void writeLegacyJournalInceptionTimestamp(long millis) {
        legacyFileAccessPropertiesFile.text = "${INCEPTION_TIMESTAMP_KEY} = $millis"
    }

    long daysAgo(long days) {
        System.currentTimeMillis() - DAYS.toMillis(days)
    }

    private <T> T withJournal(PersistentIndexedCache<File, Long> cache, Closure<T> action) {
        try {
            return action.call(cache)
        } finally {
            cache.close()
        }
    }
}
