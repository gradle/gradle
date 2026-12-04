/*
 * Copyright 2019 the original author or authors.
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
package org.gradle.api.plugins.internal;

import org.gradle.api.InvalidUserCodeException;
import org.gradle.api.capabilities.Capability;
import org.gradle.api.internal.project.ProjectInternal;
import org.gradle.api.internal.provider.Providers;
import org.gradle.api.plugins.FeatureSpec;
import org.gradle.api.plugins.jvm.internal.DefaultJvmFeature;
import org.gradle.api.plugins.jvm.internal.JvmFeatureInternal;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSet;
import org.gradle.internal.component.external.model.DefaultImmutableCapability;
import org.gradle.internal.deprecation.DeprecationLogger;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public class DefaultJavaFeatureSpec implements FeatureSpec {

    private final String name;
    private final String dslName;
    private final Set<Capability> capabilities = new LinkedHashSet<>(1);
    private final ProjectInternal project;

    private SourceSet sourceSet;
    private boolean withJavadocJar = false;
    private boolean withSourcesJar = false;
    private boolean allowPublication = true;

    public DefaultJavaFeatureSpec(String name, String dslName, ProjectInternal project) {
        this.name = name;
        this.dslName = dslName;
        this.project = project;
    }

    @Override
    public void usingSourceSet(SourceSet sourceSet) {
        this.sourceSet = sourceSet;
    }

    @Override
    public void capability(String group, String name, String version) {
        capabilities.add(new DefaultImmutableCapability(group, name, version));
    }

    @Override
    public void withJavadocJar() {
        withJavadocJar = true;
    }

    @Override
    public void withSourcesJar() {
        withSourcesJar = true;
    }

    @Override
    public void disablePublication() {
        allowPublication = false;
    }

    public boolean isPublished() {
        return allowPublication;
    }

    public JvmFeatureInternal create() {
        if (sourceSet == null) {
            throw new InvalidUserCodeException("You must specify which source set to use for feature '" + name + "'");
        }

        if (SourceSet.isMain(sourceSet)) {
            DeprecationLogger.deprecateBehaviour(String.format("The '%s' feature was created using the main source set.", name))
                .withProblemName("Feature created from the main source set")
                .withAdvice("The main source set is reserved for production code and should not be used for features. Use another source set instead.")
                .willBecomeAnErrorInGradle10()
                .withUpgradeGuideSection(8, "deprecate_register_feature_main_source_set")
                .nagUser();
        }

        List<Provider<Capability>> capabilityProviders = capabilities.isEmpty()
            ? Collections.singletonList(JvmPluginsHelper.featureCapability(project, name))
            : capabilities.stream().<Provider<Capability>>map(Providers::of).collect(Collectors.toList());

        JvmFeatureInternal feature = new DefaultJvmFeature(name, dslName, sourceSet, capabilityProviders, project, SourceSet.isMain(sourceSet));
        feature.withApi();
        return feature;
    }

    /**
     * Return true if {@link #withJavadocJar} was called.
     */
    public boolean hasJavadocJar() {
        return withJavadocJar;
    }

    /**
     * Return true if {@link #withSourcesJar} was called.
     */
    public boolean hasSourcesJar() {
        return withSourcesJar;
    }

}
