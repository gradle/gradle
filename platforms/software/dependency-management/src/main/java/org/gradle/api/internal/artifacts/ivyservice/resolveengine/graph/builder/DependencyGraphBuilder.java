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

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.google.common.collect.Lists;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.apache.commons.lang3.tuple.ImmutablePair;
import org.apache.commons.lang3.tuple.Pair;
import org.gradle.api.GradleException;
import org.gradle.api.artifacts.component.ComponentIdentifier;
import org.gradle.api.artifacts.component.ComponentSelector;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.artifacts.component.ModuleComponentSelector;
import org.gradle.api.internal.artifacts.ComponentSelectorConverter;
import org.gradle.api.internal.artifacts.ResolvedVersionConstraint;
import org.gradle.api.internal.artifacts.configurations.ConflictResolution;
import org.gradle.api.internal.artifacts.dsl.ImmutableModuleReplacements;
import org.gradle.api.internal.artifacts.ivyservice.ResolutionParameters;
import org.gradle.api.internal.artifacts.ivyservice.dependencysubstitution.DependencySubstitutionApplicator;
import org.gradle.api.internal.artifacts.ivyservice.ivyresolve.strategy.VersionComparator;
import org.gradle.api.internal.artifacts.ivyservice.ivyresolve.strategy.VersionParser;
import org.gradle.api.internal.artifacts.ivyservice.ivyresolve.strategy.VersionSelectorScheme;
import org.gradle.api.internal.artifacts.ivyservice.resolutionstrategy.CapabilitiesResolutionInternal;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.ModuleConflictResolver;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.excludes.ModuleExclusions;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.graph.DependencyGraphVisitor;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.graph.conflicts.CapabilitiesConflictHandler;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.graph.conflicts.Conflict;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.graph.conflicts.ModuleConflictHandler;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.graph.conflicts.VersionConflictException;
import org.gradle.api.internal.attributes.AttributeSchemaServices;
import org.gradle.api.internal.attributes.AttributesFactory;
import org.gradle.api.internal.capabilities.ImmutableCapability;
import org.gradle.api.specs.Spec;
import org.gradle.internal.component.external.model.ImmutableCapabilities;
import org.gradle.internal.component.local.model.LocalComponentGraphResolveState;
import org.gradle.internal.component.local.model.LocalVariantGraphResolveState;
import org.gradle.internal.component.model.ComponentGraphResolveMetadata;
import org.gradle.internal.component.model.ComponentIdGenerator;
import org.gradle.internal.component.model.DependencyMetadata;
import org.gradle.internal.component.model.GraphVariantSelector;
import org.gradle.internal.component.model.VariantGraphResolveMetadata;
import org.gradle.internal.component.resolution.failure.ResolutionFailureHandler;
import org.gradle.internal.component.resolution.failure.exception.AbstractResolutionFailureException;
import org.gradle.internal.component.resolution.failure.type.DynamicVersionsDisallowedFailure;
import org.gradle.internal.operations.BuildOperationExecutor;
import org.gradle.internal.resolve.ModuleVersionResolveException;
import org.gradle.internal.resolve.resolver.ComponentMetaDataResolver;
import org.gradle.internal.resolve.resolver.DependencyToComponentIdResolver;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.inject.Inject;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@ServiceScope(Scope.Project.class)
public class DependencyGraphBuilder {

    private static final Logger LOGGER = LoggerFactory.getLogger(DependencyGraphBuilder.class);

    private final ModuleExclusions moduleExclusions;
    private final AttributesFactory attributesFactory;
    private final AttributeSchemaServices attributeSchemaServices;
    private final VersionSelectorScheme versionSelectorScheme;
    private final VersionComparator versionComparator;
    private final ComponentIdGenerator idGenerator;
    private final VersionParser versionParser;
    private final GraphVariantSelector variantSelector;
    private final BuildOperationExecutor buildOperationExecutor;

    @Inject
    public DependencyGraphBuilder(
        ModuleExclusions moduleExclusions,
        AttributesFactory attributesFactory,
        AttributeSchemaServices attributeSchemaServices,
        VersionSelectorScheme versionSelectorScheme,
        VersionComparator versionComparator,
        ComponentIdGenerator idGenerator,
        VersionParser versionParser,
        GraphVariantSelector variantSelector,
        BuildOperationExecutor buildOperationExecutor
    ) {
        this.moduleExclusions = moduleExclusions;
        this.attributesFactory = attributesFactory;
        this.attributeSchemaServices = attributeSchemaServices;
        this.versionSelectorScheme = versionSelectorScheme;
        this.versionComparator = versionComparator;
        this.idGenerator = idGenerator;
        this.versionParser = versionParser;
        this.variantSelector = variantSelector;
        this.buildOperationExecutor = buildOperationExecutor;
    }

