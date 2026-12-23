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

package org.gradle.internal.instrumentation.api.upgrades;

import org.gradle.api.problems.ProblemSpec;
import org.gradle.api.problems.Severity;
import org.gradle.internal.instrumentation.api.annotations.CallableKind.InstanceMethod;
import org.gradle.internal.instrumentation.api.annotations.InterceptJvmCalls;
import org.gradle.internal.instrumentation.api.annotations.ParameterKind.Receiver;
import org.gradle.internal.instrumentation.api.annotations.SpecificJvmCallInterceptors;
import org.gradle.internal.instrumentation.api.declarations.InterceptorDeclaration;
import org.gradle.internal.instrumentation.api.types.BytecodeInterceptorType;

/**
 * Rewrites calls to {@code ProblemSpec.severity(Severity)} in plugins compiled against Gradle 9.
 *
 * <p>Gradle 10 removed the method. It had no effect since Gradle 9.6, because the reporting
 * method sets the severity. Kotlin Gradle Plugin 2.2.x and 2.3.x still call it.</p>
 *
 * <p>The Kotlin Multiplatform plugin smoke tests cover this upgrade. One of them fails once no tested
 * Kotlin Gradle Plugin version calls the method: then remove this upgrade.</p>
 */
@SpecificJvmCallInterceptors(
    generatedClassName = InterceptorDeclaration.JVM_BYTECODE_GENERATED_CLASS_NAME_FOR_API_UPGRADES,
    type = BytecodeInterceptorType.BYTECODE_UPGRADE
)
public class ProblemsApiUpgrades {

    @InterceptJvmCalls
    @InstanceMethod
    @SuppressWarnings("unused")
    public static ProblemSpec intercept_severity(@Receiver ProblemSpec spec, Severity severity) {
        return spec;
    }
}
