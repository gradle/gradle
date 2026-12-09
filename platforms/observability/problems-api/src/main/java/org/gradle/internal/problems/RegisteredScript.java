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

package org.gradle.internal.problems;

import org.gradle.internal.DisplayName;

/**
 * A build script that {@link RegisteredScripts} knows about.
 */
public final class RegisteredScript {
    private final String fileName;
    private final DisplayName longDisplayName;
    private final DisplayName shortDisplayName;

    public RegisteredScript(String fileName, DisplayName longDisplayName, DisplayName shortDisplayName) {
        this.fileName = fileName;
        this.longDisplayName = longDisplayName;
        this.shortDisplayName = shortDisplayName;
    }

    public String getFileName() {
        return fileName;
    }

    public DisplayName getLongDisplayName() {
        return longDisplayName;
    }

    public DisplayName getShortDisplayName() {
        return shortDisplayName;
    }
}
