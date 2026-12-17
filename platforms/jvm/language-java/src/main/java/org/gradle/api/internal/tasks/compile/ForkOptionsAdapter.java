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

package org.gradle.api.internal.tasks.compile;

import org.apache.commons.lang3.StringUtils;
import org.gradle.api.internal.provider.EagerViews;
import org.gradle.api.tasks.compile.ForkOptions;
import org.gradle.internal.state.ModelObjectView;
import org.gradle.process.CommandLineArgumentProvider;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.util.List;
import java.util.stream.Collectors;

@NullMarked
public class ForkOptionsAdapter extends ForkOptions implements ModelObjectView {
    private final org.gradle.api.tasks.compile.v2.ForkOptions lazy;

    @Inject
    public ForkOptionsAdapter(org.gradle.api.tasks.compile.v2.ForkOptions lazy) {
        this.lazy = lazy;
    }

    @Override
    public @Nullable String getMemoryInitialSize() {
        return lazy.getMemoryInitialSize().getOrNull();
    }

    @Override
    public void setMemoryInitialSize(@Nullable String memoryInitialSize) {
        EagerViews.set(lazy.getMemoryInitialSize(), memoryInitialSize);
    }

    @Override
    public @Nullable String getMemoryMaximumSize() {
        return lazy.getMemoryMaximumSize().getOrNull();
    }

    @Override
    public void setMemoryMaximumSize(@Nullable String memoryMaximumSize) {
        EagerViews.set(lazy.getMemoryMaximumSize(), memoryMaximumSize);
    }

    @Override
    public @Nullable List<String> getJvmArgs() {
        return EagerViews.get(lazy.getJvmArgs());
    }

    @Override
    public void setJvmArgs(@Nullable List<String> jvmArgs) {
        // The eager setter drops null and blank arguments
        EagerViews.set(lazy.getJvmArgs(), jvmArgs == null ? null : jvmArgs.stream().filter(StringUtils::isNotBlank).collect(Collectors.toList()));
    }

    @Override
    public List<CommandLineArgumentProvider> getJvmArgumentProviders() {
        return EagerViews.get(lazy.getJvmArgumentProviders());
    }

    @Override
    public @Nullable String getExecutable() {
        return lazy.getExecutable().getOrNull();
    }

    @Override
    public void setExecutable(@Nullable String executable) {
        EagerViews.set(lazy.getExecutable(), executable);
    }

    @Override
    public @Nullable File getJavaHome() {
        return EagerViews.get(lazy.getJavaHome());
    }

    @Override
    public void setJavaHome(@Nullable File javaHome) {
        lazy.getJavaHome().set(javaHome);
    }

    @Override
    public @Nullable String getTempDir() {
        return lazy.getTempDir().getOrNull();
    }

    @Override
    public void setTempDir(@Nullable String tempDir) {
        EagerViews.set(lazy.getTempDir(), tempDir);
    }
}
