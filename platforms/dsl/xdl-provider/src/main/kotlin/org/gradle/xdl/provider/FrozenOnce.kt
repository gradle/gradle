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

package org.gradle.xdl.provider

/**
 * A slot that [freeze] sets once, and that any thread reads with no lock. A read of [value] gives null before the
 * freeze, and after it the value, with every write made before the freeze.
 */
internal class FrozenOnce<T : Any>(private val alreadyFrozenMessage: String) {

    @Volatile
    var value: T? = null
        private set

    /**
     * Freezes the slot with [value].
     *
     * @throws IllegalStateException when the slot is frozen already, with [alreadyFrozenMessage] as its message.
     */
    fun freeze(value: T) {
        check(this.value == null) { alreadyFrozenMessage }
        this.value = value
    }
}
