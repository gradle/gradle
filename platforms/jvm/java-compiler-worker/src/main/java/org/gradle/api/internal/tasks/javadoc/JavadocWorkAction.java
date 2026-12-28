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

package org.gradle.api.internal.tasks.javadoc;

import org.gradle.workers.WorkAction;
import org.jspecify.annotations.Nullable;

import javax.tools.DocumentationTool;
import javax.tools.ToolProvider;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.Charset;
import java.util.List;
import java.util.Optional;

/**
 * Runs the javadoc tool of the current JVM in-process, the way the {@code javadoc} launcher would.
 * <p>
 * Meant to run in a worker process that is started from the java executable of the javadoc toolchain.
 * A non-zero exit value of javadoc fails the work with a {@link JavadocToolExitException}.
 * <p>
 * On Java 9 and later, the tool is looked up as a {@code java.util.spi.ToolProvider}, which writes
 * notices to standard output and diagnostics to standard error, the same as the {@code javadoc} launcher.
 * {@link DocumentationTool#run} writes everything to standard error on these versions.
 * On Java 8, {@link DocumentationTool#run} splits the output the same as the launcher.
 */
public abstract class JavadocWorkAction implements WorkAction<JavadocWorkParameters> {

    // The javadoc launcher sets these. Without them, javadoc falls back to `java.class.path` for
    // its default class path, which would be the class path of the worker process.
    private static final String APPLICATION_HOME = "application.home";
    private static final String ENV_CLASS_PATH = "env.class.path";

    @Override
    public void execute() {
        JavadocWorkParameters parameters = getParameters();
        String[] arguments = toArray(parameters.getArguments().get());
        String previousApplicationHome = System.getProperty(APPLICATION_HOME);
        String previousEnvClassPath = System.getProperty(ENV_CLASS_PATH);
        Thread thread = Thread.currentThread();
        ClassLoader previousContextClassLoader = thread.getContextClassLoader();
        int exitValue;
        try {
            if (previousApplicationHome == null) {
                System.setProperty(APPLICATION_HOME, System.getProperty("java.home"));
            }
            String classPathFromEnvironment = System.getenv("CLASSPATH");
            if (previousEnvClassPath == null && classPathFromEnvironment != null) {
                System.setProperty(ENV_CLASS_PATH, classPathFromEnvironment);
            }
            exitValue = runJavadoc(arguments, thread);
        } finally {
            thread.setContextClassLoader(previousContextClassLoader);
            restoreProperty(APPLICATION_HOME, previousApplicationHome);
            restoreProperty(ENV_CLASS_PATH, previousEnvClassPath);
            if (parameters.getLoadsDocletsOrTaglets().get()) {
                releaseDocletsAndTaglets();
            }
        }
        if (exitValue != 0) {
            throw new JavadocToolExitException(exitValue);
        }
    }

    private static int runJavadoc(String[] arguments, Thread thread) {
        Object toolProvider = findJavadocToolProvider();
        if (toolProvider != null) {
            thread.setContextClassLoader(toolProvider.getClass().getClassLoader());
            return runToolProvider(toolProvider, arguments);
        }
        DocumentationTool documentationTool = ToolProvider.getSystemDocumentationTool();
        if (documentationTool == null) {
            throw new IllegalStateException("No javadoc tool is available in the Java installation at '" + System.getProperty("java.home") + "'.");
        }
        thread.setContextClassLoader(documentationTool.getClass().getClassLoader());
        return documentationTool.run(null, System.out, System.err, arguments);
    }

    /**
     * Returns the {@code java.util.spi.ToolProvider} named {@code javadoc}, or {@code null} on Java 8.
     */
    @Nullable
    private static Object findJavadocToolProvider() {
        Class<?> toolProviderType;
        try {
            toolProviderType = Class.forName("java.util.spi.ToolProvider");
        } catch (ClassNotFoundException e) {
            return null;
        }
        try {
            Method findFirst = toolProviderType.getMethod("findFirst", String.class);
            Optional<?> toolProvider = (Optional<?>) findFirst.invoke(null, "javadoc");
            return toolProvider.orElse(null);
        } catch (NoSuchMethodException | IllegalAccessException e) {
            throw new IllegalStateException("Could not look up the javadoc tool.", e);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException("Could not look up the javadoc tool.", e.getCause());
        }
    }

    private static int runToolProvider(Object toolProvider, String[] arguments) {
        // Like the javadoc launcher, which wraps the standard streams with the default charset
        PrintWriter out = new PrintWriter(new OutputStreamWriter(System.out, Charset.defaultCharset()));
        PrintWriter err = new PrintWriter(new OutputStreamWriter(System.err, Charset.defaultCharset()), true);
        try {
            Method run = Class.forName("java.util.spi.ToolProvider").getMethod("run", PrintWriter.class, PrintWriter.class, String[].class);
            return (Integer) run.invoke(toolProvider, out, err, arguments);
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException e) {
            throw new IllegalStateException("Could not run the javadoc tool.", e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            if (cause instanceof Error) {
                throw (Error) cause;
            }
            throw new IllegalStateException("Could not run the javadoc tool.", cause);
        } finally {
            // Flush only: closing would close the standard streams of the worker
            out.flush();
            err.flush();
        }
    }

    /**
     * Lets the JVM close the jars of the doclet and taglets of the run.
     * <p>
     * Javadoc loads doclets and taglets in class loaders that it does not close, so they keep their jars open until they are garbage collected.
     * An open jar cannot be deleted or replaced on Windows, for example by a later task that rebuilds a taglet.
     * The worker can outlive the run, and Java 8 javadoc keeps them reachable, so Gradle does not run it in a worker for such runs.
     */
    private static void releaseDocletsAndTaglets() {
        System.gc();
    }

    private static void restoreProperty(String name, @Nullable String value) {
        if (value == null) {
            System.clearProperty(name);
        } else {
            System.setProperty(name, value);
        }
    }

    private static String[] toArray(List<String> arguments) {
        return arguments.toArray(new String[0]);
    }
}
