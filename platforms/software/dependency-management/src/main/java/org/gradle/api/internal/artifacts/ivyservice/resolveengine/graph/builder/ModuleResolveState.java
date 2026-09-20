/*
 * Copyright 2017 the original author or authors.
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

package org.gradle.api.internal.artifacts.ivyservice.resolveengine.graph.builder;

import com.google.common.collect.Sets;
import org.gradle.api.artifacts.ModuleIdentifier;
import org.gradle.api.artifacts.component.ComponentIdentifier;
import org.gradle.api.artifacts.component.ComponentSelector;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.artifacts.component.ProjectComponentIdentifier;
import org.gradle.api.internal.artifacts.configurations.ConflictResolution;
import org.gradle.api.internal.artifacts.ivyservice.ivyresolve.strategy.Version;
import org.gradle.api.internal.artifacts.ivyservice.ivyresolve.strategy.VersionParser;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.graph.conflicts.CandidateModule;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.graph.selectors.SelectorStateResolver;
import org.gradle.api.internal.attributes.AttributeContainerInternal;
import org.gradle.api.internal.attributes.AttributeMergingException;
import org.gradle.api.internal.attributes.AttributesFactory;
import org.gradle.api.internal.attributes.ImmutableAttributes;
import org.gradle.internal.component.model.DependencyMetadata;
import org.gradle.internal.component.model.ForcingDependencyMetadata;
import org.gradle.internal.resolve.resolver.ComponentMetaDataResolver;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Resolution state for a given module.
 */
public class ModuleResolveState implements CandidateModule {
    private static final Logger LOGGER = LoggerFactory.getLogger(ModuleResolveState.class);
    private static final int MAX_SELECTION_CHANGE = 50;

    private final ResolveState resolveState;
    private final ModuleIdentifier id;
    private final ComponentMetaDataResolver metaDataResolver;
    private final List<EdgeState> unattachedEdges = new LinkedList<>();
    private final Map<String, ComponentState> versions = new LinkedHashMap<>();
    private final ModuleSelectors<SelectorState> selectors;
    private final ConflictResolution conflictResolution;
    private final AttributesFactory attributesFactory;
    private final Comparator<Version> versionComparator;
    private final VersionParser versionParser;
    final ResolveOptimizations resolveOptimizations;
    private final boolean rootModule;
    private SelectorStateResolver<ComponentState> selectorStateResolver;
    private final PendingDependencies pendingDependencies;
    private @Nullable ComponentState selected;
    /**
     * The merged attributes of all component selectors that are currently used by at least
     * one constraint edge. Null when invalidated. Recomputed on demand.
     */
    private @Nullable ImmutableAttributes mergedConstraintAttributes = ImmutableAttributes.EMPTY;
    private @Nullable AttributeMergingException attributeMergingError;
    private @Nullable VirtualPlatformState platformState;
    private boolean overriddenSelection;
    private @Nullable Set<VirtualPlatformState> platformOwners;
    private boolean replaced = false;
    private boolean inConflict;
    private int selectionChangedCounter;

    /**
     * The distinct projects seen resolving as this module. Null until a project component appears.
     */
    private @Nullable Set<ProjectComponentIdentifier> allProjectComponents;

    ModuleResolveState(
        ResolveState resolveState,
        ModuleIdentifier id,
        ComponentMetaDataResolver metaDataResolver,
        AttributesFactory attributesFactory,
        Comparator<Version> versionComparator,
        VersionParser versionParser,
        SelectorStateResolver<ComponentState> selectorStateResolver,
        ResolveOptimizations resolveOptimizations,
        boolean rootModule,
        ConflictResolution conflictResolution
    ) {
        this.resolveState = resolveState;
        this.id = id;
        this.metaDataResolver = metaDataResolver;
        this.attributesFactory = attributesFactory;
        this.versionComparator = versionComparator;
        this.versionParser = versionParser;
        this.resolveOptimizations = resolveOptimizations;
        this.rootModule = rootModule;
        this.pendingDependencies = new PendingDependencies(id);
        this.selectorStateResolver = selectorStateResolver;
        this.selectors = new ModuleSelectors<>(versionComparator, versionParser);
        this.conflictResolution = conflictResolution;
    }

