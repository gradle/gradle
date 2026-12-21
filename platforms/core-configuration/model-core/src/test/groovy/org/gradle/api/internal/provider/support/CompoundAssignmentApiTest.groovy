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

package org.gradle.api.internal.provider.support

import org.gradle.api.provider.HasMultipleValues
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Provider
import spock.lang.Specification

import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Compiled Groovy code may reference these internal classes and methods, and the binary compatibility check does not cover them.
 * Class names are strings on purpose, to catch renames.
 */
class CompoundAssignmentApiTest extends Specification {

    def "Object has compound assignment extensions"() {
        given:
        def extensions = Class.forName("org.gradle.api.internal.provider.support.CompoundAssignmentExtensions")

        expect:
        assertExtensionMethod(extensions, CompoundAssignmentTransformer.FOR_COMPOUND_ASSIGNMENT_METHOD_NAME, Object, Object)
        assertExtensionMethod(extensions, CompoundAssignmentTransformer.TO_ASSIGNMENT_RESULT_METHOD_NAME, Object, Object)
    }

    def "HasMultipleValues has compound assignment stand-in"() {
        given:
        def extensions = Class.forName("org.gradle.api.internal.provider.CollectionPropertyExtensions")
        def standIn = Class.forName("org.gradle.api.internal.provider.CollectionPropertyCompoundAssignmentStandIn")

        expect:
        assertExtensionMethod(extensions, CompoundAssignmentTransformer.FOR_COMPOUND_ASSIGNMENT_METHOD_NAME, HasMultipleValues, standIn)
        assertPlus(standIn, Iterable, Provider)
        assertPlus(standIn, Object[], Provider)
        assertPlus(standIn, Provider, Provider)
        assertPlus(standIn, Object, Provider)
    }

    def "MapProperty has compound assignment stand-in"() {
        given:
        def extensions = Class.forName("org.gradle.api.internal.provider.MapPropertyExtensions")
        def standIn = Class.forName("org.gradle.api.internal.provider.MapPropertyCompoundAssignmentStandIn")

        expect:
        assertExtensionMethod(extensions, CompoundAssignmentTransformer.FOR_COMPOUND_ASSIGNMENT_METHOD_NAME, MapProperty, standIn)
        assertPlus(standIn, Map, Provider)
        assertPlus(standIn, Provider, Provider)
    }

    private static void assertExtensionMethod(Class<?> extensions, String name, Class<?> receiverType, Class<?> returnType) {
        Method method = extensions.getDeclaredMethod(name, receiverType)
        assert Modifier.isStatic(method.modifiers)
        assert Modifier.isPublic(method.modifiers)
        assert method.returnType == returnType
    }

    private static void assertPlus(Class<?> standIn, Class<?> rhsType, Class<?> returnType) {
        Method method = standIn.getDeclaredMethod("plus", rhsType)
        assert !Modifier.isStatic(method.modifiers)
        assert Modifier.isPublic(method.modifiers)
        assert method.returnType == returnType
    }
}
