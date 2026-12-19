/*
 * Copyright 2019 the original author or authors.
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

import com.google.common.base.Function
import org.gradle.api.Action
import org.gradle.api.NonExtensible
import org.gradle.api.internal.IConventionAware
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.FileCollection
import org.gradle.api.logging.LogLevel
import org.gradle.api.model.ObjectFactory
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.provider.Property
import org.gradle.cache.internal.TestCrossBuildInMemoryCacheFactory
import org.gradle.internal.BiAction
import org.gradle.internal.Describables
import org.gradle.internal.instantiation.PropertyRoleAnnotationHandler
import org.gradle.internal.logging.CollectingTestOutputEventListener
import org.gradle.internal.logging.ConfigureLogging
import org.gradle.internal.state.ModelObject
import org.gradle.test.fixtures.ExpectDeprecation
import org.gradle.util.TestUtil
import org.gradle.util.internal.ConfigureUtil
import org.junit.Rule
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import spock.lang.Issue

import java.lang.annotation.Annotation
import java.lang.annotation.ElementType
import java.lang.annotation.Retention
import java.lang.annotation.RetentionPolicy
import java.lang.annotation.Target
import java.lang.reflect.InvocationTargetException
import java.util.function.BiFunction

import static AsmBackedClassGeneratorTest.Bean
import static AsmBackedClassGeneratorTest.InterfaceBean
import static org.gradle.internal.instantiation.generator.AsmBackedClassGeneratorTest.FinalReadOnlyNonManagedPropertyBean
import static org.gradle.internal.instantiation.generator.AsmBackedClassGeneratorTest.InterfacePropertyBean
import static org.gradle.internal.instantiation.generator.AsmBackedClassGeneratorTest.NestedBeanClass
import static org.gradle.internal.instantiation.generator.AsmBackedClassGeneratorTest.UsesToStringInConstructor

class AsmBackedClassGeneratorDecoratedTest extends AbstractClassGeneratorSpec {
    ClassGenerator generator = AsmBackedClassGenerator.decorateAndInject([], Stub(PropertyRoleAnnotationHandler), [], new TestCrossBuildInMemoryCacheFactory(), 0)

    final CollectingTestOutputEventListener outputEventListener = new CollectingTestOutputEventListener()

    @Rule
    final ConfigureLogging logging = new ConfigureLogging(outputEventListener)

    def "mixes in toString() implementation for class"() {
        given:
        def bean = create(Bean, Describables.of("<display name>"))
        def beanWithNoName = create(Bean)

        expect:
        bean.toString() == "<display name>"
        bean.hasUsefulDisplayName()
        bean.modelIdentityDisplayName.displayName == "<display name>"

        beanWithNoName.toString().startsWith("${Bean.name}_Decorated@")
        !beanWithNoName.hasUsefulDisplayName()
        beanWithNoName.modelIdentityDisplayName == null
    }

    def "does not mixes in toString() implementation for class that defines an implementation"() {
        given:
        def bean = create(HasToString, Describables.of("<display name>"))
        def beanWithNoName = create(HasToString)

        expect:
        bean.toString() == "<bean>"
        bean.hasUsefulDisplayName()
        bean.modelIdentityDisplayName.displayName == "<display name>"

        beanWithNoName.toString() == "<bean>"
        beanWithNoName.hasUsefulDisplayName()
        beanWithNoName.modelIdentityDisplayName == null
    }

    def "mixes in toString() implementation for interface"() {
        given:
        def bean = create(InterfaceBean, Describables.of("<display name>"))
        def beanWithNoName = create(InterfaceBean)

        expect:
        bean.toString() == "<display name>"
        bean.hasUsefulDisplayName()
        bean.modelIdentityDisplayName.displayName == "<display name>"

        beanWithNoName.toString().startsWith("${InterfaceBean.name}_Decorated@")
        !beanWithNoName.hasUsefulDisplayName()
        beanWithNoName.modelIdentityDisplayName == null
    }

    def "constructor can use toString() implementation"() {
        given:
        def bean = create(UsesToStringInConstructor, Describables.of("<display name>"))
        def beanWithNoName = create(UsesToStringInConstructor)

        expect:
        bean.name == "<display name>"

        beanWithNoName.name.startsWith("${UsesToStringInConstructor.name}_Decorated@")
    }

    def "assigns display name to read only property of type Property<T>"() {
        given:
        def finalReadOnlyBean = create(HasReadOnlyFinalProperty, Describables.of("<display name>"))
        def readOnlyBean = create(HasReadOnlyProperty, Describables.of("<display name>"))
        def readOnlyBeanWithMapping = create(HasReadOnlyProperty, Describables.of("<display name>"))
        readOnlyBeanWithMapping.conventionMapping.map("other") { "ignore" }
        def finalBeanWithOverloads = create(HasReadOnlyFinalBooleanPropertyWithOverloads, Describables.of("<display name>"))
        def beanWithOverloads = create(HasReadOnlyBooleanPropertyWithOverloads, Describables.of("<display name>"))
        def mutableBean = create(HasMutableProperty, Describables.of("<display name>"))

        expect:
        finalReadOnlyBean.someValue.toString() == "<display name> property 'someValue'"
        readOnlyBean.someValue.toString() == "<display name> property 'someValue'"
        readOnlyBeanWithMapping.someValue.toString() == "<display name> property 'someValue'"
        finalBeanWithOverloads.getSomeValue().toString() == "<display name> property 'someValue'"
        beanWithOverloads.getSomeValue().toString() == "<display name> property 'someValue'"

        // Does not assign display name to mutable property
        mutableBean.someValue.toString() == "property(java.lang.String, undefined)"
    }

    def "assigns display name to read only non-final nested property that is not managed"() {
        def bean = create(NestedBeanClass)
        def beanWithDisplayName = create(NestedBeanClass, Describables.of("<display-name>"))

        expect:
        bean.filesBean.toString() == "property 'filesBean'"
        bean.finalProp.toString().startsWith("${InterfacePropertyBean.name}_Decorated@")
        bean.mutableProperty.toString().startsWith("${InterfacePropertyBean.name}_Decorated@")

        beanWithDisplayName.filesBean.toString() == "<display-name> property 'filesBean'"
        beanWithDisplayName.finalProp.toString().startsWith("${InterfacePropertyBean.name}_Decorated@")
        beanWithDisplayName.mutableProperty.toString().startsWith("${InterfacePropertyBean.name}_Decorated@")
    }

    def "assigns display name to read only final non-managed property of type Property"() {
        def bean = create(FinalReadOnlyNonManagedPropertyBean)
        def beanWithDisplayName = create(FinalReadOnlyNonManagedPropertyBean, Describables.of("<display-name>"))

        expect:
        bean.prop.toString() == "property 'prop'"
        beanWithDisplayName.prop.toString() == "<display-name> property 'prop'"
    }

    @Issue("https://github.com/gradle/gradle/issues/37421")
    def "re-attaches owner to non-managed read only #description when model properties are re-attached"() {
        given:
        def bean = create(type, Describables.of("<display name>"))

        // Read the backing field directly, without going through the attaching getter. This mirrors how
        // deserialization restores the property - straight into the field
        def field = type.getDeclaredField(fieldName)
        field.accessible = true

        expect: "the property restored into the field has no owner yet"
        field.get(bean).toString() == ownerlessDisplayName

        when: "the model properties are re-attached, as happens after deserialization"
        (bean as ModelObject).attachModelProperties()

        then: "the owner (and thus the display name) is restored, observed via the field rather than the getter"
        field.get(bean).toString() == "<display name> property 'someValue'"

        where:
        description                  | type                       | fieldName | ownerlessDisplayName
        "Property"                   | HasReadOnlyProperty        | "prop"    | "property(java.lang.String, undefined)"
        "ConfigurableFileCollection" | HasReadOnlyFileCollection  | "files"   | "file collection"
    }

    @Issue("https://github.com/gradle/gradle/issues/37421")
    def "attempting to reattach the owner to a non-managed properties ignores getter exception"() {
        given:
        def bean = create(HasFailingAndWorkingPropertyGetters, Describables.of("<display name>"))
        def field = HasFailingAndWorkingPropertyGetters.getDeclaredField("working")
        field.accessible = true

        when: "model properties are re-attached, as happens after deserialization"
        (bean as ModelObject).attachModelProperties()

        then: "the failure is ignored and the remaining properties are still attached"
        noExceptionThrown()
        field.get(bean).toString() == "<display name> property 'working'"

        and: "the ignored failure is logged at debug level, naming the property so that a missing owner can still be diagnosed"
        def events = outputEventListener.events.findAll { it.message.startsWith("Could not attach owner to <display name> property 'failing'") }
        events.size() == 1
        events[0].logLevel == LogLevel.DEBUG
        events[0].throwable.message == "The value of this property has been discarded during serialization."
    }

    @Issue("https://github.com/gradle/gradle/issues/37421")
    def "attempting to reattach the owner propagates a role handler exception"() {
        given: "a role handler that fails"
        def attempts = []
        def roleHandler = new PropertyRoleAnnotationHandler() {
            Set<Class<? extends Annotation>> getAnnotationTypes() { [Producer] as Set }
            void applyRoleTo(ModelObject owner, Object target) {
                attempts << target
                throw new IllegalStateException("cannot apply the role")
            }
        }
        def generator = AsmBackedClassGenerator.decorateAndInject([], roleHandler, [], new TestCrossBuildInMemoryCacheFactory(), 0)
        def bean = create(generator, HasRoleAnnotatedManagedProperty)

        // Write the value straight into the backing field, as deserialization does, so that the getter returns
        // it instead of creating it - and therefore does not apply the role itself.
        def field = bean.getClass().getDeclaredField("__someValue__")
        field.accessible = true
        field.set(bean, TestUtil.objectFactory().property(String))

        when: "model properties are re-attached, as happens after deserialization"
        (bean as ModelObject).attachModelProperties()

        then: "the failure surfaces - only the getter invocation is meant to be tolerated"
        thrown(IllegalStateException)
        attempts.size() == 1
    }

    def "can attach nested extensions to object"() {
        given:
        def bean = create(Bean)
        def e1 = bean.extensions.create('one', Bean)
        def e2 = e1.extensions.create('two', Bean)

        expect:
        bean.one.is(e1)
        bean.one.two.is(e2)
    }

    @Issue("GRADLE-2417")
    def "can use dynamic object as closure delegate"() {
        given:
        def thing = create(DynamicThing)

        when:
        conf(thing) {
            m1(1, 2, 3)
            p1 = 1
            p1 = p1 + 1
        }

        then:
        thing.methods.size() == 1
        thing.props.p1 == 2
    }

    def "unassociated missing exceptions are thrown"() {
        given:
        def thing1 = create(DynamicThing)

        when:
        thing1.onMethodMissing = { name, args -> [].foo() }
        conf(thing1) { m1() }

        then:
        def e = thrown(MissingMethodException)
        e.method == "foo"

        when:
        thing1.onPropertyMissingGet = { new Object().bar }
        conf(thing1) { abc }

        then:
        e = thrown(MissingPropertyException)
        e.property == "bar"

        when:
        thing1.onPropertyMissingSet = { name, value -> new Object().baz = true }
        conf(thing1) { abc = true }

        then:
        e = thrown(MissingPropertyException)
        e.property == "baz"
    }

    def "any method with action as the last param is closurised"() {
        given:
        def tester = create(ActionsTester)

        when:
        tester.oneAction { assert it == "subject" }

        then:
        tester.lastMethod == "oneAction"
        tester.lastArgs.size() == 1
        tester.lastArgs.first() instanceof Action

        when:
        tester.twoArgs("1") { assert it == "subject" }

        then:
        tester.lastMethod == "twoArgs"
        tester.lastArgs.size() == 2
        tester.lastArgs.first() == "1"
        tester.lastArgs.last() instanceof Action

        when:
        tester.threeArgs("1", "2") { assert it == "subject" }

        then:
        tester.lastMethod == "threeArgs"
        tester.lastArgs.size() == 3
        tester.lastArgs.first() == "1"
        tester.lastArgs[1] == "2"
        tester.lastArgs.last() instanceof Action

        when:
        tester.overloaded("1") { assert it == "subject" }

        then:
        tester.lastMethod == "overloaded"
        tester.lastArgs.size() == 2
        tester.lastArgs.first() == "1"
        tester.lastArgs.last() instanceof Action

        when:
        tester.overloaded(1) { assert it == "subject" }

        then:
        tester.lastMethod == "overloaded"
        tester.lastArgs.size() == 2
        tester.lastArgs.first() == 1
        tester.lastArgs.last() instanceof Action

        when:
        def closure = { assert it == "subject" }
        tester.hasClosure("1", closure)

        then:
        tester.lastMethod == "hasClosure"
        tester.lastArgs.size() == 2
        tester.lastArgs.first() == "1"
        tester.lastArgs.last().is(closure)

        expect: // can return values
        tester.oneActionReturnsString({}) == "string"
        tester.lastArgs.last() instanceof Action
        tester.twoArgsReturnsString("foo", {}) == "string"
        tester.lastArgs.last() instanceof Action
        tester.oneActionReturnsInt({}) == 1
        tester.lastArgs.last() instanceof Action
        tester.twoArgsReturnsInt("foo", {}) == 1
        tester.lastArgs.last() instanceof Action
        tester.oneActionReturnsArray({}) == [] as Object[]
        tester.lastArgs.last() instanceof Action
        tester.twoArgsReturnsArray("foo", {}) == [] as Object[]
        tester.lastArgs.last() instanceof Action
    }

    def "property set method can take an action"() {
        given:
        def bean = create(ActionMethodWithSameNameAsProperty)
        bean.prop = "value"

        when:
        bean.prop { assert it == "value" }

        then:
        bean.prop == "called"
    }

    def "can coerce enum values"() {
        given:
        def i = create(EnumCoerceTestSubject)

        when:
        i.enumProperty = "abc"

        then:
        i.enumProperty == TestEnum.ABC

        when:
        i.someEnumMethod("DEF")

        then:
        i.enumProperty == TestEnum.DEF

        when:
        i.enumProperty = "abc"

        then:
        i.enumProperty == TestEnum.ABC

        when:
        i.enumProperty = "foo"

        then:
        thrown IllegalArgumentException

        when:
        i.enumMethodWithStringOverload("foo")

        then:
        i.stringValue == "foo"

        when:
        i.enumMethodWithStringOverload(TestEnum.DEF)

        then:
        i.enumProperty == TestEnum.DEF
    }

    def "can call methods during construction"() {
        /*
            We route all methods through invokeMethod, which requires fields
            added in the subclass. We have special handling for the case where
            methods are called before this field has been initialised; this tests that.
         */
        when:
        def i = create(CallsMethodDuringConstruction)

        then:
        i.setDuringConstructor == i.class
        i.setAtFieldInit == i.class
    }

    def "can use inherited properties during construction"() {
        when:
        def i = create(UsesInheritedPropertiesDuringConstruction)

        then:
        i.someValue == 'value'
    }

    def "can call private methods internally"() {
        /*
            We have to specially handle private methods in our dynamic protocol.
         */
        given:
        def i = create(CallsPrivateMethods)

        when:
        i.flagCalled("a")

        then:
        i.calledWith == String

        when:
        i.flagCalled(1.2)

        then:
        i.calledWith == Number

        when:
        i.flagCalled([])

        then:
        i.calledWith == Object

        when:
        i.flagCalled(1)

        then:
        i.calledWith == Integer
    }

    def "can use non extensible objects"() {
        def i = create(NonExtensibleObject)

        when:
        i.testEnum = "ABC"

        then:
        i.testEnum == TestEnum.ABC

        !(TestEnum instanceof ExtensionAware)
        !(TestEnum instanceof IConventionAware)

        when:
        i.ext.foo = "bar"

        then:
        def e = thrown(MissingPropertyException)
        e.property == "ext"
    }

    def conf(o, c) {
        ConfigureUtil.configure(c, o)
    }

    @Issue("https://issues.gradle.org/browse/GRADLE-2863")
    def "checked exceptions from private methods are thrown"() {
        when:
        create(CallsPrivateMethods).callsPrivateThatThrowsCheckedException("1")

        then:
        thrown IOException
    }

    @Issue("https://issues.gradle.org/browse/GRADLE-2863")
    def "private methods are called with Groovy semantics"() {
        when:
        def foo = "bar"
        def obj = create(CallsPrivateMethods)

        then:
        obj.callsPrivateStringMethodWithGString("$foo") == "BAR"
    }

    def "class can implement interface methods using Groovy property"() {
        when:
        def i = create(ImplementsInterface)
        i.prop = "prop"

        then:
        i.prop == "prop"
    }

    def "property missing implementation is invoked exactly once, with actual value"() {
        given:
        def thing = create(DynamicThing)
        def values = []
        thing.onPropertyMissingSet = { n, v -> values << v }

        when:
        thing.foo = "bar"

        then:
        values == ["bar"]
    }

    def "action methods with wide parameters are generated properly"() {
        given:
        def tester = create(ActionsTester)

        when:
        tester.actionWithLongParameter(1L) { assert it == "subject" }

        then:
        tester.lastMethod == "actionWithLongParameter"
        tester.lastArgs.size() == 2
        tester.lastArgs.first() == 1L
        tester.lastArgs.last() instanceof Action

        when:
        tester.actionWithDoubleParameter(3.14d) { assert it == "subject" }

        then:
        tester.lastMethod == "actionWithDoubleParameter"
        tester.lastArgs.size() == 2
        tester.lastArgs.first() == 3.14d
        tester.lastArgs.last() instanceof Action
    }

    def "class with wide constructor are generated properly"() {
        given:
        def reference = new Object()

        when:
        def longTester = create(HasLongConstructor, 1L, reference)

        then:
        longTester.value == 1L
        longTester.reference.is(reference)

        when:
        def doubleTester = create(HasDoubleConstructor, 3.14d, reference)

        then:
        doubleTester.value == 3.14d
        doubleTester.reference.is(reference)
    }

    def "generated Object setter passes null to the validating typed setter of #type.simpleName"() {
        given:
        def bean = create(type)

        when:
        invokeObjectSetter(bean, null)

        then:
        def e = thrown(IllegalArgumentException)
        e.message == "prop must not be null"

        when:
        bean.prop = null

        then:
        e = thrown(IllegalArgumentException)
        e.message == "prop must not be null"

        where:
        type << [LazyPropertyWithValidatingSetterBean, LazyPropertyWithFinalValidatingSetterBean, LazyPropertyWithValidatingFluentSetterBean, LazyPropertyWithValidatingFluentSetterOverrideBean]
    }

    def "generated Object setter passes null to the typed setter that maps null"() {
        given:
        def bean = create(LazyPropertyWithNullMappingSetterBean)

        when:
        invokeObjectSetter(bean, null)

        then:
        bean.prop.get() == "<none>"
    }

    def "generated Object setter passes a non-null value to the property"() {
        given:
        def bean = create(LazyPropertyWithValidatingSetterBean)

        when:
        invokeObjectSetter(bean, TestUtil.providerFactory().provider { "value" })

        then:
        bean.prop.get() == "value"
    }

    def "generated Object setter ignores the property itself when the type declares a setter"() {
        given:
        def bean = create(LazyPropertyWithNullMappingSetterBean)
        bean.prop.set("value")

        when:
        invokeObjectSetter(bean, bean.prop)

        then:
        bean.prop.get() == "value"

        when:
        bean.prop = bean.prop

        then:
        bean.prop.get() == "value"
    }

    def "generated Object setter clears the property on null when #description"() {
        given:
        def bean = create(type)
        bean.prop.set(value)

        when:
        invokeObjectSetter(bean, null)

        then:
        !bean.prop.present

        where:
        description              | type                                | value
        "the setter is primitive" | LazyPropertyWithPrimitiveSetterBean | 1
        "there is no setter"      | LazyPropertyWithoutSetterBean       | "value"
    }

    def "generated Object setter converts #value to the enum of the typed setter without deprecation"() {
        given:
        def bean = create(LazyEnumPropertyWithSetterBean)

        when:
        invokeObjectSetter(bean, value)

        then:
        bean.typedSetterValues == [TestEnum.DEF]
        bean.prop.get() == TestEnum.DEF

        when:
        bean.prop = value

        then:
        bean.typedSetterValues == [TestEnum.DEF, TestEnum.DEF]

        where:
        value << ["DEF", "def", "${'d'}ef", new StringBuilder("dEf")]
    }

    def "generated Object setter reports an unknown enum name"() {
        given:
        def bean = create(LazyEnumPropertyWithSetterBean)

        when:
        invokeObjectSetter(bean, "xyz")

        then:
        def e = thrown(IllegalArgumentException)
        e.message.startsWith("Cannot convert string value 'xyz' to an enum value of type '${TestEnum.name}'")
        bean.typedSetterValues.empty
    }

    def "generated Object setter passes a non-CharSequence value to the enum property"() {
        given:
        def bean = create(LazyEnumPropertyWithSetterBean)

        when:
        invokeObjectSetter(bean, TestUtil.providerFactory().provider { TestEnum.ABC })

        then:
        bean.typedSetterValues.empty
        bean.prop.get() == TestEnum.ABC
    }

    @ExpectDeprecation("Assigning String value 'abc' to property of enum type")
    def "generated Object setter of an enum property without a typed setter still converts with deprecation"() {
        given:
        def bean = create(LazyEnumPropertyWithoutSetterBean)

        when:
        invokeObjectSetter(bean, "abc")

        then:
        bean.prop.get() == TestEnum.ABC
    }

    def "implements the managed getter overloaded by a class compiled against the eager FileCollection getter"() {
        given:
        def type = defineSubclassWithEagerGetter(ManagedFilesWithForwardingSetterBean, "getFiles", FileCollection, null)

        when:
        def bean = create(type)
        def managed = ManagedFilesWithForwardingSetterBean.getMethod("getFiles").invoke(bean)

        then:
        managed instanceof ConfigurableFileCollection
        type.getDeclaredMethod("getFiles").invoke(bean).is(managed)
    }

    def "implements the managed getter overloaded by a class compiled against the eager String getter"() {
        given:
        def type = defineSubclassWithEagerGetter(ManagedPropWithForwardingSetterBean, "getProp", String, "eager")

        when:
        def bean = create(type)
        invokeObjectSetter(bean, "value")

        then:
        ManagedPropWithForwardingSetterBean.getMethod("getProp").invoke(bean).get() == "value"
        type.getDeclaredMethod("getProp").invoke(bean) == "eager"
    }

    /**
     * Defines a subclass of {@code baseType} with a concrete {@code <getterName>()} returning {@code eagerReturnType}, as javac would have compiled it
     * against the eager base type. The getter returns {@code constant}, or the managed getter's value when {@code constant} is null.
     */
    private static Class<?> defineSubclassWithEagerGetter(Class<?> baseType, String getterName, Class<?> eagerReturnType, String constant) {
        String baseName = Type.getInternalName(baseType)
        String name = baseName + "\$EagerSubclass"
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS)
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, null, baseName, null)

        MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null)
        constructor.visitCode()
        constructor.visitVarInsn(Opcodes.ALOAD, 0)
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, baseName, "<init>", "()V", false)
        constructor.visitInsn(Opcodes.RETURN)
        constructor.visitMaxs(0, 0)
        constructor.visitEnd()

        MethodVisitor getter = writer.visitMethod(Opcodes.ACC_PUBLIC, getterName, Type.getMethodDescriptor(Type.getType(eagerReturnType)), null, null)
        getter.visitCode()
        if (constant != null) {
            getter.visitLdcInsn(constant)
        } else {
            getter.visitVarInsn(Opcodes.ALOAD, 0)
            getter.visitMethodInsn(Opcodes.INVOKEVIRTUAL, baseName, getterName, Type.getMethodDescriptor(baseType.getMethod(getterName)), false)
        }
        getter.visitInsn(Opcodes.ARETURN)
        getter.visitMaxs(0, 0)
        getter.visitEnd()
        writer.visitEnd()

        return new ByteArrayClassLoader(baseType.classLoader).define(name.replace('/', '.'), writer.toByteArray())
    }

    private static class ByteArrayClassLoader extends ClassLoader {
        ByteArrayClassLoader(ClassLoader parent) {
            super(parent)
        }

        Class<?> define(String name, byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length)
        }
    }

    private static void invokeObjectSetter(Object bean, Object value) {
        try {
            bean.getClass().getMethod("setProp", Object).invoke(bean, [value] as Object[])
        } catch (InvocationTargetException e) {
            throw e.cause
        }
    }
}

