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

package org.gradle.internal.instantiation.generator

import org.gradle.api.Action
import org.gradle.cache.internal.TestCrossBuildInMemoryCacheFactory
import org.gradle.internal.instantiation.ClassGenerationException
import org.gradle.internal.instantiation.PropertyRoleAnnotationHandler
import spock.lang.Shared

import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.AbstractClassWithActionMethod
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.ActionMethodForMutableNestedProperty
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.ActionMethodForPrimitiveProperty
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.ActionMethodWithCovariantType
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.ActionMethodWithIncompatibleType
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.ActionMethodWithNonVoidReturnType
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.ActionMethodWithoutProperty
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.BoundGenericActionMethod
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.ConcreteActionMethod
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.ConcreteNestedGetterWithActionMethod
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.ContainerActionMethod
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.DefaultActionMethod
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.InjectedServiceActionMethod
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.InterfaceWithActionMethod
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.InvariantActionMethod
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.ManagedPropertyActionMethod
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.OverriddenGetterWithActionMethod
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.RawActionMethod
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.SupertypeActionMethod
import static org.gradle.internal.instantiation.generator.PropertyActionMethodTypes.UnannotatedGetterWithActionMethod

class AsmBackedClassGeneratorPropertyActionMethodTest extends AbstractClassGeneratorSpec {
    @Shared
    ClassGenerator decorated = AsmBackedClassGenerator.decorateAndInject([], Stub(PropertyRoleAnnotationHandler), [], new TestCrossBuildInMemoryCacheFactory(), 0)
    @Shared
    ClassGenerator undecorated = AsmBackedClassGenerator.injectOnly([], Stub(PropertyRoleAnnotationHandler), [], new TestCrossBuildInMemoryCacheFactory(), 0)

    @Override
    ClassGenerator getGenerator() {
        return undecorated
    }

    def "implements abstract action method for property of #type.simpleName using #generatorName generator"() {
        def bean = create(generator, type)

        when:
        configure(bean, { it.value.set("from action") })

        then:
        bean.options.value.get() == "from action"

        when:
        def received = []
        configure(bean, { received << it })

        then:
        received.size() == 1
        received[0].is(bean.options)

        where:
        [type, generatorName] << [
            [
                InterfaceWithActionMethod,
                AbstractClassWithActionMethod,
                InvariantActionMethod,
                SupertypeActionMethod,
                RawActionMethod,
                BoundGenericActionMethod,
                ConcreteNestedGetterWithActionMethod,
                UnannotatedGetterWithActionMethod,
                OverriddenGetterWithActionMethod,
            ],
            ["decorated", "undecorated"]
        ].combinations()
        generator = generatorName == "decorated" ? decorated : undecorated
    }

    def "does not override existing #type.simpleName using #generatorName generator"() {
        def bean = create(generator, type)

        when:
        configure(bean, { throw new IllegalStateException("should not be called") })

        then:
        bean.options.value.get() == expectedValue

        where:
        type                 | generatorName | expectedValue
        DefaultActionMethod  | "decorated"   | "from default method"
        DefaultActionMethod  | "undecorated" | "from default method"
        ConcreteActionMethod | "decorated"   | "from concrete method"
        ConcreteActionMethod | "undecorated" | "from concrete method"
        generator = generatorName == "decorated" ? decorated : undecorated
    }

    def "decorated type can configure nested property using closure"() {
        def bean = create(decorated, InterfaceWithActionMethod)

        when:
        bean.options {
            value.set("from closure")
        }

        then:
        bean.options.value.get() == "from closure"
        bean.class.getMethod("options", Closure) != null
    }

    def "implements abstract action method for managed property using #generatorName generator"() {
        def bean = create(generator, ManagedPropertyActionMethod)

        when:
        bean.value({ it.set("from action") } as Action)

        then:
        bean.value.get() == "from action"

        where:
        generatorName | generator
        "decorated"   | decorated
        "undecorated" | undecorated
    }

    def "implements abstract action method for container using #generatorName generator"() {
        def bean = create(generator, ContainerActionMethod)

        when:
        bean.things({ it.register("a") } as Action)

        then:
        bean.things.names == ["a"] as SortedSet

        where:
        generatorName | generator
        "decorated"   | decorated
        "undecorated" | undecorated
    }

    def "implements abstract action method for injected service using #generatorName generator"() {
        def bean = create(generator, InjectedServiceActionMethod)

        when:
        def received = []
        bean.objects({ received << it } as Action)

        then:
        received.size() == 1
        received[0].is(bean.objects)

        where:
        generatorName | generator
        "decorated"   | decorated
        "undecorated" | undecorated
    }

    def "cannot generate #type.simpleName using #generatorName generator"() {
        when:
        generator.generate(type)

        then:
        def e = thrown(ClassGenerationException)
        e.message == "Could not generate a decorated class for type PropertyActionMethodTypes.${type.simpleName}."
        e.cause.message == "Cannot have abstract method ${type.simpleName}.${method}. Gradle implements an abstract method that takes an Action only when it returns void and the type declares a read-only property 'options' whose value the Action accepts."

        where:
        [type, method, generatorName] << [
            [ActionMethodWithoutProperty, "options(Action)"],
            [ActionMethodForPrimitiveProperty, "options(Action)"],
            [ActionMethodForMutableNestedProperty, "options(Action)"],
            [ActionMethodWithIncompatibleType, "options(Action)"],
            [ActionMethodWithCovariantType, "options(Action)"],
            [ActionMethodWithNonVoidReturnType, "options(Action): PropertyActionMethodTypes.Options"],
        ].collectMany { [it + "decorated", it + "undecorated"] }
        generator = generatorName == "decorated" ? decorated : undecorated
    }

    private static void configure(Object bean, Closure<?> action) {
        // Call the method that takes an Action, rather than a generated Closure overload
        bean.getClass().getMethod("options", Action).invoke(bean, action as Action)
    }
}
