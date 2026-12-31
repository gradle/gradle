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

package org.gradle.internal.instrumentation.api.groovybytecode

import groovy.transform.CompileStatic
import org.codehaus.groovy.vmplugin.v8.IndyInterface
import spock.lang.Specification

import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType

class AbstractCallInterceptorTest extends Specification {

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

    private static MethodHandle setValueHandle() {
        return callerLookup().findVirtual(Target, "setValue", MethodType.methodType(void, String))
    }

    @SuppressWarnings("unused")
    static void noop(Target target, String value) {
    }

    def "decorates void-returning method handle when delegating to callNext"() {
        given:
        def recorded = []
        def interceptor = new AbstractCallInterceptor(InterceptScope.writesOfPropertiesNamed("value")) {
            @Override
            Object intercept(Invocation invocation, String consumer) throws Throwable {
                recorded << [receiver: invocation.receiver, arg: invocation.getArgument(0), consumer: consumer]
                return invocation.callNext()
            }
        }
        def decorated = interceptor.decorateMethodHandle(setValueHandle(), callerLookup(), 0)
        def target = new Target()

        when:
        decorated.invokeWithArguments(target, "updated")

        then:
        decorated.type().returnType() == void
        target.value == "updated"
        recorded == [[receiver: target, arg: "updated", consumer: AbstractCallInterceptorTest.name]]
    }

    def "decorates void-returning method handle when replacing call without calling callNext"() {
        given:
        def intercepted = []
        def interceptor = new AbstractCallInterceptor(InterceptScope.writesOfPropertiesNamed("value")) {
            @Override
            Object intercept(Invocation invocation, String consumer) {
                intercepted << invocation.getArgument(0)
                return "ignored"
            }
        }
        def decorated = interceptor.decorateMethodHandle(setValueHandle(), callerLookup(), 0)
        def target = new Target(value: "original")

        when:
        decorated.invokeWithArguments(target, "replaced")

        then:
        decorated.type().returnType() == void
        target.value == "original"
        intercepted == ["replaced"]
    }

    def "skips interception for safe navigation void-returning method handle on null receiver"() {
        given:
        def called = false
        def interceptor = new AbstractCallInterceptor(InterceptScope.writesOfPropertiesNamed("value")) {
            @Override
            Object intercept(Invocation invocation, String consumer) throws Throwable {
                called = true
                return invocation.callNext()
            }
        }
        def noopVoid = callerLookup().findStatic(AbstractCallInterceptorTest, "noop", MethodType.methodType(void, Target, String))
        def decorated = interceptor.decorateMethodHandle(noopVoid, callerLookup(), IndyInterface.SAFE_NAVIGATION)

        when:
        decorated.invokeWithArguments(null, "value")

        then:
        !called
    }
}
