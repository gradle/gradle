/*
 * Copyright 2010 the original author or authors.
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
package org.gradle.api.internal.tasks.testing.retry;

import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Reads the bytecode of classes from the test classes directories, falling back to the test runtime classpath.
 */
final class TestClassReader {

    private static final Logger LOGGER = LoggerFactory.getLogger(TestClassReader.class);

    private final Set<File> testClassesDirs;
    private final Iterable<? extends File> classpath;

    TestClassReader(Set<File> testClassesDirs, Iterable<? extends File> classpath) {
        this.testClassesDirs = testClassesDirs;
        this.classpath = classpath;
    }

    <R> Optional<R> readClass(String className, Supplier<? extends Visitor<R>> factory) {
        String classFileName = className.replace('.', '/') + ".class";
        for (File dir : testClassesDirs) {
            File classFile = new File(dir, classFileName);
            if (classFile.exists()) {
                return Optional.ofNullable(visitClassFile(classFile, factory.get()));
            }
        }
        return readClasspathClass(classFileName, factory);
    }

    private <R> Optional<R> readClasspathClass(String classFileName, Supplier<? extends Visitor<R>> factory) {
        for (File file : classpath) {
            if (file.isDirectory()) {
                File classFile = new File(file, classFileName);
                if (classFile.exists()) {
                    return Optional.ofNullable(visitClassFile(classFile, factory.get()));
                }
            } else if (file.isFile() && file.getName().endsWith(".jar")) {
                try (JarFile jarFile = new JarFile(file)) {
                    JarEntry entry = jarFile.getJarEntry(classFileName);
                    if (entry != null) {
                        try (InputStream in = jarFile.getInputStream(entry)) {
                            return Optional.ofNullable(visit(in, factory.get()));
                        }
                    }
                } catch (IOException ignored) {
                    // the file is not a readable jar, move on to the next classpath entry
                }
            }
        }
        return Optional.empty();
    }

    @Nullable
    private static <R> R visitClassFile(File file, Visitor<R> visitor) {
        try (InputStream in = Files.newInputStream(file.toPath())) {
            return visit(in, visitor);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Nullable
    private static <R> R visit(InputStream in, Visitor<R> visitor) throws IOException {
        try {
            new ClassReader(in).accept(visitor, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return visitor.getResult();
        } catch (IllegalArgumentException e) {
            String message = e.getMessage();
            if (message != null && message.startsWith("Unsupported class file major version")) {
                LOGGER.warn("Could not parse class, ignoring for retry", e);
                return null;
            }
            throw e;
        }
    }

    abstract static class Visitor<T> extends ClassVisitor {
        Visitor() {
            super(Opcodes.ASM9);
        }

        abstract T getResult();
    }
}
