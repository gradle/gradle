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
import org.gradle.cache.LockTimeoutException
import org.gradle.cache.MultiProcessSafeIndexedCache
import org.gradle.cache.internal.indexed.PersistentIndexedCache
import org.gradle.internal.serialize.BaseSerializerFactory
import org.gradle.test.fixtures.concurrent.ConcurrentSpec
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.junit.Rule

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
    IndexedCacheParameters<?, ?> createdParameters

    private DefaultCacheCoordinator newAccess(FileLockManager.LockMode lockMode = OnDemand) {
        new DefaultCacheCoordinator("<display-name>", lockFile, mode(lockMode), cacheDir, lockManager, initializationAction, cleanupExecutor, executorFactory) {
            @Override
            <K, V> PersistentIndexedCache<K, V> doCreateCache(File cacheFile, IndexedCacheParameters<K, V> parameters) {
                createdParameters = parameters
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
        1 * cleanupExecutor.isCleanupDue() >> true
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
        1 * cleanupExecutor.isCleanupDue() >> true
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
        1 * cleanupExecutor.isCleanupDue() >> true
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
        1 * cleanupExecutor.isCleanupDue() >> true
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
        1 * cleanupExecutor.isCleanupDue() >> true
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
        1 * cleanupExecutor.isCleanupDue() >> true
        1 * cleanupExecutor.cleanup()
        0 * _

        when:
        access.cleanup()

        then:
        1 * cleanupExecutor.isCleanupDue() >> true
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
        1 * cleanupExecutor.isCleanupDue() >> true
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
        1 * cleanupExecutor.isCleanupDue() >> true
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
        1 * cleanupExecutor.isCleanupDue() >> true
        1 * cleanupExecutor.cleanup()
        0 * lockManager._

        where:
        accessType << [OnDemand, OnDemandEagerRelease]
    }

    def "releases file lock before running cleanup"() {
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
        1 * cleanupExecutor.isCleanupDue() >> true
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

    def "cleanup expires and compacts indexed caches under the file lock when cleanup is due and lock mode is #lockMode"() {
        given:
        def insideWriteFile = false
        def maintainedInsideWriteFile = false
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
        1 * cleanupExecutor.isCleanupDue() >> true

        then:
        1 * backingCache.expireAndCompact() >> { maintainedInsideWriteFile = insideWriteFile }

        then:
        1 * cleanupExecutor.cleanup()
        maintainedInsideWriteFile

        where:
        lockMode << [Exclusive, OnDemand, OnDemandEagerRelease]
    }

    def "cleanup neither expires nor compacts indexed caches when cleanup is not due"() {
        given:
        def access = openWithUsedCache(OnDemand)

        when:
        access.cleanup()
        access.close()

        then:
        1 * cleanupExecutor.isCleanupDue() >> false
        0 * cleanupExecutor.cleanup()
        0 * backingCache.expireAndCompact()
    }

    def "cleanup neither compacts nor takes the file lock when no indexed cache file exists"() {
        given:
        def access = openWithUsedCache(OnDemandEagerRelease)
        cacheDir.file('cache.bin').delete()
        cleanupExecutor.isCleanupDue() >> true

        when:
        access.cleanup()

        then:
        0 * lockManager.lock(*_)
        0 * backingCache.expireAndCompact()
    }

    def "cleanup does not expire or compact indexed caches when lock mode is #lockMode"() {
        given:
        lockManager.lock(lockFile, mode(Shared), "<display-name>", "", null) >> lock
        lock.getState() >> Stub(FileLock.State)
        def access = newAccess(lockMode)
        access.open()
        access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))
        cacheDir.file('cache.bin').createFile()
        cleanupExecutor.isCleanupDue() >> true

        when:
        access.cleanup()
        access.close()

        then:
        1 * cleanupExecutor.cleanup()
        0 * backingCache.expireAndCompact()

        where:
        lockMode << [None, Shared]
    }

    def "close expires and compacts indexed caches under the file lock before releasing it when cleanup is due and lock mode is #lockMode"() {
        given:
        def access = openWithUsedCache(lockMode)

        when:
        access.close()

        then:
        1 * cleanupExecutor.isCleanupDue() >> true

        then:
        1 * backingCache.expireAndCompact()

        then:
        1 * backingCache.close()

        then:
        1 * cleanupExecutor.cleanup()

        where:
        lockMode << [Exclusive, OnDemand, OnDemandEagerRelease]
    }

    def "close neither expires nor compacts indexed caches when cleanup is not due and lock mode is #lockMode"() {
        given:
        def access = openWithUsedCache(lockMode)

        when:
        access.close()

        then:
        1 * cleanupExecutor.isCleanupDue() >> false
        0 * cleanupExecutor.cleanup()
        0 * backingCache.expireAndCompact()
        access.owner == null

        where:
        lockMode << [Exclusive, OnDemand, OnDemandEagerRelease]
    }

    def "close does not repeat the cleanup of the session"() {
        given:
        def access = openWithUsedCache(OnDemand)

        when:
        access.cleanup()

        then:
        1 * cleanupExecutor.isCleanupDue() >> true
        1 * backingCache.expireAndCompact()

        when:
        access.close()

        then:
        0 * cleanupExecutor.isCleanupDue()
        0 * cleanupExecutor.cleanup()
        0 * backingCache.expireAndCompact()
    }

    def "swallows maintenance failure in cleanup and close releases the lock when lock mode is #lockMode"() {
        given:
        def access = openWithUsedCache(lockMode)
        cleanupExecutor.isCleanupDue() >> true

        when:
        access.cleanup()
        access.close()

        then:
        noExceptionThrown()
        1 * backingCache.expireAndCompact() >> { throw new RuntimeException("broken") }
        1 * lock.close()
        access.owner == null

        where:
        lockMode << [Exclusive, OnDemand]
    }

    def "swallows a failed due check"() {
        given:
        def access = openWithUsedCache(OnDemand)

        when:
        access.close()

        then:
        noExceptionThrown()
        1 * cleanupExecutor.isCleanupDue() >> { throw new UncheckedIOException(new IOException("broken")) }
        0 * cleanupExecutor.cleanup()
        0 * backingCache.expireAndCompact()
        access.owner == null
    }

    def "swallows a lock timeout while acquiring the lock for maintenance in cleanup"() {
        given:
        def access = openWithUsedCache(OnDemandEagerRelease)
        cleanupExecutor.isCleanupDue() >> true

        when:
        access.cleanup()
        access.close()

        then:
        noExceptionThrown()
        1 * lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> { throw new LockTimeoutException("timeout", lockFile) }
        0 * backingCache.expireAndCompact()
        access.owner == null
    }

    def "does not wait for the file lock for maintenance when lock mode is OnDemand and another process took the lock"() {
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
        cacheDir.file('cache.bin').createFile()
        contendedAction.accept({} as FileLockReleasedSignal)
        cleanupExecutor.isCleanupDue() >> true

        when:
        access.cleanup()
        access.close()

        then:
        0 * lockManager._
        0 * backingCache.expireAndCompact()
        access.owner == null
    }

    private DefaultCacheCoordinator openWithUsedCache(FileLockManager.LockMode lockMode, Closure writeFile = { Runnable r -> r.run() }) {
        lockManager.lock(lockFile, mode(Exclusive), "<display-name>", "", _) >> lock
        lock.getState() >> Stub(FileLock.State)
        lock.writeFile(_) >> { Runnable r -> writeFile.call(r) }
        def access = newAccess(lockMode)
        access.open()
        def cache = access.newCache(IndexedCacheParameters.of('cache', String.class, Integer.class))
        access.useCache { cache.put("key", 1) }
        // The backing cache is a mock, so nothing creates the file
        cacheDir.file('cache.bin').createFile()
        return access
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
        IndexedCacheParameters.of('cache', String.class, Integer.class).withUnusedEntryExpiry(7).withCacheDecorator(Stub(CacheDecorator)).unusedEntryExpiryDays == 7
    }
}
