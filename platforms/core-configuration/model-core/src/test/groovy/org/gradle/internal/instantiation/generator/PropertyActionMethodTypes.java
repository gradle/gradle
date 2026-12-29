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
import org.gradle.api.Named;
import org.gradle.api.NamedDomainObjectContainer;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Nested;

import javax.inject.Inject;

/**
 * Types with abstract {@code void <name>(Action<? super T>)} methods for read-only properties.
 */
public class PropertyActionMethodTypes {

    public interface Options {
        Property<String> getValue();
    }

    public interface ExtendedOptions extends Options {
    }

    public interface InterfaceWithActionMethod {
        @Nested
        Options getOptions();

        void options(Action<? super Options> action);
    }

    public static abstract class AbstractClassWithActionMethod {
        @Nested
        public abstract Options getOptions();

        public abstract void options(Action<? super Options> action);
    }

    public interface InvariantActionMethod {
        @Nested
        Options getOptions();

        void options(Action<Options> action);
    }

    public interface SupertypeActionMethod {
        @Nested
        ExtendedOptions getOptions();

        void options(Action<? super Options> action);
    }

    @SuppressWarnings("rawtypes")
    public interface RawActionMethod {
        @Nested
        Options getOptions();

        void options(Action action);
    }

    public interface GenericActionMethod<T> {
        void options(Action<? super T> action);
    }

    public interface BoundGenericActionMethod extends GenericActionMethod<Options> {
        @Nested
        Options getOptions();
    }

    public static abstract class ConcreteNestedGetterWithActionMethod {
        private final Options options;

        @Inject
        public ConcreteNestedGetterWithActionMethod(ObjectFactory objects) {
            this.options = objects.newInstance(Options.class);
        }

        @Nested
        public Options getOptions() {
            return options;
        }

        public abstract void options(Action<? super Options> action);
    }

    public static abstract class UnannotatedGetterWithActionMethod {
        private final Options options;

        @Inject
        public UnannotatedGetterWithActionMethod(ObjectFactory objects) {
            this.options = objects.newInstance(Options.class);
        }

        public Options getOptions() {
            return options;
        }

        public abstract void options(Action<? super Options> action);
    }

    public static abstract class OverriddenGetterWithActionMethod implements InterfaceWithActionMethod {
        private final ExtendedOptions options;

        @Inject
        public OverriddenGetterWithActionMethod(ObjectFactory objects) {
            this.options = objects.newInstance(ExtendedOptions.class);
        }

        // Overrides the getter with a more specific type
        @Override
        public ExtendedOptions getOptions() {
            return options;
        }
    }

    public interface DefaultActionMethod {
        @Nested
        Options getOptions();

        default void options(Action<? super Options> action) {
            getOptions().getValue().set("from default method");
        }
    }

    public static abstract class ConcreteActionMethod {
        @Nested
        public abstract Options getOptions();

        public void options(Action<? super Options> action) {
            getOptions().getValue().set("from concrete method");
        }
    }

    public interface Thing extends Named {
        Property<String> getValue();
    }

    public interface ManagedPropertyActionMethod {
        Property<String> getValue();

        void value(Action<? super Property<String>> action);
    }

    public interface ContainerActionMethod {
        NamedDomainObjectContainer<Thing> getThings();

        void things(Action<? super NamedDomainObjectContainer<Thing>> action);
    }

    public interface InjectedServiceActionMethod {
        @Inject
        ObjectFactory getObjects();

        void objects(Action<? super ObjectFactory> action);
    }

    public interface ActionMethodWithoutProperty {
        void options(Action<? super Options> action);
    }

    @SuppressWarnings("rawtypes")
    public static abstract class ActionMethodForPrimitiveProperty {
        public int getOptions() {
            return 1;
        }

        public abstract void options(Action action);
    }

    public interface ActionMethodForMutableNestedProperty {
        @Nested
        Options getOptions();

        void setOptions(Options options);

        void options(Action<? super Options> action);
    }

    public interface ActionMethodWithIncompatibleType {
        @Nested
        Options getOptions();

        void options(Action<? super ExtendedOptions> action);
    }

    public interface ActionMethodWithCovariantType {
        @Nested
        Options getOptions();

        void options(Action<? extends Options> action);
    }

    public interface ActionMethodWithNonVoidReturnType {
        @Nested
        Options getOptions();

        Options options(Action<? super Options> action);
    }
}
