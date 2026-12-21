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

package org.gradle.internal.cc.impl.serialization.codecs

import org.gradle.internal.cc.base.exceptions.ConfigurationCacheError
import org.gradle.internal.deprecation.DeprecationLogger
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class CombinatorsTest : AbstractUserTypeCodecTest() {
    @Test
    fun `throws if collection reports invalid size`() {
        class BrokenList : ArrayList<String>() {
            override val size: Int
                get() = 0
        }

        val brokenList = BrokenList().apply {
            add("some value")
        }

        assertThrows<ConfigurationCacheError> {
            DeprecationLogger.whileDisabled {
                configurationCacheRoundtripOf(brokenList)
            }
        }
    }

    @Test
    fun `throws if map collection reports invalid size`() {
        class BrokenMap : HashMap<String, String>() {
            @Suppress("PROPERTY_HIDES_JAVA_FIELD")
            override val size: Int
                get() = 0
        }

        val brokenList = BrokenMap().apply {
            put("some", "value")
        }

        assertThrows<ConfigurationCacheError> {
            DeprecationLogger.whileDisabled {
                configurationCacheRoundtripOf(brokenList)
            }
        }
    }
}
