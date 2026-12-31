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

package org.gradle.execution.taskgraph;

import org.gradle.api.internal.TaskInternal;
import org.gradle.internal.service.scopes.EventScope;
import org.gradle.internal.service.scopes.Scope;

/**
 * Gets each task after it ran or was avoided, with its final state.
 *
 * <p>Unlike {@code TaskExecutionListener}, a listener of this type does not change how the task actions run.</p>
 */
@EventScope(Scope.Build.class)
public interface TaskFinishedListener {

    /**
     * Called after the task ran or was avoided, also when it failed. The outcome and the failure are in {@link TaskInternal#getState()}.
     * Can be called from several threads at the same time.
     *
     * <p>Must not throw. A failure is not turned into a failure of the task, as listening must not change the outcome of the build.</p>
     */
    void taskFinished(TaskInternal task);
}
