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

package org.gradle.kotlin.dsl

import org.gradle.api.artifacts.dsl.DependencyHandler
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import spock.lang.Issue


class KotlinDependencyExtensionsTest {

    private
    val extensions = Class.forName("org.gradle.kotlin.dsl.KotlinDependencyExtensionsKt")

    private
    val dependencies = mock<DependencyHandler>()

    @Test
    fun `kotlin returns the notation as a String`() {
        val withVersion: String = dependencies.kotlin("reflect", "2.0.0")
        val withoutVersion: String = dependencies.kotlin("reflect")

        assertThat(withVersion, equalTo("org.jetbrains.kotlin:kotlin-reflect:2.0.0"))
        assertThat(withoutVersion, equalTo("org.jetbrains.kotlin:kotlin-reflect"))
    }

    @Test
    fun `embeddedKotlin returns the notation as a String`() {
        val notation: String = dependencies.embeddedKotlin("reflect")

        assertThat(notation, equalTo("org.jetbrains.kotlin:kotlin-reflect:$embeddedKotlinVersion"))
    }

    @Issue("https://github.com/gradle/gradle/issues/12172")
    @Test
    fun `plugins compiled against the Any signature of kotlin still link`() {
        val kotlin = extensions.methods.single {
            it.name == "kotlin" && it.returnType == Any::class.java && it.parameterTypes.first() == DependencyHandler::class.java
        }
        val kotlinDefault = extensions.methods.single {
            it.name == "kotlin\$default" && it.returnType == Any::class.java && it.parameterTypes.first() == DependencyHandler::class.java
        }

        assertThat(
            kotlin.invoke(null, dependencies, "reflect", "2.0.0"),
            equalTo<Any>("org.jetbrains.kotlin:kotlin-reflect:2.0.0")
        )
        assertThat(
            kotlin.invoke(null, dependencies, "reflect", null),
            equalTo<Any>("org.jetbrains.kotlin:kotlin-reflect")
        )
        assertThat(
            kotlinDefault.invoke(null, dependencies, "reflect", null, 2, null),
            equalTo<Any>("org.jetbrains.kotlin:kotlin-reflect")
        )
    }

    @Issue("https://github.com/gradle/gradle/issues/12172")
    @Test
    fun `plugins compiled against the Any signature of embeddedKotlin still link`() {
        val embeddedKotlin = extensions.methods.single {
            it.name == "embeddedKotlin" && it.returnType == Any::class.java && it.parameterTypes.first() == DependencyHandler::class.java
        }

        assertThat(
            embeddedKotlin.invoke(null, dependencies, "reflect"),
            equalTo<Any>("org.jetbrains.kotlin:kotlin-reflect:$embeddedKotlinVersion")
        )
    }
}
