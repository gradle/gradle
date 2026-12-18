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

package org.gradle.api.internal.provider.views;

import org.gradle.api.file.ConfigurableFileCollection;

import javax.annotation.concurrent.NotThreadSafe;
import java.io.File;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * A {@code List<File>} for bridges of eager {@code List<File>} getters that are now a {@link ConfigurableFileCollection}.
 * Reads give the current files in order, writes go to the collection.
 */
@NotThreadSafe
public class ConfigurableFileCollectionListView extends AbstractList<File> implements PropertyView {

    private final ConfigurableFileCollection delegate;

    public ConfigurableFileCollectionListView(ConfigurableFileCollection delegate) {
        this.delegate = delegate;
    }

    @Override
    public boolean isViewOf(Object property) {
        return delegate == property;
    }

    @Override
    public File get(int index) {
        return files().get(index);
    }

    @Override
    public int size() {
        return delegate.getFiles().size();
    }

    @Override
    public boolean add(File file) {
        delegate.from(file);
        return true;
    }

    @Override
    public boolean addAll(Collection<? extends File> files) {
        delegate.from(files.toArray());
        return !files.isEmpty();
    }

    @Override
    public void add(int index, File file) {
        List<File> files = files();
        files.add(index, file);
        delegate.setFrom(files);
    }

    @Override
    public File set(int index, File file) {
        List<File> files = files();
        File replaced = files.set(index, file);
        delegate.setFrom(files);
        return replaced;
    }

    @Override
    public File remove(int index) {
        List<File> files = files();
        File removed = files.remove(index);
        delegate.setFrom(files);
        return removed;
    }

    @Override
    public void clear() {
        delegate.setFrom();
    }

    private List<File> files() {
        return new ArrayList<>(delegate.getFiles());
    }
}