    ResolveState getResolveState() {
        return resolveState;
    }

    void setSelectorStateResolver(SelectorStateResolver<ComponentState> selectorStateResolver) {
        this.selectorStateResolver = selectorStateResolver;
    }

    void registerPlatformOwner(VirtualPlatformState owner) {
        if (platformOwners == null) {
            platformOwners = Sets.newHashSetWithExpectedSize(1);
        }
        platformOwners.add(owner);
    }

    public Set<VirtualPlatformState> getPlatformOwners() {
        return platformOwners == null ? Collections.emptySet() : platformOwners;
    }

    @Override
    public String toString() {
        return id.toString();
    }

    @Override
    public ModuleIdentifier getId() {
        return id;
    }

    @Override
    @SuppressWarnings("MixedMutabilityReturnType")
    public Collection<ComponentState> getVersions() {
        if (this.versions.isEmpty()) {
            return Collections.emptyList();
        }
        Collection<ComponentState> values = this.versions.values();
        if (areAllCandidatesForSelection(values)) {
            return values;
        }
        List<ComponentState> versions = new ArrayList<>(values.size());
        for (ComponentState componentState : values) {
            if (componentState.isNotEvicted()) {
                versions.add(componentState);
            }
        }
        return versions;
    }

    /**
     * Get all versions of this module that have been seen during graph resolution,
     * even those which are no longer candidates for selection.
     */
    public Collection<ComponentState> getAllVersions() {
        return this.versions.values();
    }

    private static boolean areAllCandidatesForSelection(Collection<ComponentState> values) {
        boolean allCandidates = true;
        for (ComponentState value : values) {
            if (!value.isNotEvicted()) {
                allCandidates = false;
                break;
            }
        }
        return allCandidates;
    }

    @Nullable
    public ComponentState getSelected() {
        return selected;
    }

    /**
     * Selects the target component for this module for the first time.
     * Any existing versions will be evicted.
     */
    public void select(ComponentState selected) {
        assert this.selected == null;
        this.selected = selected;
        this.replaced = false;

        evictOtherComponents(selected);
    }

    @SuppressWarnings("ReferenceEquality") //TODO: evaluate errorprone suppression (https://github.com/gradle/gradle/issues/35864)
    private void evictOtherComponents(ComponentState selected) {
        for (ComponentState version : versions.values()) {
            if (version != selected) {
                version.evict();
            } else {
                // TODO: It is suspicious if an evicted component became selected. Once evicted, a component should not be able to be selected.
                version.unEvict();
            }
        }
    }

    /**
     * True if this module is part of a module conflict, false otherwise.
     */
    public boolean isInModuleConflict() {
        return inConflict;
    }

    /**
     * Marks this module as being part of a module conflict, queueing up all nodes
     * of the current selected component so their subgraphs are deconstructed.
     */
    public void markInModuleConflict() {
        this.inConflict = true;
        assert selected != null;
        for (NodeState node : selected.getNodes()) {
            resolveState.onFewerSelected(node);
        }

        replaced = false;
    }

    /**
     * Resolve a module conflict this module is involved in.
     */
    @SuppressWarnings("ReferenceEquality") //TODO: evaluate errorprone suppression (https://github.com/gradle/gradle/issues/35864)
    public void resolveModuleConflict(ComponentState newSelection) {
        assert inConflict;
        this.inConflict = false;
        if (newSelection.getModule() == this) {
            assert this.selected == newSelection;
            for (NodeState node : newSelection.getNodes()) {
                resolveState.onMoreSelected(node);
            }
            attachUnattachedEdges();
        } else {
            changeSelection(newSelection);
        }
    }