enum TestEnum {
    ABC, DEF
}

class EnumCoerceTestSubject {
    TestEnum enumProperty

    String stringValue

    void someEnumMethod(TestEnum testEnum) {
        this.enumProperty = testEnum
    }

    void enumMethodWithStringOverload(TestEnum testEnum) {
        enumProperty = testEnum
    }

    void enumMethodWithStringOverload(String stringValue) {
        this.stringValue = stringValue
    }
}

@NonExtensible
class NonExtensibleObject {
    TestEnum testEnum
}

class DynamicThing {
    def methods = [:]
    def props = [:]

    BiFunction<String, Object[], Object> onMethodMissing = { name, args -> methods[name] = args.toList(); null }
    Function<String, Object> onPropertyMissingGet = { name -> props[name] }
    BiAction<String, Object> onPropertyMissingSet = { name, value -> props[name] = value }

    def methodMissing(String name, args) {
        onMethodMissing.apply(name, args as Object[])
    }

    def propertyMissing(String name) {
        onPropertyMissingGet.apply(name)
    }

    def propertyMissing(String name, value) {
        onPropertyMissingSet.execute(name, value)
    }
}

class ActionsTester {

    Object subject = "subject"
    String lastMethod
    List lastArgs

    void oneAction(Action action) {
        lastMethod = "oneAction"
        lastArgs = [action]
        action.execute(subject)
    }

