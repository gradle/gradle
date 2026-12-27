/*
 * Copyright 2018 the original author or authors.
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
package org.gradle.internal.resolve.caching;

import org.gradle.api.Named;
import org.gradle.api.attributes.Attribute;
import org.gradle.api.attributes.AttributeContainer;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.AttributeContainerSerializer;
import org.gradle.api.internal.attributes.AttributeTypeValidator;
import org.gradle.api.internal.attributes.AttributesFactory;
import org.gradle.api.internal.attributes.ImmutableAttributes;
import org.gradle.api.internal.model.NamedObjectInstantiator;
import org.gradle.internal.deprecation.DeprecationLogger;
import org.gradle.internal.serialize.Decoder;
import org.gradle.internal.serialize.Encoder;
import org.gradle.internal.snapshot.impl.CoercingStringValueSnapshot;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * A thread-safe and reusable attribute container serializer that will desugar typed attributes.
 *
 * Attributes that are of types different than {@code String}, {@code boolean} or {@link Number} will
 * be desugared to their name before serialization. The process requires the attribute value to
 * implement {@link Named}, or — for the deprecated types {@code Attribute.of} still accepts — to be
 * an {@link Enum}.
 */
public class DesugaringAttributeContainerSerializer implements AttributeContainerSerializer {
    private final AttributesFactory attributesFactory;
    private final NamedObjectInstantiator namedObjectInstantiator;

    private static final byte STRING_ATTRIBUTE = 1;
    private static final byte BOOLEAN_ATTRIBUTE = 2;
    private static final byte DESUGARED_ATTRIBUTE = 3;
    private static final byte INTEGER_ATTRIBUTE = 4;
    private static final byte NUMBER_ATTRIBUTE = 5;

    public DesugaringAttributeContainerSerializer(AttributesFactory attributesFactory, NamedObjectInstantiator namedObjectInstantiator) {
        this.attributesFactory = attributesFactory;
        this.namedObjectInstantiator = namedObjectInstantiator;
    }

    @Override
    @NonNull
    public ImmutableAttributes read(Decoder decoder) throws IOException {
        ImmutableAttributes attributes = ImmutableAttributes.EMPTY;
        int count = decoder.readSmallInt();
        for (int i = 0; i < count; i++) {
            String name = decoder.readString();
            byte type = decoder.readByte();
            if (type == BOOLEAN_ATTRIBUTE) {
                attributes = attributesFactory.concat(attributes, Attribute.of(name, Boolean.class), decoder.readBoolean());
            } else if (type == STRING_ATTRIBUTE){
                String value = decoder.readString();
                attributes = attributesFactory.concat(attributes, Attribute.of(name, String.class), value);
            } else if (type == INTEGER_ATTRIBUTE){
                int value = decoder.readInt();
                attributes = attributesFactory.concat(attributes, Attribute.of(name, Integer.class), value);
            } else if (type == NUMBER_ATTRIBUTE) {
                String className = decoder.readString();
                String value = decoder.readString();
                attributes = concatNumber(attributes, name, className, value);
            } else if (type == DESUGARED_ATTRIBUTE) {
                String value = decoder.readString();
                attributes = concatString(attributes, name, value);
            }
        }
        return attributes;
    }

    @SuppressWarnings("DataFlowIssue")
    @Override
    public void write(Encoder encoder, AttributeContainer container) throws IOException {
        encoder.writeSmallInt(container.keySet().size());
        for (Attribute<?> attribute : container.keySet()) {
            encoder.writeString(attribute.getName());
            if (attribute.getType().equals(Boolean.class)) {
                encoder.writeByte(BOOLEAN_ATTRIBUTE);
                encoder.writeBoolean((Boolean) container.getAttribute(attribute));
            } else if (attribute.getType().equals(String.class)){
                encoder.writeByte(STRING_ATTRIBUTE);
                encoder.writeString((String) container.getAttribute(attribute));
            } else if (attribute.getType().equals(Integer.class)){
                encoder.writeByte(INTEGER_ATTRIBUTE);
                encoder.writeInt((Integer) container.getAttribute(attribute));
            } else if (Number.class.isAssignableFrom(attribute.getType())) {
                // TODO: Remove support for Number subtypes other than Integer in Gradle 10.0.0
                // Any other Number subtype (Long, Double, BigDecimal, ...). Preserve the concrete
                // type and value as strings so the exact type can be reconstructed on read.
                Number attributeValue = (Number) container.getAttribute(attribute);
                encoder.writeByte(NUMBER_ATTRIBUTE);
                encoder.writeString(attribute.getType().getName());
                encoder.writeString(attributeValue.toString());
            } else {
                encoder.writeByte(DESUGARED_ATTRIBUTE);
                encoder.writeString(toSerializedString(attribute, container.getAttribute(attribute)));
            }
        }
    }