    public void resolve(
        LocalComponentGraphResolveState rootComponent,
        LocalVariantGraphResolveState rootVariant,
        List<? extends DependencyMetadata> syntheticDependencies,
        Spec<? super DependencyMetadata> edgeFilter,
        ComponentSelectorConverter componentSelectorConverter,
        DependencyToComponentIdResolver componentIdResolver,
        ComponentMetaDataResolver componentMetaDataResolver,
        ImmutableModuleReplacements moduleReplacements,
        DependencySubstitutionApplicator dependencySubstitutionApplicator,
        ModuleConflictResolver<ComponentState> moduleConflictResolver,
        ImmutableList<CapabilitiesResolutionInternal.CapabilityResolutionRule> capabilityResolutionRules,
        ResolutionParameters.SortOrder sortOrder,
        ConflictResolution conflictResolution,
        boolean failingOnDynamicVersions,
        boolean failingOnChangingVersions,
        ResolutionParameters.FailureResolutions failureResolutions,
        DependencyGraphVisitor modelVisitor
    ) {
        ResolveState resolveState = new ResolveState(
            idGenerator,
            rootComponent,
            rootVariant,
            componentIdResolver,
            componentMetaDataResolver,
            edgeFilter,
            moduleExclusions,
            componentSelectorConverter,
            attributesFactory,
            attributeSchemaServices,
            dependencySubstitutionApplicator,
            versionSelectorScheme,
            versionComparator,
            versionParser,
            conflictResolution,
            syntheticDependencies,
            moduleConflictResolver,
            moduleReplacements,
            capabilityResolutionRules,
            variantSelector
        );

        traverseGraph(resolveState);

        validateGraph(resolveState, failingOnDynamicVersions, failingOnChangingVersions, conflictResolution, failureResolutions);

        assembleResult(resolveState, sortOrder, modelVisitor);
    }

    /**
     * Traverses the dependency graph, resolving conflicts and building the paths from the root configuration.
     */
    private void traverseGraph(final ResolveState resolveState) {
        resolveState.onMoreSelected(resolveState.getRoot());
        final List<EdgeState> edges = new ArrayList<>();

        ModuleConflictHandler moduleConflictHandler = resolveState.getModuleConflictHandler();
        CapabilitiesConflictHandler capabilitiesConflictHandler = resolveState.getCapabilitiesConflictHandler();

        while (true) {
            NodeState node = resolveState.pollStrictVersionReset();
            if (node != null) {
                // Process resets before visits to prevent computing strict versions from stale state
                node.resetAncestorsStrictVersions();
            } else if (resolveState.peek() != null) {
                node = resolveState.pop();

                if (!node.shouldBuildSubgraph()) {
                    node.removeOutgoingEdges();
                    continue;
                }

                // This node is part of the graph. Check if it conflicts with any other node in the graph. The root is
                // always selected and cannot lose a conflict. Its capabilities are checked as part of validateGraph.
                if (!node.isRoot() && capabilitiesConflictHandler.registerCandidate(node)) {
                    // We have a conflict, so we need to resolve it first, since this node may not win the conflict.
                    // There is no reason to continue processing this node otherwise.
                    continue;
                }

                // This node is part of the graph and is not in conflict. Process its outgoing dependencies.
                edges.clear();
                node.visitOutgoingDependenciesAndCollectEdges(edges);
                resolveEdges(node, edges, resolveState);
                node.updateInheritableStrictVersions();
            } else if (moduleConflictHandler.hasConflicts()) {
                // We have some batched up conflicts. Resolve the first, and continue traversing the graph
                moduleConflictHandler.resolveNextConflict();
            } else if (capabilitiesConflictHandler.hasConflicts()) {
                capabilitiesConflictHandler.resolveNextConflict();
            } else {
                break;
            }
        }
    }

    private void resolveEdges(
        final NodeState node,
        final List<EdgeState> dependencies,
        final ResolveState resolveState
    ) {
        if (dependencies.isEmpty()) {
            return;
        }

        performSelectionSerially(dependencies, resolveState);
        maybeDownloadMetadataInParallel(node, dependencies, buildOperationExecutor, resolveState.getComponentMetadataResolver());
        attachToTargetRevisionsSerially(dependencies);
    }

