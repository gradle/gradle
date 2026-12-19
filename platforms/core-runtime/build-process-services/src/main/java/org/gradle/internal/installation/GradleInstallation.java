/*
 * Copyright 2016 the original author or authors.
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
package org.gradle.internal.installation;

import java.io.File;
import java.io.FileFilter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystemLoopException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

public class GradleInstallation {

    public static final FileFilter DIRECTORY_FILTER = File::isDirectory;

    private final File dir;
    private final List<File> libDirs;

    public GradleInstallation(File dir) {
        this.dir = dir;
        this.libDirs = Collections.unmodifiableList(findLibDirs(dir));
    }

    public File getGradleHome() {
        return dir;
    }

    public List<File> getLibDirs() {
        return libDirs;
    }

    public File getSrcDir() {
        return dir.toPath().resolve("src").toFile();
    }

    /**
     * The directory of the programs that the distribution ships beside the Gradle runtime, which no Gradle class loader
     * reads. It does not exist in a distribution that ships no program.
     */
    public File getToolsDir() {
        return dir.toPath().resolve("tools").toFile();
    }

    private static List<File> findLibDirs(File dir) {
        File libDir = new File(dir, "lib");
        List<File> libDirAndSubdirs = new ArrayList<File>();
        if (File.separatorChar == '\\') {
            walkLibDirs(libDir, libDirAndSubdirs);
        } else {
            collectLibDirs(libDir, libDirAndSubdirs);
        }
        return libDirAndSubdirs;
    }

    private static void collectLibDirs(File root, List<File> libDirs) {
        libDirs.add(root);
        File[] children = root.listFiles(DIRECTORY_FILTER);
        if (children != null) {
            for (File child : children) {
                collectLibDirs(child, libDirs);
            }
        }
    }

    /**
     * Collects library directories using the attributes returned by directory enumeration on Windows.
     * Unreadable directories remain in the search path when they can still be identified as directories.
     * Links to ancestor directories are skipped.
     */
    private static void walkLibDirs(File libDir, List<File> libDirAndSubdirs) {
        Path root = libDir.toPath();
        libDirAndSubdirs.add(libDir);
        try {
            Files.walkFileTree(root, EnumSet.of(FileVisitOption.FOLLOW_LINKS), Integer.MAX_VALUE, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                    if (!directory.equals(root)) {
                        libDirAndSubdirs.add(directory.toFile());
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException error) {
                    if (!file.equals(root) && !(error instanceof FileSystemLoopException) && file.toFile().isDirectory()) {
                        libDirAndSubdirs.add(file.toFile());
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path directory, IOException error) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}
