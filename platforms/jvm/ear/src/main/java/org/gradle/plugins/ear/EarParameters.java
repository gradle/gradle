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

package org.gradle.plugins.ear;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.CopySpec;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.internal.instrumentation.api.annotations.ProvidedByOwner;
import org.gradle.jvm.tasks.JarParameters;
import org.gradle.plugins.ear.descriptor.DeploymentDescriptorParameters;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of an {@link Ear} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface EarParameters extends JarParameters {

    /**
     * The name of the library directory in the EAR file.
     *
     * @see Ear#getLibDirName()
     * @since 10.0.0
     */
    Property<String> getLibDirName();

    /**
     * Whether the deployment descriptor is generated.
     *
     * <p>The same object as {@link Ear#getGenerateDeploymentDescriptor()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getGenerateDeploymentDescriptor();

    /**
     * The application directory.
     *
     * <p>The same object as {@link Ear#getAppDirectory()}.</p>
     *
     * @since 10.0.0
     */
    DirectoryProperty getAppDirectory();

    /**
     * The content of the library directory of the archive.
     *
     * <p>Behaves as {@link Ear#getLib()}: each call adds and returns a new child {@code CopySpec} of the library directory.</p>
     *
     * @since 10.0.0
     */
    @ProvidedByOwner
    CopySpec getLib();

    /**
     * Adds content to the library directory of the archive.
     *
     * @see Ear#lib(Action)
     * @since 10.0.0
     */
    default void lib(Action<? super CopySpec> action) {
        action.execute(getLib());
    }

    /**
     * The deployment descriptor of the task.
     *
     * <p>The values of {@link Ear#getDeploymentDescriptor()} once the task has a deployment descriptor.
     * Setting a value here does not give the task a deployment descriptor: {@link #deploymentDescriptor(Action)} does.</p>
     *
     * @since 10.0.0
     */
    DeploymentDescriptorParameters getDeploymentDescriptor();

    /**
     * Configures the deployment descriptor of the task. Creates the deployment descriptor of the task if it has none,
     * as {@link Ear#deploymentDescriptor(Action)} does.
     *
     * @since 10.0.0
     */
    default void deploymentDescriptor(Action<? super DeploymentDescriptorParameters> action) {
        Ear.createDeploymentDescriptorFor(this);
        action.execute(getDeploymentDescriptor());
    }
}