    @Override
    @SuppressWarnings("ReferenceEquality") //TODO: evaluate errorprone suppression (https://github.com/gradle/gradle/issues/35864)
    public void changeSelection(ComponentState newSelection) {
        ComponentState oldSelected = this.selected;
        this.selected = newSelection;
        this.replaced = !newSelection.getModule().getId().equals(getId());

        if (replaced) {
            this.overriddenSelection = true;
            newSelection.getModule().getPendingDependencies().retarget(pendingDependencies);
        }

        evictOtherComponents(newSelection);

        if (oldSelected != null && oldSelected != newSelection) {
            for (NodeState node : oldSelected.getNodes()) {
                node.maybeResolveCapabilityReplacement().restartIncomingEdges();
            }
        }
        for (SelectorState selector : selectors) {
            selector.overrideSelection(newSelection);
        }
        attachUnattachedEdges();
    }

    private void attachUnattachedEdges() {
        if (unattachedEdges.size() == 1) {
            EdgeState singleEdge = unattachedEdges.get(0);
            singleEdge.retarget();
        } else if (!unattachedEdges.isEmpty()) {
            for (EdgeState edge : new ArrayList<>(unattachedEdges)) {
                edge.retarget();
            }
        }
    }

    public void addUnattachedEdge(EdgeState edge) {
        if (!edge.isUnattached()) {
            unattachedEdges.add(edge);
            edge.markUnattached();
        }
    }

    public void removeUnattachedEdge(EdgeState edge) {
        if (unattachedEdges.remove(edge)) {
            edge.markNotUnattached();
        }
    }

    public ComponentState getVersion(ComponentIdentifier componentIdentifier, String version) {
        // TODO: If two components have the same version, we silently alias them here. We should
        // instead handle this more explicitly. Should this be a version conflict? How would we
        // resolve it (they have the same version). A capability conflict? Should we fail outright?
        // This generally occurs when a project claims the same version as a published component.
        ComponentState componentState = versions.computeIfAbsent(version, v ->
            new ComponentState(resolveState.getIdGenerator().nextGraphNodeId(), this, v, componentIdentifier, metaDataResolver)
        );

        recordProjectComponent(componentIdentifier);

        // Starting in Gradle 10, the root component's module identity will no longer
        // be the module identity of the project performing dependency resolution.
        // In Gradle 10, attempting to resolve the root component using its old module coordinates will no
        // longer resolve the project component of the project performing resolution, but will
        // instead attempt to resolve the component from external repositories.
        if (componentState.isRoot()) {
            if (componentIdentifier instanceof ModuleComponentIdentifier) {
                RootComponentDeprecations.nagDependingOnRootCoordinates();
            } else if (componentIdentifier instanceof ProjectComponentIdentifier pId && !componentIdentifier.equals(componentState.getComponentId())) {
                // Another project with the same coordinates and version is aliased to the root component
                RootComponentDeprecations.nagDependingOnProjectWithRootCoordinates(pId);
            }
        }

        return componentState;
    }

    /**
     * Records a project resolving as this module.
     */
    private void recordProjectComponent(ComponentIdentifier candidate) {
        if (!(candidate instanceof ProjectComponentIdentifier project)) {
            return;
        }
        if (allProjectComponents == null) {
            allProjectComponents = new LinkedHashSet<>(2);
        }
        allProjectComponents.add(project);
    }

    /**
     * The projects resolving as this module when more than one does, which means resolution cannot
     * tell them apart. Null otherwise.
     * <p>
     * The project performing resolution is not counted. Whether a dependency resolves to it is
     * decided by its module identity, which changes in Gradle 10, and is covered by
     * {@link RootComponentDeprecations}.
     *
     * @param resolvingComponent the root component of the resolution
     */
    @Nullable Set<ProjectComponentIdentifier> getCollidingProjects(ComponentIdentifier resolvingComponent) {
        if (allProjectComponents == null) {
            return null;
        }
        Set<ProjectComponentIdentifier> projects = new LinkedHashSet<>(allProjectComponents);
        projects.remove(resolvingComponent);
        return projects.size() > 1 ? projects : null;
    }

    void addSelector(SelectorState selector, boolean deferSelection) {
        selectors.add(selector, deferSelection);
        if (overriddenSelection) {
            assert selected != null : "An overridden module cannot have selected == null";
            selector.overrideSelection(selected);
        }
    }

    void removeSelector(SelectorState selector) {
        selectors.remove(selector);
    }

