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
import com.google.common.collect.ImmutableSet;
import org.gradle.api.Action;
import org.gradle.api.artifacts.DependencyArtifactSelector;
import org.gradle.api.artifacts.DependencyResolveDetails;
import org.gradle.api.artifacts.DependencySubstitution;
import org.gradle.api.artifacts.DependencySubstitutions;
import org.gradle.api.artifacts.ModuleDependencyCapabilitiesHandler;
import org.gradle.api.artifacts.ModuleIdentifier;
import org.gradle.api.artifacts.ModuleVersionIdentifier;
import org.gradle.api.artifacts.VariantSelectionDetails;
import org.gradle.api.artifacts.component.ComponentSelector;
import org.gradle.api.artifacts.component.ModuleComponentSelector;
import org.gradle.api.artifacts.component.ProjectComponentSelector;
import org.gradle.api.artifacts.result.ComponentSelectionCause;
import org.gradle.api.artifacts.result.ComponentSelectionDescriptor;
import org.gradle.api.attributes.AttributeContainer;
import org.gradle.api.attributes.Category;
import org.gradle.api.capabilities.Capability;
import org.gradle.api.internal.artifacts.ComponentSelectorConverter;
import org.gradle.api.internal.artifacts.configurations.MutationValidator;
import org.gradle.api.internal.artifacts.dependencies.DefaultMutableModuleDependencyCapabilitiesHandler;
import org.gradle.api.internal.artifacts.dependencies.ModuleDependencyCapabilitiesInternal;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.ComponentSelectionDescriptorFactory;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.ComponentSelectionDescriptorInternal;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.ComponentSelectionReasons;
import org.gradle.api.internal.attributes.AttributeContainerInternal;
import org.gradle.api.internal.attributes.AttributesFactory;
import org.gradle.api.internal.attributes.ImmutableAttributes;
import org.gradle.api.internal.catalog.parser.StrictVersionParser;
import org.gradle.api.internal.project.ProjectIdentity;
import org.gradle.internal.Describables;
import org.gradle.internal.build.BuildState;
import org.gradle.internal.component.external.model.DefaultModuleComponentSelector;
import org.gradle.internal.component.local.model.DefaultProjectComponentSelector;
import org.gradle.internal.exceptions.DiagnosticsVisitor;
import org.gradle.internal.instantiation.InstanceFactory;
import org.gradle.internal.reflect.Instantiator;
import org.gradle.internal.typeconversion.NotationConvertResult;
import org.gradle.internal.typeconversion.NotationConverter;
import org.gradle.internal.typeconversion.NotationParser;
import org.gradle.internal.typeconversion.NotationParserBuilder;
import org.gradle.internal.typeconversion.TypeConversionException;
import org.gradle.util.Path;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.util.function.BinaryOperator;

public class DefaultDependencySubstitutions implements DependencySubstitutionsInternal {

    private final ComponentSelectionDescriptor reason;

    /**
     * Returns the target to use for a requested dependency matched by a {@code substitute(...).using(...)} rule,
     * given the target declared with {@link Substitution#using(ComponentSelector)}.
     */
    private final BinaryOperator<ComponentSelector> targetMapper;

    private final Instantiator instantiator;
    private final InstanceFactory<DefaultDependencySubstitution> substitutionFactory;
    private final StrictVersionParser versionParser;
    private final AttributesFactory attributesFactory;
    private final ComponentSelectionDescriptorFactory componentSelectionDescriptorFactory;
    private final NotationParser<Object, Capability> capabilityNotationParser;
    private final NotationParser<Object, ComponentSelector> moduleSelectorNotationParser;
    private final NotationParser<Object, ProjectComponentSelector> projectSelectorNotationParser;

    private DependencySubstitutionRules substitutionRules;
    private MutationValidator mutationValidator = MutationValidator.IGNORE;