    /**
     * Converts an attribute value to the String form {@link #read} coerces back, mirroring
     * {@link CoercingStringValueSnapshot#coerce(Class)}.
     * <p>
     * This is not a lossless representation of the value, only of the identity {@link #read} needs to
     * recover it: for a {@link Named} value the name, and for a plain {@link Enum} the name of the
     * constant. Any other state a value carries — fields on an enum constant, for instance — is not
     * preserved, and a value read back is the constant itself rather than the instance written.
     * <p>
     * {@code Attribute.of} only <em>supports</em> {@code String}, {@code Boolean}, {@code Integer},
     * or a {@link Named} subtype. The caller handles the first three, and the deprecated
     * {@link Number} subtypes. Any other type is deprecated rather than rejected until
     * Gradle 10, so a plain (non-{@link Named}) {@link Enum}
     * can still reach this point, most commonly by way of a component metadata rule. Writing such a
     * value as {@link Enum#name()} is the same representation the publishing path already uses for it
     * (see {@code ModuleMetadataSpecBuilder#attributeValueFor}), and the one attribute matching produces
     * when it desugars a value (see {@code DefaultImmutableAttributesEntry#desugar}).
     */
    private static String toSerializedString(Attribute<?> attribute, Object value) {
        if (value instanceof Named) {
            return ((Named) value).getName();
        } else if (value instanceof Enum) {
            // TODO: Remove support for raw Enums in Gradle 10.0.0
            // Nagging here as well as at Attribute.of catches a consumer that only ever reads such a
            // value back out of a cache written by an earlier build, and so never declares the
            // attribute type itself.
            Class<?> enumType = ((Enum<?>) value).getDeclaringClass();
            DeprecationLogger.deprecate("Serializing the value of attribute '" + attribute.getName() + "', of the enum type '" + enumType.getName() + "', which does not implement " + Named.class.getName())
                .withContext("The value is serialized as the name of the enum constant, so any other state the constant carries is lost, and the value cannot be read back if the constant is renamed. " + AttributeTypeValidator.SUPPORTED_TYPES_MESSAGE)
                .withProblemName("Enum attribute value does not implement " + Named.class.getSimpleName())
                .willBecomeAnErrorInGradle10()
                .withUpgradeGuideSection(9, "unsupported_attribute_value_type")
                .nagUser();
            return ((Enum<?>) value).name();
        } else {
            throw new IllegalArgumentException("Cannot serialize attribute '" + attribute.getName() + "' of type '" + attribute.getType().getName() + "'. " + AttributeTypeValidator.SUPPORTED_TYPES_MESSAGE);
        }
    }

    /**
     * Adds a {@link Number} attribute read back from its type name and String form.
     * <p>
     * When the type is not visible here, such as a {@code Number} declared in a build script, or
     * can't be rebuilt from its String form, the value is read back desugared instead of failing.
     */
    private ImmutableAttributes concatNumber(ImmutableAttributes attributes, String name, String className, String value) {
        Class<? extends Number> numberType = resolveNumberType(className);
        if (numberType == null) {
            return concatString(attributes, name, value);
        }
        Number number = parseNumber(numberType, value);
        if (number == null) {
            return concatString(attributes, name, value);
        }
        return concatTyped(attributes, name, numberType, number);
    }

    private ImmutableAttributes concatString(ImmutableAttributes attributes, String name, String value) {
        return attributesFactory.concat(attributes, Attribute.of(name, String.class), new CoercingStringValueSnapshot(value, namedObjectInstantiator));
    }

    private <T extends Number> ImmutableAttributes concatTyped(ImmutableAttributes attributes, String name, Class<T> numberType, Number number) {
        // Attribute.of already warned where the attribute was declared, so don't warn again here.
        Attribute<T> attribute = DeprecationLogger.whileDisabled(() -> Attribute.of(name, numberType));
        return attributesFactory.concat(attributes, attribute, numberType.cast(number));
    }

    /**
     * Returns the {@link Number} type with the given name, or null if it isn't visible
     * to this class's classloader or isn't a {@code Number}.
     */
    private static @Nullable Class<? extends Number> resolveNumberType(String className) {
        Class<?> type;
        try {
            type = Class.forName(className, false, DesugaringAttributeContainerSerializer.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            return null;
        }
        if (Number.class.isAssignableFrom(type)) {
            return type.asSubclass(Number.class);
        }
        return null;
    }

    /**
     * Reconstructs a {@link Number} of the given concrete type from its {@link Number#toString()} form,
     * mirroring {@link #write}, or returns null if it can't. Uses the type's {@code valueOf(String)}
     * factory when present (covers {@code Byte}, {@code Short}, {@code Integer}, {@code Long},
     * {@code Float}, {@code Double}) and falls back to a {@code (String)} constructor (covers
     * {@code BigInteger}, {@code BigDecimal}).
     */
    private static <T extends Number> @Nullable T parseNumber(Class<T> numberType, String value) {
        Method valueOfMethod = findValueOfMethodForType(numberType);
        if (valueOfMethod != null) {
            try {
                return numberType.cast(valueOfMethod.invoke(null, value));
            } catch (ReflectiveOperationException e) {
                return null;
            }
        }

        try {
            return numberType.getConstructor(String.class).newInstance(value);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static @Nullable Method findValueOfMethodForType(Class<?> numberType) {
        try {
            Method valueOf = numberType.getMethod("valueOf", String.class);
            boolean usable = Modifier.isStatic(valueOf.getModifiers()) && numberType.isAssignableFrom(valueOf.getReturnType());
            return usable ? valueOf : null;
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

}
