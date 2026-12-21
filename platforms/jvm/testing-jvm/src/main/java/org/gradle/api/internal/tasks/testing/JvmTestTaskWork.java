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

package org.gradle.api.internal.tasks.testing;

import org.gradle.StartParameter;
import org.gradle.api.GradleException;
import org.gradle.api.JavaVersion;
import org.gradle.api.file.ConfigurableFileTree;
import org.gradle.api.file.Directory;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.internal.TaskInternal;
import org.gradle.api.internal.classpath.ModuleRegistry;
import org.gradle.api.internal.tasks.testing.detection.DefaultTestExecuter;
import org.gradle.api.internal.tasks.testing.filter.DefaultTestFilter;
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResult;
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResultStore;
import org.gradle.api.internal.tasks.testing.worker.TestWorker;
import org.gradle.api.jvm.ModularitySpec;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.testing.TestFrameworkOptions;
import org.gradle.api.tasks.testing.TestResult;
import org.gradle.api.tasks.testing.v2.JUnitOptions;
import org.gradle.api.tasks.testing.v2.JUnitPlatformOptions;
import org.gradle.api.tasks.testing.v2.TestNGOptions;
import org.gradle.internal.actor.ActorFactory;
import org.gradle.internal.jvm.JavaModuleDetector;
import org.gradle.internal.jvm.SupportedJavaVersions;
import org.gradle.internal.jvm.UnsupportedJavaRuntimeException;
import org.gradle.internal.service.ServiceRegistry;
import org.gradle.internal.time.Clock;
import org.gradle.internal.work.WorkerLeaseService;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.jvm.toolchain.internal.JavaExecutableUtils;
import org.gradle.process.JavaForkOptions;
import org.gradle.process.internal.worker.WorkerProcessFactory;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The JVM specific parts of running the tests of a test task. The task types with eager and with lazy properties both use this class.
 */
@NullMarked
public class JvmTestTaskWork {
    private static final Logger LOGGER = LoggerFactory.getLogger(JvmTestTaskWork.class);

    private final TaskInternal task;
    private final ServiceRegistry services;
    private final TestFramework testFramework;
    private final FileCollection stableClasspath;
    private final FileCollection testClassesDirs;
    private final FileTree candidateClassFiles;
    private final FileCollection testDefinitionDirs;
    private final Set<String> includes;
    private final Set<String> excludes;
    private final boolean scanForTestClasses;
    private final long forkEvery;
    private final int maxParallelForks;
    private final ModularitySpec modularity;
    private final Provider<Directory> binaryResultsDirectory;

    public JvmTestTaskWork(
        TaskInternal task,
        ServiceRegistry services,
        TestFramework testFramework,
        FileCollection stableClasspath,
        FileCollection testClassesDirs,
        FileTree candidateClassFiles,
        FileCollection testDefinitionDirs,
        Set<String> includes,
        Set<String> excludes,
        boolean scanForTestClasses,
        long forkEvery,
        int maxParallelForks,
        ModularitySpec modularity,
        Provider<Directory> binaryResultsDirectory
    ) {
        this.task = task;
        this.services = services;
        this.testFramework = testFramework;
        this.stableClasspath = stableClasspath;
        this.testClassesDirs = testClassesDirs;
        this.candidateClassFiles = candidateClassFiles;
        this.testDefinitionDirs = testDefinitionDirs;
        this.includes = includes;
        this.excludes = excludes;
        this.scanForTestClasses = scanForTestClasses;
        this.forkEvery = forkEvery;
        this.maxParallelForks = maxParallelForks;
        this.modularity = modularity;
        this.binaryResultsDirectory = binaryResultsDirectory;
    }

    /**
     * @param javaForkOptions the options of the test task, including the executable of the toolchain
     */
    public JvmTestExecutionSpec createSpec(JavaForkOptions javaForkOptions) {
        if (!testFramework.supportsNonClassBasedTesting() && !testDefinitionDirs.isEmpty()) {
            throw new GradleException("The " + testFramework.getDisplayName() + " test framework does not support resource-based testing.");
        }

        javaForkOptions.systemProperty(TestWorker.WORKER_TMPDIR_SYS_PROPERTY, new File(task.getTemporaryDir(), "work"));
        JavaModuleDetector javaModuleDetector = services.get(JavaModuleDetector.class);
        boolean testIsModule = javaModuleDetector.isModule(modularity.getInferModulePath().get(), testClassesDirs);
        FileCollection classpath = javaModuleDetector.inferClasspath(testIsModule, stableClasspath);
        FileCollection modulePath = javaModuleDetector.inferModulePath(testIsModule, stableClasspath);
        return new JvmTestExecutionSpec(testFramework, classpath, modulePath,
            candidateClassFiles, scanForTestClasses, determineCandidateTestDefinitionDirs(),
            testClassesDirs, task.getPath(), task.getIdentityPath(), forkEvery, javaForkOptions, maxParallelForks, getPreviousFailedTestClasses(), testIsModule);
    }

