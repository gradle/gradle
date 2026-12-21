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

package org.gradle.internal.instantiation.generator;

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.internal.provider.CollectionPropertyInternal;
import org.gradle.api.internal.provider.MapPropertyInternal;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.SetProperty;
import org.gradle.internal.Cast;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.AbstractList;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * Mutable collections backed by lazy properties. Reads always see the current value of the property, and changes are written through to it.
 * <p>
 * Adding elements keeps the existing sources of the property. Other changes replace its value with a copy of the changed elements.
 */
@NullMarked
class ReplacedPropertyViews {

    static class ListView<E> extends AbstractList<E> {
        final ListProperty<E> property;

        ListView(ListProperty<E> property) {
            this.property = property;
        }

        private List<E> read() {
            return property.getOrElse(Collections.emptyList());
        }

        private <R> R change(Function<List<E>, R> change) {
            List<E> elements = new ArrayList<>(read());
            R result = change.apply(elements);
            property.set(elements);
            return result;
        }

        @Override
        public E get(int index) {
            return read().get(index);
        }

        @Override
        public int size() {
            return read().size();
        }

        @Override
        public Iterator<E> iterator() {
            return new SnapshotIterator<>(read(), this::remove);
        }

        @Override
        public boolean add(E element) {
            if (!property.isPresent()) {
                property.empty();
            }
            ((CollectionPropertyInternal<E, ?>) property).append(element);
            return true;
        }

        @Override
        public void add(int index, E element) {
            change(elements -> {
                elements.add(index, element);
                return null;
            });
        }

        @Override
        public boolean addAll(Collection<? extends E> added) {
            return change(elements -> elements.addAll(added));
        }

        @Override
        public boolean addAll(int index, Collection<? extends E> added) {
            return change(elements -> elements.addAll(index, added));
        }

        @Override
        public E set(int index, E element) {
            return change(elements -> elements.set(index, element));
        }

        @Override
        public E remove(int index) {
            return change(elements -> elements.remove(index));
        }

        @Override
        public boolean removeIf(Predicate<? super E> filter) {
            return change(elements -> elements.removeIf(filter));
        }

        @Override
        public void replaceAll(UnaryOperator<E> operator) {
            change(elements -> {
                elements.replaceAll(operator);
                return null;
            });
        }

        @Override
        public void sort(@Nullable Comparator<? super E> comparator) {
            change(elements -> {
                elements.sort(comparator);
                return null;
            });
        }

        @Override
        public void clear() {
            property.empty();
        }
    }

    abstract static class AbstractSetView<E> extends AbstractSet<E> {
        abstract Set<E> read();

        abstract void write(Set<E> elements);

        abstract void append(E element);

        @Override
        public Iterator<E> iterator() {
            List<E> elements = new ArrayList<>(read());
            // Elements are unique, so they can be removed by value
            return new SnapshotIterator<>(elements, new IntConsumer() {
                private int removed;

                @Override
                public void accept(int index) {
                    AbstractSetView.this.remove(elements.get(index + removed++));
                }
            });
        }

        @Override
        public int size() {
            return read().size();
        }

        @Override
        public boolean contains(Object element) {
            return read().contains(element);
        }

        @Override
        public boolean add(E element) {
            if (contains(element)) {
                return false;
            }
            append(element);
            return true;
        }

        @Override
        public boolean remove(Object element) {
            Set<E> elements = new LinkedHashSet<>(read());
            if (!elements.remove(element)) {
                return false;
            }
            write(elements);
            return true;
        }

        @Override
        public void clear() {
            write(Collections.emptySet());
        }
    }

    static class SetView<E> extends AbstractSetView<E> {
        final SetProperty<E> property;

        SetView(SetProperty<E> property) {
            this.property = property;
        }

        @Override
        Set<E> read() {
            return property.getOrElse(Collections.emptySet());
        }

        @Override
        void write(Set<E> elements) {
            property.set(elements);
        }

