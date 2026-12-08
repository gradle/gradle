/*
 * Copyright 2012 the original author or authors.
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

package org.gradle.api.internal.artifacts.ivyservice.dependencysubstitution;

import com.google.common.collect.ImmutableList;
import org.gradle.api.Action;
import org.gradle.api.artifacts.ArtifactSelectionDetails;
import org.gradle.api.artifacts.DependencyResolveDetails;
import org.gradle.api.artifacts.ModuleIdentifier;
import org.gradle.api.artifacts.ModuleVersionIdentifier;
import org.gradle.api.artifacts.ModuleVersionSelector;
import org.gradle.api.artifacts.component.ComponentSelector;
import org.gradle.api.artifacts.component.ModuleComponentSelector;
import org.gradle.api.internal.artifacts.DefaultModuleVersionSelector;
import org.gradle.api.internal.artifacts.component.ComponentSelectorInternal;
import org.gradle.api.internal.artifacts.dependencies.DefaultImmutableVersionConstraint;
import org.gradle.api.internal.artifacts.dsl.ModuleComponentSelectorParsers;
import org.gradle.internal.component.external.model.DefaultModuleComponentSelector;
import org.gradle.internal.component.model.IvyArtifactName;
import org.gradle.internal.typeconversion.NotationParser;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;

/**
 * The details passed to one execution of an {@code eachDependency} rule, which records what the rule selects.
 */
public class DefaultDependencyResolveDetails implements DependencyResolveDetails {

    private static final NotationParser<Object, ModuleComponentSelector> USE_TARGET_NOTATION_PARSER = ModuleComponentSelectorParsers.parser("useTarget()");

    private final ComponentSelector requestedSelector;
    private final ModuleVersionIdentifier requested;
    private final ImmutableList<IvyArtifactName> requestedArtifacts;
    private final ComponentSelector previousTarget;

    private @Nullable ModuleComponentSelector selectedTarget;
    private @Nullable String reason;
    private @Nullable DefaultArtifactSelectionDetails artifactSelection;

    @Inject
    public DefaultDependencyResolveDetails(
        ComponentSelector requestedSelector,
        ModuleVersionIdentifier requested,
        ImmutableList<IvyArtifactName> requestedArtifacts,
        ComponentSelector previousTarget
    ) {
        this.requestedSelector = requestedSelector;
        this.requested = requested;
        this.requestedArtifacts = requestedArtifacts;
        this.previousTarget = previousTarget;
    }

    @Override
    public ModuleVersionSelector getRequested() {
        return DefaultModuleVersionSelector.newSelector(requested);
    }

    @Override
    public void useVersion(String version) {
        if (version == null) {
            throw new IllegalArgumentException("Configuring the dependency resolve details with 'null' version is not allowed.");
        }

        ModuleIdentifier targetModule;
        ComponentSelectorInternal currentTargetInternal = (ComponentSelectorInternal) getCurrentTarget();
        if (currentTargetInternal instanceof ModuleComponentSelector mcs) {
            targetModule = mcs.getModuleIdentifier();
        } else {
            // The current target is not a module component.
            // Using the module of the requested dependency is the best we can do.
            targetModule = requested.getModule();
        }

        this.selectedTarget = DefaultModuleComponentSelector.newSelector(
            targetModule,
            DefaultImmutableVersionConstraint.of(version),
            currentTargetInternal.getAttributes(),
            currentTargetInternal.getCapabilitySelectors()
        );
    }

    @Override
    public void useTarget(Object notation) {
        this.selectedTarget = USE_TARGET_NOTATION_PARSER.parseNotation(notation);
    }

    @Override
    public DependencyResolveDetails because(String description) {
        this.reason = description;
        return this;
    }

    @Override
    public DependencyResolveDetails artifactSelection(Action<? super ArtifactSelectionDetails> configurationAction) {
        if (artifactSelection == null) {
            this.artifactSelection = new DefaultArtifactSelectionDetails(requestedArtifacts);
        }
        configurationAction.execute(artifactSelection);
        return this;
    }

    @Override
    public ModuleVersionSelector getTarget() {
        ComponentSelector target = getCurrentTarget();
        if (target.equals(requestedSelector)) {
            return DefaultModuleVersionSelector.newSelector(requested);
        }
        // The target may already be modified from the original requested
        if (target instanceof ModuleComponentSelector mcs) {
            return DefaultModuleVersionSelector.newSelector(mcs);
        }
        // If the target is not a module component, it has not been modified from the requested
        return DefaultModuleVersionSelector.newSelector(requested);
    }

    /**
     * The target selected by this rule, or by the rules before it if this one selected none.
     */
    private ComponentSelector getCurrentTarget() {
        return selectedTarget != null ? selectedTarget : previousTarget;
    }

    /**
     * The target selected by the rule, if any.
     */
    public @Nullable ModuleComponentSelector getSelectedTarget() {
        return selectedTarget;
    }

    /**
     * The reason given for the target, if any.
     */
    public @Nullable String getReason() {
        return reason;
    }

    /**
     * The artifacts selected by the rule, if any.
     */
    public DependencySubstitutionRule.@Nullable ArtifactSelection getArtifactSelection() {
        if (artifactSelection == null) {
            return null;
        }
        return artifactSelection.toSelection();
    }

}
