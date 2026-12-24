/*
 * Copyright 2025 the original author or authors.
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

package org.gradle.internal.declarativedsl.schemaBuidler

import org.gradle.declarative.dsl.model.annotations.HiddenInDefinition
import org.gradle.declarative.dsl.model.annotations.VisibleInDefinition
import org.gradle.internal.declarativedsl.schemaBuilder.DeclarativeDslSchemaBuildingException
import org.gradle.internal.declarativedsl.schemaBuilder.schemaFromTypes
import org.gradle.internal.declarativedsl.schemaUtils.typeFor
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

class SchemaSupertypeMemberVisibilityTest {
    @Test
    fun `hidden supertypes do not contribute members`() {
        val schema = schemaFromTypes(Sub::class, listOf(Sub::class, HiddenSup::class))

        Assertions.assertNotNull(schema.typeFor<Sub>().memberFunctions.find { it.simpleName == Sub::sub.name })
        Assertions.assertTrue(schema.typeFor<Sub>().memberFunctions.none { it.simpleName == HiddenSup::hiddenSup.name })
        Assertions.assertTrue(schema.typeFor<Sub>().memberFunctions.none { it.simpleName == SupSup::supSup.name })
        Assertions.assertTrue(schema.typeFor<Sub>().memberFunctions.none { it.simpleName == HiddenSupSup::hiddenSupSup.name })
    }

    @Test
    fun `a supertype is visible as long as reachable via non-hidden supertypes`() {
        val schema = schemaFromTypes(OtherSub::class, listOf(OtherSub::class, HiddenSup::class))

        Assertions.assertTrue(schema.typeFor<OtherSub>().memberFunctions.none { it.simpleName == HiddenSup::hiddenSup.name })
        Assertions.assertTrue(schema.typeFor<OtherSub>().memberFunctions.any { it.simpleName == SupSup::supSup.name })
    }

    @Test
    fun `a supertype is visible if annotated, even if only reachable via hidden supertypes`() {
        val schema = schemaFromTypes(SubWithVisibleOtherSup::class, listOf(SubWithVisibleOtherSup::class))

        Assertions.assertTrue(schema.typeFor<SubWithVisibleOtherSup>().memberFunctions.none { it.simpleName == HiddenSupWithVisibleOtherSup::hiddenSupWithVisibleOtherSup.name })
        Assertions.assertTrue(schema.typeFor<SubWithVisibleOtherSup>().memberFunctions.any { it.simpleName == VisibleOtherSup::visibleOtherSup.name })
    }

    @Test
    fun `annotating a type as both visible and hidden leads to an error`() {
        val error = Assertions.assertThrows(DeclarativeDslSchemaBuildingException::class.java) { schemaFromTypes(VisibleHiddenSub::class) }

        Assertions.assertEquals(
            """
            |Multiple failures in building the declarative schema:
            |
            |* Conflicting annotations: @VisibleInDefinition and @HiddenInDefinition are present
            |  in class 'org.gradle.internal.declarativedsl.schemaBuidler.VisibleHidden'
            |
            |* Conflicting annotations: @VisibleInDefinition and @HiddenInDefinition are present
            |  in class 'org.gradle.internal.declarativedsl.schemaBuidler.AnotherVisibleHiddenSub'
            """.trimMargin(),
            error.message
        )
    }

    @Test
    fun `annotating a member as both visible and hidden leads to an error`() {
        val error = Assertions.assertThrows(DeclarativeDslSchemaBuildingException::class.java) { schemaFromTypes(VisibleHiddenMember::class, listOf(VisibleHiddenMember::class)) }

        Assertions.assertTrue(
            error.message!!.contains(VisibleInDefinition::class.simpleName!!)
                && error.message!!.contains(HiddenInDefinition::class.simpleName!!)
                && error.message!!.contains(VisibleHiddenMember::class.qualifiedName!!)
        )
    }

    @Test
    fun `a member from a hidden supertype can be exposed with @VisibleInDefinition`() {
        val schema = schemaFromTypes(Sub::class, listOf(Sub::class, HiddenSup::class))

        Assertions.assertNotNull(schema.typeFor<Sub>().memberFunctions.find { it.simpleName == HiddenSup::visibleInHiddenSup.name })
    }

    @Test
    fun `a hidden member from a visible type is not included in the schema`() {
        val schema = schemaFromTypes(OtherSub::class, listOf(OtherSub::class))

        Assertions.assertNotNull(schema.typeFor<OtherSub>().memberFunctions.find { it.simpleName == OtherSub::otherSub.name })
        Assertions.assertNull(schema.typeFor<OtherSub>().memberFunctions.find { it.simpleName == OtherSub::hiddenInOtherSub.name })
    }

    @Test
    fun `directly using a hidden type is not allowed`() {
        val exception = Assertions.assertThrows(DeclarativeDslSchemaBuildingException::class.java) {
            schemaFromTypes(UsesHiddenType::class)
        }

        Assertions.assertEquals("""
            |Type '${HiddenSup::class.qualifiedName}' is a hidden type and cannot be directly used.
            |  Appears as hidden:
            |    - in the supertypes of '${UsesHiddenType::class.qualifiedName}'
            |    - type '${HiddenSup::class.qualifiedName}' is annotated as hidden
            |  Illegal usages:
            |    - referenced from member '${UsesHiddenType::boxOfHidden}'
            |    - referenced from member '${UsesHiddenType::moreHidden}'
            |    - referenced from member '${UsesHiddenType::hidden}'
        """.trimMargin(), exception.message)
    }

    @Test
    fun `using a type that appears as a hidden supertype is not allowed`() {
        val exception = Assertions.assertThrows(DeclarativeDslSchemaBuildingException::class.java) {
            schemaFromTypes(UsesHiddenUnannotatedSupertypeType::class)
        }

        Assertions.assertEquals("""
            |Type '${UnannotatedSupSupSup::class.qualifiedName}' is a hidden type and cannot be directly used.
            |  Appears as hidden:
            |    - in the supertypes of '${OtherSub::class.qualifiedName}'
            |    - in the supertypes of '${Sub::class.qualifiedName}'
            |  Illegal usages:
            |    - in the supertypes of '${UnannotatedBoxOfSupSup::class.qualifiedName}'
            |    - in the supertypes of '${UnannotatedSupSup::class.qualifiedName}'
            |    - referenced from member '${UsesHiddenUnannotatedSupertypeType::unannotatedSupSupSup}'
        """.trimMargin(), exception.message)
    }
}

interface UnannotatedSupSupSup
interface UnannotatedSupSup : UnannotatedSupSupSup
interface UnannotatedBoxOfSupSup : Box<UnannotatedSupSupSup>

@HiddenInDefinition
interface HiddenSupSup {
    fun hiddenSupSup(): String = "".reversed()
}

interface SupSup {
    fun supSup(): String = "".reversed()
}

@HiddenInDefinition
open class HiddenSup : UnannotatedSupSupSup {
    fun hiddenSup(): String = "".reversed()

    @VisibleInDefinition
    fun visibleInHiddenSup(): String = "".reversed()
}

class Sub : HiddenSup() {
    fun sub(): String = "".reversed()
}

class OtherSub : HiddenSup(), SupSup {
    fun otherSub(): String = "".reversed()

    @HiddenInDefinition
    fun hiddenInOtherSub(): String = "".reversed()
}

@VisibleInDefinition
interface VisibleOtherSup {
    fun visibleOtherSup(): String = "".reversed()
}

@HiddenInDefinition
interface HiddenSupWithVisibleOtherSup : VisibleOtherSup {
    fun hiddenSupWithVisibleOtherSup(): String = "".reversed()
}

class SubWithVisibleOtherSup : HiddenSupWithVisibleOtherSup

@HiddenInDefinition
@VisibleInDefinition
interface VisibleHidden

interface VisibleHiddenSub : VisibleHidden {
    fun another(): AnotherVisibleHiddenSub
}

@HiddenInDefinition
@VisibleInDefinition
interface AnotherVisibleHiddenSub : VisibleHidden

class VisibleHiddenMember {
    @HiddenInDefinition
    @VisibleInDefinition
    fun visibleHiddenMember(): String = "".reversed()
}

interface Box<T>

abstract class UsesHiddenType : HiddenSup() {
    abstract val hidden: HiddenSup
    abstract fun moreHidden(h: HiddenSup): HiddenSup
    abstract fun boxOfHidden(): Box<HiddenSup>
}

interface UsesHiddenUnannotatedSupertypeType {
    val unannotatedSupSupSup: UnannotatedSupSupSup
    val unannotatedSupSup: UnannotatedSupSup
    val unannotatedBoxOfSupSup: UnannotatedBoxOfSupSup
    val sub: Sub
    val otherSub: OtherSub
}
