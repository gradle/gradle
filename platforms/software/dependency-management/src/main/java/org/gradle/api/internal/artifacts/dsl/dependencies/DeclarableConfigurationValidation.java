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

package org.gradle.api.internal.artifacts.dsl.dependencies;

import org.gradle.api.InvalidUserCodeException;
import org.gradle.api.artifacts.Configuration;
import org.gradle.internal.deprecation.DeprecatableConfiguration;
import org.gradle.internal.deprecation.DeprecationLogger;

/**
 * Checks that the dependency DSLs only declare dependencies and dependency constraints against declarable configurations.
 * <p>
 * Plugins wire dependencies from DSL elements into resolvable and consumable configurations via
 * {@link org.gradle.api.artifacts.DependencySet} and {@link org.gradle.api.artifacts.DependencyConstraintSet}.
 * However, the DSLs are limited to adding dependencies to declarable configurations, such as dependency scopes.
 */
final class DeclarableConfigurationValidation {

    private static final String UPGRADE_GUIDE_SECTION = "declaring_dependency_providers_against_non_declarable_configurations";

    private DeclarableConfigurationValidation() {
    }

    /**
     * Checks that the dependency DSL can declare a dependency against the configuration, and
     * warns if declaring against it is deprecated.
     *
     * @param fromProvider whether the dependency is declared with a provider. In Gradle 10 we can
     * remove this parameter and fail unconditionally.
     */
    static void validateDependencyDeclaration(Configuration configuration, boolean fromProvider) {
        if (!configuration.isCanBeDeclared()) {
            if (!fromProvider) {
                throw new InvalidUserCodeException("Dependencies can not be declared against the `" + configuration.getName() + "` configuration.");
            }
            nagProviderDeclaration("Declaring a dependency provider", configuration);
        } else {
            maybeEmitDeclarationDeprecation(configuration);
        }
    }

    /**
     * Checks that the dependency constraint DSL can declare a dependency constraint against the
     * configuration, and warns if declaring against it is deprecated.
     *
     * @param fromProvider whether the dependency constraint is declared with a provider. In
     * Gradle 10 we can remove this parameter and fail unconditionally.
     */
    static void validateDependencyConstraintDeclaration(Configuration configuration, boolean fromProvider) {
        if (!configuration.isCanBeDeclared()) {
            if (!fromProvider) {
                throw new InvalidUserCodeException("Dependency constraints can not be declared against the `" + configuration.getName() + "` configuration.");
            }
            nagProviderDeclaration("Declaring a dependency constraint provider", configuration);
        } else {
            maybeEmitDeclarationDeprecation(configuration);
        }
    }

    private static void nagProviderDeclaration(String action, Configuration configuration) {
        String name = configuration.getName();
        DeprecationLogger.deprecateAction(action + " against a non-declarable configuration")
            .withContext("The `" + name + "` configuration is not declarable.")
            .withAdvice("Declare it against a dependency scope configuration that `" + name + "` extends from.")
            .willBecomeAnErrorInGradle10()
            .withUpgradeGuideSection(9, UPGRADE_GUIDE_SECTION)
            .nagUser();
    }

    private static void maybeEmitDeclarationDeprecation(Configuration configuration) {
        if (configuration instanceof DeprecatableConfiguration deprecatableConf) {
            if (deprecatableConf.isDeprecatedForDeclaration()) {
                DeprecationLogger.deprecateConfiguration(configuration.getName())
                    .forDependencyDeclaration()
                    .replaceWith(deprecatableConf.getDeclarationAlternatives())
                    .willBecomeAnErrorInNextMajorGradleVersion()
                    .withUserManual("declaring_configurations", "sec:deprecated-configurations")
                    .nagUser();
            }
        }
    }

}