    private static void performSelectionSerially(List<EdgeState> edges, ResolveState resolveState) {
        for (EdgeState edge : edges) {
            // Selection of prior edges can cause the source node to enter a module conflict, thus
            // causing further edges to be released.
            if (edge.isUsed()) {
                SelectorState selector = edge.getSelector();
                ModuleResolveState module = selector.getTargetModule();

                // TODO: It is odd that we have to check module.getSelectors().size() here.
                //       We already have a selector, its module should know about it.
                if (selector.canAffectSelection() && module.getSelectors().size() > 0) {
                    // Have an unprocessed/new selector for this module. Need to re-select the target version (if there are any selectors that can be used).
                    performSelection(resolveState, module);
                }
            }
        }
    }

    /**
     * Attempts to resolve a target `ComponentState` for the given dependency.
     * On successful resolve, a `ComponentState` is constructed for the identifier, recorded as {@link ModuleResolveState#getSelected()},
     * and added to the graph.
     * On resolve failure, the failure is recorded and no `ComponentState` is selected.
     */
    private static void performSelection(ResolveState resolveState, ModuleResolveState module) {
        ComponentState currentSelection = module.getSelected();

        try {
            module.maybeUpdateSelection();
        } catch (ModuleVersionResolveException e) {
            // Ignore: All selectors failed, and will have failures recorded
            return;
        }

        // If no current selection for module, just use the candidate.
        if (currentSelection == null) {
            // This is the first time we've seen the module, so register with conflict resolver.
            resolveState.getModuleConflictHandler().registerCandidate(module);
        }
    }

    /**
     * Prepares the resolution of edges, either serially or concurrently.
     * It uses a simple heuristic to determine if we should perform concurrent resolution, based on the number of edges, and whether they have unresolved metadata.
     */
    private static void maybeDownloadMetadataInParallel(NodeState node, List<EdgeState> edges, BuildOperationExecutor buildOperationExecutor, ComponentMetaDataResolver componentMetaDataResolver) {
        List<ComponentState> requiringDownload = null;
        for (EdgeState edge : edges) {
            ComponentState targetComponent = edge.getTargetComponent();
            if (targetComponent != null && targetComponent.isNotEvicted() && !targetComponent.alreadyResolved()) {
                if (!componentMetaDataResolver.isFetchingMetadataCheap(targetComponent.getComponentId())) {
                    // Avoid initializing the list if there are no components requiring download (a common case)
                    if (requiringDownload == null) {
                        requiringDownload = new ArrayList<>();
                    }
                    requiringDownload.add(targetComponent);
                }
            }
        }
        // Only download in parallel if there is more than 1 component to download
        if (requiringDownload != null && requiringDownload.size() > 1) {
            final ImmutableList<ComponentState> toDownloadInParallel = ImmutableList.copyOf(requiringDownload);
            LOGGER.debug("Submitting {} metadata files to resolve in parallel for {}", toDownloadInParallel.size(), node);
            buildOperationExecutor.runAll(buildOperationQueue -> {
                for (final ComponentState componentState : toDownloadInParallel) {
                    // Downloading is IO bound, so allow more parallelism than there are worker leases.
                    buildOperationQueue.addUnconstrained(new DownloadMetadataOperation(componentState));
                }
            });
        }
    }

    private static void attachToTargetRevisionsSerially(List<EdgeState> edges) {
        // the following only needs to be done serially to preserve ordering of dependencies in the graph: we have visited the edges
        // but we still didn't add the result to the queue. Doing it from resolve threads would result in non-reproducible graphs, where
        // edges could be added in different order. To avoid this, the addition of new edges is done serially.
        for (EdgeState edge : edges) {
            edge.attachToTargetNodes();
        }
    }

