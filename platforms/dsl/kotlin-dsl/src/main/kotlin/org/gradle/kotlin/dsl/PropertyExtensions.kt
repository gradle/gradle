/*
 * Copyright 2023 the original author or authors.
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

package org.gradle.kotlin.dsl

import org.gradle.api.Incubating
import org.gradle.api.internal.provider.CollectionPropertyInternal
import org.gradle.api.internal.provider.MapPropertyInternal
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.file.FileSystemLocationProperty
import org.gradle.api.provider.HasMultipleValues
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import java.io.File


/**
 * Assign value: T to a property with assign operator
 *
 * @since 8.2
 */
fun <T : Any> Property<T>.assign(value: T?) {
    this.set(value)
}


/**
 * Assign value: Provider<T> to a property with assign operator
 *
 * @since 8.2
 */
fun <T : Any> Property<T>.assign(value: Provider<out T>) {
    this.set(value)
}


/**
 * Assign file to a FileSystemLocationProperty with assign operator
 *
 * @since 8.2
 */
fun <T : FileSystemLocation> FileSystemLocationProperty<T>.assign(file: File?) {
    this.set(file)
}


/**
 * Assign file provided by a Provider to a FileSystemLocationProperty with assign operator
 *
 * @since 8.2
 */
fun <T : FileSystemLocation> FileSystemLocationProperty<T>.assign(provider: Provider<File>) {
    this.fileProvider(provider)
}


/**
 * Sets the value of the property to the elements of the given iterable, and replaces any existing value
 *
 * @since 8.2
 */
fun <T : Any> HasMultipleValues<T>.assign(elements: Iterable<T>?) {
    this.set(elements)
}


/**
 * Sets the property to have the same value of the given provider, and replaces any existing value
 *
 * @since 8.2
 */
fun <T : Any> HasMultipleValues<T>.assign(provider: Provider<out Iterable<T>>) {
    this.set(provider)
}


/**
 * Sets the value of this property to the entries of the given Map, and replaces any existing value
 *
 * @since 8.2
 */
fun <K : Any, V : Any> MapProperty<K, V>.assign(entries: Map<out K, V>?) {
    this.set(entries)
}


/**
 * Sets the property to have the same value of the given provider, and replaces any existing value
 *
 * @since 8.2
 */
fun <K : Any, V : Any> MapProperty<K, V>.assign(provider: Provider<out Map<out K, V>>) {
    this.set(provider)
}



/**
 * Adds an element to the property value.
 * When the property has no explicit value, the element is added to its convention.
 *
 * @since 10.0.0
 */
@Incubating
operator fun <T : Any> HasMultipleValues<T>.plusAssign(element: T) {
    asInternal().append(element)
}


/**
 * Adds an element to the property value.
 * When the property has no explicit value, the element is added to its convention.
 *
 * The given provider will be queried when the value of this property is queried.
 *
 * @since 10.0.0
 */
@Incubating
@JvmName("plusAssignElementProvider")
operator fun <T : Any> HasMultipleValues<T>.plusAssign(provider: Provider<out T>) {
    asInternal().append(provider)
}


/**
 * Adds zero or more elements to the property value.
 * When the property has no explicit value, the elements are added to its convention.
 *
 * The given iterable will be queried when the value of this property is queried.
 *
 * @since 10.0.0
 */
@Incubating
operator fun <T : Any> HasMultipleValues<T>.plusAssign(elements: Iterable<T>) {
    asInternal().appendAll(elements)
}


/**
 * Adds zero or more elements to the property value.
 * When the property has no explicit value, the elements are added to its convention.
 *
 * @since 10.0.0
 */
@Incubating
operator fun <T : Any> HasMultipleValues<T>.plusAssign(elements: Array<T>) {
    asInternal().appendAll(elements.asList())
}


/**
 * Adds zero or more elements to the property value.
 * When the property has no explicit value, the elements are added to its convention.
 *
 * The given provider will be queried when the value of this property is queried.
 *
 * @since 10.0.0
 */
@Incubating
@JvmName("plusAssignElementsProvider")
operator fun <T : Any> HasMultipleValues<T>.plusAssign(provider: Provider<out Iterable<T>>) {
    asInternal().appendAll(provider)
}


/**
 * Adds a map entry to the property value.
 * When the property has no explicit value, the entry is added to its convention.
 *
 * @since 10.0.0
 */
@Incubating
operator fun <K : Any, V : Any> MapProperty<K, V>.plusAssign(entry: Pair<K, V>) {
    asInternal().insert(entry.first, entry.second)
}


/**
 * Adds a map entry to the property value.
 * When the property has no explicit value, the entry is added to its convention.
 *
 * The given provider will be queried when the value of this property is queried.
 *
 * @since 10.0.0
 */
@Incubating
@JvmName("plusAssignEntryProvider")
operator fun <K : Any, V : Any> MapProperty<K, V>.plusAssign(provider: Provider<out Pair<K, V>>) {
    asInternal().insertAll(provider.map { entry -> mapOf(entry) })
}


/**
 * Adds all entries of the given map to the property value.
 * When the property has no explicit value, the entries are added to its convention.
 *
 * @since 10.0.0
 */
@Incubating
operator fun <K : Any, V : Any> MapProperty<K, V>.plusAssign(entries: Map<out K, V>) {
    asInternal().insertAll(entries)
}


/**
 * Adds all entries of the given map to the property value.
 * When the property has no explicit value, the entries are added to its convention.
 *
 * The given provider will be queried when the value of this property is queried.
 *
 * @since 10.0.0
 */
@Incubating
@JvmName("plusAssignEntriesProvider")
operator fun <K : Any, V : Any> MapProperty<K, V>.plusAssign(provider: Provider<out Map<out K, V>>) {
    asInternal().insertAll(provider)
}


/**
 * Returns a provider of the value mapped to the given key.
 *
 * @see MapProperty.getting
 * @since 10.0.0
 */
@Incubating
operator fun <K : Any, V : Any> MapProperty<K, V>.get(key: K): Provider<V> =
    this.getting(key)


/**
 * Adds a map entry to the property value.
 * When the property has no explicit value, the entry is added to its convention.
 *
 * @since 10.0.0
 */
@Incubating
operator fun <K : Any, V : Any> MapProperty<K, V>.set(key: K, value: V) {
    asInternal().insert(key, value)
}


/**
 * Adds a map entry to the property value.
 * When the property has no explicit value, the entry is added to its convention.
 *
 * The given provider will be queried when the value of this property is queried.
 *
 * @since 10.0.0
 */
@Incubating
operator fun <K : Any, V : Any> MapProperty<K, V>.set(key: K, provider: Provider<out V>) {
    asInternal().insert(key, provider)
}


private
fun <T : Any> HasMultipleValues<T>.asInternal(): CollectionPropertyInternal<T, *> =
    this as CollectionPropertyInternal<T, *>


@Suppress("UNCHECKED_CAST")
private
fun <K : Any, V : Any> MapProperty<K, V>.asInternal(): MapPropertyInternal<K, V> =
    this as MapPropertyInternal<K, V>
