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

package org.gradle.internal.file;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import org.apache.tools.ant.DirectoryScanner;
import org.gradle.api.tasks.util.internal.DirectoryScannerExcludes;
import org.gradle.api.tasks.util.internal.PatternSpecFactory;
import org.gradle.internal.file.excludes.FileSystemDefaultExcludesListener;
import org.gradle.internal.file.excludes.GradleDefaultExcludes;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;

import java.util.function.UnaryOperator;

/**
 * Owns the patterns of the files that Gradle skips when it reads the file system.
 * <p>
 * All builds, including those run by a {@code GradleBuild} task, share the patterns. Each settings script changes
 * the patterns that the previous scripts left. Every root build, including those in a continuous build, starts from
 * {@link GradleDefaultExcludes}.
 * <p>
 * Until Gradle 10, this class also copies the patterns to Ant's {@link DirectoryScanner}, for Ant code that runs in
 * the build.
 * <p>
 * Callers pass the listener to notify, because scopes below the cross-build session have listeners too.
 */
@ServiceScope(Scope.CrossBuildSession.class)
public class FileSystemExcludesState {

    private ImmutableSet<String> excludes = GradleDefaultExcludes.DEFAULT_EXCLUDES;

    public synchronized ImmutableList<String> getExcludes() {
        return excludes.asList();
    }

    /**
     * Restores the built-in patterns. Users may change the {@link DirectoryScanner} until the next {@link #update}.
     */
    public synchronized void reset(FileSystemDefaultExcludesListener listener) {
        this.excludes = GradleDefaultExcludes.DEFAULT_EXCLUDES;
        DirectoryScannerExcludes.reset(GradleDefaultExcludes.DEFAULT_EXCLUDES);
        notifyListeners(excludes.asList(), listener);
    }

    /**
     * Replaces the patterns with the result of the function. The function receives the existing patterns. Users may
     * not change the {@link DirectoryScanner} after this call.
     */
    public synchronized void update(UnaryOperator<ImmutableSet<String>> change, FileSystemDefaultExcludesListener listener) {
        this.excludes = change.apply(excludes);
        DirectoryScannerExcludes.freeze(excludes);
        notifyListeners(excludes.asList(), listener);
    }

    /**
     * Notifies the listener and the static factory. Must be called while the lock is held, so that parallel builds
     * notify in order.
     */
    private static void notifyListeners(ImmutableList<String> excludes, FileSystemDefaultExcludesListener listener) {
        // Nothing registers the static factory of `new PatternSet()` as a listener, so notify the factory directly.
        PatternSpecFactory.INSTANCE.onDefaultExcludesChanged(excludes);
        listener.onDefaultExcludesChanged(excludes);
    }

}
