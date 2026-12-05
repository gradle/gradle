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

package org.gradle.internal.extensibility;

import groovy.lang.Closure;
import groovy.lang.DelegatesTo;
import org.gradle.api.tasks.TaskParameters;
import org.gradle.util.internal.ConfigureUtil;

/**
 * Groovy extension methods for {@link TaskParameters}.
 */
@SuppressWarnings("unused")
public class TaskParametersExtensions {

    /**
     * Configures the parameters of a task with a closure: {@code task.parameters.configure { ... }}.
     *
     * <p>The closure delegates to the parameters object first, so a name that the parameters type declares binds to it.</p>
     */
    public static <T extends TaskParameters> T configure(
        @DelegatesTo.Target T self,
        @DelegatesTo(strategy = Closure.DELEGATE_FIRST) Closure<?> action
    ) {
        return ConfigureUtil.configureSelf(action, self);
    }
}
