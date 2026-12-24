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

package org.gradle.testretry;

import org.gradle.api.Incubating;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.tasks.testing.Test;
import org.gradle.internal.deprecation.DeprecationLogger;

/**
 * Shadows the plugin class of the external {@code org.gradle.test-retry} plugin.
 *
 * Because {@code org.gradle} is exported by the Gradle API classloader and plugin classloaders are parent-first,
 * this class is loaded instead of the one in the plugin jar. It only exposes the built-in {@link Test#getRetry()}
 * as the {@code retry} extension, for convention plugins and old Develocity plugins that look it up.
 *
 * @since 9.10.0
 */
@Incubating
public abstract class TestRetryPlugin implements Plugin<Project> {

    @Override
    public void apply(Project project) {
        DeprecationLogger.deprecate("Applying the 'org.gradle.test-retry' plugin")
            .withAdvice("Test retry is now built into Gradle. Remove the plugin and keep the 'retry { }' configuration of your Test tasks.")
            .willBecomeAnErrorInGradle11()
            .withUpgradeGuideSection(9, "test_retry_plugin_deprecated")
            .nagUser();

        project.getTasks().withType(Test.class).configureEach(test ->
            test.getExtensions().add(TestRetryTaskExtension.class, TestRetryTaskExtension.NAME, test.getRetry())
        );
    }
}
