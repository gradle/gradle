/*
 * Copyright 2017 the original author or authors.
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

package org.gradle.caching.local;

import org.gradle.api.file.Directory;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Provider;
import org.gradle.caching.configuration.AbstractBuildCache;
import org.gradle.internal.file.PathToFileResolver;
import org.gradle.internal.instrumentation.api.annotations.BytecodeUpgrade;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;


/**
 * Configuration object for the local directory build cache.
 *
 * @since 3.5
 */
public abstract class DirectoryBuildCache extends AbstractBuildCache {

    /**
     * Returns the directory to use to store the build cache.
     * @since 3.5
     */
    @ReplacesEagerProperty(adapter = DirectoryAdapter.class)
    public abstract DirectoryProperty getDirectory();

    /**
     * Sets the directory to use to store the build cache.
     *
     * The directory is evaluated as per {@code Project.file(Object)}.
     * @since 3.5
     */
    public void setDirectory(@Nullable Object directory) {
        if (directory == null) {
            getDirectory().set((Directory) null);
        } else if (directory instanceof Provider) {
            getDirectory().fileProvider(((Provider<?>) directory).map(this::resolve));
        } else {
            getDirectory().fileValue(resolve(directory));
        }
    }

    private File resolve(Object directory) {
        return getFileResolver().resolve(directory);
    }

    /**
     * The resolver for the paths given to {@link #setDirectory(Object)}.
     *
     * @since 10.0.0
     */
    @Inject
    protected abstract PathToFileResolver getFileResolver();

    @NullMarked
    static class DirectoryAdapter {
        @BytecodeUpgrade
        @Nullable
        static Object getDirectory(DirectoryBuildCache self) {
            return self.getDirectory().getAsFile().getOrNull();
        }
    }
}
