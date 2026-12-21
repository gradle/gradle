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

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.reflect.TypeToken;
import groovy.lang.MetaClass;
import org.gradle.api.model.ReplacedByType;
import org.gradle.api.plugins.ExtensionAware;
import org.gradle.internal.reflect.ClassDetails;
import org.gradle.internal.reflect.ClassInspector;
import org.gradle.internal.reflect.PropertyDetails;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Decides how to implement a type annotated with {@link ReplacedByType}, and finds the reasons why it cannot be implemented.
 * <p>
 * Used both to generate the implementation and to validate plugins, so that they apply the same rules.
 */
@NullMarked
public class ReplacedTypeInspector {
    private final Class<?> type;
    private final Class<?> replacementType;
    private final Map<String, PropertyDetails> replacementProperties = new HashMap<>();
    private final ImmutableMap.Builder<String, ReplacedProperty> properties = ImmutableMap.builder();
    private final ImmutableList.Builder<Violation> violations = ImmutableList.builder();

    private ReplacedTypeInspector(Class<?> type, Class<?> replacementType) {
        this.type = type;
        this.replacementType = replacementType;
    }

    /**
     * Returns the reasons why the given type cannot be implemented. Returns an empty list for types that have not been replaced.
     */
    public static List<Violation> validate(Class<?> type) {
        ReplacedByType replacedBy = type.getAnnotation(ReplacedByType.class);
        return replacedBy == null ? ImmutableList.of() : inspect(type, replacedBy.value()).violations;
    }

    static Result inspect(Class<?> type, Class<?> replacementType) {
        ReplacedTypeInspector inspector = new ReplacedTypeInspector(type, replacementType);
        inspector.inspect();
        return new Result(inspector.properties.build(), inspector.violations.build());
    }

    private void inspect() {
        if (type.isAssignableFrom(replacementType) || replacementType.isAssignableFrom(type)) {
            // The properties of the two types are the same, so the other rules do not apply
            typeViolation("must not be related by inheritance to the type that replaces it", "Declare the two types independently");
            return;
        }
        ClassDetails details = ClassInspector.inspect(type);
        inspectType(details);
        for (PropertyDetails property : ClassInspector.inspect(replacementType).getProperties()) {
            replacementProperties.put(property.getName(), property);
        }
        for (PropertyDetails property : details.getProperties()) {
            inspectProperty(property);
        }
        for (Method method : details.getInstanceMethods()) {
            if (Modifier.isAbstract(type.getModifiers()) && Modifier.isAbstract(method.getModifiers())) {
                typeViolation("must not have abstract method '" + method.getName() + "', which is not a getter or setter", "Implement method '" + method.getName() + "'");
            }
        }
    }

