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

import org.gradle.api.internal.provider.EagerViews;
import org.gradle.api.tasks.compile.DebugOptions;
import org.gradle.internal.state.ModelObjectView;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;

@NullMarked
public class DebugOptionsAdapter extends DebugOptions implements ModelObjectView {
    private final org.gradle.api.tasks.compile.v2.DebugOptions lazy;

    @Inject
    public DebugOptionsAdapter(org.gradle.api.tasks.compile.v2.DebugOptions lazy) {
        this.lazy = lazy;
    }

    @Override
    public @Nullable String getDebugLevel() {
        return lazy.getDebugLevel().getOrNull();
    }

    @Override
    public void setDebugLevel(@Nullable String debugLevel) {
        EagerViews.set(lazy.getDebugLevel(), debugLevel);
    }
}
