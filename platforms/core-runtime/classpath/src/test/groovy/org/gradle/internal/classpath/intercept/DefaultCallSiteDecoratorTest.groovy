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

package org.gradle.internal.classpath.intercept

import groovy.transform.CompileStatic
import org.codehaus.groovy.vmplugin.v8.CacheableCallSite
import org.codehaus.groovy.vmplugin.v8.IndyInterface
import org.gradle.internal.instrumentation.api.groovybytecode.AbstractCallInterceptor
import org.gradle.internal.instrumentation.api.groovybytecode.InterceptScope
import org.gradle.internal.instrumentation.api.groovybytecode.Invocation
import spock.lang.Specification

import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType

class DefaultCallSiteDecoratorTest extends Specification {

    static class Target {
        String value

        void setValue(String value) {
            this.value = value
        }
    }

    @CompileStatic
    private static MethodHandles.Lookup callerLookup() {
        return MethodHandles.lookup()
    }

    /**
     * Exercises DefaultCallSiteDecorator's "setProperty" indy branch even on Groovy 4 CI, where
     * groovyc emits ScriptBytecodeAdapter.setProperty and IndyInterface.bootstrap("setProperty")
     * does not yet implement a setter target. Real compiler-generated Groovy 6 indy setProperty
     * linking and relinking are covered by BasicCallInterceptionTest under -DbundleGroovyMajor=6.
     */
    private static CacheableCallSite createSetPropertyCallSite(String propertyName) {
        MethodType siteType = MethodType.methodType(void, Object, Object)
        CacheableCallSite callSite = (CacheableCallSite) IndyInterface.bootstrap(
            callerLookup(),
            "setProperty",
            siteType,
            propertyName,
            0
        )
        MethodHandle setter = callerLookup()
            .findVirtual(Target, "setValue", MethodType.methodType(void, String))
            .asType(siteType)
        callSite.setTarget(setter)
        callSite.setDefaultTarget(setter)
        callSite.setFallbackTarget(setter)
        return callSite
    }

    def "decorates indy setProperty call site and intercepts property write"() {
        given:
        def intercepted = []
        def interceptor = new AbstractCallInterceptor(InterceptScope.writesOfPropertiesNamed("value")) {
            @Override
            Object intercept(Invocation invocation, String consumer) {
                intercepted << [receiver: invocation.receiver, count: invocation.argsCount, value: invocation.getArgument(0), consumer: consumer]
                return null
            }
        }
        def decorator = new DefaultCallSiteDecorator([interceptor])
        def callSite = decorator.maybeDecorateIndyCallSite(createSetPropertyCallSite("value"), callerLookup(), "setProperty", "value", 0)
        def target = new Target(value: "original")

        when:
        callSite.dynamicInvoker().invokeWithArguments(target, "intercepted")

        then:
        target.value == "original"
        intercepted == [[receiver: target, count: 1, value: "intercepted", consumer: DefaultCallSiteDecoratorTest.name]]
    }

    def "decorates indy setProperty call site and delegates to original setter via callNext"() {
        given:
        def intercepted = []
        def interceptor = new AbstractCallInterceptor(InterceptScope.writesOfPropertiesNamed("value")) {
            @Override
            Object intercept(Invocation invocation, String consumer) throws Throwable {
                intercepted << invocation.getArgument(0)
                return invocation.callNext()
            }
        }
        def decorator = new DefaultCallSiteDecorator([interceptor])
        def callSite = decorator.maybeDecorateIndyCallSite(createSetPropertyCallSite("value"), callerLookup(), "setProperty", "value", 0)
        def target = new Target(value: "original")

        when:
        callSite.dynamicInvoker().invokeWithArguments(target, "updated")

        then:
        target.value == "updated"
        intercepted == ["updated"]
    }

    def "leaves indy setProperty call site functional when no write interceptor matches"() {
        given:
        def decorator = new DefaultCallSiteDecorator([])
        def callSite = decorator.maybeDecorateIndyCallSite(createSetPropertyCallSite("value"), callerLookup(), "setProperty", "value", 0)
        def target = new Target(value: "original")

        when:
        callSite.dynamicInvoker().invokeWithArguments(target, "updated")

        then:
        target.value == "updated"
    }
}