    @SuppressWarnings("ReferenceEquality") //TODO: evaluate errorprone suppression (https://github.com/gradle/gradle/issues/35864)
    private static void validateGraph(
        ResolveState resolveState,
        boolean denyDynamicSelectors,
        boolean denyChangingModules,
        ConflictResolution conflictResolution,
        ResolutionParameters.FailureResolutions failureResolutions
    ) {
        RootNode root = resolveState.getRoot();
        Set<String> consumerCapabilityIds = new HashSet<>();
        for (ImmutableCapability capability : root.getMetadata().getCapabilities()) {
            consumerCapabilityIds.add(capability.getCapabilityId());
        }

        for (ModuleResolveState module : resolveState.getModules()) {
            ComponentState selected = module.getSelected();
            if (selected != null) {
                if (!consumerCapabilityIds.isEmpty()) {
                    rejectNodesProvidingConsumerCapabilities(selected, consumerCapabilityIds, root);
                }
                ResolutionFailureHandler resolutionFailureHandler = resolveState.getVariantSelector().getFailureHandler();
                if (selected.isRejected()) {
                    List<String> conflictResolutions = buildConflictResolutions(selected, failureResolutions).getRight();
                    GradleException error = resolutionFailureHandler.componentRejected(selected, conflictResolutions);
                    // We need to attach failures on unattached dependencies too, in case a node wasn't selected
                    // at all, but we still want to see an error message for it.
                    module.visitAllIncomingEdges(edge -> edge.failWith(error));
                } else if (Iterables.any(selected.getNodes(), node -> node.maybeResolveCapabilityReplacement() == node)) {
                    for (NodeState node : selected.getNodes()) {
                        if (node.isRejectedForCapabilityConflict()) {
                            GradleException error = resolutionFailureHandler.nodeRejectedDueToCapabilityConflict(node);
                            node.getIncomingEdges().forEach(edge -> edge.failWith(error));
                        }
                    }
                    if (module.isVirtualPlatform()) {
                        attachMultipleForceOnPlatformFailureToEdges(module);
                    }
                    if (denyDynamicSelectors) {
                        validateDynamicSelectors(selected, resolutionFailureHandler);
                    }
                    if (denyChangingModules) {
                        validateChangingVersions(selected, resolutionFailureHandler);
                    }
                    if (conflictResolution == ConflictResolution.strict) {
                        validateVersionConflicts(selected, failureResolutions);
                    }
                }
            } else if (module.isVirtualPlatform()) {
                attachMultipleForceOnPlatformFailureToEdges(module);
            }
        }

        assertHasValidGraphStructure(resolveState);
    }

    /**
     * Rejects every selected node of the given component that provides a capability of the consumer of the graph.
     */
    private static void rejectNodesProvidingConsumerCapabilities(ComponentState selected, Set<String> consumerCapabilityIds, RootNode root) {
        for (NodeState node : selected.getNodes()) {
            if (!node.isSelected()) {
                continue;
            }
            ImmutableCapabilities capabilities = node.getMetadata().getCapabilities();
            if (capabilities.isEmpty()) {
                capabilities = ImmutableCapabilities.of(selected.getImplicitCapability());
            }
            for (ImmutableCapability capability : capabilities) {
                if (consumerCapabilityIds.contains(capability.getCapabilityId())) {
                    node.rejectForCapabilityConflict(capability, Collections.singleton(root));
                }
            }
        }
    }

    /**
     * Tests for fundamentally broken graphs. Only enabled when assertions are enabled,
     * as we do not expect any user-constructed graphs to fail these assertions. All valid
     * and invalid graphs (those with version/module/capability conflicts, or resolution failures)
     * should pass the assertions in this method.
     */
    private static void assertHasValidGraphStructure(ResolveState resolveState) {
        if (!areAssertsEnabled()) {
            return;
        }

        for (ModuleResolveState module : resolveState.getModules()) {
            // TODO: This condition currently fails, but should pass!
//            if (!module.getUnattachedEdges().isEmpty()) {
//                throw new IllegalStateException(String.format(
//                    "Module %s has unattached edges: [%s]",
//                    module,
//                    module.getUnattachedEdges().stream().map(EdgeState::toString).collect(Collectors.joining(", "))
//                ));
//            }
            for (ComponentState component : module.getVersions()) {
                for (NodeState node : component.getNodes()) {
                    for (EdgeState incomingEdge : node.getIncomingEdges()) {
                        NodeState from = incomingEdge.getFrom();
                        if (!from.getOutgoingEdges().contains(incomingEdge)) {
                            throw new IllegalStateException(String.format(
                                "Node %s has incoming edge from %s, but source node does not declare outgoing edge.",
                                node.getDisplayName(),
                                from.getDisplayName()
                            ));
                        }
                        if (!from.isSelected()) {
                            throw new IllegalStateException(String.format(
                                "Node %s has an incoming edge from %s, but source node is not part of the graph.",
                                from.getDisplayName(),
                                node.getDisplayName()
                            ));
                        }
                    }
                    for (EdgeState outgoingEdge : node.getOutgoingEdges()) {
                        for (NodeState target : outgoingEdge.getTargetNodes()) {
                            if (!target.getIncomingEdges().contains(outgoingEdge)) {
                                throw new IllegalStateException(String.format(
                                    "Node %s has an outgoing edge to node %s, but target node does not declare incoming edge.",
                                    node.getDisplayName(),
                                    target.getDisplayName()
                                ));
                            }
                        }
                    }
                }
            }
        }

        // Walk all nodes reachable from the root. This differs from above, where we walk all nodes
        // ever created, even those which are no longer present or are potentially trapped in a
        // detached subgraph.
        Set<NodeState> seen = new HashSet<>();
        Deque<NodeState> queue = new ArrayDeque<>();
        queue.add(resolveState.getRoot());
        while (!queue.isEmpty()) {
            NodeState node = queue.poll();
            if (seen.add(node)) {
                validateReachableNode(node);
                for (EdgeState edge : node.getOutgoingEdges()) {
                    queue.addAll(edge.getTargetNodes());
                }
            }
        }
    }