        @Override
        void append(E element) {
            if (!property.isPresent()) {
                property.empty();
            }
            ((CollectionPropertyInternal<E, ?>) property).append(element);
        }
    }

    static class FileSetView extends AbstractSetView<File> {
        final ConfigurableFileCollection collection;

        FileSetView(ConfigurableFileCollection collection) {
            this.collection = collection;
        }

        @Override
        Set<File> read() {
            return collection.getFiles();
        }

        @Override
        void write(Set<File> files) {
            collection.setFrom(files);
        }

        @Override
        void append(File file) {
            collection.from(file);
        }
    }

    static class MapView<K, V> extends AbstractMap<K, V> {
        final MapProperty<K, V> property;

        MapView(MapProperty<K, V> property) {
            this.property = property;
        }

        private Map<K, V> read() {
            return property.getOrElse(Collections.emptyMap());
        }

        @Override
        public int size() {
            return read().size();
        }

        @Override
        public boolean containsKey(Object key) {
            return read().containsKey(key);
        }

        @Override
        @Nullable
        public V get(Object key) {
            return read().get(key);
        }

        @Override
        @Nullable
        public V put(K key, V value) {
            V previous = get(key);
            if (!property.isPresent()) {
                property.empty();
            }
            Cast.<MapPropertyInternal<K, V>>uncheckedNonnullCast(property).insert(key, value);
            return previous;
        }

        @Override
        public void putAll(Map<? extends K, ? extends V> added) {
            Map<K, V> entries = new LinkedHashMap<>(read());
            entries.putAll(added);
            property.set(entries);
        }

        @Override
        @Nullable
        public V remove(Object key) {
            Map<K, V> entries = new LinkedHashMap<>(read());
            V previous = entries.remove(key);
            property.set(entries);
            return previous;
        }

        @Override
        public void clear() {
            property.empty();
        }

        @Override
        public Set<Entry<K, V>> entrySet() {
            return new AbstractSet<Entry<K, V>>() {
                @Override
                public int size() {
                    return MapView.this.size();
                }

                @Override
                public Iterator<Entry<K, V>> iterator() {
                    Iterator<Entry<K, V>> entries = new ArrayList<>(read().entrySet()).iterator();
                    return new Iterator<Entry<K, V>>() {
                        @Nullable
                        private Entry<K, V> current;

                        @Override
                        public boolean hasNext() {
                            return entries.hasNext();
                        }

                        @Override
                        public Entry<K, V> next() {
                            current = new EntryView(entries.next());
                            return current;
                        }

                        @Override
                        public void remove() {
                            if (current == null) {
                                throw new IllegalStateException();
                            }
                            MapView.this.remove(current.getKey());
                            current = null;
                        }
                    };
                }
            };
        }

        private class EntryView extends SimpleEntry<K, V> {
            EntryView(Entry<K, V> entry) {
                super(entry);
            }

            @Override
            public V setValue(V value) {
                put(getKey(), value);
                return super.setValue(value);
            }
        }
    }

    /**
     * Iterates over a copy of the elements, so that the property is evaluated only once.
     */
    private static class SnapshotIterator<E> implements Iterator<E> {
        private final Iterator<E> elements;
        private final IntConsumer remove;
        private int nextIndex;
        private boolean canRemove;

        /**
         * @param remove removes the element at the given index, taking into account the elements already removed
         */
        SnapshotIterator(Collection<E> elements, IntConsumer remove) {
            this.elements = new ArrayList<>(elements).iterator();
            this.remove = remove;
        }

        @Override
        public boolean hasNext() {
            return elements.hasNext();
        }

        @Override
        public E next() {
            E element = elements.next();
            nextIndex++;
            canRemove = true;
            return element;
        }

        @Override
        public void remove() {
            if (!canRemove) {
                throw new IllegalStateException();
            }
            canRemove = false;
            nextIndex--;
            remove.accept(nextIndex);
        }
    }
}