    public static DefaultDependencySubstitutions create(
        BuildState build,
        ComponentSelectionDescriptor reason,
        BinaryOperator<ComponentSelector> targetMapper,
        Instantiator instantiator,
        InstanceFactory<DefaultDependencySubstitution> substitutionFactory,
        StrictVersionParser versionParser,
        AttributesFactory attributesFactory,
        ComponentSelectionDescriptorFactory componentSelectionDescriptorFactory,
        NotationParser<Object, Capability> capabilityNotationParser,
        NotationParser<Object, ComponentSelector> moduleSelectorNotationParser
    ) {
        NotationParser<Object, ProjectComponentSelector> projectSelectorNotationParser = NotationParserBuilder
            .toType(ProjectComponentSelector.class)
            .fromCharSequence(new ProjectPathConverter(build))
            .toComposite();

        return instantiator.newInstance(
            DefaultDependencySubstitutions.class,
            reason,
            targetMapper,
            DependencySubstitutionRules.EMPTY,
            instantiator,
            substitutionFactory,
            versionParser,
            attributesFactory,
            componentSelectionDescriptorFactory,
            capabilityNotationParser,
            moduleSelectorNotationParser,
            projectSelectorNotationParser
        );
    }

    @Inject
    public DefaultDependencySubstitutions(
        ComponentSelectionDescriptor reason,
        BinaryOperator<ComponentSelector> targetMapper,
        DependencySubstitutionRules substitutionRules,
        Instantiator instantiator,
        InstanceFactory<DefaultDependencySubstitution> substitutionFactory,
        StrictVersionParser versionParser,
        AttributesFactory attributesFactory,
        ComponentSelectionDescriptorFactory componentSelectionDescriptorFactory,
        NotationParser<Object, Capability> capabilityNotationParser,
        NotationParser<Object, ComponentSelector> moduleSelectorNotationParser,
        NotationParser<Object, ProjectComponentSelector> projectSelectorNotationParser
    ) {
        this.reason = reason;
        this.targetMapper = targetMapper;
        this.substitutionRules = substitutionRules;
        this.instantiator = instantiator;
        this.substitutionFactory = substitutionFactory;
        this.versionParser = versionParser;
        this.attributesFactory = attributesFactory;
        this.componentSelectionDescriptorFactory = componentSelectionDescriptorFactory;
        this.capabilityNotationParser = capabilityNotationParser;
        this.moduleSelectorNotationParser = moduleSelectorNotationParser;
        this.projectSelectorNotationParser = projectSelectorNotationParser;
    }

    @Override
    public void discard() {
        substitutionRules = DependencySubstitutionRules.EMPTY;
    }

    @Override
    public DependencySubstitutionRules getRules() {
        return substitutionRules;
    }

    private void addRule(DependencySubstitutionRule rule, boolean mayAddProjectDependency) {
        mutationValidator.validateMutation(MutationValidator.MutationType.STRATEGY);
        substitutionRules = substitutionRules.add(rule, mayAddProjectDependency);
    }

    @Override
    public DependencySubstitutions all(Action<? super DependencySubstitution> rule) {
        addRule((requested, requestedArtifacts, previousTarget) -> {
            DefaultDependencySubstitution details = substitutionFactory.newInstance(
                requested,
                requestedArtifacts,
                projectSelectorNotationParser,
                versionParser
            );
            rule.execute(details);
            return toSelection(details.getTarget(), details.getReason(), details.getArtifactSelection());
        }, true);
        return this;
    }

    @Override
    public DependencySubstitutions allWithDependencyResolveDetails(Action<? super DependencyResolveDetails> rule, ComponentSelectorConverter componentSelectorConverter) {
        addRule((requested, requestedArtifacts, previousTarget) -> {
            ModuleVersionIdentifier requestedId = componentSelectorConverter.getModuleVersionId(requested);
            DefaultDependencyResolveDetails details = instantiator.newInstance(
                DefaultDependencyResolveDetails.class,
                requested,
                requestedId,
                requestedArtifacts,
                previousTarget
            );
            rule.execute(details);
            return toSelection(details.getSelectedTarget(), details.getReason(), details.getArtifactSelection());
        }, false);
        return this;
    }

    private DependencySubstitutionRule.@Nullable Selection toSelection(
        @Nullable ComponentSelector target,
        @Nullable String reason,
        DependencySubstitutionRule.@Nullable ArtifactSelection artifacts
    ) {
        if (target == null) {
            if (artifacts == null) {
                return null;
            }
            return new DependencySubstitutionRule.Selection(null, null, artifacts);
        }

        ComponentSelectionDescriptorInternal descriptor = reason != null
            ? componentSelectionDescriptorFactory.newDescriptor(ComponentSelectionCause.SELECTED_BY_RULE, reason)
            : ComponentSelectionReasons.SELECTED_BY_RULE;
        return new DependencySubstitutionRule.Selection(target, descriptor, artifacts);
    }

