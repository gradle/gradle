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

import org.gradle.api.Action;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.NamedDomainObjectContainer;
import org.gradle.api.NamedDomainObjectFactory;
import org.gradle.api.model.ObjectFactory;
import org.gradle.internal.reflect.Instantiator;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

/**
 * Keeps a container of elements of a type annotated with {@link org.gradle.api.model.ReplacedByType} in sync with the container of their replacements.
 */
@NullMarked
class ReplacedContainers {
    /**
     * Creates a container with an element for each replacement. Adding or removing an element in one container updates the other.
     * The elements of both containers are realized.
     */
    static <O, N> NamedDomainObjectContainer<O> create(ObjectFactory objects, Instantiator instantiator, Class<O> type, NamedDomainObjectContainer<N> replacements) {
        // Names of the elements being created, which the container does not contain yet
        Set<String> creating = new HashSet<>();
        NamedDomainObjectContainer<O> elements = objects.domainObjectContainer(type, new ElementFactory<>(name -> {
            creating.add(name);
            try {
                return instantiator.newInstance(type, replacements.maybeCreate(name));
            } finally {
                creating.remove(name);
            }
        }));

        // Also realizes registered elements, so that their replacements are added
        elements.all(new SyncAction<>(element -> {
            String name = elements.getNamer().determineName(element);
            if (replacements.findByName(name) == null) {
                throw new InvalidUserDataException("Cannot add element '" + name + "' to " + elements + " because it was not created by the container.");
            }
        }));
        replacements.all(new SyncAction<>(replacement -> {
            String name = replacements.getNamer().determineName(replacement);
            if (!creating.contains(name)) {
                elements.maybeCreate(name);
            }
        }));

        elements.whenObjectRemoved(new SyncAction<>(element -> removeByName(replacements, elements.getNamer().determineName(element))));
        replacements.whenObjectRemoved(new SyncAction<>(replacement -> removeByName(elements, replacements.getNamer().determineName(replacement))));
        return elements;
    }

    private static <T> void removeByName(NamedDomainObjectContainer<T> container, String name) {
        T element = container.findByName(name);
        if (element != null) {
            container.remove(element);
        }
    }

    /**
     * Does nothing after it is loaded from the configuration cache, where a container of replacements can be stored as part of the owner of a nested object.
     * The synchronized container is not stored with it, and is created again when needed.
     */
    private static class SyncAction<T> implements Action<T> {
        @Nullable
        private final transient Action<T> action;

        SyncAction(Action<T> action) {
            this.action = action;
        }

        @Override
        public void execute(T element) {
            if (action != null) {
                action.execute(element);
            }
        }
    }

    /**
     * Cannot create elements after it is loaded from the configuration cache, because the container is no longer synchronized.
     */
    private static class ElementFactory<T> implements NamedDomainObjectFactory<T> {
        @Nullable
        private final transient NamedDomainObjectFactory<T> factory;

        ElementFactory(NamedDomainObjectFactory<T> factory) {
            this.factory = factory;
        }

        @Override
        public T create(String name) {
            if (factory == null) {
                throw new IllegalStateException("Cannot create element '" + name + "' in a container loaded from the configuration cache.");
            }
            return factory.create(name);
        }
    }
}