    public ModuleSelectors<SelectorState> getSelectors() {
        return selectors;
    }

    List<EdgeState> getUnattachedEdges() {
        return unattachedEdges;
    }

    ImmutableAttributes getMergedConstraintAttributes() {
        if (mergedConstraintAttributes == null) {
            ImmutableAttributes merged = ImmutableAttributes.EMPTY;
            for (SelectorState selectorState : selectors) {
                merged = appendConstraintAttributes(merged, selectorState);
            }
            mergedConstraintAttributes = merged;
        }
        if (attributeMergingError != null) {
            throw new IncompatibleDependencyAttributesException(this, attributeMergingError);
        }
        return mergedConstraintAttributes;
    }

    /**
     * Invalidate the merged constraint attributes, for example, when a selector starts or
     * stops being used by constraint edges.
     */
    // TODO: The merged constraint attributes feed back into the resolution of this module's
    //  selectors. When the merged attributes change, any existing resolution of this module's
    //  selectors is potentially stale and should be invalidated as well.
    void invalidateMergedConstraintAttributes() {
        mergedConstraintAttributes = null;
    }

    private ImmutableAttributes appendConstraintAttributes(ImmutableAttributes dependencyAttributes, SelectorState selectorState) {
        try {
            if (selectorState.isUsedByConstraint()) {
                ComponentSelector selector = selectorState.getComponentSelector();
                ImmutableAttributes attributes = ((AttributeContainerInternal) selector.getAttributes()).asImmutable();
                dependencyAttributes = attributesFactory.safeConcat(attributes, dependencyAttributes);
            }
        } catch (AttributeMergingException e) {
            attributeMergingError = e;
        }
        return dependencyAttributes;
    }

    void visitIncomingEdges(Consumer<? super EdgeState> visitor) {
        if (selected != null) {
            for (NodeState node : selected.getNodes()) {
                for (EdgeState incomingEdge : node.getIncomingEdges()) {
                    visitor.accept(incomingEdge);
                }
            }
        }
    }

    VirtualPlatformState getPlatformState() {
        if (platformState == null) {
            platformState = new VirtualPlatformState(versionComparator, versionParser, this, resolveOptimizations);
        }
        return platformState;
    }

    @Override
    public boolean isVirtualPlatform() {
        return platformState != null && !platformState.getParticipatingModules().isEmpty();
    }

    void disconnectIncomingEdge(NodeState removalSource, EdgeState incomingEdge) {
        // Remove the unattached edge first, as clearing the selector may trigger re-selection and mutate the unattached edge
        removeUnattachedEdge(incomingEdge);
        boolean needsSelection = incomingEdge.clearSelector();
        boolean isPending = false;
        if (!incomingEdge.isConstraint()) {
            pendingDependencies.decreaseHardEdgeCount();
            if (pendingDependencies.isPending()) {
                // We are back to pending, since we no longer have any hard edges targeting us.
                // All incoming constraint edges must now be removed, as we are no longer part of the graph.
                clearIncomingAttachedConstraints(removalSource);
                clearIncomingUnattachedConstraints(removalSource);
                isPending = true;
            }
        }
        // We removed an edge targeting this module, which dropped an existing selector, requiring this
        // module to select a new target component.
        if (needsSelection && !isPending && getSelectors().size() != 0 && getSelected() != null) {
            maybeUpdateSelection();
        }
    }

    private void clearIncomingAttachedConstraints(NodeState removalSource) {
        if (selected != null) {
            for (NodeState node : selected.getNodes()) {
                List<EdgeState> removedEdges = node.removeAllIncomingEdges();
                for (EdgeState incomingEdge : removedEdges) {
                    disconnectIncomingConstraint(removalSource, incomingEdge);
                }
            }
        }
    }

    private void clearIncomingUnattachedConstraints(NodeState removalSource) {
        for (EdgeState unattachedEdge : unattachedEdges) {
            disconnectIncomingConstraint(removalSource, unattachedEdge);
            unattachedEdge.markNotUnattached();
        }
        unattachedEdges.clear();
    }

