/*
 * Copyright 2020 the original author or authors.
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

package org.gradle.internal.cc.impl

import com.google.common.collect.ImmutableSet
import org.gradle.api.internal.initialization.ClassLoaderScopeIdentifier
import org.gradle.api.internal.initialization.loadercache.ClassLoaderId
import org.gradle.initialization.ClassLoaderScopeId
import org.gradle.initialization.ClassLoaderScopeOrigin
import org.gradle.initialization.ClassLoaderScopeRegistryListener
import org.gradle.initialization.ClassLoaderScopeRegistryListenerManager
import org.gradle.internal.buildtree.BuildTreeLifecycleListener
import org.gradle.internal.cc.impl.serialize.ClassLoaderRole
import org.gradle.internal.cc.impl.serialize.ClassLoaderScopeSpec
import org.gradle.internal.cc.impl.serialize.ScopeLookup
import org.gradle.internal.cc.impl.serialize.describeClassLoader
import org.gradle.internal.cc.impl.serialize.describeKnownClassLoaders
import org.gradle.internal.classloader.DelegatingClassLoader
import org.gradle.internal.classpath.ClassPath
import org.gradle.internal.hash.HashCode
import org.gradle.internal.service.scopes.Scope
import org.gradle.internal.service.scopes.ServiceScope
import java.io.Closeable
import java.util.IdentityHashMap


@ServiceScope(Scope.BuildTree::class)
internal
class ConfigurationCacheClassLoaderScopeRegistryListener(
    private val listenerManager: ClassLoaderScopeRegistryListenerManager
) : ClassLoaderScopeRegistryListener, ScopeLookup, BuildTreeLifecycleListener, Closeable {

    private
    val lock = Any()

    private
    val scopeSpecs = mutableMapOf<ClassLoaderScopeId, ClassLoaderScopeSpec>()

    private
    val loaders = IdentityHashMap<ClassLoader, Pair<ClassLoaderScopeSpec, ClassLoaderRole>>()

    private
    var disposed = false

    override fun afterStart() {
        synchronized(lock) {
            assertNotDisposed("afterStart")
            listenerManager.add(this)
        }
    }

    /**
     * Stops recording [ClassLoaderScopeSpec]s and releases any recorded state.
     */
    fun dispose() {
        synchronized(lock) {
            if (disposed) {
                return
            }
            // TODO:configuration-cache find a way to make `dispose` unnecessary;
            //  maybe by extracting an `ConfigurationCacheBuildDefinition` service
            //  from DefaultConfigurationCacheHost so a decision based on the configured
            //  configuration cache strategy (none, store or load) can be taken early on.
            //  The listener only needs to be attached in the `store` state.
            scopeSpecs.clear()
            loaders.clear()
            listenerManager.remove(this)
            disposed = true
        }
    }

    override fun close() {
        dispose()
    }

    override fun scopeFor(classLoader: ClassLoader?): Pair<ClassLoaderScopeSpec, ClassLoaderRole>? {
        synchronized(lock) {
            assertNotDisposed("scopeFor")
            // TODO:configuration-cache assert the spec can no longer change after it has been observed
            return loaders[classLoader]
        }
    }

    override val knownClassLoaders: Set<ClassLoader>
        get() = synchronized(lock) {
            ImmutableSet.copyOf(loaders.keys)
        }

    override fun childScopeCreated(parentId: ClassLoaderScopeId, childId: ClassLoaderScopeId, origin: ClassLoaderScopeOrigin?) {
        synchronized(lock) {
            assertNotDisposed("childScopeCreated")
            if (scopeSpecs.containsKey(childId)) {
                // scope is being reused
                return
            }

            val parentIsRoot = parentId.parent == null
            val parent = if (parentIsRoot) {
                null
            } else {
                val lookupParent = scopeSpecs[parentId]
                require(lookupParent != null) {
                    "Cannot find parent $parentId for child scope $childId"
                }
                lookupParent
            }

            val child = ClassLoaderScopeSpec(parent, childId.name, origin)
            scopeSpecs[childId] = child
        }
    }

    override fun classloaderCreated(scopeId: ClassLoaderScopeId, classLoaderId: ClassLoaderId, classLoader: ClassLoader, classPath: ClassPath, implementationHash: HashCode?) {
        require(classLoader !is DelegatingClassLoader) {
            "Unexpected delegating ${describeClassLoader(classLoader)} with id '$classLoaderId' " +
                "for scope '$scopeId' with classpath '$classPath'.\n" +
                describeKnownClassLoaders() +
                "Please report this error, run './gradlew --stop' and try again."
        }
        synchronized(lock) {
            assertNotDisposed("classloaderCreated")
            val spec = scopeSpecs[scopeId]
            check(spec != null) {
                "Spec for ClassLoaderScope '$scopeId' not found!"
            }
            // TODO - a scope can currently potentially have multiple export and local ClassLoaders but we're assuming one here
            //  Rather than fix the assumption here, it would be better to rework the scope implementation so that it produces no more than one export and one local ClassLoader
            val local = scopeId is ClassLoaderScopeIdentifier && scopeId.localId() == classLoaderId
            val effectiveSpec = specFor(classLoader, spec, local, classPath)
            if (local) {
                effectiveSpec.localClassPath = classPath
                effectiveSpec.localImplementationHash = implementationHash
            } else {
                effectiveSpec.exportClassPath = classPath
            }
            loaders[classLoader] = Pair(effectiveSpec, ClassLoaderRole(local))
        }
    }

    /**
     * Returns the spec describing [classLoader]'s scope.
     *
     * Scope ids are not unique across builds in one daemon: a scope created for a
     * standalone build (e.g. `settings[:]:buildSrc[:]`) can be reported again in a
     * later build of the same daemon — the cross-build script class cache reuses the
     * compiled script and re-fires the scope events through `onReuse` — where a
     * different scope now owns that id (e.g. the root build of a composite build
     * that includes the first build). When two distinct scopes share one id, they
     * must not share one spec: the second scope's class path would otherwise
     * overwrite the first scope's, and classes defined by the first scope's class
     * loader would be encoded with the second scope's class path and fail to load
     * from the configuration cache (see gradle/gradle#40034).
     *
     * A loader that is already bound to a spec for this role with the same class
     * path keeps that spec, so re-reporting a reused scope does not re-point its
     * loader at the other scope's spec. Otherwise, when a different loader is
     * already bound to this spec for the same role with a different class path,
     * the id is shared by two distinct scopes and a private copy of the spec is
     * forked for the incoming loader.
     */
    private
    fun specFor(classLoader: ClassLoader, spec: ClassLoaderScopeSpec, local: Boolean, classPath: ClassPath): ClassLoaderScopeSpec {
        val alreadyBound = loaders[classLoader]
        if (alreadyBound != null && alreadyBound.second.local == local) {
            val boundClassPath = if (local) alreadyBound.first.localClassPath else alreadyBound.first.exportClassPath
            if (boundClassPath == classPath) {
                return alreadyBound.first
            }
        }
        val recordedClassPath = if (local) spec.localClassPath else spec.exportClassPath
        val hasConflictingLoader = loaders.any { (loader, bound) ->
            loader !== classLoader && bound.first === spec && bound.second.local == local
        }
        if (!hasConflictingLoader || recordedClassPath == classPath) {
            return spec
        }
        return ClassLoaderScopeSpec(
            parent = parentSpecFor(classLoader, spec),
            name = spec.name,
            origin = spec.origin
        )
    }

    /**
     * Returns the spec for the parent scope of [classLoader]'s scope, as currently
     * bound to the nearest enclosing class loader, or the shared parent spec when
     * no enclosing loader is known (e.g. the parent scope has no class path of its
     * own, so sharing its spec is harmless).
     */
    private
    fun parentSpecFor(classLoader: ClassLoader, spec: ClassLoaderScopeSpec): ClassLoaderScopeSpec? {
        var ancestor = classLoader.parent
        while (ancestor != null) {
            val bound = loaders[ancestor]
            if (bound != null && bound.first !== spec) {
                return bound.first
            }
            ancestor = ancestor.parent
        }
        return spec.parent
    }

    private
    fun assertNotDisposed(method: String) {
        check(!disposed) {
            "${javaClass.simpleName}.$method cannot be used after being disposed of."
        }
    }
}
