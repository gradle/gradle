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
import org.gradle.api.model.ManagedType;
import org.gradle.api.tasks.testing.junit.JUnitOptionsParameters;
import org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptionsParameters;
import org.gradle.api.tasks.testing.testng.TestNGOptionsParameters;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the options of each test framework of a {@link Test} task.
 *
 * <p>Each framework has its own permanent parameters object. Configuring one does not select its framework.
 * Only the options of the selected framework are an input of the task.</p>
 *
 * @see Test#getOptions()
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface TestFrameworkOptionsParameters {

    /**
     * The options for JUnit 4.
     *
     * @see Test#useJUnit(Action)
     * @since 10.0.0
     */
    JUnitOptionsParameters getJunit();

    /**
     * Configures the options for JUnit 4, without selecting JUnit 4.
     *
     * @since 10.0.0
     */
    default void junit(Action<? super JUnitOptionsParameters> action) {
        action.execute(getJunit());
    }

    /**
     * The options for the JUnit Platform.
     *
     * @see Test#useJUnitPlatform(Action)
     * @since 10.0.0
     */
    JUnitPlatformOptionsParameters getJunitPlatform();

    /**
     * Configures the options for the JUnit Platform, without selecting the JUnit Platform.
     *
     * @since 10.0.0
     */
    default void junitPlatform(Action<? super JUnitPlatformOptionsParameters> action) {
        action.execute(getJunitPlatform());
    }

    /**
     * The options for TestNG.
     *
     * @see Test#useTestNG(Action)
     * @since 10.0.0
     */
    TestNGOptionsParameters getTestNG();

    /**
     * Configures the options for TestNG, without selecting TestNG.
     *
     * @since 10.0.0
     */
    default void testNG(Action<? super TestNGOptionsParameters> action) {
        action.execute(getTestNG());
    }
}
