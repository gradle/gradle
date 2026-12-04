@file:Incubating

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

import org.gradle.api.Action
import org.gradle.api.Incubating
import org.gradle.api.InvalidUserCodeException
import org.gradle.api.plugins.ExtensionAware
import org.gradle.process.JavaForkParameters
import org.gradle.testing.jacoco.plugins.JacocoTaskExtensionParameters


/**
 * The lazy form of the JaCoCo extension of the task, which the "jacoco" plugin adds.
 *
 * ```kotlin
 * tasks.test {
 *     parameters.jacoco.destinationFile = layout.buildDirectory.file("jacoco/custom.exec")
 * }
 * ```
 *
 * @since 10.0.0
 */
@get:Incubating
val JavaForkParameters.jacoco: JacocoTaskExtensionParameters
    get() = (this as? ExtensionAware)?.extensions?.findByType(JacocoTaskExtensionParameters::class.java)
        ?: throw InvalidUserCodeException("Cannot get 'jacoco' of $this. The 'jacoco' plugin adds it at configuration time to each task it applies to. With the configuration cache it is not available at execution time.")


/**
 * Configures the lazy form of the JaCoCo extension of the task, which the "jacoco" plugin adds.
 *
 * @since 10.0.0
 */
@Incubating
fun JavaForkParameters.jacoco(action: Action<in JacocoTaskExtensionParameters>) {
    action.execute(jacoco)
}
