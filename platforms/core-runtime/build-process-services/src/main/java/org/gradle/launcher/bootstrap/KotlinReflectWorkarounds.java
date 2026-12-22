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
package org.gradle.launcher.bootstrap;

public final class KotlinReflectWorkarounds {

    private static final String USE_K1_IMPLEMENTATION = "kotlin.reflect.jvm.useK1Implementation";

    private KotlinReflectWorkarounds() {
    }

    /**
     * The new kotlin-reflect implementation sees no supertypes and no inherited members on synthetic classes,
     * which includes the classes that Gradle generates. See https://youtrack.jetbrains.com/issue/KT-92822.
     * kotlin-reflect reads the property only once, so call this before the first use of kotlin-reflect in the process.
     */
    public static void useK1Implementation() {
        if (System.getProperty(USE_K1_IMPLEMENTATION) == null) {
            System.setProperty(USE_K1_IMPLEMENTATION, "true");
        }
    }
}
