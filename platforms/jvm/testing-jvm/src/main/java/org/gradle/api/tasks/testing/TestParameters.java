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

package org.gradle.api.tasks.testing;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.internal.tasks.testing.TestFramework;
import org.gradle.api.jvm.ModularitySpec;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.testing.junit.JUnitOptionsParameters;
import org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptionsParameters;
import org.gradle.api.tasks.testing.testng.TestNGOptionsParameters;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.process.JavaForkParameters;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link Test} task.
 *
 * <p>It also holds which test framework is selected. The {@code use...} methods select a framework, as the methods of the task with the same names do.
 * The last call decides.</p>
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface TestParameters extends AbstractTestTaskParameters, JavaForkParameters {

    /**
     * The directories with the compiled test classes.
     *
     * @see Test#getTestClassesDirs()
     * @since 10.0.0
     */
    ConfigurableFileCollection getTestClassesDirs();

    /**
     * The classpath to use to execute the tests.
     *
     * @see Test#getClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getClasspath();

    /**
     * Whether test classes are detected by scanning.
     *
     * @see Test#isScanForTestClasses()
     * @since 10.0.0
     */
    Property<Boolean> getScanForTestClasses();

    /**
     * The maximum number of test classes to execute in a forked test process.
     *
     * <p>Unlike {@link Test#setForkEvery(long)}, setting this property does not check the value. The task checks it when it runs.</p>
     *
     * @see Test#getForkEvery()
     * @since 10.0.0
     */
    Property<Long> getForkEvery();

    /**
     * The maximum number of test processes to start in parallel.
     *
     * <p>Unlike {@link Test#setMaxParallelForks(int)}, setting this property does not check the value. The task checks it when it runs.</p>
     *
     * @see Test#getMaxParallelForks()
     * @since 10.0.0
     */
    Property<Integer> getMaxParallelForks();

    /**
     * The include patterns for the test class files.
     *
     * @see Test#getIncludes()
     * @since 10.0.0
     */
    SetProperty<String> getIncludes();

    /**
     * The exclude patterns for the test class files.
     *
     * @see Test#getExcludes()
     * @since 10.0.0
     */
    SetProperty<String> getExcludes();

    /**
     * The Java launcher that runs the tests.
     *
     * <p>The same object as {@link Test#getJavaLauncher()}.</p>
     *
     * @since 10.0.0
     */
    Property<JavaLauncher> getJavaLauncher();

    /**
     * Whether the task skips the execution of the tests.
     *
     * <p>The same object as {@link Test#getDryRun()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getDryRun();

    /**
     * The directories with non-class-based test definitions.
     *
     * <p>The same object as {@link Test#getTestDefinitionDirs()}.</p>
     *
     * @since 10.0.0
     */
    ConfigurableFileCollection getTestDefinitionDirs();

    // @Nested only makes Gradle create the object: the parameters object is not walked for inputs
    /**
     * The module path handling.
     *
     * <p>The same object as {@link Test#getModularity()}.</p>
     *
     * @since 10.0.0
     */
    @Nested
    ModularitySpec getModularity();

    /**
     * Configures the module path handling.
     *
     * @since 10.0.0
     */
    default void modularity(Action<? super ModularitySpec> action) {
        action.execute(getModularity());
    }

    /**
     * The selected test framework.
     *
     * <p>The same object as {@link Test#getTestFrameworkProperty()}. Prefer the {@code use...} methods.</p>
     *
     * @since 10.0.0
     */
    Property<TestFramework> getTestFrameworkProperty();

    /**
     * The options of each test framework.
     *
     * @since 10.0.0
     */
    TestFrameworkOptionsParameters getOptions();

    /**
     * Configures the options of each test framework.
     *
     * @since 10.0.0
     */
    default void options(Action<? super TestFrameworkOptionsParameters> action) {
        action.execute(getOptions());
    }

    /**
     * Selects JUnit 4.
     *
     * @see Test#useJUnit()
     * @since 10.0.0
     */
    default void useJUnit() {
        Test.select(this, Test.FrameworkKind.JUNIT);
    }

    /**
     * Selects JUnit 4 and configures its options.
     *
     * @see Test#useJUnit(Action)
     * @since 10.0.0
     */
    default void useJUnit(Action<? super JUnitOptionsParameters> action) {
        useJUnit();
        action.execute(getOptions().getJunit());
    }

    /**
     * Selects the JUnit Platform.
     *
     * @see Test#useJUnitPlatform()
     * @since 10.0.0
     */
    default void useJUnitPlatform() {
        Test.select(this, Test.FrameworkKind.JUNIT_PLATFORM);
    }

    /**
     * Selects the JUnit Platform and configures its options.
     *
     * @see Test#useJUnitPlatform(Action)
     * @since 10.0.0
     */
    default void useJUnitPlatform(Action<? super JUnitPlatformOptionsParameters> action) {
        useJUnitPlatform();
        action.execute(getOptions().getJunitPlatform());
    }

    /**
     * Selects TestNG.
     *
     * @see Test#useTestNG()
     * @since 10.0.0
     */
    default void useTestNG() {
        Test.select(this, Test.FrameworkKind.TESTNG);
    }

    /**
     * Selects TestNG and configures its options.
     *
     * @see Test#useTestNG(Action)
     * @since 10.0.0
     */
    default void useTestNG(Action<? super TestNGOptionsParameters> action) {
        useTestNG();
        action.execute(getOptions().getTestNG());
    }
}
