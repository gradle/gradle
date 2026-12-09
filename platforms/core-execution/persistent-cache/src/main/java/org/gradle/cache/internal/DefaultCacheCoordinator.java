/*
 * Copyright 2011 the original author or authors.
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
package org.gradle.cache.internal;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Objects;
import org.gradle.api.GradleException;
import org.gradle.cache.AsyncCacheAccess;
import org.gradle.cache.CacheDecorator;
import org.gradle.cache.ExclusiveCacheAccessCoordinator;
import org.gradle.cache.FileAccess;
import org.gradle.cache.FileIntegrityViolationException;
import org.gradle.cache.FileLock;
import org.gradle.cache.FileLockManager;
import org.gradle.cache.IndexedCacheParameters;
import org.gradle.cache.InsufficientLockModeException;
import org.gradle.cache.LockOptions;
import org.gradle.cache.LockTimeoutException;
import org.gradle.cache.MultiProcessSafeIndexedCache;
import org.gradle.cache.internal.cacheops.CacheAccessOperationsStack;
import org.gradle.cache.internal.indexed.PersistentIndexedCache;
import org.gradle.internal.Cast;
import org.gradle.internal.UncheckedException;
import org.gradle.internal.concurrent.ExecutorFactory;
import org.gradle.internal.concurrent.ManagedExecutor;
import org.gradle.internal.serialize.Serializer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.concurrent.ThreadSafe;
import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static org.gradle.cache.FileLockManager.LockMode.Exclusive;
import static org.gradle.cache.FileLockManager.LockMode.None;
import static org.gradle.cache.FileLockManager.LockMode.OnDemand;
import static org.gradle.cache.FileLockManager.LockMode.Shared;
import static java.util.Objects.requireNonNull;

@ThreadSafe
public class DefaultCacheCoordinator implements CacheCreationCoordinator, ExclusiveCacheAccessCoordinator {
    private final static Logger LOG = LoggerFactory.getLogger(DefaultCacheCoordinator.class);

    private final String cacheDisplayName;
    private final File baseDir;
    private final CacheCleanupExecutor cleanupAction;
    private final ExecutorFactory executorFactory;
    private final FileAccess fileAccess;
    private final FileLockManager.LockMode lockMode;
    private final IndexedCacheFormat indexedCacheFormat;
    private final Map<File, IndexedCacheEntry<?, ?>> caches = new HashMap<>();
    private final AbstractCrossProcessCacheAccess crossProcessCacheAccess;
    private final CacheAccessOperationsStack operations;

    private @Nullable ManagedExecutor cacheUpdateExecutor;
    private @Nullable ExclusiveCacheAccessingWorker cacheAccessWorker;
    private final Lock stateLock = new ReentrantLock(); // protects the following state
    private final Condition condition = stateLock.newCondition();

    private boolean open;
    private @Nullable Thread owner;
    private @Nullable FileLock fileLock;
    private FileLock.@Nullable State stateAtOpen;
    private @Nullable Runnable fileLockHeldByOwner;
    private int cacheClosedCount;
    private boolean alreadyCleaned;

    public DefaultCacheCoordinator(String cacheDisplayName, File lockTarget, LockOptions lockOptions, File baseDir, FileLockManager lockManager, CacheInitializationAction initializationAction, CacheCleanupExecutor cleanupAction, ExecutorFactory executorFactory) {
        this.cacheDisplayName = cacheDisplayName;
        this.baseDir = baseDir;
        this.cleanupAction = cleanupAction;
        this.executorFactory = executorFactory;
        this.operations = new CacheAccessOperationsStack();
        this.lockMode = lockOptions.getMode();
        this.indexedCacheFormat = IndexedCacheFormat.fromSystemProperty();

        Consumer<FileLock> onFileLockAcquireAction = this::afterLockAcquire;
        Consumer<FileLock> onFileLockReleaseAction = this::beforeLockRelease;

        switch (lockOptions.getMode()) {
            case Shared:
                crossProcessCacheAccess = new FixedSharedModeCrossProcessCacheAccess(cacheDisplayName, lockTarget, lockOptions, lockManager, initializationAction, onFileLockAcquireAction, onFileLockReleaseAction);
                fileAccess = new UnitOfWorkFileAccess();
                break;
            case Exclusive:
                crossProcessCacheAccess = new FixedExclusiveModeCrossProcessCacheAccess(cacheDisplayName, lockTarget, lockOptions, lockManager, initializationAction, onFileLockAcquireAction, onFileLockReleaseAction);
                fileAccess = new UnitOfWorkFileAccess();
                break;
            case OnDemand:
                crossProcessCacheAccess = new LockOnDemandCrossProcessCacheAccess(cacheDisplayName, lockTarget, lockOptions.copyWithMode(Exclusive), lockManager, stateLock, initializationAction, onFileLockAcquireAction, onFileLockReleaseAction);
                fileAccess = new UnitOfWorkFileAccess();
                break;
            case OnDemandEagerRelease:
                crossProcessCacheAccess = new LockOnDemandEagerReleaseCrossProcessCacheAccess(
                    cacheDisplayName,
                    lockTarget,
                    lockOptions.copyWithMode(Exclusive),
                    lockManager,
                    stateLock,
                    initializationAction,
                    onFileLockAcquireAction,
                    onFileLockReleaseAction
                );
                fileAccess = new UnitOfWorkFileAccess();
                break;
            case None:
                crossProcessCacheAccess = new NoLockingCacheAccess(this::notifyFinish);
                fileAccess = TransparentFileAccess.INSTANCE;
                break;
            default:
                throw new IllegalArgumentException();
        }
    }

    private synchronized AsyncCacheAccess getCacheAccessWorker() {
        if (cacheAccessWorker == null) {
            cacheAccessWorker = new ExclusiveCacheAccessingWorker(cacheDisplayName, this);
            cacheUpdateExecutor = executorFactory.create("Cache worker for " + cacheDisplayName);
            cacheUpdateExecutor.execute(cacheAccessWorker);
        }
        return cacheAccessWorker;
    }

    @Override
    public void open() {
        withOwnershipNow(() -> {
            if (open) {
                throw new IllegalStateException("Cache is already open.");
            }
            try {
                crossProcessCacheAccess.open();
                open = true;
            } catch (Throwable throwable) {
                crossProcessCacheAccess.close();
                throw UncheckedException.throwAsUncheckedException(throwable);
            }
        });
    }

    @Override
    public void cleanup() {
        if (cacheAccessWorker != null) {
            cacheAccessWorker.flush();
        }

        withOwnershipNow(() -> {
            if (cleanupAction != null) {
                doCleanup();
            }
            compactIndexedCaches();
        });
    }

    private void doCleanup() {
        try {
            cleanupAction.cleanup();
            alreadyCleaned = true;
        } catch (Exception e) {
            LOG.debug("Cache {} could not run cleanup action {}", cacheDisplayName, cleanupAction);
        }
    }

    @Override
    public synchronized void close() {
        if (cacheAccessWorker != null) {
            cacheAccessWorker.stop();
            cacheAccessWorker = null;
        }
        if (cacheUpdateExecutor != null) {
            cacheUpdateExecutor.stop();
            cacheUpdateExecutor = null;
        }

        withOwnershipNow(() -> {
            try {
                // No compaction here: it can rewrite whole files, which is too slow for the end of every build.
                if (fileLockHeldByOwner != null) {
                    fileLockHeldByOwner.run();
                }
                crossProcessCacheAccess.close();

                // If cleanup is required, but has not already been invoked (e.g. at the end of the build session)
                // perform cleanup on close.
                if (cleanupAction != null && !alreadyCleaned) {
                    doCleanup();
                }

                if (cacheClosedCount != 1) {
                    LOG.debug("Cache {} was closed {} times.", cacheDisplayName, cacheClosedCount);
                }
            } finally {
                owner = null;
                fileLockHeldByOwner = null;
            }
        });
    }

    /**
     * Compacts the indexed caches whose format supports it, under the cross-process file lock.
     * Must be called while owning the cache, after the cache access worker has been flushed.
     */
    private void compactIndexedCaches() {
        if (lockMode == None || lockMode == Shared) {
            // Without a lock, other processes may use the files; a shared lock does not allow writes.
            return;
        }
        if (lockMode == OnDemand && fileLock == null) {
            // Another process asked for the lock; waiting for it only to compact is not worth it. A later session compacts.
            return;
        }
        List<DefaultMultiProcessSafeIndexedCache<?, ?>> stores = new ArrayList<>();
        for (IndexedCacheEntry<?, ?> entry : caches.values()) {
            if (entry.format == IndexedCacheFormat.LOG_HASH) {
                stores.add(entry.getStore());
            }
        }
        if (stores.isEmpty()) {
            return;
        }
        try {
            crossProcessCacheAccess.withFileLock(() -> {
                for (DefaultMultiProcessSafeIndexedCache<?, ?> store : stores) {
                    store.compact();
                }
                return null;
            });
        } catch (Exception e) {
            LOG.debug("Could not compact the indexed caches of {}.", cacheDisplayName, e);
        }
    }

    private void withOwnershipNow(Runnable action) {
        stateLock.lock();
        try {
            // Take ownership
            takeOwnershipNow();
            try {
                action.run();
            } finally {
                releaseOwnership();
            }
        } finally {
            stateLock.unlock();
        }
    }

    @Override
    public <T> T withFileLock(Supplier<? extends T> action) {
        return crossProcessCacheAccess.withFileLock(action);
    }

    @Override
    public void withFileLock(Runnable action) {
        crossProcessCacheAccess.withFileLock(toSupplier(action));
    }

    @Override
    public void useCache(Runnable action) {
        useCache(toSupplier(action));
    }

    private static <T> Supplier<T> toSupplier(Runnable action) {
        return () -> {
            action.run();
            return null;
        };
    }

    @Override
    public <T> T useCache(Supplier<? extends T> factory) {
        boolean wasStarted;
        stateLock.lock();
        try {
            takeOwnership();
            try {
                wasStarted = onStartWork();
            } catch (Throwable t) {
                releaseOwnership();
                throw UncheckedException.throwAsUncheckedException(t);
            }
        } finally {
            stateLock.unlock();
        }
        try {
            return factory.get();
        } finally {
            stateLock.lock();
            try {
                try {
                    if (wasStarted) {
                        onEndWork();
                    }
                } finally {
                    releaseOwnership();
                }
            } finally {
                stateLock.unlock();
            }
        }
    }

    /**
     * Waits until the current thread can take ownership.
     * Must be called while holding the lock.
     */
    private void takeOwnership() {
        while (owner != null && owner != Thread.currentThread()) {
            try {
                condition.await();
            } catch (InterruptedException e) {
                throw UncheckedException.throwAsUncheckedException(e);
            }
        }
        owner = Thread.currentThread();
        operations.pushCacheAction();
    }

    /**
     * Takes ownership of the cache, asserting that this can be done without waiting.
     * Must be called while holding the lock.
     */
    private void takeOwnershipNow() {
        if (owner != null && owner != Thread.currentThread()) {
            throw new IllegalStateException(String.format("Cannot take ownership of %s as it is currently being used by another thread.", cacheDisplayName));
        }
        owner = Thread.currentThread();
        operations.pushCacheAction();
    }

    /**
     * Releases ownership of the cache.
     * Must be called while holding the lock.
     */
    private void releaseOwnership() {
        operations.popCacheAction();
        if (!operations.isInCacheAction()) {
            owner = null;
            condition.signalAll();
        }
    }

    @Override
    public <K, V> MultiProcessSafeIndexedCache<K, V> newCache(final IndexedCacheParameters<K, V> parameters) {
        stateLock.lock();
        try {
            IndexedCacheFormat format = formatFor(parameters);
            File cacheFile = findCacheFile(format, parameters);
            IndexedCacheEntry<K, V> entry = Cast.uncheckedCast(caches.get(cacheFile));
            if (entry == null) {
                LOG.debug("Creating new cache for {}, path {}, access {}", parameters.getCacheName(), cacheFile, this);
                Supplier<PersistentIndexedCache<K, V>> indexedCacheFactory;
                if (format == indexedCacheFormat) {
                    indexedCacheFactory = () -> doCreateCache(format, cacheFile, parameters);
                } else {
                    // A file in a non-default format is shared with older Gradle versions and kept only as a courtesy to them.
                    indexedCacheFactory = () -> new BestEffortPersistentIndexedCache<>(cacheFile, () -> doCreateCache(format, cacheFile, parameters));
                }

                DefaultMultiProcessSafeIndexedCache<K, V> store = new DefaultMultiProcessSafeIndexedCache<>(indexedCacheFactory, fileAccess);
                MultiProcessSafeIndexedCache<K, V> indexedCache = store;
                CacheDecorator decorator = parameters.getCacheDecorator();
                if (decorator != null) {
                    indexedCache = decorator.decorate(cacheFile.getAbsolutePath(), parameters.getCacheName(), indexedCache, crossProcessCacheAccess, getCacheAccessWorker());
                    if (fileLock == null) {
                        useCache(() -> {
                            // Empty initial operation to trigger onStartWork calls
                        });
                    }
                }
                entry = new IndexedCacheEntry<>(parameters, format, store, indexedCache);
                caches.put(cacheFile, entry);
                if (fileLock != null) {
                    // stateAtOpen is set together with fileLock
                    indexedCache.afterLockAcquire(requireNonNull(stateAtOpen));
                }
            } else {
                entry.assertCompatibleCacheParameters(parameters, format);
            }
            return entry.getCache();
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * The format of the cache's file. A legacy-format request resolves to the default format when the rollback switch selects that format,
     * so both requests then share one file and one cache.
     */
    private IndexedCacheFormat formatFor(IndexedCacheParameters<?, ?> parameters) {
        return parameters.isLegacyFormat() ? IndexedCacheFormat.LEGACY : indexedCacheFormat;
    }

    private File findCacheFile(IndexedCacheFormat format, IndexedCacheParameters<?, ?> parameters) {
        return format.cacheFile(baseDir, parameters.getCacheName());
    }

    @Override
    public <K, V> boolean cacheExists(IndexedCacheParameters<K, V> parameters) {
        return findCacheFile(formatFor(parameters), parameters).exists();
    }

    <K, V> PersistentIndexedCache<K, V> doCreateCache(IndexedCacheFormat format, File cacheFile, IndexedCacheParameters<K, V> parameters) {
        return format.open(cacheFile, parameters.getKeySerializer(), parameters.getValueSerializer(), parameters.getUnusedEntryExpiryDays());
    }

    /**
     * Called just after the file lock has been acquired.
     */
    private void afterLockAcquire(FileLock fileLock) {
        assert this.fileLock == null;
        this.fileLock = fileLock;
        FileLock.State state = fileLock.getState();
        this.stateAtOpen = state;

        withOwnershipNow(() -> {
            for (IndexedCacheEntry<?, ?> entry : caches.values()) {
                entry.getCache().afterLockAcquire(state);
            }
        });
    }

    /**
     * Called just before the file lock is about to be released.
     */
    private void beforeLockRelease(FileLock fileLock) {
        assert this.fileLock == fileLock;
        try {
            cacheClosedCount++;
            withOwnershipNow(() -> {
                notifyFinish();

                // Snapshot the state and notify the caches
                FileLock.State state = fileLock.getState();
                for (IndexedCacheEntry<?, ?> entry : caches.values()) {
                    entry.getCache().beforeLockRelease(state);
                }
            });
        } finally {
            this.fileLock = null;
            this.stateAtOpen = null;
        }
    }

    private void notifyFinish() {
        // Notify caches that lock is to be released. The caches may do work on the cache files during this
        for (IndexedCacheEntry<?, ?> entry : caches.values()) {
            entry.getCache().finishWork();
        }
    }

    private boolean onStartWork() {
        if (fileLockHeldByOwner != null) {
            return false;
        }
        fileLockHeldByOwner = crossProcessCacheAccess.acquireFileLock();
        return true;
    }

    private boolean onEndWork() {
        if (fileLockHeldByOwner == null) {
            return false;
        }
        try {
            fileLockHeldByOwner.run();
        } finally {
            fileLockHeldByOwner = null;
        }
        return true;
    }

    private FileLock getFileLock() {
        stateLock.lock();
        try {
            if (Thread.currentThread() != owner) {
                throw new IllegalStateException(String.format("The %s has not been locked for this thread. File lock: %s, owner: %s", cacheDisplayName, fileLock != null, owner));
            }
        } finally {
            stateLock.unlock();
        }
        return requireNonNull(fileLock);
    }

    private static class TransparentFileAccess implements FileAccess {
        private static final FileAccess INSTANCE = new TransparentFileAccess();

        @Override
        public <T extends @Nullable Object> T readFile(Callable<? extends T> action) throws LockTimeoutException, FileIntegrityViolationException, InsufficientLockModeException {
            try {
                return action.call();
            } catch (Exception e) {
                throw UncheckedException.throwAsUncheckedException(e);
            }
        }

        @Override
        public <T extends @Nullable Object> T readFile(Supplier<? extends T> action) throws LockTimeoutException, FileIntegrityViolationException, InsufficientLockModeException {
            return action.get();
        }

        @Override
        public void updateFile(Runnable action) throws LockTimeoutException, FileIntegrityViolationException, InsufficientLockModeException {
            action.run();
        }

        @Override
        public void writeFile(Runnable action) throws LockTimeoutException, InsufficientLockModeException {
            action.run();
        }
    }

    private class UnitOfWorkFileAccess extends AbstractFileAccess {
        @Override
        public String toString() {
            return cacheDisplayName;
        }

        @Override
        public <T extends @Nullable Object> T readFile(Supplier<? extends T> action) throws LockTimeoutException {
            return getFileLock().readFile(action);
        }

        @Override
        public void updateFile(Runnable action) throws LockTimeoutException {
            getFileLock().updateFile(action);
        }

        @Override
        public void writeFile(Runnable action) throws LockTimeoutException {
            getFileLock().writeFile(action);
        }
    }

    @Nullable
    Thread getOwner() {
        return owner;
    }

    FileAccess getFileAccess() {
        return fileAccess;
    }

    /**
     * One indexed cache file: the parameters it was created with, its format, the undecorated store that owns the file,
     * and the possibly decorated cache handed out to callers.
     */
    private static class IndexedCacheEntry<K, V> {
        private final IndexedCacheParameters<K, V> parameters;
        private final IndexedCacheFormat format;
        private final DefaultMultiProcessSafeIndexedCache<K, V> store;
        private final MultiProcessSafeIndexedCache<K, V> cache;

        IndexedCacheEntry(IndexedCacheParameters<K, V> parameters, IndexedCacheFormat format, DefaultMultiProcessSafeIndexedCache<K, V> store, MultiProcessSafeIndexedCache<K, V> cache) {
            this.parameters = parameters;
            this.format = format;
            this.store = store;
            this.cache = cache;
        }

        DefaultMultiProcessSafeIndexedCache<K, V> getStore() {
            return store;
        }

        public MultiProcessSafeIndexedCache<K, V> getCache() {
            return cache;
        }

        void assertCompatibleCacheParameters(IndexedCacheParameters<K, V> parameters, IndexedCacheFormat format) {
            List<String> faultMessages = new ArrayList<>();

            checkCacheNameMatch(faultMessages, parameters.getCacheName());
            checkFormatMatch(faultMessages, format);
            checkExpiryMatch(faultMessages, parameters.getUnusedEntryExpiryDays());
            checkCompatibleKeySerializer(faultMessages, parameters.getKeySerializer());
            checkCompatibleValueSerializer(faultMessages, parameters.getValueSerializer());
            checkCompatibleCacheDecorator(faultMessages, parameters.getCacheDecorator());

            if (!faultMessages.isEmpty()) {
                String lineSeparator = System.lineSeparator();
                String faultMessage = String.join(lineSeparator, faultMessages);
                throw new InvalidCacheReuseException(
                    "Cache '" + parameters.getCacheName() + "' couldn't be reused because of the following mismatch:" + lineSeparator + faultMessage);
            }
        }

        private void checkCacheNameMatch(Collection<String> faultMessages, String cacheName) {
            if (!Objects.equal(cacheName, parameters.getCacheName())) {
                faultMessages.add(
                    String.format(" * Requested cache name (%s) doesn't match current cache name (%s)", cacheName,
                        parameters.getCacheName()));
            }
        }

        private void checkFormatMatch(Collection<String> faultMessages, IndexedCacheFormat format) {
            if (format != this.format) {
                faultMessages.add(String.format(" * Requested file format (%s) doesn't match current file format (%s)", format, this.format));
            }
        }

        private void checkExpiryMatch(Collection<String> faultMessages, int unusedEntryExpiryDays) {
            if (unusedEntryExpiryDays != parameters.getUnusedEntryExpiryDays()) {
                faultMessages.add(String.format(" * Requested expiry of unused entries (%d days) doesn't match current expiry (%d days)", unusedEntryExpiryDays, parameters.getUnusedEntryExpiryDays()));
            }
        }

        private void checkCompatibleKeySerializer(Collection<String> faultMessages, Serializer<K> keySerializer) {
            if (!Objects.equal(keySerializer, parameters.getKeySerializer())) {
                faultMessages.add(
                    String.format(" * Requested key serializer type (%s) doesn't match current cache type (%s)",
                        keySerializer.getClass().getCanonicalName(),
                        parameters.getKeySerializer().getClass().getCanonicalName()));
            }
        }

        private void checkCompatibleValueSerializer(Collection<String> faultMessages, Serializer<V> valueSerializer) {
            if (!Objects.equal(valueSerializer, parameters.getValueSerializer())) {
                faultMessages.add(
                    String.format(" * Requested value serializer type (%s) doesn't match current cache type (%s)",
                        valueSerializer.getClass().getCanonicalName(),
                        parameters.getValueSerializer().getClass().getCanonicalName()));
            }
        }

        private void checkCompatibleCacheDecorator(Collection<String> faultMessages, @Nullable CacheDecorator cacheDecorator) {
            if (!Objects.equal(cacheDecorator, parameters.getCacheDecorator())) {
                faultMessages.add(
                    String.format(" * Requested cache decorator type (%s) doesn't match current cache type (%s)",
                        cacheDecorator, parameters.getCacheDecorator()));
            }
        }
    }

    @VisibleForTesting
    static class InvalidCacheReuseException extends GradleException {
        InvalidCacheReuseException(String message) {
            super(message);
        }
    }
}