    private void disconnectIncomingConstraint(NodeState removalSource, EdgeState incomingEdge) {
        // Since we are back to pending, any edges targeting this module must be a constraint.
        assert incomingEdge.getDependencyMetadata().isConstraint();

        NodeState from = incomingEdge.getFrom();
        if (from != removalSource) {
            // Only remove edges that come from a different node than the source of the dependency going
            // back to pending. The source of the removal is already removing outgoing edges from itself.
            from.removeOutgoingEdge(incomingEdge);
        }
        pendingDependencies.registerConstraintProvider(from);
    }

    boolean isPending() {
        return pendingDependencies.isPending();
    }

    PendingDependencies getPendingDependencies() {
        if (replaced) {
            return selected.getModule().getPendingDependencies();
        }
        return pendingDependencies;
    }

    void registerConstraintProvider(NodeState node) {
        pendingDependencies.registerConstraintProvider(node);
    }

    void unregisterConstraintProvider(NodeState nodeState) {
        pendingDependencies.unregisterConstraintProvider(nodeState);
    }

    @SuppressWarnings("ReferenceEquality") //TODO: evaluate errorprone suppression (https://github.com/gradle/gradle/issues/35864)
    public void maybeUpdateSelection() {
        if (replaced) {
            // Never update selection for a replaced module
            return;
        }
        if (!rootModule && selectors.checkDeferSelection()) {
            // Selection deferred as we know another selector will be added soon
            return;
        }
        ComponentState newSelected = selectorStateResolver.selectBest(getId(), selectors, this::getVersion);
        newSelected.setSelectors(selectors);
        if (selected == null) {
            select(newSelected);
        } else if (newSelected != selected) {
            if (++selectionChangedCounter > MAX_SELECTION_CHANGE) {
                // Let's ignore modules that are changing selection way too much, by keeping the highest version
                if (maybeSkipSelectionChange(newSelected)) {
                    // TODO: selectBest updates state, but we ignore that. We should do something with newSelected here
                    // or reset the selectors to before the selectBest call. Alternatively, we should fail here and ask
                    // the user to add a version constraint.
                    return;
                }
            }
            changeSelection(newSelected);
        }
    }

    private boolean maybeSkipSelectionChange(ComponentState newSelected) {
        if (selectionChangedCounter == MAX_SELECTION_CHANGE + 1) {
            LOGGER.warn("The dependency resolution engine wasn't able to find a version of module {} which satisfied all requirements because the graph wasn't stable enough. " +
                "The highest version was selected in order to stabilize selection.\n" +
                "Features available in a stable graph like version alignment are not guaranteed in this case.", id);
        }
        boolean newSelectedIsProject = false;
        if (conflictResolution == ConflictResolution.preferProjectModules) {
            if (newSelected.getComponentId() instanceof ProjectComponentIdentifier) {
                // Keep the project selected
                newSelectedIsProject = true;
            }
        }
        Version newVersion = versionParser.transform(newSelected.getVersion());
        Version currentVersion = versionParser.transform(selected.getVersion());
        return !newSelectedIsProject && versionComparator.compare(newVersion, currentVersion) <= 0;
    }

    @Nullable
    String maybeFindForcedPlatformVersion() {
        ComponentState selected = getSelected();
        for (NodeState node : selected.getNodes()) {
            if (node.isSelected()) {
                for (EdgeState incomingEdge : node.getIncomingEdges()) {
                    DependencyMetadata dependencyMetadata = incomingEdge.getDependencyMetadata();
                    if (!(dependencyMetadata instanceof LenientPlatformDependencyMetadata) && dependencyMetadata instanceof ForcingDependencyMetadata) {
                        if (((ForcingDependencyMetadata) dependencyMetadata).isForce()) {
                            return selected.getVersion();
                        }
                    }
                }
            }
        }

        return null;
    }

    /**
     * Visit all edges targeting this module, including those which were not successfully
     * attached to a node.
     */
    public void visitAllIncomingEdges(Consumer<? super EdgeState> visitor) {
        visitIncomingEdges(visitor);
        getUnattachedEdges().forEach(visitor);
    }

}