    @Override
    public ComponentSelector module(String notation) {
        return moduleSelectorNotationParser.parseNotation(notation);
    }

    @Override
    public ProjectComponentSelector project(final String path) {
        return projectSelectorNotationParser.parseNotation(path);
    }

    @Override
    public ComponentSelector platform(ComponentSelector selector) {
        return variant(selector, VariantSelectionDetails::platform);
    }

    @Override
    public ComponentSelector variant(ComponentSelector selector, Action<? super VariantSelectionDetails> detailsAction) {
        DefaultVariantSelectionDetails details = instantiator.newInstance(DefaultVariantSelectionDetails.class,
            attributesFactory,
            instantiator,
            capabilityNotationParser,
            selector);
        detailsAction.execute(details);
        return details.selector;
    }

    @Override
    public Substitution substitute(final ComponentSelector substituted) {
        return new Substitution() {

            ComponentSelectionDescriptorInternal substitutionReason = (ComponentSelectionDescriptorInternal) reason;
            DependencySubstitutionRule.@Nullable ArtifactSelection artifacts;

            @Override
            public Substitution because(String description) {
                substitutionReason = substitutionReason.withDescription(Describables.of(description));
                return this;
            }

            @Override
            public Substitution withClassifier(String classifier) {
                // TODO: The current implementation does not match the interface description. It adds an artifact to those
                //  added by withClassifier, rather than replacing existing artifacts that were added.
                addArtifact(new DefaultDependencyArtifactSelector("jar", null, classifier));
                return this;
            }

            @Override
            public Substitution withoutClassifier() {
                // TODO: The current implementation does not match the interface description. It adds an artifact
                //  without a classifier to those added by withClassifier, instead of removing them.
                addArtifact(new DefaultDependencyArtifactSelector("jar", null, null));
                return this;
            }

            private void addArtifact(DependencyArtifactSelector selector) {
                if (artifacts == null) {
                    artifacts = new DependencySubstitutionRule.ArtifactSelection(false, ImmutableList.of(selector));
                } else {
                    ImmutableList<DependencyArtifactSelector> selectors = ImmutableList.<DependencyArtifactSelector>builder()
                        .addAll(artifacts.selectors())
                        .add(selector)
                        .build();
                    artifacts = new DependencySubstitutionRule.ArtifactSelection(artifacts.replacesPrevious(), selectors);
                }
            }

            @Override
            public Substitution withoutArtifactSelectors() {
                artifacts = new DependencySubstitutionRule.ArtifactSelection(true, ImmutableList.of());
                return this;
            }

            @Override
            public Substitution using(ComponentSelector target) {
                DefaultDependencySubstitution.validateTarget(target);

                // A project is involved, need to be aware of it
                boolean projectInvolved = substituted instanceof ProjectComponentSelector || target instanceof ProjectComponentSelector;

                if (substituted instanceof UnversionedModuleComponentSelector) {
                    final ModuleIdentifier moduleId = ((UnversionedModuleComponentSelector) substituted).getModuleIdentifier();
                    if (target instanceof ModuleComponentSelector) {
                        if (((ModuleComponentSelector) target).getModuleIdentifier().equals(moduleId)) {
                            // This substitution is effectively a force
                            substitutionReason = substitutionReason.markAsEquivalentToForce();
                        }
                    }
                    ComponentSelectionDescriptorInternal selectionReason = substitutionReason;
                    addRule((requested, requestedArtifacts, previousTarget) -> {
                        if (requested instanceof ModuleComponentSelector mcs && moduleId.equals(mcs.getModuleIdentifier())) {
                            return new DependencySubstitutionRule.Selection(targetMapper.apply(target, requested), selectionReason, artifacts);
                        }
                        return null;
                    }, projectInvolved);
                } else {
                    ComponentSelectionDescriptorInternal selectionReason = substitutionReason;
                    addRule((requested, requestedArtifacts, previousTarget) -> {
                        if (substituted.equals(requested)) {
                            return new DependencySubstitutionRule.Selection(targetMapper.apply(target, requested), selectionReason, artifacts);
                        }
                        return null;
                    }, projectInvolved);
                }
                return this;
            }
        };
    }

    @Override
    public void setMutationValidator(MutationValidator validator) {
        mutationValidator = validator;
    }

