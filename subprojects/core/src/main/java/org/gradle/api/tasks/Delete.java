/*
 * Copyright 2010 the original author or authors.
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

package org.gradle.api.tasks;

import org.gradle.api.Incubating;
import org.gradle.api.Project;
import org.gradle.api.file.DeleteSpec;
import org.gradle.api.file.FileCollection;
import org.gradle.api.internal.ConventionTask;
import org.gradle.internal.file.Deleter;
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.NotToBeReplacedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
import org.gradle.work.DisableCachingByDefault;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.util.Set;

/**
 * <p>Deletes files or directories. Example:</p>
 * <pre class='autoTested'>
 * task makePretty(type: Delete) {
 *   delete 'uglyFolder', 'uglyFile'
 *   followSymlinks = true
 * }
 * </pre>
 *
 * Be default symlinks will not be followed when deleting files. To change this behavior call
 * {@link Delete#setFollowSymlinks(boolean)} with true. On systems that do not support symlinks,
 * this will have no effect.
 * @since 0.9
 */
@DisableCachingByDefault(because = "Deletion cannot be cached")
@SuppressWarnings("this-escape")
public abstract class Delete extends ConventionTask implements DeleteSpec {

    /**
     * Creates a new {@code Delete} task.
     *
     * @since 0.9
     */
    public Delete() {
        getParameters().getFollowSymlinks().convention(false);
    }

    /**
     * The configurable state of this task, in its lazy form.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public abstract DeleteParameters getParameters();

    /**
     * Clean.
     *
     * @since 0.9
     */
    @TaskAction
    protected void clean() throws IOException {
        boolean didWork = false;
        boolean followSymlinks = getParameters().getFollowSymlinks().get();
        for (File path : getParameters().getTargetFiles()) {
            didWork |= getDeleter().deleteRecursively(path, followSymlinks);
        }
        setDidWork(didWork);
    }

    /**
     * Returns the resolved set of files which will be deleted by this task.
     *
     * @return The files. Never returns null.
     * @since 0.9
     */
    @Destroys
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.targetFiles")
    public FileCollection getTargetFiles() {
        return getParameters().getTargetFiles();
    }

    /**
     * Returns the set of files which will be deleted by this task.
     *
     * @return The files. Never returns null.
     * @since 0.9
     */
    @Internal
    @NotToBeReplacedByLazyProperty(because = "Should be deprecated, users should use getTargetFiles()", willBeDeprecated = true)
    public Set<Object> getDelete() {
        return getParameters().getTargetFiles().getFrom();
    }

    /**
     * Sets the files to be deleted by this task.
     *
     * @param targets A set of any type of object accepted by {@link Project#files(Object...)}
     * @since 4.0
     */
    public void setDelete(Set<Object> targets) {
        getParameters().getTargetFiles().setFrom(targets);
    }

    /**
     * Sets the files to be deleted by this task.
     *
     * @param target Any type of object accepted by {@link Project#files(Object...)}
     * @since 0.9
     */
    public void setDelete(Object target) {
        getParameters().getTargetFiles().setFrom(target);
    }

    /**
     * Returns if symlinks should be followed when doing a delete.
     *
     * @return true if symlinks will be followed.
     * @since 2.13
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.followSymlinks")
    public boolean isFollowSymlinks() {
        return getParameters().getFollowSymlinks().get();
    }

    /**
     * Set if symlinks should be followed. If the platform doesn't support symlinks, then this will have no effect.
     *
     * @param followSymlinks if symlinks should be followed.
     */
    @Override
    public void setFollowSymlinks(boolean followSymlinks) {
        getParameters().getFollowSymlinks().set(followSymlinks);
    }

    /**
     * Adds some files to be deleted by this task. The given targets are evaluated as per {@link Project#files(Object...)}.
     *
     * @param targets Any type of object accepted by {@link Project#files(Object...)}
     */
    @Override
    public Delete delete(@Nullable Object... targets) {
        getParameters().getTargetFiles().from(targets);
        return this;
    }

    @Inject
    protected abstract Deleter getDeleter();
}
