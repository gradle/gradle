/*
 * Copyright 2022 the original author or authors.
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

package org.gradle.kotlin.dsl.support

import org.gradle.api.JavaVersion
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.core.IsEqual.equalTo
import org.jetbrains.kotlin.buildtools.api.arguments.enums.JvmTarget as BtaJvmTarget
import org.jetbrains.kotlin.config.JvmTarget
import org.junit.jupiter.api.Test


class KotlinCompilerTest {

    @Test
    fun `Gradle JavaVersion to Kotlin JvmTarget direct conversion`() {
        assertThat(JavaVersion.VERSION_28.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_28))
        assertThat(JavaVersion.VERSION_27.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_27))
        assertThat(JavaVersion.VERSION_26.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_26))
        assertThat(JavaVersion.VERSION_25.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_25))
        assertThat(JavaVersion.VERSION_24.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_24))
        assertThat(JavaVersion.VERSION_23.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_23))
        assertThat(JavaVersion.VERSION_22.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_22))
        assertThat(JavaVersion.VERSION_21.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_21))
        assertThat(JavaVersion.VERSION_20.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_20))
        assertThat(JavaVersion.VERSION_19.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_19))
        assertThat(JavaVersion.VERSION_18.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_18))
        assertThat(JavaVersion.VERSION_17.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_17))
        assertThat(JavaVersion.VERSION_16.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_16))
        assertThat(JavaVersion.VERSION_15.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_15))
        assertThat(JavaVersion.VERSION_14.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_14))
        assertThat(JavaVersion.VERSION_13.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_13))
        assertThat(JavaVersion.VERSION_12.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_12))
        assertThat(JavaVersion.VERSION_11.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_11))
        assertThat(JavaVersion.VERSION_1_10.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_10))
        assertThat(JavaVersion.VERSION_1_9.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_9))
        assertThat(JavaVersion.VERSION_1_8.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_1_8))
    }

    @Test
    fun `Gradle JavaVersion lesser than 8 to Kotlin JvmTarget conversion`() {
        JavaVersion.values().filter { it < JavaVersion.VERSION_1_8 }.forEach { javaVersion ->
            assertThat(javaVersion.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_1_8))
        }
    }

    @Test
    fun `Gradle JavaVersion greater than 27 to Kotlin JvmTarget conversion`() {
        JavaVersion.values().filter { it > JavaVersion.VERSION_27 }.forEach { javaVersion ->
            assertThat("$javaVersion --> ${javaVersion.toKotlinJvmTarget()}", javaVersion.toKotlinJvmTarget(), equalTo(JvmTarget.JVM_28))
        }
    }

    @Test
    fun `Kotlin JvmTarget to Build Tools API JvmTarget conversion`() {
        assertThat(JvmTarget.JVM_1_8.toBuildToolsApiJvmTarget(), equalTo(BtaJvmTarget.JVM1_8))
        assertThat(JvmTarget.JVM_9.toBuildToolsApiJvmTarget(), equalTo(BtaJvmTarget.JVM_9))
        assertThat(JvmTarget.JVM_11.toBuildToolsApiJvmTarget(), equalTo(BtaJvmTarget.JVM_11))
        assertThat(JvmTarget.JVM_17.toBuildToolsApiJvmTarget(), equalTo(BtaJvmTarget.JVM_17))
        assertThat(JvmTarget.JVM_21.toBuildToolsApiJvmTarget(), equalTo(BtaJvmTarget.JVM_21))
        assertThat(JvmTarget.JVM_26.toBuildToolsApiJvmTarget(), equalTo(BtaJvmTarget.JVM_26))
    }
}
