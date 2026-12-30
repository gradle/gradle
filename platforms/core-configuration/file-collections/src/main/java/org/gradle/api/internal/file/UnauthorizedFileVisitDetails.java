/*
 * Copyright 2015 the original author or authors.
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

package org.gradle.api.internal.file;

import org.gradle.api.file.FileVisitDetails;
import org.gradle.api.file.FilePermissions;
import org.gradle.api.file.RelativePath;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileSystemException;

public class UnauthorizedFileVisitDetails implements FileVisitDetails {
    private File file;
    private RelativePath relativePath;
    private final @Nullable IOException failure;

    public UnauthorizedFileVisitDetails(File file, RelativePath relativePath) {
        this(file, relativePath, null);
    }

    public UnauthorizedFileVisitDetails(File file, RelativePath relativePath, @Nullable IOException failure) {
        this.file = file;
        this.relativePath = relativePath;
        this.failure = failure;
    }

    @Override
    public void stopVisiting() {
    }

    @Override
    public File getFile() {
        return file;
    }

    @Override
    public boolean isDirectory() {
        throw cannot("determine whether '%s' is a directory");
    }

    @Override
    public long getLastModified() {
        throw cannot("determine the last modified time of '%s'");
    }

    @Override
    public long getSize() {
        throw cannot("determine the size of '%s'");
    }

    @Override
    public InputStream open() {
        throw cannot("open '%s'");
    }

    @Override
    public void copyTo(OutputStream output) {
        throw cannot("copy '%s' to an output stream");
    }

    @Override
    public boolean copyTo(File target) {
        throw cannot("copy '%s' to a file");
    }

    @Override
    public String getName() {
        return file.getName();
    }

    @Override
    public String getPath() {
        return getRelativePath().getPathString();
    }

    @Override
    public RelativePath getRelativePath() {
        return relativePath;
    }

    @Override
    public FilePermissions getPermissions() {
        throw cannot("determine the permissions of '%s'");
    }

    private UnsupportedOperationException cannot(String operation) {
        String message = "Cannot " + String.format(operation, file) + " because the path could not be visited";
        if (failure == null) {
            return new UnsupportedOperationException(message + ".");
        }

        Class<?> type = failure.getClass();
        String diagnostic = type.isAnonymousClass() ? type.getSuperclass().getSimpleName() : type.getSimpleName();
        String reason = failure instanceof FileSystemException ? ((FileSystemException) failure).getReason() : failure.getMessage();
        if (reason != null && !reason.isEmpty() && !reason.equals(file.getPath())) {
            diagnostic += ": " + reason;
        }
        return new UnsupportedOperationException(message + " (" + diagnostic + ").", failure);
    }
}
