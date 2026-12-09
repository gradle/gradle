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
package org.gradle.cache.internal

import org.gradle.cache.AsyncCacheAccess
import org.gradle.cache.CacheDecorator
import org.gradle.cache.CrossProcessCacheAccess
import org.gradle.cache.FileLock
import org.gradle.cache.FileLockManager
import org.gradle.cache.FileLockReleasedSignal
import org.gradle.cache.IndexedCacheParameters
import org.gradle.cache.LockOptions
import org.gradle.cache.MultiProcessSafeIndexedCache
import org.gradle.cache.internal.indexed.PersistentIndexedCache
import org.gradle.internal.serialize.BaseSerializerFactory
import org.gradle.test.fixtures.concurrent.ConcurrentSpec
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.cache.LockTimeoutException
import org.junit.Rule
import spock.util.environment.RestoreSystemProperties

import java.util.function.Consumer
import java.util.function.Supplier

import static org.gradle.cache.FileLockManager.LockMode.Exclusive
import static org.gradle.cache.FileLockManager.LockMode.None
import static org.gradle.cache.FileLockManager.LockMode.OnDemand
import static org.gradle.cache.FileLockManager.LockMode.OnDemandEagerRelease
import static org.gradle.cache.FileLockManager.LockMode.Shared
import static org.gradle.cache.internal.filelock.DefaultLockOptions.mode