    void twoArgs(String first, Action action) {
        lastMethod = "twoArgs"
        lastArgs = [first, action]
        action.execute(subject)
    }

    void threeArgs(String first, String second, Action action) {
        lastMethod = "threeArgs"
        lastArgs = [first, second, action]
        action.execute(subject)
    }

    void overloaded(Integer i, Action action) {
        lastMethod = "overloaded"
        lastArgs = [i, action]
        action.execute(subject)
    }

    void overloaded(String s, Action action) {
        lastMethod = "overloaded"
        lastArgs = [s, action]
        action.execute(subject)
    }

    void hasClosure(String s, Action action) {
        lastMethod = "hasClosure"
        lastArgs = [s, action]
    }

    void hasClosure(String s, Closure closure) {
        lastMethod = "hasClosure"
        lastArgs = [s, closure]
    }

    String oneActionReturnsString(Action action) {
        lastMethod = "oneAction"
        lastArgs = [action]
        action.execute(subject)
        "string"
    }

    String twoArgsReturnsString(String first, Action action) {
        lastMethod = "twoArgs"
        lastArgs = [first, action]
        action.execute(subject)
        "string"
    }

    int oneActionReturnsInt(Action action) {
        lastMethod = "oneAction"
        lastArgs = [action]
        action.execute(subject)
        1
    }

