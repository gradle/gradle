/*
 * Copyright 2015 the original author or authors.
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
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.artifacts.ArtifactSelectionDetails;
import org.gradle.api.artifacts.DependencySubstitution;
import org.gradle.api.artifacts.MutableVersionConstraint;
import org.gradle.api.artifacts.VersionConstraint;
import org.gradle.api.artifacts.component.ComponentSelector;
import org.gradle.api.artifacts.component.ProjectComponentSelector;
import org.gradle.api.internal.artifacts.DefaultModuleIdentifier;
import org.gradle.api.internal.artifacts.ImmutableVersionConstraint;
import org.gradle.api.internal.artifacts.component.ComponentSelectorInternal;
import org.gradle.api.internal.artifacts.dependencies.DefaultImmutableVersionConstraint;
import org.gradle.api.internal.artifacts.dependencies.DefaultMutableVersionConstraint;
import org.gradle.api.internal.artifacts.dsl.ComponentSelectorParsers;
import org.gradle.api.internal.catalog.parser.StrictVersionParser;
import org.gradle.internal.component.external.model.DefaultModuleComponentSelector;
import org.gradle.internal.component.local.model.DefaultProjectComponentSelector;
import org.gradle.internal.component.model.IvyArtifactName;
import org.gradle.internal.typeconversion.NotationParser;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;

/**
 * The substitution passed to one execution of a rule, which records what the rule selects.
 */
public class DefaultDependencySubstitution implements DependencySubstitution {

    private static final NotationParser<Object, ComponentSelector> COMPONENT_SELECTOR_PARSER = ComponentSelectorParsers.parser();

    private final ComponentSelector requested;
    private final ImmutableList<IvyArtifactName> requestedArtifacts;
    private final NotationParser<Object, ProjectComponentSelector> projectSelectorFactory;
    private final StrictVersionParser versionParser;

    private @Nullable ComponentSelector target;
    private @Nullable String reason;
    private @Nullable DefaultArtifactSelectionDetails artifactSelection;

    @Inject
    public DefaultDependencySubstitution(
        ComponentSelector requested,
        ImmutableList<IvyArtifactName> requestedArtifacts,
        NotationParser<Object, ProjectComponentSelector> projectSelectorFactory,
        StrictVersionParser versionParser
    ) {
        this.requested = requested;
        this.requestedArtifacts = requestedArtifacts;
        this.projectSelectorFactory = projectSelectorFactory;
        this.versionParser = versionParser;
    }

    @Override
    public ComponentSelector getRequested() {
        return requested;
    }

    @Override
    public void useTarget(Object notation) {
        ComponentSelector target = COMPONENT_SELECTOR_PARSER.parseNotation(notation);
        validateTarget(target);
        this.target = target;
    }

    @Override
    public void useTarget(Object notation, String reason) {
        useTarget(notation);
        this.reason = reason;
    }

    @Override
    public void useModule(String group, String name, String version) {
        useModule(group, name, toVersionConstraint(versionParser.parse(version)));
    }

    private static ImmutableVersionConstraint toVersionConstraint(StrictVersionParser.RichVersion version) {
        if (version.strictly == null) {
            return DefaultImmutableVersionConstraint.of(version.require);
        }
        return DefaultImmutableVersionConstraint.of(version.prefer, version.strictly, version.strictly, ImmutableList.of());
    }

    @Override
    public void useModule(String group, String name, Action<? super MutableVersionConstraint> version) {
        DefaultMutableVersionConstraint versionConstraint = new DefaultMutableVersionConstraint("");
        version.execute(versionConstraint);
        useModule(group, name, versionConstraint.asImmutable());
    }

    @Override
    public void useModule(String group, String name, VersionConstraint version) {
        ComponentSelectorInternal requested = (ComponentSelectorInternal) getRequested();
        useTarget(DefaultModuleComponentSelector.newSelector(
            DefaultModuleIdentifier.newId(group, name),
            DefaultImmutableVersionConstraint.of(version),
            requested.getAttributes(),
            requested.getCapabilitySelectors()
        ));
    }

    @Override
    public void useProject(String path) {
        ComponentSelectorInternal requested = (ComponentSelectorInternal) getRequested();
        useTarget(DefaultProjectComponentSelector.withAttributesAndCapabilities(
            projectSelectorFactory.parseNotation(path),
            requested.getAttributes(),
            requested.getCapabilitySelectors()
        ));
    }

    @Override
    public void because(String reason) {
        this.reason = reason;
    }

    @Override
    public void artifactSelection(Action<? super ArtifactSelectionDetails> action) {
        if (artifactSelection == null) {
            artifactSelection = new DefaultArtifactSelectionDetails(requestedArtifacts);
        }
        action.execute(artifactSelection);
    }

    /**
     * The target selected by the rule, if any.
     */
    public @Nullable ComponentSelector getTarget() {
        return target;
    }

    /**
     * The reason given for the target, if any.
     */
    public @Nullable String getReason() {
        return reason;
    }

    /**
     * The configured artifact details, if any.
     */
    public DependencySubstitutionRule.@Nullable ArtifactSelection getArtifactSelection() {
        if (artifactSelection == null) {
            return null;
        }
        return artifactSelection.toSelection();
    }

    public static void validateTarget(ComponentSelector componentSelector) {
        if (componentSelector instanceof UnversionedModuleComponentSelector) {
            throw new InvalidUserDataException("Must specify version for target of dependency substitution");
        }
    }

}
