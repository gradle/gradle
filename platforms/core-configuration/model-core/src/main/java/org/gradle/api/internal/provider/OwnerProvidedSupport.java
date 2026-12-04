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

package org.gradle.api.internal.provider;

import org.gradle.internal.UncheckedException;
import org.gradle.internal.state.ModelObject;
import org.jspecify.annotations.Nullable;

import java.io.Serializable;
import java.lang.reflect.Field;

/**
 * Fills the slots of a parameters object that Gradle cannot create itself.
 *
 * <p>A slot is an abstract getter annotated with
 * {@link org.gradle.internal.instrumentation.api.annotations.ProvidedByOwner}.
 * The owner creates the object, usually in its constructor, and hands it over.
 * The slot is a field of the generated class, so the configuration cache stores it with the parameters object.</p>
 */
public final class OwnerProvidedSupport {

    /**
     * Creates the value of a slot on each read, for an eager getter that returns a new object on each call.
     * Serializable, so that the configuration cache can store it.
     */
    public interface PerCall<T> extends Serializable {
        T create();
    }

    private enum NullValue {
        INSTANCE
    }

    private OwnerProvidedSupport() {
    }

    /**
     * Puts the object into the slot. The owner may hand over a new object later, for example from an eager setter.
     */
    public static void handOver(Object parameters, String propertyName, @Nullable Object value) {
        setSlot(parameters, propertyName, value == null ? NullValue.INSTANCE : value);
    }

    public static <T> void handOverPerCall(Object parameters, String propertyName, PerCall<T> factory) {
        setSlot(parameters, propertyName, factory);
    }

    @Nullable
    public static Object valueOf(@Nullable Object slot, Object parameters, String propertyName) {
        if (slot == null) {
            throw new IllegalStateException(String.format("Cannot query %s before its owner has created it.", describe(parameters, propertyName)));
        }
        if (slot == NullValue.INSTANCE) {
            return null;
        }
        if (slot instanceof PerCall) {
            return ((PerCall<?>) slot).create();
        }
        return slot;
    }

    private static void setSlot(Object parameters, String propertyName, Object value) {
        // The name of the field that the class generator adds for the slot, see AsmBackedClassGenerator.propFieldName
        String fieldName = "__" + propertyName + "__";
        for (Class<?> type = parameters.getClass(); type != null; type = type.getSuperclass()) {
            Field field;
            try {
                field = type.getDeclaredField(fieldName);
            } catch (NoSuchFieldException e) {
                continue;
            }
            if (field.getType() != Object.class) {
                break;
            }
            try {
                field.setAccessible(true);
                field.set(parameters, value);
                return;
            } catch (IllegalAccessException e) {
                throw UncheckedException.throwAsUncheckedException(e);
            }
        }
        throw new IllegalArgumentException(String.format("%s is not a slot that the owner fills. Its getter needs @ProvidedByOwner.", describe(parameters, propertyName)));
    }

    private static String describe(Object parameters, String propertyName) {
        String owner = parameters instanceof ModelObject && ((ModelObject) parameters).getModelIdentityDisplayName() != null
            ? ((ModelObject) parameters).getModelIdentityDisplayName().getDisplayName()
            : parameters.getClass().getSimpleName();
        return String.format("'%s' of %s", propertyName, owner);
    }
}