    private static void validateReachableNode(NodeState node) {
        if (!node.hasKnownAncestorsStrictVersions()) {
            throw new IllegalStateException(String.format(
                "Node %s is reachable from the root, but does not know the strict versions it inherits.",
                node.getDisplayName()
            ));
        }
    }

    public static boolean areAssertsEnabled() {
        boolean assertsEnabled = false;
        //noinspection AssertWithSideEffects
        assert assertsEnabled = true;
        return assertsEnabled;
    }

    private static boolean isDynamic(SelectorState selector) {
        ResolvedVersionConstraint versionConstraint = selector.getVersionConstraint();
        if (versionConstraint != null) {
            return versionConstraint.isDynamic();
        }
        return false;
    }

    private static void validateDynamicSelectors(ComponentState selected, ResolutionFailureHandler resolutionFailureHandler) {
        List<SelectorState> selectors = ImmutableList.copyOf(selected.getModule().getSelectors());
        if (!selectors.isEmpty()) {
            if (selectors.stream().allMatch(DependencyGraphBuilder::isDynamic)) {
                // when all selectors are dynamic, result is undoubtedly unstable
                failDeniedDynamicVersions(selected, selectors, resolutionFailureHandler);
            } else if (selectors.stream().anyMatch(DependencyGraphBuilder::isDynamic)) {
                checkIfDynamicVersionAllowed(selected, selectors, resolutionFailureHandler);
            }
        }
    }

    private static void checkIfDynamicVersionAllowed(ComponentState selected, List<SelectorState> selectors, ResolutionFailureHandler resolutionFailureHandler) {
        String version = selected.getVersion();
        // There must be at least one non dynamic selector agreeing with the selection
        // for the resolution result to be stable
        // and for dynamic selectors, only the "stable" ones work, which is currently
        // only ranges because those are the only ones which accept a selection without
        // upgrading
        boolean accept = false;
        for (SelectorState selector : selectors) {
            ResolvedVersionConstraint versionConstraint = selector.getVersionConstraint();
            if (!versionConstraint.isDynamic()) {
                // this selector is not dynamic, let's see if it agrees with the selection
                if (versionConstraint.accepts(version)) {
                    accept = true;
                }
            } else if (!versionConstraint.canBeStable()) {
                accept = false;
                break;
            }
        }
        if (!accept) {
            failDeniedDynamicVersions(selected, selectors, resolutionFailureHandler);
        }
    }

    private static void failDeniedDynamicVersions(ComponentState selected, List<SelectorState> selectors, ResolutionFailureHandler resolutionFailureHandler) {
        // Check nodes first, as reading metadata may resolve it
        if (selected.getNodes().isEmpty()) {
            return;
        }
        ComponentGraphResolveMetadata metadata = selected.getMetadataOrNull();
        if (metadata == null) {
            return;
        }
        String version = selected.getVersion();
        boolean selectedVersionAcceptedByStaticVersion = false;
        Set<String> dynamicSelectors = new LinkedHashSet<>();
        Set<String> neverAllowedSelectors = new LinkedHashSet<>();
        for (SelectorState selector : selectors) {
            ResolvedVersionConstraint versionConstraint = selector.getVersionConstraint();
            if (versionConstraint == null) {
                continue;
            }
            if (versionConstraint.isDynamic()) {
                String displayName = selector.getComponentSelector().getDisplayName();
                dynamicSelectors.add(displayName);
                if (!versionConstraint.canBeStable()) {
                    neverAllowedSelectors.add(displayName);
                }
            } else if (versionConstraint.accepts(version)) {
                selectedVersionAcceptedByStaticVersion = true;
            }
        }
        // Find where the never allowed selectors are declared: in the build, or in the metadata of external components
        boolean neverAllowedVersionDeclaredInBuild = false;
        Set<DynamicVersionsDisallowedFailure.TransitiveSelector> transitiveNeverAllowedSelectors = new LinkedHashSet<>();
        for (NodeState node : selected.getNodes()) {
            for (EdgeState incomingEdge : node.getIncomingEdges()) {
                String displayName = incomingEdge.getSelector().getComponentSelector().getDisplayName();
                if (neverAllowedSelectors.contains(displayName)) {
                    ComponentIdentifier from = incomingEdge.getFrom().getComponent().getComponentId();
                    if (from instanceof ModuleComponentIdentifier) {
                        transitiveNeverAllowedSelectors.add(new DynamicVersionsDisallowedFailure.TransitiveSelector(displayName, from.getDisplayName()));
                    } else {
                        neverAllowedVersionDeclaredInBuild = true;
                    }
                }
            }
        }
        if (!neverAllowedSelectors.isEmpty() && transitiveNeverAllowedSelectors.isEmpty()) {
            // Selectors without an incoming edge, such as constraints, are treated as declared in the build
            neverAllowedVersionDeclaredInBuild = true;
        }
        AbstractResolutionFailureException failure = resolutionFailureHandler.dynamicVersionsDisallowedFailure(
            metadata, nodeMetadatas(selected), ImmutableList.copyOf(dynamicSelectors), ImmutableList.copyOf(neverAllowedSelectors),
            neverAllowedVersionDeclaredInBuild, ImmutableList.copyOf(transitiveNeverAllowedSelectors), selectedVersionAcceptedByStaticVersion
        );
        for (NodeState node : selected.getNodes()) {
            for (EdgeState incomingEdge : node.getIncomingEdges()) {
                incomingEdge.failWith(failure);
            }
        }
    }