    int twoArgsReturnsInt(String first, Action action) {
        lastMethod = "twoArgs"
        lastArgs = [first, action]
        action.execute(subject)
        1
    }

    Object[] oneActionReturnsArray(Action action) {
        lastMethod = "oneAction"
        lastArgs = [action]
        action.execute(subject)
        [] as Object[]
    }

    Object[] twoArgsReturnsArray(String first, Action action) {
        lastMethod = "twoArgs"
        lastArgs = [first, action]
        action.execute(subject)
        [] as Object[]
    }

    void actionWithLongParameter(long arg, Action action) {
        lastMethod = "actionWithLongParameter"
        lastArgs = [arg, action]
        action.execute(subject)
    }

    void actionWithDoubleParameter(double arg, Action action) {
        lastMethod = "actionWithDoubleParameter"
        lastArgs = [arg, action]
        action.execute(subject)
    }
}

class ActionMethodWithSameNameAsProperty {
    String prop

    void prop(Action<String> action) {
        action.execute(prop)
        prop = "called"
    }
}

class CallsMethodDuringConstruction {

    Class setAtFieldInit = getClass()
    Map<String, String> someMap = [:]
    Class setDuringConstructor

    CallsMethodDuringConstruction() {
        setDuringConstructor = setAtFieldInit
        someMap['a'] = 'b'
        assert setDuringConstructor
    }
}

