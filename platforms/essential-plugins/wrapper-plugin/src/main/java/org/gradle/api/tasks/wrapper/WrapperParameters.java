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

package org.gradle.api.tasks.wrapper;

import org.gradle.api.Incubating;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.TaskParameters;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link Wrapper} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface WrapperParameters extends TaskParameters {

    /**
     * The file to write the Unix script to. The Windows script is written next to it.
     *
     * @see Wrapper#getScriptFile()
     * @since 10.0.0
     */
    RegularFileProperty getScriptFile();

    /**
     * The file to write the wrapper JAR file to. The properties file is written next to it.
     *
     * @see Wrapper#getJarFile()
     * @since 10.0.0
     */
    RegularFileProperty getJarFile();

    /**
     * The requested Gradle version, as given to {@link Wrapper#setGradleVersion(String)}.
     * It may be a label such as {@code latest}. {@link Wrapper#getGradleVersion()} returns the resolved version.
     * When it has no value, the current Gradle version is used.
     *
     * @see Wrapper#getGradleVersion()
     * @since 10.0.0
     */
    Property<String> getGradleVersion();

    /**
     * The type of the Gradle distribution to be used by the wrapper.
     * By convention, the type of the distribution URL of an existing {@code gradle-wrapper.properties}, unless {@link #getDistributionUrl()} has a value.
     *
     * @see Wrapper#getDistributionType()
     * @since 10.0.0
     */
    Property<Wrapper.DistributionType> getDistributionType();

    /**
     * The URL to download the Gradle distribution from.
     * When it has no value, {@link Wrapper#getDistributionUrl()} computes it from the Gradle version and the distribution type.
     *
     * @see Wrapper#getDistributionUrl()
     * @since 10.0.0
     */
    Property<String> getDistributionUrl();

    /**
     * The SHA-256 hash sum of the Gradle distribution.
     *
     * @see Wrapper#getDistributionSha256Sum()
     * @since 10.0.0
     */
    Property<String> getDistributionSha256Sum();

    /**
     * The base to which the distribution path is relative. By convention, the value of an existing {@code gradle-wrapper.properties}.
     *
     * @see Wrapper#getDistributionBase()
     * @since 10.0.0
     */
    Property<Wrapper.PathBase> getDistributionBase();

    /**
     * The path to the unzipped distribution, relative to the distribution base. By convention, the value of an existing {@code gradle-wrapper.properties}.
     *
     * @see Wrapper#getDistributionPath()
     * @since 10.0.0
     */
    Property<String> getDistributionPath();

    /**
     * The base to which the archive path is relative. By convention, the value of an existing {@code gradle-wrapper.properties}.
     *
     * @see Wrapper#getArchiveBase()
     * @since 10.0.0
     */
    Property<Wrapper.PathBase> getArchiveBase();

    /**
     * The path to the downloaded distribution archive, relative to the archive base. By convention, the value of an existing {@code gradle-wrapper.properties}.
     *
     * @see Wrapper#getArchivePath()
     * @since 10.0.0
     */
    Property<String> getArchivePath();

    /**
     * The network timeout in milliseconds that the wrapper uses.
     *
     * @see Wrapper#getNetworkTimeout()
     * @since 10.0.0
     */
    Property<Integer> getNetworkTimeout();

    /**
     * The number of download retries of the wrapper.
     *
     * @see Wrapper#getRetries()
     * @since 10.0.0
     */
    Property<Integer> getRetries();

    /**
     * The initial back off in milliseconds between retries of the wrapper.
     *
     * @see Wrapper#getRetryBackOffMs()
     * @since 10.0.0
     */
    Property<Integer> getRetryBackOffMs();

    /**
     * Whether the wrapper validates the distribution URL.
     *
     * @see Wrapper#getValidateDistributionUrl()
     * @since 10.0.0
     */
    Property<Boolean> getValidateDistributionUrl();
}
