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
 * <p>
 * Obtained via {@link Settings#getFileSystem()} or {@link Settings#fileSystem(org.gradle.api.Action)}.
 * <p>
 * Gradle skips excluded files during certain operations, such as copying or archiving files. The
 * patterns that determine which files are excluded are Gradle's default excludes, minus the
 * {@linkplain #getDisabledDefaultExcludePatterns() disabled default excludes}, plus the
 * {@linkplain #getExcludedPatterns() excluded patterns}. Excludes configured by one build may
 * affect other builds in the same composite.
 *
 * @since 9.10.0
 */
@Incubating
public interface FileSystemSettings {

    /**
     * The default excludes to disable, so that Gradle no longer skips the files they match. Cannot
     * be modified after settings have been evaluated.
     * <p>
     * Each entry must be the exact text of a default exclude. A directory has two patterns. Disable
     * both patterns to prevent the files in the directory from being excluded:
     *
     * <pre>
     * fileSystem {
     *     disabledDefaultExcludePatterns.addAll("**&#47;.git", "**&#47;.git&#47;**")
     * }
     * </pre>
     * <p>
     * The default excludes are:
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
     * @since 9.10.0
     */
    SetProperty<String> getDisabledDefaultExcludePatterns();

    /**
     * The additional patterns to exclude, on top of Gradle's default excludes. Cannot be modified
     * after settings have been evaluated.
     *
     * <pre>
     * fileSystem {
     *     excludedPatterns.add("**&#47;*.log")
     *     excludedPatterns.add("**&#47;node_modules&#47;**")
     * }
     * </pre>
     *
     * @since 9.10.0
     */
    SetProperty<String> getExcludedPatterns();

}
