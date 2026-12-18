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

package org.gradle.api.plugins.quality;

import org.gradle.api.Incubating;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.SourceTaskParameters;
import org.gradle.jvm.toolchain.JavaLauncher;

/**
 * The lazy form of the configurable state of an {@link AbstractCodeQualityTask}.
 *
 * @since 10.0.0
 */
@Incubating
@ManagedType
public interface AbstractCodeQualityTaskParameters extends SourceTaskParameters {

    /**
     * Whether the build should continue when the verifications performed by the task fail.
     *
     * @see AbstractCodeQualityTask#getIgnoreFailures()
     * @since 10.0.0
     */
    Property<Boolean> getIgnoreFailures();

    /**
     * The Java launcher used to start the worker process.
     *
     * <p>The same object as {@link AbstractCodeQualityTask#getJavaLauncher()}.</p>
     *
     * @since 10.0.0
     */
    Property<JavaLauncher> getJavaLauncher();

    /**
     * The minimum heap size for the worker process.
     *
     * <p>The same object as {@link AbstractCodeQualityTask#getMinHeapSize()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getMinHeapSize();

    /**
     * The maximum heap size for the worker process.
     *
     * <p>The same object as {@link AbstractCodeQualityTask#getMaxHeapSize()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getMaxHeapSize();
}