    private static void validateChangingVersions(ComponentState selected, ResolutionFailureHandler resolutionFailureHandler) {
        // Check nodes first, as reading metadata may resolve it
        if (selected.getNodes().isEmpty()) {
            return;
        }
        ComponentGraphResolveMetadata metadata = selected.getMetadataOrNull();
        if (metadata == null) {
            return;
        }
        boolean moduleIsChanging = metadata.isChanging();
        AbstractResolutionFailureException failure = null;
        for (NodeState node : selected.getNodes()) {
            for (EdgeState incomingEdge : node.getIncomingEdges()) {
                if (moduleIsChanging || incomingEdge.getDependencyMetadata().isChanging()) {
                    if (failure == null) {
                        failure = resolutionFailureHandler.changingVersionsDisallowedFailure(metadata, nodeMetadatas(selected));
                    }
                    incomingEdge.failWith(failure);
                }
            }
        }
    }

    private static Set<VariantGraphResolveMetadata> nodeMetadatas(ComponentState selected) {
        return selected.getNodes().stream()
            .map(NodeState::getMetadata)
            .collect(Collectors.toSet());
    }

    /**
     * Verify the given component was not selected via version conflict resolution.
     * In other words, ensure only one version of this component was requested.
     */
    private static void validateVersionConflicts(
        ComponentState selected,
        ResolutionParameters.FailureResolutions failureResolutions
    ) {
        if (!selected.getSelectionReason().isConflictResolution()) {
            return;
        }

        // This component was selected due to version conflict resolution.
        // Fail all incoming edges.

        Pair<Conflict, List<String>> resolutions = buildConflictResolutions(selected, failureResolutions);
        VersionConflictException failure = new VersionConflictException(resolutions.getLeft(), resolutions.getRight());

        for (NodeState node : selected.getNodes()) {
            for (EdgeState incomingEdge : node.getIncomingEdges()) {
                incomingEdge.failWith(failure);
            }
        }
    }

    private static Pair<Conflict, List<String>> buildConflictResolutions(ComponentState selected, ResolutionParameters.FailureResolutions failureResolutions) {
        Conflict conflict = new Conflict(
            selected.getModule().getId(),
            selected.getSelectionReason()
        );

        return new ImmutablePair<>(conflict, failureResolutions.forVersionConflict(conflict));
    }