    private Set<File> determineCandidateTestDefinitionDirs() {
        return testDefinitionDirs.getFiles().stream()
            .filter(JvmTestTaskWork::isValidDefinitionDir)
            .filter(this::matchesPatternSet)
            .collect(Collectors.toSet());
    }

    private static boolean isValidDefinitionDir(File dir) {
        if (!dir.exists()) {
            LOGGER.warn("Test definitions directory does not exist: " + dir.getAbsolutePath());
            return false;
        } else if (!dir.isDirectory()) {
            LOGGER.warn("Test definitions directory is not a directory: " + dir.getAbsolutePath());
            return false;
        } else {
            return true;
        }
    }

    private boolean matchesPatternSet(File dir) {
        ConfigurableFileTree fileTree = services.get(ObjectFactory.class).fileTree();
        fileTree.from(dir);
        fileTree.include(includes);
        fileTree.exclude(excludes);
        return !fileTree.isEmpty();
    }

    private Set<String> getPreviousFailedTestClasses() {
        SerializableTestResultStore store = new SerializableTestResultStore(
            binaryResultsDirectory.get().getAsFile().toPath(),
            services.get(SerializableTestResult.Codec.class)
        );
        // We ignore if we can't read the old results file, as this is just an optimization.
        if (store.hasResultsSafe()) {
            final Set<String> previousFailedTestClasses = new HashSet<>();
            try {
                store.forEachResult((id, parentId, result, ranges) -> {
                    // Test class descriptors set both name and class name to the test class name
                    if (result.getName().equals(result.getClassName())) {
                        if (result.getResultType() == TestResult.ResultType.FAILURE) {
                            previousFailedTestClasses.add(result.getClassName());
                        }
                    }
                });
            } catch (Exception e) {
                LOGGER.info("Ignoring unreadable previous test results in {}", binaryResultsDirectory.get(), e);
                return Collections.emptySet();
            }
            return previousFailedTestClasses;
        } else {
            return Collections.emptySet();
        }
    }

    public static void validateExecutableMatchesToolchain(JavaLauncher launcher, @Nullable String customExecutable) {
        File toolchainExecutable = launcher.getExecutablePath().getAsFile();
        JavaExecutableUtils.validateExecutable(
            customExecutable, "Toolchain from `executable` property",
            toolchainExecutable, "toolchain from `javaLauncher` property");
    }

    public static void checkJavaVersion(JavaVersion javaVersion) {
        if (!javaVersion.isCompatibleWith(JavaVersion.toVersion(SupportedJavaVersions.MINIMUM_WORKER_JAVA_VERSION))) {
            throw new UnsupportedJavaRuntimeException(String.format(
                "Gradle does not support executing tests using JVM %s or earlier.",
                SupportedJavaVersions.MINIMUM_WORKER_JAVA_VERSION - 1
            ));
        }
        // TODO: JUnit6 requires Java 17+
        // Gradle should produce a better error message when using JUnit 6 with incompatible JVMs.
    }

    public static TestExecuter<JvmTestExecutionSpec> createDefaultTestExecuter(ServiceRegistry services, DefaultTestFilter filter) {
        return new DefaultTestExecuter(services.get(WorkerProcessFactory.class), services.get(ActorFactory.class), services.get(ModuleRegistry.class),
            services.get(WorkerLeaseService.class),
            services.get(StartParameter.class).getMaxWorkerCount(),
            services.get(Clock.class),
            filter);
    }

    public static List<String> noMatchingTestErrorReasons(Set<String> includes, Set<String> excludes, DefaultTestFilter filter) {
        List<String> reasons = new ArrayList<>();
        if (!includes.isEmpty()) {
            reasons.add(includes + "(include rules)");
        }
        if (!excludes.isEmpty()) {
            reasons.add(excludes + "(exclude rules)");
        }
        reasons.addAll(TestTaskWork.filterErrorReasons(filter));
        return reasons;
    }

    public static boolean noCategoryOrTagOrGroupSpecified(@Nullable TestFramework testFramework) {
        if (testFramework == null) {
            return true;
        }
        TestFrameworkOptions frameworkOptions = testFramework.getLazyOptions();

        if (JUnitOptions.class.isAssignableFrom(frameworkOptions.getClass())) {
            JUnitOptions junitOptions = (JUnitOptions) frameworkOptions;
            return junitOptions.getIncludeCategories().get().isEmpty()
                && junitOptions.getExcludeCategories().get().isEmpty();
        } else if (JUnitPlatformOptions.class.isAssignableFrom(frameworkOptions.getClass())) {
            JUnitPlatformOptions junitPlatformOptions = (JUnitPlatformOptions) frameworkOptions;
            return junitPlatformOptions.getIncludeTags().get().isEmpty()
                && junitPlatformOptions.getExcludeTags().get().isEmpty();
        } else if (TestNGOptions.class.isAssignableFrom(frameworkOptions.getClass())) {
            TestNGOptions testNGOptions = (TestNGOptions) frameworkOptions;
            return testNGOptions.getIncludeGroups().get().isEmpty()
                && testNGOptions.getExcludeGroups().get().isEmpty();
        } else {
            throw new IllegalArgumentException("Unknown test framework: " + frameworkOptions.getClass().getName());
        }
    }
}
