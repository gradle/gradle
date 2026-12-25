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

package org.gradle.launcher.cli.converter;

import org.jspecify.annotations.NullMarked;

import java.io.File;
import java.nio.file.Path;

/**
 * The files that agent mode writes for one invocation.
 */
@NullMarked
public class AgentOutputFiles {
    private final File basePath;
    private final File invocationDir;

    public AgentOutputFiles(File basePath, File invocationDir) {
        this.basePath = normalize(basePath);
        this.invocationDir = normalize(invocationDir);
    }

    /**
     * The root directory of the build, which the other paths are reported relative to.
     */
    public File getBasePath() {
        return basePath;
    }

    public File getLogFile() {
        return new File(invocationDir, "build-output.log");
    }

    public File getSummaryFile() {
        return new File(invocationDir, "build-summary.json");
    }

    /**
     * Returns the path of the given file relative to the base path, or its absolute path when it is not inside the base path.
     */
    public String relativize(File file) {
        Path path = file.toPath().toAbsolutePath().normalize();
        Path base = basePath.toPath();
        if (path.startsWith(base)) {
            return base.relativize(path).toString().replace(File.separatorChar, '/');
        }
        return path.toString();
    }

    private static File normalize(File file) {
        return file.toPath().toAbsolutePath().normalize().toFile();
    }
}
