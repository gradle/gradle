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

package org.gradle.api.internal.changedetection.state;

import org.gradle.cache.CacheDecorator;
import org.gradle.cache.FileLockManager;
import org.gradle.cache.IndexedCache;
import org.gradle.cache.IndexedCacheParameters;
import org.gradle.cache.PersistentCache;
import org.gradle.cache.internal.InMemoryCacheDecoratorFactory;
import org.gradle.cache.scopes.GlobalScopedCacheBuilderFactory;
import org.gradle.internal.concurrent.Stoppable;
import org.gradle.internal.file.FileAccessTimeJournal;
import org.gradle.internal.scan.UsedByScanPlugin;
import org.gradle.internal.versionedcache.UsedGradleVersions;
import org.gradle.util.GradleVersion;
import org.gradle.util.internal.GUtil;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.Properties;

import static org.gradle.internal.serialize.BaseSerializerFactory.FILE_SERIALIZER;
import static org.gradle.internal.serialize.BaseSerializerFactory.LONG_SERIALIZER;

/**
 * Records when files in the shared caches of the Gradle user home were last used, for the cleanup of those caches.
 *
 * <p>Layout of {@code caches/journal-1/}, guarded by one cross-version lock ({@code journal-1.lock}):</p>
 * <ul>
 *     <li>{@code file-access.v2.bin} and {@code file-access.v2.properties}: the journal of Gradle 10.0 and later
 *     (the LogHash indexed cache format) and its inception timestamp.</li>
 *     <li>{@code file-access.bin} and {@code file-access.properties}: the journal of Gradle versions before 10.0
 *     (the BTree indexed cache format) and its inception timestamp.</li>
 * </ul>
 *
 * <p>Older Gradle versions clean up the same shared caches using the legacy journal. While the Gradle user home shows an
 * older version in use, this journal therefore also keeps the legacy journal up to date and reads the later of both
 * access times. Otherwise it deletes the legacy journal. The legacy journal is best effort: failures in it are ignored.</p>
 *
 * <p>With the internal rollback switch to the BTree format, both requests resolve to {@code file-access.bin}: the journal
 * then uses that one file with {@code file-access.properties}, as Gradle versions before 10.0 do, and deletes the v2 files.</p>
 */
// Changes to file system layout or file format are allowed, but should be communicated to the DV team
// See: https://github.com/gradle/gradle-private/issues/5037
@UsedByScanPlugin("artifact-cache")
public class DefaultFileAccessTimeJournal implements FileAccessTimeJournal, Stoppable {
    private static final Logger LOGGER = LoggerFactory.getLogger(DefaultFileAccessTimeJournal.class);

    @UsedByScanPlugin("artifact-cache")
    public static final String CACHE_KEY = "journal-1";
    @UsedByScanPlugin("artifact-cache")
    public static final String FILE_ACCESS_CACHE_NAME = "file-access";
    public static final String FILE_ACCESS_FILE_NAME = FILE_ACCESS_CACHE_NAME + ".v2.bin";
    public static final String FILE_ACCESS_PROPERTIES_FILE_NAME = FILE_ACCESS_CACHE_NAME + ".v2.properties";
    public static final String LEGACY_FILE_ACCESS_FILE_NAME = FILE_ACCESS_CACHE_NAME + ".bin";
    public static final String LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME = FILE_ACCESS_CACHE_NAME + ".properties";
    public static final String INCEPTION_TIMESTAMP_KEY = "inceptionTimestamp";

    /**
     * The first Gradle version that uses {@link #FILE_ACCESS_FILE_NAME}. Earlier versions only know the legacy journal.
     */
    public static final GradleVersion FIRST_VERSION_WITH_V2_JOURNAL = GradleVersion.version("10.0");

    private final PersistentCache cache;
    private final IndexedCache<File, Long> store;
    private final @Nullable IndexedCache<File, Long> legacyStore;
    private final long inceptionTimestamp;

    public DefaultFileAccessTimeJournal(GlobalScopedCacheBuilderFactory cacheBuilderFactory, InMemoryCacheDecoratorFactory cacheDecoratorFactory, UsedGradleVersions usedGradleVersions) {
        cache = cacheBuilderFactory
            .createCrossVersionCacheBuilder(CACHE_KEY)
            .withDisplayName("journal cache")
            .withInitialLockMode(FileLockManager.LockMode.OnDemand)
            .open();
        CacheDecorator decorator = cacheDecoratorFactory.decorator(10000, true);
        IndexedCacheParameters<File, Long> parameters = IndexedCacheParameters.of(FILE_ACCESS_CACHE_NAME, FILE_SERIALIZER, LONG_SERIALIZER).withCacheDecorator(decorator);
        store = cache.createIndexedCache(parameters);
        IndexedCache<File, Long> legacy = cache.createIndexedCache(parameters.withLegacyFormat());
        if (legacy == store) {
            // The rollback switch selects the legacy format for all caches: there is only one journal.
            legacyStore = null;
            inceptionTimestamp = cache.useCache(this::deleteV2JournalAndLoadLegacyInceptionTimestamp);
        } else if (isUsedByOlderGradleVersion(usedGradleVersions)) {
            legacyStore = legacy;
            inceptionTimestamp = cache.useCache(() -> loadOrPersistInceptionTimestamp(propertiesFile(FILE_ACCESS_PROPERTIES_FILE_NAME), propertiesFile(LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME)));
        } else {
            legacyStore = null;
            inceptionTimestamp = cache.useCache(this::deleteLegacyJournalOrLoadInceptionTimestamp);
        }
    }

