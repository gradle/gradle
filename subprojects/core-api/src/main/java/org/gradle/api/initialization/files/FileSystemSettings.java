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

package org.gradle.api.initialization.files;

import org.gradle.api.Incubating;
import org.gradle.api.initialization.Settings;
import org.gradle.api.provider.SetProperty;

/**
 * Configures how Gradle reads the file system for this build.
 *
 * <p>Obtained via {@link Settings#getFileSystem()} or {@link Settings#fileSystem(org.gradle.api.Action)}.</p>
 *
 * <p>When Gradle scans the file system for file collections (copy, archive, file trees, etc.), it
 * skips the files that match its default excludes: common version-control files such as
 * <code>**&#47;.git</code> and OS metadata such as <code>**&#47;.DS_Store</code>.
 * The default excludes of a build are Gradle's built-in patterns plus the
 * {@linkplain #getExcludedPatterns() excluded patterns}, minus the
 * {@linkplain #getIncludedPatterns() included patterns}.</p>
 *
 * <p>Gradle reads both properties when the settings script has run, before it calls
 * {@link org.gradle.api.invocation.Gradle#settingsEvaluated(org.gradle.api.Action) Gradle.settingsEvaluated}
 * actions. They cannot be changed afterwards, so set them earlier:</p>
 * <ul>
 *     <li>In an init script, use
 *     {@link org.gradle.api.invocation.Gradle#beforeSettings(org.gradle.api.Action) Gradle.beforeSettings}.
 *     The settings script runs later and can still replace the patterns.</li>
 *     <li>In a settings plugin, set them when the plugin is applied. To use a value that the settings
 *     script configures later, add its provider, for example
 *     <code>excludedPatterns.addAll(extension.getPatterns())</code>.</li>
 * </ul>
 *
 * @since 9.10.0
 */
@Incubating
public interface FileSystemSettings {

    /**
     * The Ant-style patterns to exclude by default, on top of Gradle's built-in default excludes.
     *
     * <pre>
     * fileSystem {
     *     excludedPatterns.add("**&#47;node_modules")
     * }
     * </pre>
     *
     * @since 9.10.0
     */
    SetProperty<String> getExcludedPatterns();

    /**
     * The default excludes to switch off, so that Gradle sees the files they match.
     *
     * <p>Each entry names one default exclude by its exact text, for example the built-in
     * <code>**&#47;.gitignore</code>. An entry also switches off the same
     * {@linkplain #getExcludedPatterns() excluded pattern}.</p>
     *
     * <pre>
     * fileSystem {
     *     includedPatterns.add("**&#47;.gitignore")
     * }
     * </pre>
     *
     * @since 9.10.0
     */
    SetProperty<String> getIncludedPatterns();
}
