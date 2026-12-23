package org.gradle.kotlin.dsl

import org.gradle.api.Action
import org.gradle.api.NamedDomainObjectCollection
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.NamedDomainObjectProvider
import org.gradle.api.PolymorphicDomainObjectContainer
import org.gradle.test.fixtures.ExpectDeprecationExtension
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.CoreMatchers.nullValue
import org.hamcrest.CoreMatchers.sameInstance
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test
import org.mockito.kotlin.KStubbing
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import kotlin.reflect.KClass


class NamedDomainObjectCollectionExtensionsTest {

    data class DomainObject(var foo: String? = null, var bar: String? = null)

    @Test
    fun `reified withType extension returns named collection`() {

        val element = DomainObject()
        val elementProvider = mockDomainObjectProviderFor(element)
        val typedCollection = mock<NamedDomainObjectCollection<DomainObject>> {
            on { named("domainObject") } doReturn elementProvider
        }
        val container = mock<NamedDomainObjectCollection<Any>> {
            on { withType(DomainObject::class.java) } doReturn typedCollection
        }
        assertThat(
            container.withType<DomainObject>().named("domainObject").get(),
            sameInstance(element)
        )
    }

    @Test
    fun `val domainObject by registering`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by registering' property delegate syntax has been deprecated."
        ) {
            val domainObjectProvider = mockDomainObjectProviderFor(DomainObject())
            val container = mock<NamedDomainObjectContainer<DomainObject>> {
                on { register("domainObject") } doReturn domainObjectProvider
            }

            container {

                @Suppress("DEPRECATION")
                val domainObject by registering

                inOrder(container, domainObjectProvider) {
                    verify(container).register("domainObject")
                    verifyNoMoreInteractions()
                }

                assertInferredTypeOf(
                    domainObject,
                    typeOf<NamedDomainObjectProvider<DomainObject>>()
                )
            }
        }
    }

    @Test
    fun `val domainObject by registering { }`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by registering { }' property delegate syntax has been deprecated."
        ) {
            val domainObjectProvider = mockDomainObjectProviderFor(DomainObject())
            val container = mock<NamedDomainObjectContainer<DomainObject>> {
                on { register(eq("domainObject"), any<Action<DomainObject>>()) } doReturn domainObjectProvider
            }

            container {

                @Suppress("DEPRECATION")
                val domainObject by registering {
                    assertInferredTypeOf(
                        this,
                        typeOf<DomainObject>()
                    )
                }

                inOrder(container, domainObjectProvider) {
                    verify(container).register(eq("domainObject"), any<Action<DomainObject>>())
                    verifyNoMoreInteractions()
                }

                assertInferredTypeOf(
                    domainObject,
                    typeOf<NamedDomainObjectProvider<DomainObject>>()
                )
            }
        }
    }

    @Test
    fun `val domainObject by registering(type)`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by registering(Type::class)' property delegate syntax has been deprecated."
        ) {
            val domainObjectProvider = mockDomainObjectProviderFor(DomainObject())
            val container = mock<PolymorphicDomainObjectContainer<Any>> {
                on { register("domainObject", DomainObject::class.java) } doReturn domainObjectProvider
            }

            container {

                @Suppress("DEPRECATION")
                val domainObject by registering(DomainObject::class)

                inOrder(container, domainObjectProvider) {
                    verify(container).register("domainObject", DomainObject::class.java)
                    verifyNoMoreInteractions()
                }

                assertInferredTypeOf(
                    domainObject,
                    typeOf<NamedDomainObjectProvider<DomainObject>>()
                )
            }
        }
    }

    @Test
    fun `val domainObject by registering(type) { }`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by registering(Type::class) { }' property delegate syntax has been deprecated."
        ) {
            val domainObjectProvider = mockDomainObjectProviderFor(DomainObject())
            val container = mock<PolymorphicDomainObjectContainer<Any>> {
                onRegisterWithAction("domainObject", DomainObject::class, domainObjectProvider)
            }

            container {

                @Suppress("DEPRECATION")
                val domainObject by registering(DomainObject::class) {
                    assertInferredTypeOf(
                        this,
                        typeOf<DomainObject>()
                    )
                }

                inOrder(container) {
                    verify(container).register(eq("domainObject"), eq(DomainObject::class.java), any<Action<DomainObject>>())
                    verifyNoMoreInteractions()
                }

                assertInferredTypeOf(
                    domainObject,
                    typeOf<NamedDomainObjectProvider<DomainObject>>()
                )
            }
        }
    }

    @Test
    fun `can getByName via indexer`() {

        val element = DomainObject()
        val container = mock<NamedDomainObjectCollection<DomainObject>> {
            on { getByName("domainObject") } doReturn element
        }
        assertThat(
            container["domainObject"],
            sameInstance(element)
        )
    }

    @Test
    fun `can lazily access and configure existing element by name and type`() {

        val fooObject = DomainObject()
        val fooProvider = mockDomainObjectProviderFor(fooObject)

        val barObject = DomainObject()
        val barProvider = mockDomainObjectProviderFor(barObject)

        val container = mock<NamedDomainObjectContainer<DomainObject>> {
            on { named("foo", DomainObject::class.java) } doReturn fooProvider
            onNamedWithAction("foo", DomainObject::class, fooProvider)
            on { named("bar", DomainObject::class.java) } doReturn barProvider
            onNamedWithAction("bar", DomainObject::class, barProvider)
            on { getByName("foo") } doReturn fooObject
            on { getByName("bar") } doReturn barObject
        }

        container.named<DomainObject>("foo").configure {
            foo = "reified access"
        }
        container.named<DomainObject>("foo") {
            bar = "reified configuration"
        }

        container.named("bar", DomainObject::class).configure {
            foo = "typed access"
        }
        container.named("bar", DomainObject::class) {
            bar = "typed configuration"
        }

        assertThat(container["foo"].foo, equalTo("reified access"))
        assertThat(container["foo"].bar, equalTo("reified configuration"))

        assertThat(container["bar"].foo, equalTo("typed access"))
        assertThat(container["bar"].bar, equalTo("typed configuration"))
    }

    @Test
    fun `can access named element via delegated property`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by container' property delegate syntax has been deprecated."
        ) {
            val element = DomainObject()
            val provider = mockDomainObjectProviderFor(element)
            val container = mock<NamedDomainObjectCollection<DomainObject>> {
                on { named("domainObject") } doReturn provider
            }

            @Suppress("DEPRECATION")
            val domainObject by container

            inOrder(container) {
                verify(container).named("domainObject")
                verifyNoMoreInteractions()
            }

            assertThat(
                domainObject.foo, // just to prove domainObject's type is inferred correctly
                nullValue()
            )

            assertThat(
                domainObject,
                sameInstance(element)
            )

            inOrder(container, provider) {
                verify(provider, times(2)).get()
                verifyNoMoreInteractions()
            }
        }
    }

    @Test
    fun `val domainObject by existing`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by existing' property delegate syntax has been deprecated."
        ) {
            val element = DomainObject()
            val elementProvider = mockDomainObjectProviderFor(element)
            val container = mock<NamedDomainObjectContainer<DomainObject>> {
                on { named("domainObject") } doReturn elementProvider
            }

            container {
                // invoke syntax
                @Suppress("DEPRECATION")
                val domainObject by existing
                inOrder(container, elementProvider) {
                    verify(container).named("domainObject")
                    verifyNoMoreInteractions()
                }
                assertThat(domainObject, sameInstance(elementProvider))
                inOrder(elementProvider) {
                    verifyNoMoreInteractions()
                }
            }

            container.apply {
                // regular syntax
                @Suppress("DEPRECATION")
                val domainObject by existing
                assertThat(domainObject, sameInstance(elementProvider))
            }
        }
    }

    @Test
    fun `val domainObject by existing { }`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by existing { }' property delegate syntax has been deprecated."
        ) {
            val element = DomainObject()
            val elementProvider = mockDomainObjectProviderFor(element)
            val container = mock<NamedDomainObjectContainer<DomainObject>> {
                on { named("domainObject") } doReturn elementProvider
            }

            container {
                // invoke syntax
                @Suppress("DEPRECATION")
                val domainObject by existing {
                    assertInferredTypeOf(
                        this,
                        typeOf<DomainObject>()
                    )
                }

                inOrder(container, elementProvider) {
                    verify(container).named("domainObject")
                    verify(elementProvider).configure(any<Action<DomainObject>>())
                    verifyNoMoreInteractions()
                }

                assertInferredTypeOf(
                    domainObject,
                    typeOf<NamedDomainObjectProvider<DomainObject>>()
                )
            }

            container.apply {
                // regular syntax
                @Suppress("DEPRECATION")
                val domainObject by existing {
                }
                assertInferredTypeOf(
                    domainObject,
                    typeOf<NamedDomainObjectProvider<DomainObject>>()
                )
            }
        }
    }

    @Test
    fun `val domainObject by existing(type)`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by existing(Type::class)' property delegate syntax has been deprecated."
        ) {
            val element = DomainObject()
            val elementProvider = mockDomainObjectProviderFor(element)
            val container = mock<NamedDomainObjectContainer<Any>> {
                on { named("domainObject", DomainObject::class.java) } doReturn elementProvider
            }

            container {
                // invoke syntax
                @Suppress("DEPRECATION")
                val domainObject by existing(DomainObject::class)

                inOrder(container, elementProvider) {
                    verify(container).named("domainObject", DomainObject::class.java)
                    verifyNoMoreInteractions()
                }

                assertInferredTypeOf(
                    domainObject,
                    typeOf<NamedDomainObjectProvider<DomainObject>>()
                )
            }

            container.apply {
                // regular syntax
                @Suppress("DEPRECATION")
                val domainObject by existing(DomainObject::class)
                assertInferredTypeOf(
                    domainObject,
                    typeOf<NamedDomainObjectProvider<DomainObject>>()
                )
            }
        }
    }

    @Test
    fun `val domainObject by existing(type) { }`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by existing(Type::class) { }' property delegate syntax has been deprecated."
        ) {
            val element = DomainObject()
            val elementProvider = mockDomainObjectProviderFor(element)
            val container = mock<NamedDomainObjectContainer<Any>> {
                on { named<DomainObject>(eq("domainObject"), any<Class<DomainObject>>(), any<Action<DomainObject>>()) } doReturn elementProvider
            }

            container {
                // invoke syntax
                @Suppress("DEPRECATION")
                val domainObject by existing(DomainObject::class) {
                    assertInferredTypeOf(
                        this,
                        typeOf<DomainObject>()
                    )
                }

                inOrder(container, elementProvider) {
                    verify(container).named(eq("domainObject"), eq(DomainObject::class.java), any<Action<Any>>())
                    verifyNoMoreInteractions()
                }

                assertInferredTypeOf(
                    domainObject,
                    typeOf<NamedDomainObjectProvider<DomainObject>>()
                )
            }

            container.apply {
                // regular syntax
                @Suppress("DEPRECATION")
                val domainObject by existing(DomainObject::class) {
                }
                assertInferredTypeOf(
                    domainObject,
                    typeOf<NamedDomainObjectProvider<DomainObject>>()
                )
            }
        }
    }

    @Test
    fun `can access named element by getting`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by getting' property delegate syntax has been deprecated."
        ) {
            val element = DomainObject()
            val container = mock<NamedDomainObjectContainer<DomainObject>> {
                on { getByName("domainObject") } doReturn element
            }

            container {
                // invoke syntax
                @Suppress("DEPRECATION")
                val domainObject by getting
                inOrder(container) {
                    verify(container).getByName("domainObject")
                    verifyNoMoreInteractions()
                }
                assertThat(domainObject, sameInstance(element))
            }

            container.apply {
                // regular syntax
                @Suppress("DEPRECATION")
                val domainObject by getting
                assertThat(domainObject, sameInstance(element))
            }
        }
    }

    @Test
    fun `can configure named element by getting`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by getting { }' property delegate syntax has been deprecated."
        ) {
            val element = DomainObject()
            val container = mock<NamedDomainObjectContainer<DomainObject>> {
                on { getByName(eq("domainObject"), any<Action<DomainObject>>()) } doAnswer {
                    it.getArgument<Action<DomainObject>>(1).execute(element)
                    element
                }
            }

            container {
                // invoke syntax
                @Suppress("DEPRECATION", "UnusedVariable", "unused")
                val domainObject by getting { foo = "foo" }
                assertThat(element.foo, equalTo("foo"))
            }

            container.apply {
                // regular syntax
                @Suppress("DEPRECATION", "UnusedVariable", "unused")
                val domainObject by getting { foo = "bar" }
                assertThat(element.foo, equalTo("bar"))
            }
        }
    }

    @Test
    fun `can access named element by getting with type`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by getting(Type::class)' property delegate syntax has been deprecated."
        ) {
            val element = DomainObject()
            val container = mock<NamedDomainObjectContainer<Any>> {
                on { getByName("domainObject") } doReturn element
            }

            container {
                // invoke syntax
                @Suppress("DEPRECATION")
                val domainObject by getting(DomainObject::class)
                assertThat(domainObject, sameInstance(element))
            }

            container.apply {
                // regular syntax
                @Suppress("DEPRECATION")
                val domainObject by getting(DomainObject::class)
                assertThat(domainObject, sameInstance(element))
            }
        }
    }

    @Test
    fun `can configure named element by getting with type`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by getting(Type::class) { }' property delegate syntax has been deprecated."
        ) {
            val element = DomainObject()
            val container = mock<NamedDomainObjectContainer<Any>> {
                on { getByName("domainObject") } doReturn element
            }

            container {
                // invoke syntax
                @Suppress("DEPRECATION", "UnusedVariable", "unused")
                val domainObject by getting(DomainObject::class) { foo = "foo" }
                assertThat(element.foo, equalTo("foo"))
            }

            container.apply {
                // regular syntax
                @Suppress("DEPRECATION", "UnusedVariable", "unused")
                val domainObject by getting(DomainObject::class) { foo = "bar" }
                assertThat(element.foo, equalTo("bar"))
            }
        }
    }

    @Test
    fun `can register element by creating`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by creating' property delegate syntax has been deprecated."
        ) {
            val fooObject = DomainObject()
            val barObject = DomainObject()
            val container = mock<NamedDomainObjectContainer<DomainObject>> {
                on { create("foo") } doReturn fooObject
                on { create("bar") } doReturn barObject
            }

            container {
                // invoke syntax
                @Suppress("DEPRECATION")
                val foo by creating
                assertThat(foo.foo, nullValue())
            }

            container.apply {
                // regular syntax
                @Suppress("DEPRECATION")
                val bar by creating
                assertThat(bar.foo, nullValue())
            }
        }
    }

    @Test
    fun `can register and configure element by creating`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by creating { }' property delegate syntax has been deprecated."
        ) {
            val fooObject = DomainObject()
            val barObject = DomainObject()
            val container = mock<NamedDomainObjectContainer<DomainObject>> {
                onCreateWithAction("foo", fooObject)
                onCreateWithAction("bar", barObject)
            }

            container {
                // invoke syntax
                @Suppress("DEPRECATION")
                val foo by creating { foo = "foo" }
                assertThat(foo.foo, equalTo("foo"))
            }

            container.apply {
                // regular syntax
                @Suppress("DEPRECATION")
                val bar by creating { foo = "bar" }
                assertThat(bar.foo, equalTo("bar"))
            }
        }
    }

    @Test
    fun `can register element by creating with type`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by creating(Type::class)' property delegate syntax has been deprecated."
        ) {
            val fooObject = DomainObject()
            val barObject = DomainObject()
            val container = mock<PolymorphicDomainObjectContainer<Any>> {
                on { create("foo", DomainObject::class.java) } doReturn fooObject
                on { create("bar", DomainObject::class.java) } doReturn barObject
            }

            container {
                // invoke syntax
                @Suppress("DEPRECATION")
                val foo by creating(DomainObject::class)
                assertThat(foo.foo, nullValue())
            }

            container.apply {
                // regular syntax
                @Suppress("DEPRECATION")
                val bar by creating(DomainObject::class)
                assertThat(bar.foo, nullValue())
            }
        }
    }

    @Test
    fun `can register and configure element by creating with type`() {
        ExpectDeprecationExtension.intercept(
            "The 'val name by creating(Type::class) { }' property delegate syntax has been deprecated."
        ) {
            val fooObject = DomainObject()
            val barObject = DomainObject()
            val container = mock<PolymorphicDomainObjectContainer<Any>> {
                onCreateWithAction("foo", DomainObject::class, fooObject)
                onCreateWithAction("bar", DomainObject::class, barObject)
            }

            container {
                // invoke syntax
                @Suppress("DEPRECATION")
                val foo by creating(DomainObject::class) { foo = "foo" }
                assertThat(foo.foo, equalTo("foo"))
            }

            container.apply {
                // regular syntax
                @Suppress("DEPRECATION")
                val bar by creating(DomainObject::class) { foo = "bar" }
                assertThat(bar.foo, equalTo("bar"))
            }
        }
    }
}


