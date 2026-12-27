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

package org.gradle.internal.component.resolution.failure.type;

import com.google.common.collect.ImmutableList;
import org.gradle.api.artifacts.ModuleVersionIdentifier;
import org.gradle.api.artifacts.component.ComponentIdentifier;
import org.gradle.api.internal.catalog.problems.ResolutionFailureProblemId;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * An {@link AbstractVersionDisallowedFailure} that represents the situation when a component was selected using
 * dynamic versions, but the resolution strategy disallows them.
 */
public final class DynamicVersionsDisallowedFailure extends AbstractVersionDisallowedFailure {
    private final ImmutableList<String> dynamicSelectors;
    private final ImmutableList<String> neverAllowedSelectors;
    private final boolean neverAllowedVersionDeclaredInBuild;
    private final ImmutableList<TransitiveSelector> transitiveNeverAllowedSelectors;
    private final boolean selectedVersionAcceptedByStaticVersion;

    public DynamicVersionsDisallowedFailure(
        ComponentIdentifier selectedComponentId,
        ModuleVersionIdentifier selectedModuleVersion,
        Set<String> failingNodeNames,
        List<String> dynamicSelectors,
        List<String> neverAllowedSelectors,
        boolean neverAllowedVersionDeclaredInBuild,
        List<TransitiveSelector> transitiveNeverAllowedSelectors,
        boolean selectedVersionAcceptedByStaticVersion
    ) {
        super(ResolutionFailureProblemId.DYNAMIC_VERSIONS_DISALLOWED, selectedComponentId, selectedModuleVersion, failingNodeNames);
        this.dynamicSelectors = ImmutableList.copyOf(dynamicSelectors);
        this.neverAllowedSelectors = ImmutableList.copyOf(neverAllowedSelectors);
        this.neverAllowedVersionDeclaredInBuild = neverAllowedVersionDeclaredInBuild;
        this.transitiveNeverAllowedSelectors = ImmutableList.copyOf(transitiveNeverAllowedSelectors);
        this.selectedVersionAcceptedByStaticVersion = selectedVersionAcceptedByStaticVersion;
    }

    /**
     * The display names of the dynamic selectors that participated in selecting the component.
     */
    public ImmutableList<String> getDynamicSelectors() {
        return dynamicSelectors;
    }

    /**
     * The display names of the dynamic selectors that are never allowed, even if a static version accepts the selected version.
     * These are dynamic versions other than version ranges, and version ranges that are strict or reject dynamic versions.
     */
    public ImmutableList<String> getNeverAllowedSelectors() {
        return neverAllowedSelectors;
    }

    /**
     * Whether a dependency declared in the build uses one of the {@link #getNeverAllowedSelectors() never allowed} selectors.
     */
    public boolean isNeverAllowedVersionDeclaredInBuild() {
        return neverAllowedVersionDeclaredInBuild;
    }

    /**
     * The {@link #getNeverAllowedSelectors() never allowed} selectors that come from the metadata of external components.
     */
    public ImmutableList<TransitiveSelector> getTransitiveNeverAllowedSelectors() {
        return transitiveNeverAllowedSelectors;
    }

    /**
     * Whether a static version accepts the selected version, so declaring one would not fix the failure.
     */
    public boolean isSelectedVersionAcceptedByStaticVersion() {
        return selectedVersionAcceptedByStaticVersion;
    }

    /**
     * A dynamic selector declared in the metadata of an external component.
     */
    public static final class TransitiveSelector {
        private final String selector;
        private final String declaringComponent;

        public TransitiveSelector(String selector, String declaringComponent) {
            this.selector = selector;
            this.declaringComponent = declaringComponent;
        }

        /**
         * The display name of the dynamic selector.
         */
        public String getSelector() {
            return selector;
        }

        /**
         * The display name of the component whose metadata declares the selector.
         */
        public String getDeclaringComponent() {
            return declaringComponent;
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (this == o) {
                return true;
            }
            if (o == null || getClass() != o.getClass()) {
                return false;
            }
            TransitiveSelector that = (TransitiveSelector) o;
            return selector.equals(that.selector) && declaringComponent.equals(that.declaringComponent);
        }

        @Override
        public int hashCode() {
            return Objects.hash(selector, declaringComponent);
        }
    }
}