class UsesInheritedPropertiesDuringConstruction extends TestJavaObject {
    UsesInheritedPropertiesDuringConstruction() {
        assert metaClass != null
        assert getMetaClass() != null
        assert metaClass.getProperty(this, "someValue") == "value"
        assert asDynamicObject.getProperty("someValue") == "value"
        assert getProperty("someValue") == "value"
        assert someValue == "value"
    }
}

class CallsPrivateMethods {

    Class calledWith

    void flagCalled(arg) {
        doFlagCalled(arg)
    }

    private doFlagCalled(String s) {
        calledWith = String
    }

    private doFlagCalled(Number s) {
        calledWith = Number
    }

    private doFlagCalled(Integer s) {
        calledWith = Integer
    }

    private doFlagCalled(Object s) {
        calledWith = Object
    }

    // It's important here that we take an untyped arg, and call a method that types a typed arg
    // See https://issues.gradle.org/browse/GRADLE-2863
    def callsPrivateThatThrowsCheckedException(s) {
        try {
            throwsCheckedException(s)
        } catch (Exception e) {
            assert e instanceof IOException
            throw e
        }
    }

    private throwsCheckedException(String a) {
        throw new IOException("!")
    }

    def callsPrivateStringMethodWithGString(GString gString) {
        upperCaser(gString)
    }

