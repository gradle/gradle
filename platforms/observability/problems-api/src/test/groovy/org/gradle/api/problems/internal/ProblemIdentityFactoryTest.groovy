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

package org.gradle.api.problems.internal

import org.gradle.api.problems.ProblemGroup
import spock.lang.Specification

import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

class ProblemIdentityFactoryTest extends Specification {

    def "creates a group when no code has used ProblemGroup before"() {
        given:
        def loader = new FreshProblemsApiClassLoader(getClass().classLoader)
        def factory = loader.loadClass(ProblemIdentityFactory.name)
        def groupType = loader.loadClass(ProblemGroup.name)

        when:
        def group = factory.getMethod("group", String, String, groupType).invoke(null, "name", "Display name", null)

        then:
        group.getClass().name == "org.gradle.api.problems.DefaultProblemGroup"
        group.getClass().classLoader.is(loader)
        group.name == "name"
    }

    def "rejects a second creator"() {
        given:
        def loader = new FreshProblemsApiClassLoader(getClass().classLoader)
        def factory = loader.loadClass(ProblemIdentityFactory.name)
        def creatorType = loader.loadClass(ProblemIdentityFactory.Creator.name)
        def secondCreator = Proxy.newProxyInstance(loader, [creatorType] as Class[], { proxy, method, args -> null } as InvocationHandler)
        Class.forName(ProblemGroup.name, true, loader)

        when:
        factory.getMethod("install", creatorType).invoke(null, secondCreator)

        then:
        def e = thrown(InvocationTargetException)
        e.cause instanceof IllegalStateException
        e.cause.message == "A creator of problem ids and groups is already installed"
    }

    /**
     * Defines the Problems API classes anew, so that none of them is initialized yet.
     */
    private static class FreshProblemsApiClassLoader extends ClassLoader {

        FreshProblemsApiClassLoader(ClassLoader parent) {
            super(parent)
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith("org.gradle.api.problems.")) {
                return super.loadClass(name, resolve)
            }
            synchronized (getClassLoadingLock(name)) {
                def loaded = findLoadedClass(name)
                if (loaded == null) {
                    def bytes = parent.getResourceAsStream(name.replace('.', '/') + ".class")?.bytes
                    if (bytes == null) {
                        throw new ClassNotFoundException(name)
                    }
                    loaded = defineClass(name, bytes, 0, bytes.length)
                }
                return loaded
            }
        }
    }
}
