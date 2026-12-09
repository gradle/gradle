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

package org.gradle.internal.instantiation.generator;

import org.apache.commons.lang3.StringUtils;
import org.gradle.internal.DisplayName;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@NullMarked
public abstract class ManagedPropertyName implements DisplayName {

    public abstract String getPath();

    public abstract @Nullable String getOwnerDisplayName();

    @Override
    public String toString() {
        return getDisplayName();
    }

    @Override
    public String getCapitalizedDisplayName() {
        return StringUtils.capitalize(getDisplayName());
    }

    @Override
    public String getDisplayName() {
        String ownerDisplayName = getOwnerDisplayName();
        if (ownerDisplayName != null) {
            return ownerDisplayName + " property '" + getPath() + "'";
        } else {
            return "property '" + getPath() + "'";
        }
    }
}