    private upperCaser(String str) {
        str.toUpperCase()
    }
}

interface WithProperties {
    String getProp()
}

class ImplementsInterface implements WithProperties {
    String prop
}

class HasReadOnlyFinalProperty {
    final Property<String> someValue

    HasReadOnlyFinalProperty(ObjectFactory objectFactory) {
        someValue = objectFactory.property(String)
    }
}

class HasReadOnlyProperty {
    String other
    private final Property<String> prop

    Property<String> getSomeValue() {
        return prop
    }

    HasReadOnlyProperty(ObjectFactory objectFactory) {
        prop = objectFactory.property(String)
    }
}

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
@interface Producer {}

interface HasRoleAnnotatedManagedProperty {
    @Producer
    Property<String> getSomeValue()
}

class HasFailingAndWorkingPropertyGetters {
    private final Property<String> working

    // Mirrors GenerateModuleMetadata.getPublication(), whose value is discarded during serialization.
    Property<String> getFailing() {
        throw new IllegalStateException("The value of this property has been discarded during serialization.")
    }

    Property<String> getWorking() {
        return working
    }

    HasFailingAndWorkingPropertyGetters(ObjectFactory objectFactory) {
        working = objectFactory.property(String)
    }
}

class HasReadOnlyFileCollection {
    private final ConfigurableFileCollection files