    @Override
    public DependencySubstitutionsInternal copy() {
        return new DefaultDependencySubstitutions(
            reason,
            targetMapper,
            substitutionRules,
            instantiator,
            substitutionFactory,
            versionParser,
            attributesFactory,
            componentSelectionDescriptorFactory,
            capabilityNotationParser,
            moduleSelectorNotationParser,
            projectSelectorNotationParser
        );
    }

    private static class ProjectPathConverter implements NotationConverter<String, ProjectComponentSelector> {

        private final BuildState build;

        private ProjectPathConverter(BuildState build) {
            this.build = build;
        }

        @Override
        public void describe(DiagnosticsVisitor visitor) {
            visitor.example("Project paths, e.g. ':api'.");
        }

        @Override
        public void convert(String notation, NotationConvertResult<? super ProjectComponentSelector> result) throws TypeConversionException {
            ProjectIdentity id = build.getProjects().getProject(Path.path(notation)).getIdentity();
            result.converted(new DefaultProjectComponentSelector(id, ImmutableAttributes.EMPTY, ImmutableSet.of()));
        }
    }

    public static class DefaultVariantSelectionDetails implements VariantSelectionDetails {
        private final AttributesFactory attributesFactory;
        private final Instantiator instantiator;
        private final NotationParser<Object, Capability> capabilityNotationParser;
        private ComponentSelector selector;

        @Inject
        public DefaultVariantSelectionDetails(
            AttributesFactory attributesFactory,
            Instantiator instantiator,
            NotationParser<Object, Capability> capabilityNotationParser,
            ComponentSelector selector
        ) {
            this.attributesFactory = attributesFactory;
            this.instantiator = instantiator;
            this.capabilityNotationParser = capabilityNotationParser;
            this.selector = selector;
        }

        private void createComponentOfCategory(String category) {
            if (selector instanceof ProjectComponentSelector) {
                AttributeContainerInternal container = createCategory(category);
                selector = DefaultProjectComponentSelector.withAttributes((ProjectComponentSelector) selector, container.asImmutable());
            } else if (selector instanceof ModuleComponentSelector) {
                AttributeContainerInternal container = createCategory(category);
                selector = DefaultModuleComponentSelector.withAttributes((ModuleComponentSelector) selector, container.asImmutable());
            }
        }

        private AttributeContainerInternal createCategory(String category) {
            AttributeContainer attributeContainer = attributesFactory.mutable();
            return (AttributeContainerInternal) attributeContainer
                .attribute(Category.CATEGORY_ATTRIBUTE, attributeContainer.named(Category.class, category));
        }

        @Override
        public void platform() {
            createComponentOfCategory(Category.REGULAR_PLATFORM);
        }

        @Override
        public void enforcedPlatform() {
            createComponentOfCategory(Category.ENFORCED_PLATFORM);
        }

        @Override
        public void library() {
            createComponentOfCategory(Category.LIBRARY);
        }

        @Override
        public void attributes(Action<? super AttributeContainer> configurationAction) {
            AttributeContainerInternal container = attributesFactory.mutable();
            configurationAction.execute(container);
            if (selector instanceof ProjectComponentSelector) {
                selector = DefaultProjectComponentSelector.withAttributes((ProjectComponentSelector) selector, container.asImmutable());
            } else if (selector instanceof ModuleComponentSelector) {
                selector = DefaultModuleComponentSelector.withAttributes((ModuleComponentSelector) selector, container.asImmutable());
            }
        }

        @Override
        public void capabilities(Action<? super ModuleDependencyCapabilitiesHandler> configurationAction) {
            ModuleDependencyCapabilitiesInternal handler = instantiator.newInstance(DefaultMutableModuleDependencyCapabilitiesHandler.class,
                capabilityNotationParser
            );
            configurationAction.execute(handler);
            if (selector instanceof ProjectComponentSelector) {
                selector = DefaultProjectComponentSelector.withCapabilities((ProjectComponentSelector) selector, ImmutableSet.copyOf(handler.getCapabilitySelectors().get()));
            } else if (selector instanceof ModuleComponentSelector) {
                selector = DefaultModuleComponentSelector.withCapabilities((ModuleComponentSelector) selector, ImmutableSet.copyOf(handler.getCapabilitySelectors().get()));
            }
        }
    }

}
