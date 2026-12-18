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

package org.gradle.api.internal.tasks.compile;

import org.gradle.api.internal.provider.PropertyFactory;
import org.gradle.api.tasks.compile.v2.CompileOptions;
import org.gradle.jvm.toolchain.JavaToolchainSpec;
import org.gradle.jvm.toolchain.internal.SpecificInstallationToolchainSpec;
import org.jspecify.annotations.Nullable;

import java.io.File;

public class JavaCompileExecutableUtils {

    public static @Nullable JavaToolchainSpec getExecutableOverrideToolchainSpec(CompileOptions options, PropertyFactory propertyFactory) {
        return options.getFork().get()
            ? getExecutableOverrideToolchainSpec(options.getForkOptions().getJavaHome().getAsFile().getOrNull(), options.getForkOptions().getExecutable().getOrNull(), propertyFactory)
            : null;
    }

    private static @Nullable JavaToolchainSpec getExecutableOverrideToolchainSpec(@Nullable File customJavaHome, @Nullable String customExecutable, PropertyFactory propertyFactory) {
        if (customJavaHome != null) {
            return SpecificInstallationToolchainSpec.fromJavaHome(propertyFactory, customJavaHome);
        }

        if (customExecutable != null) {
            return SpecificInstallationToolchainSpec.fromJavaExecutable(propertyFactory, customExecutable);
        }

        return null;
    }
}