internal
fun <T : Any> KStubbing<NamedDomainObjectContainer<T>>.onCreateWithAction(name: String, domainObject: T) {
    on { create(eq(name), any<Action<T>>()) } doAnswer {
        it.getArgument<Action<T>>(1).execute(domainObject)
        domainObject
    }
}


internal
fun <T : Any, U : T> KStubbing<PolymorphicDomainObjectContainer<T>>.onCreateWithAction(name: String, type: KClass<U>, domainObject: U) {
    on { create(eq(name), eq(type.java), any<Action<U>>()) } doAnswer {
        it.getArgument<Action<U>>(2).execute(domainObject)
        domainObject
    }
}


internal
fun <T : Any, U : T> KStubbing<PolymorphicDomainObjectContainer<T>>.onRegisterWithAction(name: String, type: KClass<U>, domainObjectProvider: NamedDomainObjectProvider<U>) {
    on { register(eq(name), eq(type.java), any<Action<U>>()) } doAnswer {
        it.getArgument<Action<U>>(2).execute(domainObjectProvider.get())
        domainObjectProvider
    }
}


internal
inline fun <reified T : Any> mockDomainObjectProviderFor(domainObject: T): NamedDomainObjectProvider<T> =
    mock {
        on { get() } doReturn domainObject
        on { configure(any()) } doAnswer {
            it.getArgument<Action<T>>(0).execute(domainObject)
        }
    }


internal
fun <T : Any, U : T> KStubbing<NamedDomainObjectContainer<T>>.onNamedWithAction(name: String, type: KClass<U>, provider: NamedDomainObjectProvider<U>) {
    on { named(eq(name), eq(type.java), any<Action<U>>()) } doAnswer {
        provider.configure(it.getArgument(2))
        provider
    }
}
