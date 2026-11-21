/*
 * Copyright 2011 the original author or authors.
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
package org.gradle.plugins.ide.idea.model;

import com.google.common.base.Objects;
import org.gradle.api.JavaVersion;
import org.jspecify.annotations.Nullable;

/**
 * Java language level used by IDEA projects.
 * @since 1.0
 */
public class IdeaLanguageLevel {

    private String level;

    /**
     * Creates a new {@code IdeaLanguageLevel}.
     *
     * @since 1.0
     */
    public IdeaLanguageLevel(Object version) {
        if (version != null && version instanceof String && ((String) version).startsWith("JDK_")) {
            level = (String) version;
            return;
        }
        level = JavaVersion.toVersion(version).name().replaceFirst("VERSION", "JDK");
    }

    /**
     * Returns the level.
     *
     * @since 1.0
     */
    public String getLevel() {
        return level;
    }

    /**
     * Sets the level.
     *
     * @since 1.0
     */
    public void setLevel(String level) {
        this.level = level;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || !getClass().equals(o.getClass())) {
            return false;
        }
        IdeaLanguageLevel that = (IdeaLanguageLevel) o;
        return Objects.equal(level, that.level);
    }

    @Override
    public int hashCode() {
        return level != null ? level.hashCode() : 0;
    }
}