    ConfigurableFileCollection getSomeValue() {
        return files
    }

    HasReadOnlyFileCollection(ObjectFactory objectFactory) {
        files = objectFactory.fileCollection()
    }
}

class HasReadOnlyFinalBooleanPropertyWithOverloads {
    final Property<Boolean> someValue

    boolean isSomeValue() {
        return someValue.getOrElse(false)
    }

    HasReadOnlyFinalBooleanPropertyWithOverloads(ObjectFactory objectFactory) {
        someValue = objectFactory.property(Boolean)
    }
}

class HasReadOnlyBooleanPropertyWithOverloads {
    private final Property<Boolean> prop

    boolean isSomeValue() {
        return prop.getOrElse(false)
    }

    Property<Boolean> getSomeValue() {
        return prop
    }

    HasReadOnlyBooleanPropertyWithOverloads(ObjectFactory objectFactory) {
        prop = objectFactory.property(Boolean)
    }
}

class HasMutableProperty {
    Property<String> someValue

    HasMutableProperty(ObjectFactory objectFactory) {
        someValue = objectFactory.property(String)
    }
}

class HasToString {
    @Override
    String toString() {
        return "<bean>"
    }
}

class HasLongConstructor {
    long value
    Object reference

    HasLongConstructor(long value, Object reference) {
        this.value = value
        this.reference = reference
    }
}

