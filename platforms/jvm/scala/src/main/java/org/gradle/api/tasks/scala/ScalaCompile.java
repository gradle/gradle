/*
 * Copyright 2009 the original author or authors.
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
package org.gradle.api.tasks.scala;

import com.google.common.collect.ImmutableList;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileCollection;
import org.gradle.api.internal.ClassPathRegistry;
import org.gradle.api.internal.file.UnsetAwareFileCollection;
import org.gradle.api.internal.tasks.compile.daemon.ProcessIsolatedCompilerWorkerExecutor;
import org.gradle.api.internal.tasks.scala.ScalaCompilerFactory;
import org.gradle.api.internal.tasks.scala.ScalaJavaJointCompileSpec;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.scala.internal.ScalaCompileOptionsConfigurer;
import org.gradle.initialization.ClassLoaderRegistry;
import org.gradle.initialization.layout.ProjectCacheDir;
import org.gradle.internal.classloader.ClasspathHasher;
import org.gradle.internal.instrumentation.api.annotations.BytecodeUpgrade;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;
import org.gradle.language.scala.tasks.AbstractScalaCompile;
import org.gradle.process.internal.JavaForkOptionsFactory;
import org.gradle.process.internal.worker.child.WorkerDirectoryProvider;
import org.gradle.workers.internal.ActionExecutionSpecFactory;
import org.gradle.workers.internal.WorkerDaemonFactory;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Compiles Scala source files, and optionally, Java source files.
 * @since 0.8
 */
@CacheableTask
public abstract class ScalaCompile extends AbstractScalaCompile {

    private org.gradle.language.base.internal.compile.Compiler<ScalaJavaJointCompileSpec> compiler;

    @Nested
    @Override
    public ScalaCompileOptions getScalaCompileOptions() {
        return (ScalaCompileOptions) super.getScalaCompileOptions();
    }

    /**
     * Returns the classpath to use to load the Scala compiler.
     * @since 0.9
     */
    @Classpath
    @ReplacesEagerProperty(adapter = ScalaClasspathAdapter.class)
    public abstract ConfigurableFileCollection getScalaClasspath();

    @NullMarked
    static class ScalaClasspathAdapter {
        @BytecodeUpgrade
        @Nullable
        static FileCollection getScalaClasspath(ScalaCompile self) {
            return UnsetAwareFileCollection.orNullIfUnset(self.getScalaClasspath());
        }
    }

    /**
     * Sets the scala classpath.
     *
     * @since 0.9
     */
    public void setScalaClasspath(FileCollection scalaClasspath) {
        if (scalaClasspath == null) {
            getScalaClasspath().setFrom();
        } else {
            getScalaClasspath().setFrom(scalaClasspath);
        }
    }

    /**
     * Returns the Scala compiler plugins to use.
     *
     * @since 6.4
     */
    @Classpath
    @ReplacesEagerProperty(adapter = ScalaCompilerPluginsAdapter.class)
    public abstract ConfigurableFileCollection getScalaCompilerPlugins();

    @NullMarked
    static class ScalaCompilerPluginsAdapter {
        @BytecodeUpgrade
        @Nullable
        static FileCollection getScalaCompilerPlugins(ScalaCompile self) {
            return UnsetAwareFileCollection.orNullIfUnset(self.getScalaCompilerPlugins());
        }
    }

    /**
     * Sets the Scala compiler plugins to use.
     *
     * @param scalaCompilerPlugins Collection of Scala compiler plugins.
     * @since 6.4
     */
    public void setScalaCompilerPlugins(FileCollection scalaCompilerPlugins) {
        if (scalaCompilerPlugins == null) {
            getScalaCompilerPlugins().setFrom();
        } else {
            getScalaCompilerPlugins().setFrom(scalaCompilerPlugins);
        }
    }

    @Override
    protected ScalaJavaJointCompileSpec createSpec() {
        ScalaJavaJointCompileSpec spec = super.createSpec();
        ScalaCompileOptionsConfigurer.configure(spec.getScalaCompileOptions(), getToolchain(), getScalaClasspath().getFiles());
        spec.setScalaCompilerPlugins(ImmutableList.copyOf(getScalaCompilerPlugins()));
        return spec;
    }

    /**
     * Returns the classpath to use to load the Zinc incremental compiler. This compiler in turn loads the Scala compiler.
     * @since 1.3
     */
    @Classpath
    @ReplacesEagerProperty(adapter = ZincClasspathAdapter.class)
    public abstract ConfigurableFileCollection getZincClasspath();

    @NullMarked
    static class ZincClasspathAdapter {
        @BytecodeUpgrade
        @Nullable
        static FileCollection getZincClasspath(ScalaCompile self) {
            return UnsetAwareFileCollection.orNullIfUnset(self.getZincClasspath());
        }
    }

    /**
     * Sets the zinc classpath.
     *
     * @since 1.3
     */
    public void setZincClasspath(FileCollection zincClasspath) {
        if (zincClasspath == null) {
            getZincClasspath().setFrom();
        } else {
            getZincClasspath().setFrom(zincClasspath);
        }
    }

    /**
     * For testing only.
     * @since 1.0
     */
    public void setCompiler(org.gradle.language.base.internal.compile.Compiler<ScalaJavaJointCompileSpec> compiler) {
        this.compiler = compiler;
    }

    @Override
    protected org.gradle.language.base.internal.compile.Compiler<ScalaJavaJointCompileSpec> getCompiler(ScalaJavaJointCompileSpec spec) {
        assertScalaClasspathIsNonEmpty();
        if (compiler == null) {
            WorkerDaemonFactory workerDaemonFactory = getServices().get(WorkerDaemonFactory.class);
            JavaForkOptionsFactory forkOptionsFactory = getServices().get(JavaForkOptionsFactory.class);
            ClassPathRegistry classPathRegistry = getServices().get(ClassPathRegistry.class);
            ClassLoaderRegistry classLoaderRegistry = getServices().get(ClassLoaderRegistry.class);
            ActionExecutionSpecFactory actionExecutionSpecFactory = getServices().get(ActionExecutionSpecFactory.class);
            ProjectCacheDir projectCacheDir = getServices().get(ProjectCacheDir.class);
            ScalaCompilerFactory scalaCompilerFactory = new ScalaCompilerFactory(
                getServices().get(WorkerDirectoryProvider.class).getWorkingDirectory(),
                new ProcessIsolatedCompilerWorkerExecutor(workerDaemonFactory, actionExecutionSpecFactory, projectCacheDir), getScalaClasspath(),
                getZincClasspath(), forkOptionsFactory, classPathRegistry, classLoaderRegistry,
                getServices().get(ClasspathHasher.class));
            compiler = scalaCompilerFactory.newCompiler(spec);
        }
        return compiler;
    }

    /**
     * Assert scala classpath is non empty.
     *
     * @since 2.3
     */
    protected void assertScalaClasspathIsNonEmpty() {
        if (getScalaClasspath().isEmpty()) {
            throw new InvalidUserDataException("'" + getName() + ".scalaClasspath' must not be empty. If a Scala compile dependency is provided, "
                    + "the 'scala-base' plugin will attempt to configure 'scalaClasspath' automatically. Alternatively, you may configure 'scalaClasspath' explicitly.");
        }
    }
}
