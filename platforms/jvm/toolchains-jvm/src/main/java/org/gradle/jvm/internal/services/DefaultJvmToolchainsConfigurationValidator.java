/*
 * Copyright 2025 the original author or authors.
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

package org.gradle.jvm.internal.services;

import org.gradle.StartParameter;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.internal.StartParameterInternal;
import org.gradle.api.problems.ProblemId;
import org.gradle.api.problems.Problems;
import org.gradle.initialization.JvmToolchainsConfigurationValidator;
import org.gradle.jvm.toolchain.internal.AutoInstalledInstallationSupplier;
import org.gradle.jvm.toolchain.internal.EnvironmentVariableListInstallationSupplier;
import org.gradle.jvm.toolchain.internal.IntellijInstallationSupplier;
import org.gradle.jvm.toolchain.internal.LocationListInstallationSupplier;
import org.gradle.jvm.toolchain.internal.ToolchainConfiguration;

import java.util.Map;
import java.util.Properties;

public class DefaultJvmToolchainsConfigurationValidator implements JvmToolchainsConfigurationValidator {
    private final StartParameterInternal startParameter;
    private final Problems problems;

    public DefaultJvmToolchainsConfigurationValidator(StartParameterInternal startParameter, Problems problems) {
        this.startParameter = startParameter;
        this.problems = problems;
    }

    /**
     * Validates that the given property is not set as a project property.
     *
     * ToolchainBuildOptions takes care of capturing toolchain configuration system properties in the launcher and
     * shipping them to the daemon as project properties in {@link StartParameter}.  So, whether a property is set as
     * a system property or as a project property, it should still be available as a "Gradle property".  Specifying a
     * toolchain property as a project property is no longer supported, so if the property is set as a project
     * property we report a problem.
     *
     * Setting it as both a system property and a project property with the same value is allowed as a valid
     * migration state, so in that case we don't report a problem.
     */
    @Override
    public void validatePropertyConfiguration(String propertyName) {
        Map<String, String> projectProperties = startParameter.getProjectPropertiesUntracked();
        if (!projectProperties.containsKey(propertyName)) {
            return;
        }

        String projectProperty = projectProperties.get(propertyName);
        Properties systemProperties = System.getProperties();
        if (systemProperties.containsKey(propertyName) && projectProperty.equals(systemProperties.get(propertyName))) {
            // Set as both a system property and a project property with the same value: an allowed migration state.
            return;
        }

        // The property is set as a project property, which is no longer supported.  This covers the case where it is
        // only set as a project property, as well as the case where it is also set as a system property but with a
        // different value.
        InvalidUserDataException exception = new InvalidUserDataException("Specifying '" + propertyName + "' as a project property on the command line is no longer supported. " +
            "Instead, specify it as a Gradle property: '-D" + propertyName + "=" + projectProperty + "'.");
        ProblemId problemId = problems.getGroups().getProvisioning().getToolsAndToolchains().problemId("Toolchain property set as project property");
        throw problems.getReporter().throwing(exception, problemId, spec -> spec
            .contextualLabel(exception.getMessage())
            .solution("Specify '" + propertyName + "' as a Gradle property with '-D" + propertyName + "' instead of as a project property with '-P" + propertyName + "'")
        );
    }

    /**
     * If daemon JVM criteria are configured, validate that all properties related to toolchain discovery are set as Gradle properties.
     */
    @Override
    public void validateAllPropertiesConfigurationsForDaemonJvmToolchains() {
        if (startParameter.isDaemonJvmCriteriaConfigured()) {
            validatePropertyConfiguration(EnvironmentVariableListInstallationSupplier.JAVA_INSTALLATIONS_FROM_ENV_PROPERTY);
            validatePropertyConfiguration(LocationListInstallationSupplier.JAVA_INSTALLATIONS_PATHS_PROPERTY);
            validatePropertyConfiguration(ToolchainConfiguration.AUTO_DETECT);
            validatePropertyConfiguration(AutoInstalledInstallationSupplier.AUTO_DOWNLOAD);
            validatePropertyConfiguration(IntellijInstallationSupplier.INTELLIJ_JDK_DIR_PROPERTY);
        }
    }
}
