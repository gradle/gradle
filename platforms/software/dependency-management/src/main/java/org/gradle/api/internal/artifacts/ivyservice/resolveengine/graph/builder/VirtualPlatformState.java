/*
 * Copyright 2018 the original author or authors.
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

import org.gradle.api.artifacts.component.ComponentSelector;
import org.gradle.api.artifacts.component.ModuleComponentSelector;
import org.gradle.api.internal.artifacts.ResolvedVersionConstraint;
import org.gradle.api.internal.artifacts.ivyservice.ivyresolve.strategy.Version;
import org.gradle.api.internal.artifacts.ivyservice.ivyresolve.strategy.VersionParser;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class VirtualPlatformState {

    private final Comparator<String> vC;
    private final ModuleResolveState platformModule;
    private final ResolveOptimizations resolveOptimizations;

    private final Set<ModuleResolveState> participatingModules = new LinkedHashSet<>();
    private final List<EdgeState> orphanEdges = new ArrayList<>(2);

    private boolean hasForcedParticipatingModule;

    public VirtualPlatformState(final Comparator<Version> versionComparator, final VersionParser versionParser, ModuleResolveState platformModule, ResolveOptimizations resolveOptimizations) {
        this.vC = (o1, o2) -> versionComparator.compare(versionParser.transform(o2), versionParser.transform(o1));
        this.platformModule = platformModule;
        this.resolveOptimizations = resolveOptimizations;
    }

    void participatingModule(ModuleResolveState state) {
        state.registerPlatformOwner(this);
        if (participatingModules.add(state)) {
            resolveOptimizations.declareVirtualPlatformInUse();
            ComponentState platformComponent = platformModule.getSelected();
            if (platformComponent != null) {
                // There is a possibility that a platform version was selected before a new member
                // of the platform was discovered. In this case, we need to restart the selection,
                // or some members will not be upgraded
                for (NodeState nodeState : platformComponent.getNodes()) {
                    nodeState.markForVirtualPlatformRefresh();
                }
            }
            // If any versions of this platform previously failed to resolve
            // (e.g. an explicit platform dependency resolved before any
            // belongsTo edges were discovered), replace those failures with
            // virtual platform metadata. We recover all versions, not just the
            // currently selected one, so that if selection later changes back to
            // a previously failed version, it has the correct valid virtual state.
            for (ComponentState version : platformModule.getAllVersions()) {
                if (version.getMetadataResolveFailure() != null) {
                    version.resolveAsVirtualPlatform();
                }
            }
            hasForcedParticipatingModule |= isParticipatingModuleForced(state);
        }
    }

    @Nullable
    private String getForcedVersion() {
        String version = null;
        for (SelectorState selector : platformModule.getSelectors()) {
            if (selector.hasStrongOpinion()) {
                ComponentSelector componentSelector = selector.getComponentSelector();
                if (componentSelector instanceof ModuleComponentSelector mcs) {
                    String nv = mcs.getVersion();
                    if (version == null || vC.compare(nv, version) < 0) {
                        version = nv;
                    }
                }
            }
        }
        return version;
    }

    /**
     * Returns the version this platform aligns its participating modules to:
     * the highest candidate version once forcing constraints are applied.
     * Returns {@code null} if the platform has no selected version or no
     * candidate versions yet.
     */
    public @Nullable String getAlignedVersion() {
        if (platformModule.getSelected() == null) {
            return null;
        }
        List<String> candidates = getCandidateVersions();
        return candidates.isEmpty() ? null : candidates.get(0);
    }

    List<String> getCandidateVersions() {
        ComponentState selectedPlatformComponent = platformModule.getSelected();
        List<String> sorted = new ArrayList<>(participatingModules.size() + 1);
        sorted.add(selectedPlatformComponent.getVersion());
        for (ModuleResolveState module : participatingModules) {
            ComponentState selected = module.getSelected();
            if (selected != null) {
                sorted.add(selected.getVersion());
            }
        }
        sorted.sort(vC);
        List<ResolvedVersionConstraint> forcingConstraints = getForcingConstraints();
        if (!forcingConstraints.isEmpty()) {
            // Cut the candidates at the highest version that every forcing selector
            // accepts. The forced version is not necessarily one of the candidates:
            // a forced range (e.g. force("org:platform:[2.7,2.8)")) never appears in
            // the list, so looking it up by index would fail (see #39976). Cutting
            // by acceptance handles exact versions and ranges uniformly, and matches
            // the previous behavior exactly for exact versions.
            int start = indexOfFirstCandidateAcceptedByAll(forcingConstraints, sorted);
            if (start < 0) {
                // The forcing selectors conflict with each other: fall back to the
                // highest version any of them accepts, so that selection still fails
                // with a proper error instead of silently picking a version.
                start = indexOfFirstCandidateAcceptedByAny(forcingConstraints, sorted);
            }
            if (start >= 0) {
                return sorted.subList(start, sorted.size());
            }
        }
        return sorted;
    }

    private List<ResolvedVersionConstraint> getForcingConstraints() {
        List<ResolvedVersionConstraint> forcingConstraints = new ArrayList<>();
        for (SelectorState selector : platformModule.getSelectors()) {
            if (selector.hasStrongOpinion()) {
                forcingConstraints.add(selector.getVersionConstraint());
            }
        }
        return forcingConstraints;
    }

    private static int indexOfFirstCandidateAcceptedByAll(List<ResolvedVersionConstraint> forcingConstraints, List<String> sortedCandidates) {
        for (int i = 0; i < sortedCandidates.size(); i++) {
            String candidate = sortedCandidates.get(i);
            boolean acceptedByAll = true;
            for (ResolvedVersionConstraint forcingConstraint : forcingConstraints) {
                acceptedByAll = acceptedByAll && forcingConstraint.accepts(candidate);
            }
            if (acceptedByAll) {
                return i;
            }
        }
        return -1;
    }

    private static int indexOfFirstCandidateAcceptedByAny(List<ResolvedVersionConstraint> forcingConstraints, List<String> sortedCandidates) {
        for (int i = 0; i < sortedCandidates.size(); i++) {
            String candidate = sortedCandidates.get(i);
            for (ResolvedVersionConstraint forcingConstraint : forcingConstraints) {
                if (forcingConstraint.accepts(candidate)) {
                    return i;
                }
            }
        }
        return -1;
    }

    Set<ModuleResolveState> getParticipatingModules() {
        return participatingModules;
    }

    boolean isForced() {
        return hasForcedParticipatingModule || isSelectedPlatformForced();
    }

    private boolean isSelectedPlatformForced() {
        boolean forced = platformModule.getSelected().hasStrongOpinion();
        if (forced) {
            resolveOptimizations.declareForcedPlatformInUse();
        }
        return forced;
    }

    private boolean isParticipatingModuleForced(ModuleResolveState participatingModule) {
        ComponentState selected = participatingModule.getSelected();
        boolean forced = selected != null && selected.hasStrongOpinion();
        if (forced) {
            resolveOptimizations.declareForcedPlatformInUse();
        }
        return forced;
    }

    /**
     * It is possible that a member of a virtual platform is discovered after trying
     * to resolve the platform itself. If the platform was declared as a dependency,
     * then the engine thinks that the platform module is unresolved. We need to
     * remember such edges, because in case a virtual platform gets defined, the error
     * is no longer valid and we can attach the target revision.
     *
     * @param edge the orphan edge
     */
    void addOrphanEdge(EdgeState edge) {
        orphanEdges.add(edge);
    }

    void attachOrphanEdges() {
        for (EdgeState orphanEdge : orphanEdges) {
            orphanEdge.getFrom().prepareToRecomputeEdge(orphanEdge);
        }
        orphanEdges.clear();
    }

    public boolean isGreaterThanForcedVersion(String version) {
        String forcedVersion = getForcedVersion();
        if (forcedVersion == null) {
            return false;
        }
        return vC.compare(forcedVersion, version) > 0;
    }

}