class HasDoubleConstructor {
    double value
    Object reference

    HasDoubleConstructor(double value, Object reference) {
        this.value = value
        this.reference = reference
    }
}

abstract class LazyPropertyWithValidatingSetterBean {
    abstract Property<String> getProp()

    void setProp(String value) {
        if (value == null) {
            throw new IllegalArgumentException("prop must not be null")
        }
        prop.set(value)
    }
}

abstract class LazyPropertyWithFinalValidatingSetterBean {
    abstract Property<String> getProp()

    final void setProp(String value) {
        if (value == null) {
            throw new IllegalArgumentException("prop must not be null")
        }
        prop.set(value)
    }
}

abstract class LazyPropertyWithValidatingFluentSetterBean {
    abstract Property<String> getProp()

    LazyPropertyWithValidatingFluentSetterBean setProp(String value) {
        if (value == null) {
            throw new IllegalArgumentException("prop must not be null")
        }
        prop.set(value)
        return this
    }
}

abstract class LazyPropertyWithValidatingFluentSetterOverrideBean extends LazyPropertyWithValidatingFluentSetterBean {
    @Override
    LazyPropertyWithValidatingFluentSetterOverrideBean setProp(String value) {
        super.setProp(value)
        return this
    }
}

abstract class LazyPropertyWithNullMappingSetterBean {
    abstract Property<String> getProp()

    void setProp(String value) {
        prop.set(value == null ? "<none>" : value)
    }
}

abstract class LazyPropertyWithPrimitiveSetterBean {
    abstract Property<Integer> getProp()

    void setProp(int value) {
        prop.set(value)
    }
}

abstract class LazyPropertyWithoutSetterBean {
    abstract Property<String> getProp()
}

abstract class LazyEnumPropertyWithSetterBean {
    public final List<TestEnum> typedSetterValues = []

    abstract Property<TestEnum> getProp()

    void setProp(TestEnum value) {
        typedSetterValues.add(value)
        prop.set(value)
    }
}

abstract class LazyEnumPropertyWithoutSetterBean {
    abstract Property<TestEnum> getProp()
}

abstract class ManagedFilesWithForwardingSetterBean {
    abstract ConfigurableFileCollection getFiles()

    void setFiles(FileCollection files) {
        getFiles().setFrom(files)
    }
}

abstract class ManagedPropWithForwardingSetterBean {
    abstract Property<String> getProp()

    void setProp(String value) {
        getProp().set(value)
    }
}