    private void inspectType(ClassDetails details) {
        if (!Modifier.isAbstract(type.getModifiers())) {
            typeViolation("must be an abstract class or interface", "Make the type abstract");
        }
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            if (constructor.getParameterCount() != 0) {
                typeViolation("must not declare constructors", "Remove the constructors");
                break;
            }
        }
        if (hasRelevantFields(details)) {
            typeViolation("must not have instance fields", "Move the state to the type that replaces it");
        }
    }

    private void inspectProperty(PropertyDetails property) {
        String name = property.getName();
        // Bridge methods call the method that they bridge to
        List<Method> getters = withoutBridges(property.getGetters());
        List<Method> setters = withoutBridges(property.getSetters());
        if (isProvidedByGradle(getters)) {
            return;
        }
        long abstractCount = Stream.concat(getters.stream(), setters.stream()).filter(method -> Modifier.isAbstract(method.getModifiers())).count();
        if (abstractCount == 0) {
            return;
        }
        if (abstractCount != getters.size() + setters.size()) {
            propertyViolation(name, "must have a getter and setter that are either all abstract or all implemented", "Make both methods abstract, or implement both");
            return;
        }
        if (getters.isEmpty()) {
            propertyViolation(name, "must have a getter", "Add an abstract getter, or implement the setter");
            return;
        }
        PropertyDetails replacement = replacementProperties.get(name);
        if (replacement == null || replacement.getGetters().isEmpty()) {
            propertyViolation(name, "has no property with the same name in the type that replaces it", "Add the property to '" + replacementType.getName() + "'", "Implement the getter and setter");
            return;
        }
        Method getter = mainGetter(getters);
        Method replacementGetter = mainGetter(withoutBridges(replacement.getGetters()));
        TypeToken<?> eagerType = TypeToken.of(type).resolveType(getter.getGenericReturnType());
        TypeToken<?> lazyType = TypeToken.of(replacementType).resolveType(replacementGetter.getGenericReturnType());
        ReplacedPropertyMapping mapping = ReplacedPropertyMapping.between(eagerType, lazyType);
        if (mapping == null) {
            propertyViolation(name, "of type " + eagerType + " cannot be mapped to a property of type " + lazyType, "Change the type of the property in '" + replacementType.getName() + "'", "Implement the getter and setter");
            return;
        }
        if (mapping.isReadOnly()) {
            if (!setters.isEmpty()) {
                propertyViolation(name, "of type " + eagerType + " must not have an abstract setter", "Remove the setter");
                return;
            }
            if (mapping != ReplacedPropertyMapping.SAME && !replacement.getSetters().isEmpty()) {
                // The instance that delegates to the value is created only once
                propertyViolation(name, "must not have a setter in the type that replaces it", "Remove the setter from '" + replacementType.getName() + "'");
                return;
            }
        }
        for (Method setter : setters) {
            if (setter.getParameterTypes()[0] != getter.getReturnType()) {
                propertyViolation(name, "must have a setter that accepts the type returned by its getter", "Change the type of the setter parameter to '" + getter.getReturnType().getName() + "'", "Implement the getter and setter");
                return;
            }
        }
        Class<?> nestedType = mapping == ReplacedPropertyMapping.CONTAINER ? ReplacedPropertyMapping.elementType(eagerType) : eagerType.getRawType();
        properties.put(name, new ReplacedProperty(getters, setters, replacementGetter, mapping, nestedType));
    }

    /**
     * Whether the property is implemented in the same way as for types that have not been replaced.
     */
    private static boolean isProvidedByGradle(List<Method> getters) {
        return getters.stream().anyMatch(getter -> getter.isAnnotationPresent(Inject.class) || getter.getDeclaringClass() == ExtensionAware.class);
    }

    private static List<Method> withoutBridges(Collection<Method> methods) {
        return methods.stream().filter(method -> !method.isBridge()).collect(ImmutableList.toImmutableList());
    }

    /**
     * Returns the getter with the most specific type, preferring other types over {@code boolean}.
     */
    private static Method mainGetter(List<Method> getters) {
        Method main = getters.get(0);
        for (Method getter : getters) {
            Class<?> mainType = main.getReturnType();
            Class<?> type = getter.getReturnType();
            if ((mainType == Boolean.TYPE && type != Boolean.TYPE) || (mainType != type && mainType.isAssignableFrom(type))) {
                main = getter;
            }
        }
        return main;
    }

    static boolean hasRelevantFields(ClassDetails type) {
        List<Field> instanceFields = type.getInstanceFields();
        if (instanceFields.isEmpty()) {
            return false;
        }
        // Ignore irrelevant synthetic metaClass field injected by the Groovy compiler
        return instanceFields.size() != 1
            || !isSyntheticMetaClassField(instanceFields.get(0));
    }

    private static boolean isSyntheticMetaClassField(Field field) {
        return field.isSynthetic() && field.getType() == MetaClass.class;
    }

    private void typeViolation(String description, String... solutions) {
        violations.add(new Violation(null, description, ImmutableList.copyOf(solutions)));
    }

    private void propertyViolation(String property, String description, String... solutions) {
        violations.add(new Violation(property, description, ImmutableList.copyOf(solutions)));
    }

    static class Result {
        /**
         * The properties to implement, by name.
         */
        final Map<String, ReplacedProperty> properties;
        final List<Violation> violations;

        Result(Map<String, ReplacedProperty> properties, List<Violation> violations) {
            this.properties = properties;
            this.violations = violations;
        }
    }

    static class ReplacedProperty {
        final List<Method> getters;
        final List<Method> setters;
        final Method replacementGetter;
        final ReplacedPropertyMapping mapping;
        /**
         * For nested mappings, the type to instantiate, which is the element type for containers.
         */
        final Class<?> nestedType;

        ReplacedProperty(List<Method> getters, List<Method> setters, Method replacementGetter, ReplacedPropertyMapping mapping, Class<?> nestedType) {
            this.getters = getters;
            this.setters = setters;
            this.replacementGetter = replacementGetter;
            this.mapping = mapping;
            this.nestedType = nestedType;
        }

        boolean isNested() {
            return mapping == ReplacedPropertyMapping.NESTED || mapping == ReplacedPropertyMapping.CONTAINER;
        }
    }

    /**
     * A reason why a type cannot be implemented.
     */
    public static class Violation {
        @Nullable
        private final String propertyName;
        private final String description;
        private final List<String> solutions;

        private Violation(@Nullable String propertyName, String description, List<String> solutions) {
            this.propertyName = propertyName;
            this.description = description;
            this.solutions = solutions;
        }

        /**
         * The name of the invalid property, or {@code null} when the problem is not specific to a property.
         */
        @Nullable
        public String getPropertyName() {
            return propertyName;
        }

        /**
         * Describes the problem, as a predicate of the type or property.
         */
        public String getDescription() {
            return description;
        }

        public List<String> getSolutions() {
            return solutions;
        }
    }
}
