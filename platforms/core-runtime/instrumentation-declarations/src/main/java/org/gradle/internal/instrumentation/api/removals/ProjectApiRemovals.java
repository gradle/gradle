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

package org.gradle.internal.instrumentation.api.removals;

import org.codehaus.groovy.runtime.DefaultGroovyMethods;
import org.gradle.api.Project;
import org.gradle.api.internal.project.RemovedGetPropertiesAccess;
import org.gradle.internal.instrumentation.api.annotations.CallableKind.StaticMethod;
import org.gradle.internal.instrumentation.api.annotations.InterceptJvmCalls;
import org.gradle.internal.instrumentation.api.annotations.SpecificJvmCallInterceptors;
import org.gradle.internal.instrumentation.api.declarations.InterceptorDeclaration;

import java.util.Map;

/**
 * Fails statically compiled Groovy code that reads {@code properties} or calls {@code getProperties()} on a project.
 *
 * <p>Gradle 10 removed {@code Project.getProperties()}. The Groovy compiler then binds such a call to
 * {@link DefaultGroovyMethods#getProperties(Object)}, which returns the bean properties of the project.
 * This interceptor throws the removal error for a project and calls the Groovy method for any other object.</p>
 *
 * <p>Dynamic Groovy code reaches the {@code getProperties()} method of the project, which throws the same error.</p>
 */
@SpecificJvmCallInterceptors(generatedClassName = InterceptorDeclaration.JVM_BYTECODE_GENERATED_CLASS_NAME_FOR_API_REMOVALS)
public class ProjectApiRemovals {

    @InterceptJvmCalls
    @StaticMethod(ofClass = DefaultGroovyMethods.class)
    @SuppressWarnings({"unused", "rawtypes"})
    public static Map intercept_getProperties(Object self) {
        if (self instanceof Project) {
            throw RemovedGetPropertiesAccess.failure();
        }
        return DefaultGroovyMethods.getProperties(self);
    }
}
