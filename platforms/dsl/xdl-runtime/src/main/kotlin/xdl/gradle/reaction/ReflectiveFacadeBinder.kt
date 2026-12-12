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

package xdl.gradle.reaction

import org.gradle.api.provider.ProviderFactory
import org.gradle.api.xdl.ConfigurationNode
import org.gradle.api.xdl.Facade
import xdl.conventions.JavaNames
import xdl.eval.QName
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/** The cached class of a [QName] that has no facade class, since a `ConcurrentHashMap` holds no null. */
private val NO_FACADE: Class<*> = Void.TYPE

/**
 * The reflective [FacadeBinder] that a Gradle build uses. It finds the facade class of a [QName] by its name, with
 * [classLoader], and projects a node by the facade's `from(ConfigurationNode, ProviderFactory)`.
 *
 * Deliberate: it computes the name of the class from the [QName], and reads no manifest of the facades. The name of a
 * facade class is a function of the schema name ([JavaNames]).
 *
 * It reflects on a type only at its first lookup. It caches the class of each [QName], an absent one included, and the
 * `from` method of each facade class (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.3). The caches last as
 * long as the binder. The measurements behind them are in `platforms/dsl/xdl-benchmark/optimization.md`.
 */
class ReflectiveFacadeBinder(
    /** The `ProviderFactory` of the context of the dispatch, a `Settings` or a `Project`, which `from` takes. */
    private val providers: ProviderFactory,
    private val classLoader: ClassLoader = ReflectiveFacadeBinder::class.java.classLoader,
) : FacadeBinder {

    private val facadeClasses = ConcurrentHashMap<QName, Class<*>>()
    private val fromHandles = ConcurrentHashMap<Class<*>, Method>()

    override fun facadeClassFor(qname: QName): Class<out Facade>? {
        val cls = facadeClasses.getOrPut(qname) { lookup(qname) }
        // `lookup` returns `NO_FACADE`, or a class that `Facade` is assignable from.
        @Suppress("UNCHECKED_CAST")
        return if (cls === NO_FACADE) null else cls as Class<out Facade>
    }

    private fun lookup(qname: QName): Class<*> {
        val cls = try {
            Class.forName(facadeFqn(qname), false, classLoader)
        } catch (_: ClassNotFoundException) {
            return NO_FACADE
        }
        return if (Facade::class.java.isAssignableFrom(cls)) cls else NO_FACADE
    }

    /**
     * The fully qualified name of the facade class of [qname]. No escape changes a package ([JavaNames]).
     */
    private fun facadeFqn(qname: QName): String =
        (qname.parts.dropLast(1) + JavaNames.javaName(qname.last)).joinToString(".")

    override fun project(facadeClass: Class<out Facade>, node: ConfigurationNode): Facade {
        val from = fromHandles.getOrPut(facadeClass) {
            facadeClass.getMethod("from", ConfigurationNode::class.java, ProviderFactory::class.java)
                // `invoke` then skips the access check at each call. Where access is not granted, `invoke` still works,
                // with the check. `trySetAccessible` of JDK 9 does the same; the module compiles for JDK 8.
                .apply {
                    try {
                        setAccessible(true)
                    } catch (_: RuntimeException) {
                        // A `SecurityException`, or the `InaccessibleObjectException` of JDK 9.
                    }
                }
        }
        return from.invoke(null, node, providers) as Facade
    }
}
