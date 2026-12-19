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

package org.gradle.internal.project;

import java.io.File;

/**
 * The build file of a project, together with what Gradle learned while looking for it.
 */
public final class BuildFileResolution {

    private final File buildFile;
    private final boolean kotlinBuildScriptIgnored;

    public BuildFileResolution(File buildFile, boolean kotlinBuildScriptIgnored) {
        this.buildFile = buildFile;
        this.kotlinBuildScriptIgnored = kotlinBuildScriptIgnored;
    }

    public File getBuildFile() {
        return buildFile;
    }

    /**
     * Whether Gradle selected a Groovy DSL build script and ignored a Kotlin DSL build script in the same directory.
     */
    public boolean isKotlinBuildScriptIgnored() {
        return kotlinBuildScriptIgnored;
    }
}
