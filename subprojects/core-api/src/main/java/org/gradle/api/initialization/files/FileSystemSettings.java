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
 * Configures how Gradle reads the file system.
 *
 * <p>Obtained via {@link Settings#getFileSystem()} or {@link Settings#fileSystem(org.gradle.api.Action)}.</p>
 *
 * <p>When Gradle scans the file system for file collections (copy, archive, file trees, etc.), it
 * skips the files that match its default excludes: common version-control files such as
 * <code>**&#47;.git</code> and OS metadata such as <code>**&#47;.DS_Store</code>.
 * The default excludes are Gradle's built-in patterns plus the
 * {@linkplain #getExcludedPatterns() excluded patterns}, minus the
 * {@linkplain #getIncludedPatterns() included patterns}.</p>
 *
 * <p>The built-in patterns are:</p>
 * <ul>
 *     <li>Temporary files:
 *     <code>**&#47;*~</code>, <code>**&#47;#*#</code>, <code>**&#47;.#*</code>, <code>**&#47;%*%</code>,
 *     <code>**&#47;._*</code></li>
 *     <li>CVS:
 *     <code>**&#47;CVS</code>, <code>**&#47;CVS&#47;**</code>, <code>**&#47;.cvsignore</code></li>
 *     <li>SCCS:
 *     <code>**&#47;SCCS</code>, <code>**&#47;SCCS&#47;**</code></li>
 *     <li>Visual SourceSafe:
 *     <code>**&#47;vssver.scc</code></li>
 *     <li>Subversion:
 *     <code>**&#47;.svn</code>, <code>**&#47;.svn&#47;**</code></li>
 *     <li>Git:
 *     <code>**&#47;.git</code>, <code>**&#47;.git&#47;**</code>, <code>**&#47;.gitattributes</code>,
 *     <code>**&#47;.gitignore</code>, <code>**&#47;.gitmodules</code></li>
 *     <li>Mercurial:
 *     <code>**&#47;.hg</code>, <code>**&#47;.hg&#47;**</code>, <code>**&#47;.hgignore</code>,
 *     <code>**&#47;.hgsub</code>, <code>**&#47;.hgsubstate</code>, <code>**&#47;.hgtags</code></li>
 *     <li>Bazaar:
 *     <code>**&#47;.bzr</code>, <code>**&#47;.bzr&#47;**</code>, <code>**&#47;.bzrignore</code></li>
 *     <li>macOS:
 *     <code>**&#47;.DS_Store</code></li>
 * </ul>
 *
 * <p>The patterns apply to the build whose settings set them. <code>buildSrc</code>, each included
 * build and a build that a {@link org.gradle.api.tasks.GradleBuild} task runs have their own. To use a pattern in several builds, set it in each of them, or once in an init
 * script with {@link org.gradle.api.invocation.Gradle#beforeSettings(org.gradle.api.Action) Gradle.beforeSettings}.</p>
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
     * <p>Use one of these two forms:</p>
     * <ul>
     *     <li><code>**&#47;&lt;name&gt;</code> for files, for example <code>**&#47;.env</code>.
     *     The name may contain one <code>*</code>, as in <code>**&#47;*.log</code>.</li>
     *     <li><code>**&#47;&lt;name&gt;&#47;**</code> for directories and everything in them, for example
     *     <code>**&#47;node_modules&#47;**</code>.</li>
     * </ul>
     *
     * <pre>
     * fileSystem {
     *     excludedPatterns.add("**&#47;*.log")
     *     excludedPatterns.add("**&#47;node_modules&#47;**")
     * }
     * </pre>
     *
     * <p>Gradle applies the patterns in two places: when it reads a file tree, for example to copy it,
     * and when it checks whether the inputs of a task have changed. A file tree supports all Ant-style
     * patterns and matches them against the path relative to its root. The check for changed inputs
     * looks only at the name of each file or directory. With other forms, the two can disagree:</p>
     * <ul>
     *     <li>A pattern without the leading <code>**&#47;</code>, such as <code>docs&#47;**</code> or
     *     <code>*.log</code>, applies only at the root of a file tree, but the check for changed inputs
     *     applies it at any depth. A task can then stay up-to-date although a file it reads has
     *     changed.</li>
     *     <li>A pattern with several names, such as <code>**&#47;docs&#47;draft.txt</code>, or with a
     *     wildcard in a directory name, such as <code>**&#47;build-*&#47;**</code>, has no effect on the
     *     check for changed inputs. A task can then run again although only excluded files have changed.
     *     The same happens for a directory excluded without the trailing <code>&#47;**</code>.</li>
     * </ul>
     *
     * <p>The outputs of a task keep the files that match these patterns. Gradle checks them for changes and stores them
     * in the build cache.</p>
     *
     * <p>To exclude files by their path, use the <code>exclude</code> method of the task or file tree.</p>
     *
     * @since 9.10.0
     */
    SetProperty<String> getExcludedPatterns();

    /**
     * The default excludes to switch off, so that Gradle sees the files they match.
     *
     * <p>Each entry names one default exclude by its exact text, for example the built-in
     * <code>**&#47;.gitignore</code>. {@link FileSystemSettings} lists the built-in patterns.
     * An entry also switches off the same {@linkplain #getExcludedPatterns() excluded pattern}.</p>
     *
     * <p>A directory has two patterns. To see its files, include both, for example
     * <code>**&#47;.git</code> and <code>**&#47;.git&#47;**</code>.</p>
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
