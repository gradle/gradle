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
import java.util.function.Predicate;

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

    /**
     * Returns the selector if it forces the platform version, or null otherwise.
     */
    @Nullable
    private static ModuleComponentSelector getForcingSelector(SelectorState selector) {
        if (selector.hasStrongOpinion() && selector.getComponentSelector() instanceof ModuleComponentSelector mcs) {
            return mcs;
        } else {
            return null;
        }
    }

    @Nullable
    private String getForcedVersion() {
        String version = null;
        for (SelectorState selector : platformModule.getSelectors()) {
            ModuleComponentSelector mcs = getForcingSelector(selector);
            if (mcs != null) {
                String nv = mcs.getVersion();
                if (version == null || vC.compare(nv, version) < 0) {
                    version = nv;
                }
            }
        }
        return version;
    }

    /**
     * Returns true if at least one selector forces the platform, and every such selector accepts the version.
     */
    private boolean isAcceptedByAllForcingSelectors(String version) {
        boolean forced = false;
        for (SelectorState selector : platformModule.getSelectors()) {
            if (getForcingSelector(selector) != null) {
                ResolvedVersionConstraint versionConstraint = selector.getVersionConstraint();
                if (versionConstraint == null || !versionConstraint.accepts(version)) {
                    return false;
                }
                forced = true;
            }
        }
        return forced;
    }

    private boolean isAcceptedByAnyForcingSelector(String version) {
        for (SelectorState selector : platformModule.getSelectors()) {
            if (getForcingSelector(selector) != null) {
                ResolvedVersionConstraint versionConstraint = selector.getVersionConstraint();
                if (versionConstraint != null && versionConstraint.accepts(version)) {
                    return true;
                }
            }
        }
        return false;
    }

    List<String> getCandidateVersions() {
        List<String> sorted = getSelectedVersionsHighestFirst();
        // Drop candidates above the highest version every forcing selector accepts; lower ones stay as fallbacks
        int start = indexOfFirst(sorted, this::isAcceptedByAllForcingSelectors);
        if (start < 0) {
            // The forcing selectors conflict, so no candidate satisfies them all. Drop candidates above the highest
            // version any of them accepts, so the members stay aligned to a forced version and the conflict fails resolution.
            start = indexOfFirst(sorted, this::isAcceptedByAnyForcingSelector);
        }
        if (start < 0) {
            // No candidate satisfies any forcing selector. If nothing forces the platform,
            // every candidate stays, and each member aligns to the highest one that exists for it.
            // If forcing selectors exist but accept no candidate, keep them all too: selecting the platform fails on those selectors.
            return sorted;
        }
        return sorted.subList(start, sorted.size());
    }

    /**
     * Returns the selected versions of the platform and its participating modules, highest first.
     */
    private List<String> getSelectedVersionsHighestFirst() {
        List<String> sorted = new ArrayList<>(participatingModules.size() + 1);
        sorted.add(platformModule.getSelected().getVersion());
        for (ModuleResolveState module : participatingModules) {
            ComponentState selected = module.getSelected();
            if (selected != null) {
                sorted.add(selected.getVersion());
            }
        }
        sorted.sort(vC);
        return sorted;
    }

    private static int indexOfFirst(List<String> versions, Predicate<String> predicate) {
        for (int i = 0; i < versions.size(); i++) {
            if (predicate.test(versions.get(i))) {
                return i;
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