    private static void attachMultipleForceOnPlatformFailureToEdges(ModuleResolveState module) {
        List<EdgeState> forcedEdges = null;
        boolean hasMultipleVersions = false;
        String currentVersion = module.maybeFindForcedPlatformVersion();
        Set<ModuleResolveState> participatingModules = module.getPlatformState().getParticipatingModules();
        for (ModuleResolveState participatingModule : participatingModules) {
            ComponentState selected = participatingModule.getSelected();
            if (selected != null) {
                for (NodeState nodeState : selected.getNodes()) {
                    for (EdgeState incomingEdge : nodeState.getIncomingEdges()) {
                        SelectorState selector = incomingEdge.getSelector();
                        if (isPlatformForcedEdge(selector)) {
                            ComponentSelector componentSelector = selector.getComponentSelector();
                            if (componentSelector instanceof ModuleComponentSelector) {
                                ModuleComponentSelector mcs = (ModuleComponentSelector) componentSelector;
                                if (!incomingEdge.getFrom().getComponent().getModule().equals(module)) {
                                    if (forcedEdges == null) {
                                        forcedEdges = new ArrayList<>();
                                    }
                                    forcedEdges.add(incomingEdge);
                                    if (currentVersion == null) {
                                        currentVersion = mcs.getVersion();
                                    } else {
                                        if (!currentVersion.equals(mcs.getVersion())) {
                                            hasMultipleVersions = true;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (hasMultipleVersions) {
            GradleException failure = new GradleException("Multiple forces on different versions for virtual platform " + module.getId());
            forcedEdges.forEach(edge -> edge.failWith(failure));
        }
    }

    private static boolean isPlatformForcedEdge(SelectorState selector) {
        return selector.isForce() && !selector.isSoftForce();
    }

    /**
     * Populates the result from the graph traversal state.
     */
    private static void assembleResult(ResolveState resolveState, ResolutionParameters.SortOrder sortOrder, DependencyGraphVisitor visitor) {
        RootNode root = resolveState.getRoot();
        visitor.start(root);

        int maxSize = resolveState.getNodes().size();
        Consumer<NodeState> nodeVisitor = node -> {
            // Virtual platforms are not visited in the final result since they
            // are "virtual" and are not part of the user's mental model.
            if (!node.getComponent().getModule().isVirtualPlatform()) {
                visitor.visitNode(node);
            }
        };

        switch (sortOrder) {
            case BFS -> visitBfs(resolveState, maxSize, nodeVisitor);
            case TOPOLOGICAL -> visitBfsTopological(resolveState, maxSize, nodeVisitor);
            case TOPOLOGICAL_REVERSED -> visitReversed(resolveState, maxSize, nodeVisitor, DependencyGraphBuilder::visitBfsTopological);
            case COMPONENT_TOPOLOGICAL -> visitComponentsTopological(resolveState, maxSize, nodeVisitor);
            case COMPONENT_TOPOLOGICAL_REVERSED -> visitReversed(resolveState, maxSize, nodeVisitor, DependencyGraphBuilder::visitComponentsTopological);
        }

        visitor.finish(root);
    }

    private static void visitReversed(ResolveState resolveState, int maxSize, Consumer<NodeState> visitor, OrderedVisitor delegate) {
        List<NodeState> nodes = new ArrayList<>(maxSize);
        delegate.visit(resolveState, maxSize, nodes::add);
        for (NodeState node : Lists.reverse(nodes)) {
            visitor.accept(node);
        }
    }

    interface OrderedVisitor {
        void visit(ResolveState resolveState, int maxSize, Consumer<NodeState> visitor);
    }

    /**
     * Visits the nodes in the graph in BFS order.
     * <p>
     * BFS is preferred here to push nodes closer to the root to the front of ordering.
     * When this graph represents a JVM classpath, these nodes are likely used earlier
     * and more often, so ordering them earlier may improve classloading performance
     * of the resulting classpath.
     */
    private static void visitBfs(ResolveState resolveState, int maxSize, Consumer<NodeState> visitor) {
        RootNode root = resolveState.getRoot();

        Deque<NodeState> queue = new ArrayDeque<>();
        queue.add(root);

        // Track nodes that have been added to the queue to guarantee each
        // node enters the queue exactly once.
        LongOpenHashSet seen = new LongOpenHashSet(maxSize);
        seen.add(root.getNodeId());

        while (!queue.isEmpty()) {
            NodeState node = queue.poll();
            visitor.accept(node);

            for (EdgeState edge : node.getOutgoingEdges()) {
                // Constraint edges should not affect traversal order. All nodes
                // in the graph should have at least one non-constraint edge
                // targeting it.
                if (edge.isConstraint()) {
                    continue;
                }

                for (NodeState target : edge.getTargetNodes()) {
                    long targetId = target.getNodeId();
                    if (seen.add(targetId)) {
                        queue.add(target);
                    }
                }
            }
        }
    }

    /**
     * Visits the nodes in the graph in a topological order. For graphs with cycles,
     * a topological ordering is impossible, in which case this method breaks cycles
     * by visiting nodes that would be encountered first in a traditional BFS traversal.
     * <p>
     * BFS is preferred here to push nodes closer to the root to the front of ordering.
     * When this graph represents a JVM classpath, these nodes are likely used earlier
     * and more often, so ordering them earlier may improve classloading performance
     * of the resulting classpath.
     */
    private static void visitBfsTopological(ResolveState resolveState, int maxSize, Consumer<NodeState> visitor) {
        RootNode root = resolveState.getRoot();

        Long2IntMap inDegrees = new Long2IntOpenHashMap(maxSize);
        inDegrees.defaultReturnValue(-1);
        inDegrees.put(root.getNodeId(), 0);

        Deque<NodeState> queue = new ArrayDeque<>();
        queue.add(root);

        // Track nodes that have been added to the queue to guarantee each
        // node enters the queue exactly once.
        LongOpenHashSet seen = new LongOpenHashSet(maxSize);
        seen.add(root.getNodeId());

        List<NodeState> discoveryOrder = new ArrayList<>(maxSize);
        int fallbackIndex = 0;

        // Perform a modified version of Kahn's algorithm, with additional
        // logic to handle graphs with cycles.
        while (!queue.isEmpty() || fallbackIndex < discoveryOrder.size()) {
            if (!queue.isEmpty()) {
                NodeState node = queue.poll();
                visitor.accept(node);

                for (EdgeState edge : node.getOutgoingEdges()) {
                    // Constraint edges should not affect traversal order. All nodes
                    // in the graph should have at least one non-constraint edge
                    // targeting it.
                    if (edge.isConstraint()) {
                        continue;
                    }

                    for (NodeState target : edge.getTargetNodes()) {
                        long targetId = target.getNodeId();
                        int current = inDegrees.get(targetId);
                        if (current == inDegrees.defaultReturnValue()) {
                            current = countNonConstraintIncomingEdges(target);
                            discoveryOrder.add(target);
                        }
                        int remaining = current - 1;
                        inDegrees.put(targetId, remaining);
                        if (remaining == 0 && seen.add(targetId)) {
                            queue.add(target);
                        }
                    }
                }
            } else {
                // A cycle has been detected. A true topological sort is impossible.
                // Break the cycle by choosing the unvisited node encountered earliest
                // in the discovery order.
                while (fallbackIndex < discoveryOrder.size()) {
                    NodeState fallbackNode = discoveryOrder.get(fallbackIndex++);
                    if (seen.add(fallbackNode.getNodeId())) {
                        queue.add(fallbackNode);
                        break;
                    }
                }
            }
        }
    }

    private static int countNonConstraintIncomingEdges(NodeState node) {
        int count = 0;
        for (EdgeState edge : node.getIncomingEdges()) {
            if (!edge.isConstraint()) {
                count++;
            }
        }
        return count;
    }

    private static void visitComponentsTopological(ResolveState resolveState, int ignoredMaxSize, Consumer<NodeState> visitor) {
        // Collect the components to sort in consumer-first order
        LinkedList<ComponentState> queue = new LinkedList<>();
        // The root module is not one of the modules of the graph
        queue.add(resolveState.getRoot().getComponent());
        for (ModuleResolveState module : resolveState.getModules()) {
            if (module.getSelected() != null && !module.isVirtualPlatform()) {
                queue.add(module.getSelected());
            }
        }

        // Visit the edges after sorting the components in consumer-first order
        while (!queue.isEmpty()) {
            ComponentState component = queue.peekFirst();
            if (component.getVisitState() == VisitState.NotSeen) {
                component.setVisitState(VisitState.Visiting);
                int pos = 0;
                for (NodeState node : component.getNodes()) {
                    if (!node.isSelected()) {
                        continue;
                    }
                    for (EdgeState edge : node.getIncomingEdges()) {
                        ComponentState owner = edge.getFrom().getOwner();
                        if (owner.getVisitState() == VisitState.NotSeen && !owner.getModule().isVirtualPlatform()) {
                            queue.add(pos, owner);
                            pos++;
                        } // else, already visited or currently visiting (which means a cycle), skip
                    }
                }
                if (pos == 0) {
                    // have visited all consumers, so visit this node
                    component.setVisitState(VisitState.Visited);
                    queue.removeFirst();
                    for (NodeState node : component.getNodes()) {
                        if (node.isSelected()) {
                            visitor.accept(node);
                        }
                    }
                }
            } else if (component.getVisitState() == VisitState.Visiting) {
                // have visited all consumers, so visit this node
                component.setVisitState(VisitState.Visited);
                queue.removeFirst();
                for (NodeState node : component.getNodes()) {
                    if (node.isSelected()) {
                        visitor.accept(node);
                    }
                }
            } else {
                // else, already visited previously, skip
                queue.removeFirst();
            }
        }
    }

    enum VisitState {
        NotSeen, Visiting, Visited
    }

}
