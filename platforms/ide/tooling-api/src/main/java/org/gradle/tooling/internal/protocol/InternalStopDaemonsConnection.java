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

package org.gradle.tooling.internal.protocol;

import org.jspecify.annotations.NullMarked;

/**
 * Mixed into a provider connection, to allow stopping all daemons of the provider's Gradle version.
 *
 * <p>DO NOT CHANGE THIS INTERFACE - it is part of the cross-version protocol.
 *
 * <p>Consumer compatibility: This interface is used by all consumer versions from 9.10.</p>
 * <p>Provider compatibility: This interface is implemented by all provider versions from 9.10.</p>
 *
 * @since 9.10.0
 * @see ConnectionVersion4
 */
@NullMarked
public interface InternalStopDaemonsConnection extends InternalProtocolInterface {

    /**
     * Stops all running daemons of the provider's Gradle version that use the daemon registry
     * determined by the given parameters.
     *
     * @throws InternalBuildCancelledException if cancellation is requested before all daemons have been stopped
     * @since 9.10.0
     */
    void stopDaemons(InternalCancellationToken cancellationToken, BuildParameters parameters);
}
