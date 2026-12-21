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

package org.gradle.api.internal.tasks.testing.junitplatform;

import org.gradle.api.internal.provider.EagerViews;
import org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions;
import org.gradle.internal.state.ModelObjectView;
import org.jspecify.annotations.NullMarked;

import javax.inject.Inject;
import java.util.LinkedHashSet;
import java.util.Set;

@NullMarked
public class JUnitPlatformOptionsAdapter extends JUnitPlatformOptions implements ModelObjectView {
    private final org.gradle.api.tasks.testing.v2.JUnitPlatformOptions lazy;

    @Inject
    public JUnitPlatformOptionsAdapter(org.gradle.api.tasks.testing.v2.JUnitPlatformOptions lazy) {
        this.lazy = lazy;
    }

    @Override
    public Set<String> getIncludeEngines() {
        return EagerViews.get(lazy.getIncludeEngines());
    }

    @Override
    public void setIncludeEngines(Set<String> includeEngines) {
        lazy.getIncludeEngines().set(new LinkedHashSet<>(includeEngines));
    }

    @Override
    public Set<String> getExcludeEngines() {
        return EagerViews.get(lazy.getExcludeEngines());
    }

    @Override
    public void setExcludeEngines(Set<String> excludeEngines) {
        lazy.getExcludeEngines().set(new LinkedHashSet<>(excludeEngines));
    }

    @Override
    public Set<String> getIncludeTags() {
        return EagerViews.get(lazy.getIncludeTags());
    }

    @Override
    public void setIncludeTags(Set<String> includeTags) {
        lazy.getIncludeTags().set(new LinkedHashSet<>(includeTags));
    }

    @Override
    public Set<String> getExcludeTags() {
        return EagerViews.get(lazy.getExcludeTags());
    }

    @Override
    public void setExcludeTags(Set<String> excludeTags) {
        lazy.getExcludeTags().set(new LinkedHashSet<>(excludeTags));
    }
}