class DefaultExclusiveCacheAccessCoordinatorTest extends ConcurrentSpec {
    private static final BaseSerializerFactory SERIALIZER_FACTORY = new BaseSerializerFactory()

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())
    final FileLockManager lockManager = Mock()
    final CacheInitializationAction initializationAction = Mock()
    final CacheCleanupExecutor cleanupExecutor = Mock()
    final File lockFile = tmpDir.file('lock.bin')
    final File cacheDir = tmpDir.file('caches')
    final FileLock lock = Mock()
    final PersistentIndexedCache<String, Integer> backingCache = Mock()
    IndexedCacheFormat createdFormat
    File createdFile
    IndexedCacheParameters<?, ?> createdParameters

    private DefaultCacheCoordinator newAccess(FileLockManager.LockMode lockMode = OnDemand) {
        new DefaultCacheCoordinator("<display-name>", lockFile, mode(lockMode), cacheDir, lockManager, initializationAction, cleanupExecutor, executorFactory) {
            @Override
            <K, V> PersistentIndexedCache<K, V> doCreateCache(IndexedCacheFormat format, File cacheFile, IndexedCacheParameters<K, V> cacheParameters) {
                createdFormat = format
                createdFile = cacheFile
                createdParameters = cacheParameters
                return backingCache
            }
        }
    }

    @Override
    def setup() {
        lockManager.lock(_, _, _) >> { p1, p2, p3 ->
            lockManager.lock(p1, p2, p3, "", null)
        }
        lockManager.lock(_, _, _, _) >> { p1, p2, p3, p4 ->
            lockManager.lock(p1, p2, p3, p4, null)
        }
    }

    def "acquires lock on open and releases on close when lock mode is shared"() {
        def access = newAccess(Shared)

        when:
        access.open()

        then:
        1 * lockManager.lock(lockFile, mode(Shared), "<display-name>") >> lock
        1 * initializationAction.requiresInitialization(lock) >> false
        _ * lock.state
        0 * _._

        when:
        access.close()

        then:
        _ * lock.state
        1 * cleanupExecutor.cleanup()
        1 * lock.close()
        0 * _._
    }

    def "acquires lock on open and releases on close when lock mode is exclusive"() {
        def access = newAccess(Exclusive)

        when:
        access.open()

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        1 * initializationAction.requiresInitialization(lock) >> false
        _ * lock.state
        0 * _._

        when:
        access.close()

        then:
        _ * lock.state
        1 * cleanupExecutor.cleanup()
        1 * lock.close()
        0 * _._
    }

    def "cleans up using cleanup executor with access #accessType"() {
        def access = newAccess(accessType)
        when:
        access.cleanup()

        then:
        _ * lock.state
        1 * cleanupExecutor.cleanup()
        0 * _._

        where:
        accessType << [Exclusive, Shared, OnDemand, OnDemandEagerRelease, None]
    }

    def "cleans up on close when clean up has not already occurred"() {
        def access = newAccess(accessType)

        when:
        access.open()
        access.close()

        then:
        1 * cleanupExecutor.cleanup()
        0 * _

        where:
        accessType << [OnDemand, OnDemandEagerRelease]
    }

    def "does not clean up on close when clean up has already occurred"() {
        def access = newAccess(accessType)

        when:
        access.open()
        access.cleanup()

        then:
        1 * cleanupExecutor.cleanup()
        0 * _

        when:
        access.close()

        then:
        0 * _

        where:
        accessType << [OnDemand, OnDemandEagerRelease]
    }

    def "can explicitly clean up multiple times"() {
        def access = newAccess(accessType)

        when:
        access.cleanup()

        then:
        1 * cleanupExecutor.cleanup()
        0 * _

        when:
        access.cleanup()

        then:
        1 * cleanupExecutor.cleanup()
        0 * _

        where:
        accessType << [OnDemand, OnDemandEagerRelease]
    }

    def "initializes cache on open when lock mode is shared by upgrading lock"() {
        def exclusiveLock = Mock(FileLock)
        def sharedLock = Mock(FileLock)
        def access = newAccess(Shared)

        when:
        access.open()

        then:
        1 * lockManager.lock(lockFile, mode(Shared), "<display-name>") >> lock
        1 * initializationAction.requiresInitialization(lock) >> true
        1 * lock.close()

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>") >> exclusiveLock
        1 * initializationAction.requiresInitialization(exclusiveLock) >> true
        1 * exclusiveLock.writeFile(_) >> { Runnable r -> r.run() }
        1 * initializationAction.initialize(exclusiveLock)
        1 * exclusiveLock.close()

        then:
        1 * lockManager.lock(lockFile, mode(Shared), "<display-name>") >> sharedLock
        1 * initializationAction.requiresInitialization(sharedLock) >> false
        _ * sharedLock.state
        0 * _._
    }

    def "initializes cache on open when lock mode is exclusive"() {
        def access = newAccess(Exclusive)

        when:
        access.open()

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        1 * initializationAction.requiresInitialization(lock) >> true
        1 * lock.writeFile(_) >> { Runnable r -> r.run() }
        1 * initializationAction.initialize(lock)
        _ * lock.state
        0 * _._
    }

    def "cleans up when cache validation fails"() {
        def failure = new RuntimeException()
        def access = newAccess(Exclusive)

        when:
        access.open()

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        1 * initializationAction.requiresInitialization(lock) >> { throw failure }
        1 * lock.close()
        0 * _._

        and:
        RuntimeException e = thrown()
        e == failure
    }

    def "cleans up when initialization fails"() {
        def failure = new RuntimeException()
        def exclusiveLock = Mock(FileLock)
        def access = newAccess(Shared)

        when:
        access.open()

        then:
        1 * lockManager.lock(lockFile, mode(Shared), "<display-name>") >> lock
        1 * initializationAction.requiresInitialization(lock) >> true
        1 * lock.close()

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>") >> exclusiveLock
        1 * initializationAction.requiresInitialization(exclusiveLock) >> true
        1 * exclusiveLock.writeFile(_) >> { Runnable r -> r.run() }
        1 * initializationAction.initialize(exclusiveLock) >> { throw failure }
        1 * exclusiveLock.close()
        0 * _._

        and:
        RuntimeException e = thrown()
        e == failure
    }

    def "initializes cache on open when lock mode is none"() {
        def action = Mock(Runnable)
        def access = newAccess(OnDemand)

        Consumer contentionAction

        when:
        access.open()

        then:
        0 * _._

        when:
        access.useCache(action)

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> {
            File target, LockOptions options, String targetDisplayName, String operationDisplayName, Consumer<FileLockReleasedSignal> whenContended -> contentionAction = whenContended; return lock }
        1 * initializationAction.requiresInitialization(lock) >> true
        1 * lock.writeFile(_) >> { Runnable r -> r.run() }
        1 * initializationAction.initialize(lock)
        1 * action.run()
        _ * lock.mode >> Exclusive
        _ * lock.state
        0 * _._

        when:
        contentionAction.accept({} as FileLockReleasedSignal)

        then:
        1 * lock.close()

        when:
        access.useCache(action)

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> {
            File target, LockOptions options, String targetDisplayName, String operationDisplayName, Consumer<FileLockReleasedSignal> whenContended -> contentionAction = whenContended; return lock }
        1 * initializationAction.requiresInitialization(lock) >> true
        1 * lock.writeFile(_) >> { Runnable r -> r.run() }
        1 * initializationAction.initialize(lock)
        1 * action.run()
        _ * lock.mode >> Exclusive
        _ * lock.state
        0 * _._
    }

    def "does not acquire lock on open when initial lock mode is none"() {
        def access = newAccess(accessType)

        when:
        access.open()

        then:
        0 * _._

        when:
        access.close()

        then:
        1 * cleanupExecutor.cleanup()
        0 * _._

        and:
        !access.owner

        where:
        accessType << [OnDemand, OnDemandEagerRelease]
    }

    def "cannot be opened more than once for mode #lockMode"() {
        lockManager.lock(lockFile, _, "<display-name>", "", _) >> lock

        def access = newAccess(lockMode)

        when:
        access.open()
        access.open()

        then:
        thrown(IllegalStateException)

        where:
        lockMode << [Shared, Exclusive, OnDemand, OnDemandEagerRelease]
    }

    def "with file lock operation acquires lock but does not release it at the end of the operation when onDemand"() {
        Supplier<String> action = Mock()
        def access = newAccess(OnDemand)

        when:
        access.open()
        access.withFileLock(action)

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        1 * initializationAction.requiresInitialization(lock) >> false
        _ * lock.getState()

        then:
        1 * action.get() >> "result"

        then:
        0 * _

        and:
        !access.owner
    }

    def "with file lock operation acquires lock and releases it at the end of the operation when onDemandEagerRelease"() {
        Supplier<String> action = Mock()
        def access = newAccess(OnDemandEagerRelease)

        when:
        access.open()
        access.withFileLock(action)

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        1 * initializationAction.requiresInitialization(lock) >> false

        then:
        1 * action.get() >> "result"

        then:
        1 * lock.close()

        and:
        !access.owner
    }

    def "with file lock operation reuses existing file lock when onDemand"() {
        Supplier<String> action = Mock()
        def access = newAccess(OnDemand)

        when:
        access.open()
        access.withFileLock(action)

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        1 * initializationAction.requiresInitialization(lock) >> false
        _ * lock.getState()
        1 * action.get() >> "result"
        0 * _

        when:
        access.withFileLock(action)

        then:
        1 * action.get() >> "result"
        0 * _

        and:
        !access.owner
    }

    def "nested with file lock operation does not release the lock when onDemand"() {
        Supplier<String> action = Mock()
        def access = newAccess(OnDemand)

        when:
        access.open()
        access.withFileLock(action)

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        1 * initializationAction.requiresInitialization(lock) >> false
        _ * lock.getState()

        then:
        1 * action.get() >> {
            access.withFileLock() {
                return "result"
            }
        }
        0 * _

        then:
        !access.owner
    }

    def "using cache pushes an operation and acquires lock but does not release it at the end of the operation when onDemand"() {
        Supplier<String> action = Mock()
        def access = newAccess(OnDemand)

        when:
        access.open()
        access.useCache(action)

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        1 * initializationAction.requiresInitialization(lock) >> false
        _ * lock.state

        then:
        1 * action.get() >> {
            assert access.owner == Thread.currentThread()
        }

        then:
        0 * _._

        and:
        !access.owner
    }

    def "using cache pushes an operation and acquires lock then releases it at the end of the operation when onDemandEagerRelease"() {
        Supplier<String> action = Mock()
        def access = newAccess(OnDemandEagerRelease)

        when:
        access.open()
        access.useCache(action)

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        1 * initializationAction.requiresInitialization(lock) >> false

        then:
        1 * action.get() >> {
            assert access.owner == Thread.currentThread()
        }

        then:
        1 * lock.close()

        and:
        !access.owner
    }

    def "nested use cache operation does not release the lock"() {
        Supplier<String> action = Mock()
        def access = newAccess(accessType)

        when:
        access.open()
        access.useCache(action)

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>","", _) >> lock
        1 * action.get() >> {
            access.useCache {
                assert access.owner == Thread.currentThread()
            }
        }

        then:
        !access.owner

        where:
        accessType << [OnDemand, OnDemandEagerRelease]
    }

    def "use cache operation reuses existing file lock when OnDemand"() {
        Supplier<String> action = Mock()
        def access = newAccess(OnDemand)

        when:
        access.open()
        access.useCache(action)

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        1 * action.get() >> { assert access.owner == Thread.currentThread() }

        when:
        access.useCache(action)

        then:
        0 * lockManager._
        1 * action.get() >> { assert access.owner == Thread.currentThread() }
        0 * _._

        and:
        !access.owner
    }

    def "use cache operation does not allow shared locks"() {
        def access = newAccess(Shared)

        given:
        1 * lockManager.lock(lockFile, mode(Shared), "<display-name>", "", _) >> lock
        access.open()

        when:
        access.useCache(Mock(Supplier))

        then:
        thrown(UnsupportedOperationException)
    }

    def "can create new cache"() {
        def access = newAccess(accessType)

        when:
        def cache = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))

        then:
        cache instanceof MultiProcessSafeIndexedCache
        0 * _._

        where:
        accessType << [OnDemand, OnDemandEagerRelease]
    }

    def "contended action safely closes the lock when cache is not busy"() {
        Supplier<String> action = Mock()
        def access = newAccess(OnDemand)
        Consumer contendedAction

        when:
        access.open()
        access.useCache(action)

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> {
            File target, LockOptions options, String targetDisplayName, String operationDisplayName, Consumer<FileLockReleasedSignal> whenContended -> contendedAction = whenContended; return lock }

        when:
        contendedAction.accept({} as FileLockReleasedSignal)

        then:
        1 * lock.close()
    }

    def "file access requires acquired lock"() {
        def runnable = Mock(Runnable)
        def access = newAccess(mode)

        given:
        lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _ as Consumer) >> lock

        when:
        access.open()
        access.fileAccess.updateFile(runnable)

        then:
        thrown(IllegalStateException)

        where:
        mode << [Exclusive, OnDemand, OnDemandEagerRelease]
    }

    def "file access is available when there is an owner"() {
        def runnable = Mock(Runnable)
        def access = newAccess(mode)

        when:
        access.open()
        access.useCache { access.fileAccess.updateFile(runnable)}

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        1 * lock.updateFile(runnable)

        where:
        mode << [Exclusive, OnDemand, OnDemandEagerRelease]
    }

    def "file access can not be accessed when there is no owner"() {
        def runnable = Mock(Runnable)
        def access = newAccess(mode)

        given:
        lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        access.open()
        access.useCache(runnable)

        when:
        access.fileAccess.updateFile(runnable)

        then:
        thrown(IllegalStateException)

        where:
        mode << [Exclusive, OnDemand, OnDemandEagerRelease]
    }

    def "can close cache when the cache has not been used"() {
        def access = newAccess(accessType)

        when:
        access.open()
        access.close()

        then:
        1 * cleanupExecutor.cleanup()
        0 * _

        where:
        accessType << [OnDemand, OnDemandEagerRelease]
    }

    def "can close cache when there is no owner"() {
        def access = newAccess(accessType)

        def closed = false
        given:
        lock.close() >> {
            closed = true
        }

        lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        lock.writeFile(_) >> { Runnable r -> r.run() }
        access.open()
        def cache = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))
        access.useCache { cache.getIfPresent("key") }

        when:
        access.close()

        then:
        closed

        where:
        accessType << [OnDemand, OnDemandEagerRelease]
    }

    def "can close cache when the lock has been released"() {
        def access = newAccess(OnDemand)
        Consumer contendedAction

        given:
        lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _ as Consumer) >> {
            File target, LockOptions options, String targetDisplayName, String operationDisplayName, Consumer<FileLockReleasedSignal> whenContended -> contendedAction = whenContended; return lock }
        lock.writeFile(_) >> { Runnable r -> r.run() }
        access.open()
        def cache = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))
        access.useCache { cache.getIfPresent("key") }
        contendedAction.accept({} as FileLockReleasedSignal)
        lock.close()

        when:
        access.close()

        then:
        0 * lock._
    }

    def "releases lock acquired by cache decorator when contended"() {
        def decorator = Mock(CacheDecorator)
        def access = newAccess(OnDemand)
        Consumer contendedAction

        given:
        CrossProcessCacheAccess cpAccess
        lock.getState() >> Stub(FileLock.State)
        decorator.decorate(_, _, _, _, _) >> { String cacheId, String cacheName, MultiProcessSafeIndexedCache indexedCache, CrossProcessCacheAccess crossProcessCacheAccess, AsyncCacheAccess asyncCacheAccess ->
            cpAccess = crossProcessCacheAccess
            indexedCache
        }

        access.open()

        when:
        def cache = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class).withCacheDecorator(decorator))

        then:
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> {
            File target, LockOptions options, String targetDisplayName, String operationDisplayName, Consumer<FileLockReleasedSignal> whenContended -> contendedAction = whenContended; return lock }

        when:
        cpAccess.withFileLock {
            access.useCache {
                cache.getIfPresent("something")
            }
            contendedAction.accept({} as FileLockReleasedSignal)
            "result"
        }

        then:
        1 * lock.close()

        cleanup:
        access?.close()
    }

    def "does not acquire file lock for cleanup"() {
        given:
        def access = newAccess(accessType)
        access.open()

        when:
        access.cleanup()

        then:
        1 * cleanupExecutor.cleanup()
        0 * lockManager._

        where:
        accessType << [OnDemand, OnDemandEagerRelease]
    }

    @RestoreSystemProperties
    def "releases file lock before running cleanup"() {
        // A LogHash cache would take the lock again after cleanup to compact.
        setEngineProperty("btree")
        def access = newAccess(accessType)

        given:
        lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        lock.writeFile(_) >> { Runnable r -> r.run() }
        access.open()
        def cache = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))
        access.useCache { cache.getIfPresent("key") }

        when:
        access.cleanup()

        then:
        lock.close()

        then:
        1 * cleanupExecutor.cleanup()

        where:
        accessType << [OnDemand, OnDemandEagerRelease]
    }

    def "returns the same cache object when using same cache parameters"() {
        def access = newAccess()

        when:
        def cache1 = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))
        def cache2 = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))

        then:
        cache1 == cache2

        cleanup:
        access?.close()
    }

    def "throws InvalidCacheReuseException when cache value type differs"() {
        def access = newAccess()

        when:
        access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))
        access.newCache(IndexedCacheParameters.of('cache', String.class, String.class))

        then:
        thrown(DefaultCacheCoordinator.InvalidCacheReuseException)

        cleanup:
        access?.close()
    }

    def "throws InvalidCacheReuseException when cache key type differs"() {
        def access = newAccess()

        when:
        access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))
        access.newCache(IndexedCacheParameters.of('cache', Integer.class, Integer.class))

        then:
        thrown(DefaultCacheCoordinator.InvalidCacheReuseException)

        cleanup:
        access?.close()
    }

    def "throws InvalidCacheReuseException when cache decorator differs"() {
        def access = newAccess()
        def decorator = Mock(CacheDecorator)
        lockManager.lock(lockFile, mode(Exclusive), "<display-name>") >> lock
        decorator.decorate(_, _, _, _, _) >> { String cacheId, String cacheName, MultiProcessSafeIndexedCache indexedCacheche, CrossProcessCacheAccess crossProcessCacheAccess, AsyncCacheAccess asyncCacheAccess ->
            indexedCacheche
        }

        when:
        access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))
        access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class).withCacheDecorator(decorator))

        then:
        thrown(DefaultCacheCoordinator.InvalidCacheReuseException)

        cleanup:
        access?.close()
    }

    def "returns the same cache object when cache decorator match"() {
        def access = newAccess()
        def decorator = Mock(CacheDecorator)
        lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        lock.getState() >> Stub(FileLock.State)
        decorator.decorate(_, _, _, _, _) >> { String cacheId, String cacheName, MultiProcessSafeIndexedCache indexedCache, CrossProcessCacheAccess crossProcessCacheAccess, AsyncCacheAccess asyncCacheAccess ->
            indexedCache
        }

        when:
        def cache1 = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class).withCacheDecorator(decorator))
        def cache2 = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class).withCacheDecorator(decorator))

        then:
        noExceptionThrown()
        cache1 == cache2

        cleanup:
        access?.close()
    }

    def "returns the same cache object when using compatible value serializer"() {
        def access = newAccess()

        when:
        def cache1 = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))
        def cache2 = access.newCache(IndexedCacheParameters.of('cache', String.class, SERIALIZER_FACTORY.getSerializerFor(Integer.class)))

        then:
        noExceptionThrown()
        cache1 == cache2

        cleanup:
        access?.close()
    }

    def "returns the same cache object when using compatible key serializer"() {
        def access = newAccess()

        when:
        def cache1 = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))
        def cache2 = access.newCache(IndexedCacheParameters.of('cache', SERIALIZER_FACTORY.getSerializerFor(String.class), SERIALIZER_FACTORY.getSerializerFor(Integer.class)))

        then:
        noExceptionThrown()
        cache1 == cache2

        cleanup:
        access?.close()
    }

    @RestoreSystemProperties
    def "stores indexed cache in #fileName when engine property is #engine"() {
        given:
        setEngineProperty(engine)
        def access = newAccess(None)
        access.open()
        def cache = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))

        when:
        access.useCache { cache.getIfPresent("key") }

        then:
        createdFormat == format
        createdFile == new File(cacheDir, fileName)

        cleanup:
        access?.close()

        where:
        engine    | format                      | fileName
        null      | IndexedCacheFormat.LOG_HASH | "cache.v2.bin"
        "loghash" | IndexedCacheFormat.LOG_HASH | "cache.v2.bin"
        "btree"   | IndexedCacheFormat.BTREE    | "cache.bin"
        "BTree"   | IndexedCacheFormat.LOG_HASH | "cache.v2.bin"
        "unknown" | IndexedCacheFormat.LOG_HASH | "cache.v2.bin"
    }

    @RestoreSystemProperties
    def "reads engine property when the coordinator is created"() {
        given:
        setEngineProperty("btree")
        def access = newAccess(None)
        setEngineProperty(null)
        access.open()
        def cache = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))

        when:
        access.useCache { cache.getIfPresent("key") }

        then:
        createdFormat == IndexedCacheFormat.BTREE
        createdFile == new File(cacheDir, "cache.bin")

        cleanup:
        access?.close()
    }

    @RestoreSystemProperties
    def "cache exists only when the file of the selected format exists (engine #engine, file #existingFile)"() {
        given:
        setEngineProperty(engine)
        cacheDir.mkdirs()
        new File(cacheDir, existingFile).createNewFile()
        def access = newAccess(None)

        expect:
        access.cacheExists(IndexedCacheParameters.of('cache', String.class, Integer.class)) == exists

        where:
        engine  | existingFile   | exists
        null    | "cache.v2.bin" | true
        null    | "cache.bin"    | false
        "btree" | "cache.bin"    | true
        "btree" | "cache.v2.bin" | false
    }

    def "cleanup compacts LogHash caches under the file lock when lock mode is #lockMode"() {
        given:
        def insideWriteFile = false
        def compactedInsideWriteFile = false
        def access = openWithUsedCache(lockMode) { Runnable r ->
            insideWriteFile = true
            try {
                r.run()
            } finally {
                insideWriteFile = false
            }
        }

        when:
        access.cleanup()

        then:
        1 * backingCache.compact() >> { compactedInsideWriteFile = insideWriteFile }
        compactedInsideWriteFile

        where:
        lockMode << [Exclusive, OnDemand, OnDemandEagerRelease]
    }

    @RestoreSystemProperties
    def "cleanup neither compacts nor takes the file lock when no indexed cache is in the LogHash format"() {
        given:
        setEngineProperty("btree")
        def access = openWithUsedCache(OnDemandEagerRelease)

        when:
        access.cleanup()

        then:
        0 * lockManager.lock(*_)
        0 * backingCache.compact()
    }

    def "cleanup does not compact indexed caches when lock mode is none"() {
        given:
        def access = newAccess(None)
        access.open()
        def cache = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))
        access.useCache { cache.put("key", 1) }

        when:
        access.cleanup()

        then:
        0 * backingCache.compact()
    }

    def "close does not compact indexed caches when lock mode is #lockMode"() {
        given:
        def access = openWithUsedCache(lockMode)

        when:
        access.close()

        then:
        0 * backingCache.compact()

        where:
        lockMode << [Exclusive, OnDemand, OnDemandEagerRelease]
    }

    def "swallows compaction failure in cleanup and close releases the lock when lock mode is #lockMode"() {
        given:
        def access = openWithUsedCache(lockMode)

        when:
        access.cleanup()
        access.close()

        then:
        noExceptionThrown()
        1 * backingCache.compact() >> { throw new RuntimeException("broken") }
        1 * lock.close()
        access.owner == null

        where:
        lockMode << [Exclusive, OnDemand]
    }

    def "swallows a lock timeout while acquiring the lock for compaction in cleanup"() {
        given:
        def access = openWithUsedCache(OnDemandEagerRelease)

        when:
        access.cleanup()
        access.close()

        then:
        noExceptionThrown()
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> { throw new LockTimeoutException("timeout", lockFile) }
        0 * backingCache.compact()
        access.owner == null
    }

    def "cleanup does not wait for the file lock to compact when lock mode is OnDemand and another process took the lock"() {
        given:
        Consumer contendedAction
        lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> {
            File target, LockOptions options, String targetDisplayName, String operationDisplayName, Consumer<FileLockReleasedSignal> whenContended -> contendedAction = whenContended; return lock }
        lock.getState() >> Stub(FileLock.State)
        lock.writeFile(_) >> { Runnable r -> r.run() }
        def access = newAccess(OnDemand)
        access.open()
        def cache = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))
        access.useCache { cache.put("key", 1) }
        contendedAction.accept({} as FileLockReleasedSignal)

        when:
        access.cleanup()
        access.close()

        then:
        0 * lockManager._
        0 * backingCache.compact()
        access.owner == null
    }

    def "passes the expiry of unused entries to the engine"() {
        given:
        def access = newAccess(None)
        access.open()
        def cache = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class).withUnusedEntryExpiry(30))

        when:
        access.useCache { cache.getIfPresent("key") }

        then:
        createdParameters.unusedEntryExpiryDays == 30

        when:
        access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))

        then:
        def e = thrown(DefaultCacheCoordinator.InvalidCacheReuseException)
        e.message.contains("Requested expiry of unused entries (0 days) doesn't match current expiry (30 days)")

        cleanup:
        access?.close()
    }

    def "a cache keeps entries unless it asks for expiry"() {
        expect:
        IndexedCacheParameters.of('cache', String.class, Integer.class).unusedEntryExpiryDays == 0
        IndexedCacheParameters.of('cache', String.class, Integer.class).withUnusedEntryExpiry(7).withLegacyFormat().unusedEntryExpiryDays == 7
    }

    def "keeps a cache in the default and in the legacy format side by side"() {
        given:
        def createdFiles = []
        def access = new DefaultCacheCoordinator("<display-name>", lockFile, mode(None), cacheDir, lockManager, initializationAction, cleanupExecutor, executorFactory) {
            @Override
            <K, V> PersistentIndexedCache<K, V> doCreateCache(IndexedCacheFormat format, File cacheFile, IndexedCacheParameters<K, V> cacheParameters) {
                createdFiles << cacheFile
                return backingCache
            }
        }
        access.open()
        def parameters = IndexedCacheParameters.of('cache', String.class, Integer.class)

        when:
        def cache = access.newCache(parameters)
        def legacy = access.newCache(parameters.withLegacyFormat())

        then:
        !cache.is(legacy)
        access.newCache(parameters).is(cache)
        access.newCache(parameters.withLegacyFormat()).is(legacy)

        when:
        access.useCache {
            cache.getIfPresent("key")
            legacy.getIfPresent("key")
        }

        then:
        createdFiles == [new File(cacheDir, "cache.v2.bin"), new File(cacheDir, "cache.bin")]

        cleanup:
        access?.close()
    }

    def "legacy format request is best effort"() {
        given:
        def access = newAccess(None)
        access.open()
        def legacy = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class).withLegacyFormat())

        when:
        access.useCache {
            legacy.put("key", 1)
            legacy.getIfPresent("key")
            legacy.remove("key")
        }

        then:
        noExceptionThrown()
        1 * backingCache.put("key", 1) >> { throw new RuntimeException("broken") }
        0 * backingCache.get(_)
        0 * backingCache.remove(_)

        cleanup:
        access?.close()
    }

    @RestoreSystemProperties
    def "default and legacy format requests share one cache when the rollback switch selects the legacy format"() {
        given:
        setEngineProperty("btree")
        def access = newAccess(None)
        access.open()
        def parameters = IndexedCacheParameters.of('cache', String.class, Integer.class)

        when:
        def cache = access.newCache(parameters)
        def legacy = access.newCache(parameters.withLegacyFormat())
        access.useCache { legacy.put("key", 1) }

        then:
        legacy.is(cache)
        createdFormat == IndexedCacheFormat.BTREE
        createdFile == new File(cacheDir, "cache.bin")
        1 * backingCache.put("key", 1) >> { throw new RuntimeException("broken") }
        thrown(RuntimeException)

        cleanup:
        access?.close()
    }

    @RestoreSystemProperties
    def "legacy cache exists when its file exists (engine #engine)"() {
        given:
        setEngineProperty(engine)
        cacheDir.mkdirs()
        new File(cacheDir, "cache.bin").createNewFile()
        def access = newAccess(None)

        expect:
        access.cacheExists(IndexedCacheParameters.of('cache', String.class, Integer.class).withLegacyFormat())

        where:
        engine << [null, "btree"]
    }

    private DefaultCacheCoordinator openWithUsedCache(FileLockManager.LockMode lockMode, Closure writeFile = { Runnable r -> r.run() }) {
        lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        lock.getState() >> Stub(FileLock.State)
        lock.writeFile(_) >> { Runnable r -> writeFile.call(r) }
        def access = newAccess(lockMode)
        access.open()
        def cache = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))
        access.useCache { cache.put("key", 1) }
        return access
    }

    private static void setEngineProperty(String engine) {
        if (engine == null) {
            System.clearProperty(IndexedCacheFormat.ENGINE_PROPERTY)
        } else {
            System.setProperty(IndexedCacheFormat.ENGINE_PROPERTY, engine)
        }
    }
}