    private static boolean isUsedByOlderGradleVersion(UsedGradleVersions usedGradleVersions) {
        for (GradleVersion version : usedGradleVersions.getUsedGradleVersions()) {
            if (version.getBaseVersion().compareTo(FIRST_VERSION_WITH_V2_JOURNAL) < 0) {
                return true;
            }
        }
        return false;
    }

    private long deleteV2JournalAndLoadLegacyInceptionTimestamp() {
        // Accesses during the rollback are recorded only in the legacy journal. When the switch is turned off again,
        // the v2 journal must start fresh instead of trusting its entries from before the rollback.
        delete(new File(cache.getBaseDir(), FILE_ACCESS_FILE_NAME));
        delete(propertiesFile(FILE_ACCESS_PROPERTIES_FILE_NAME));
        return loadOrPersistInceptionTimestamp(propertiesFile(LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME), null);
    }

    private long deleteLegacyJournalOrLoadInceptionTimestamp() {
        File legacyJournal = new File(cache.getBaseDir(), LEGACY_FILE_ACCESS_FILE_NAME);
        File legacyProperties = propertiesFile(LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME);
        File properties = propertiesFile(FILE_ACCESS_PROPERTIES_FILE_NAME);
        if (!legacyJournal.exists() && !legacyProperties.exists()) {
            return loadOrPersistInceptionTimestamp(properties, null);
        }
        // No older Gradle version is in use any more. Delete its journal and restart our inception timestamp:
        // 1. An older version that comes back must start with a fresh journal and inception timestamp. Otherwise its cleanup
        //    would act on stale access times and delete files that newer versions use.
        // 2. Files whose access time only the legacy journal knew are forgotten. The reset inception timestamp keeps them
        //    for one more retention period instead of deleting them early.
        boolean deleted = delete(legacyJournal);
        deleted &= delete(legacyProperties);
        if (!deleted) {
            // Try again in the next session. Resetting now would move the inception timestamp forward on every session.
            return loadOrPersistInceptionTimestamp(properties, null);
        }
        return persistInceptionTimestamp(properties, System.currentTimeMillis());
    }

    /**
     * Deletes the file if it exists. Returns whether it is gone.
     */
    private static boolean delete(File file) {
        if (file.exists() && !file.delete()) {
            LOGGER.debug("Could not delete {}.", file);
            return false;
        }
        return true;
    }

    private File propertiesFile(String name) {
        return new File(cache.getBaseDir(), name);
    }

    private static long loadOrPersistInceptionTimestamp(File propertiesFile, @Nullable File initialPropertiesFile) {
        Long inceptionTimestamp = loadInceptionTimestamp(propertiesFile);
        if (inceptionTimestamp != null) {
            return inceptionTimestamp;
        }
        Long initial = initialPropertiesFile != null ? loadInceptionTimestamp(initialPropertiesFile) : null;
        return persistInceptionTimestamp(propertiesFile, initial != null ? initial : System.currentTimeMillis());
    }

    @Nullable
    private static Long loadInceptionTimestamp(File propertiesFile) {
        if (!propertiesFile.isFile()) {
            return null;
        }
        try {
            String value = GUtil.loadProperties(propertiesFile).getProperty(INCEPTION_TIMESTAMP_KEY);
            return value != null ? Long.parseLong(value.trim()) : null;
        } catch (RuntimeException e) {
            LOGGER.debug("Could not read {}.", propertiesFile, e);
            return null;
        }
    }

    private static long persistInceptionTimestamp(File propertiesFile, long inceptionTimestamp) {
        Properties properties = new Properties();
        properties.setProperty(INCEPTION_TIMESTAMP_KEY, String.valueOf(inceptionTimestamp));
        GUtil.saveProperties(properties, propertiesFile);
        return inceptionTimestamp;
    }

    @Override
    public void stop() {
        cache.close();
    }

    @Override
    public void setLastAccessTime(File file, long millis) {
        store.put(file, millis);
        if (legacyStore != null) {
            legacyStore.put(file, millis);
        }
    }

    @Override
    public long getLastAccessTime(File file) {
        Long value = store.getIfPresent(file);
        if (legacyStore != null) {
            Long legacyValue = legacyStore.getIfPresent(file);
            if (legacyValue != null && (value == null || legacyValue > value)) {
                value = legacyValue;
            }
        }
        if (value == null) {
            return Math.max(inceptionTimestamp, file.lastModified());
        }
        return value;
    }

    @Override
    public void deleteLastAccessTime(File file) {
        store.remove(file);
        if (legacyStore != null) {
            legacyStore.remove(file);
        }
    }
}
