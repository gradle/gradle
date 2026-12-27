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

package org.gradle.api.internal.artifacts.ivyservice.resolutionstrategy;

import com.google.common.collect.ImmutableList;
import org.gradle.api.artifacts.ModuleIdentifier;
import org.gradle.api.artifacts.component.ComponentSelector;
import org.gradle.api.artifacts.component.ModuleComponentSelector;
import org.gradle.api.internal.artifacts.component.ComponentSelectorInternal;
import org.gradle.api.internal.artifacts.dependencies.DefaultImmutableVersionConstraint;
import org.gradle.api.internal.artifacts.ivyservice.dependencysubstitution.DependencySubstitutionRule;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.ComponentSelectionReasons;
import org.gradle.internal.component.external.model.DefaultModuleComponentSelector;
import org.gradle.internal.component.model.IvyArtifactName;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

public class ModuleForcingResolveRule implements DependencySubstitutionRule {

    private final @Nullable Map<ModuleIdentifier, String> forcedModules;

    public ModuleForcingResolveRule(Collection<? extends ModuleComponentSelector> forcedModules) {
        if (!forcedModules.isEmpty()) {
            this.forcedModules = new HashMap<>();
            for (ModuleComponentSelector module : forcedModules) {
                this.forcedModules.put(module.getModuleIdentifier(), module.getVersion());
            }
        } else {
            this.forcedModules = null;
        }
    }

    @Override
    public @Nullable Selection apply(
        ComponentSelector requested,
        ImmutableList<IvyArtifactName> requestedArtifacts,
        ComponentSelector previousTarget
    ) {
        if (forcedModules == null) {
            return null;
        }
        if (requested instanceof ModuleComponentSelector mcs) {
            ModuleIdentifier key = mcs.getModuleIdentifier();
            if (forcedModules.containsKey(key)) {
                ComponentSelectorInternal internalMcs = (ComponentSelectorInternal) mcs;
                ModuleComponentSelector newTarget = DefaultModuleComponentSelector.newSelector(
                    key,
                    new DefaultImmutableVersionConstraint(forcedModules.get(key)),
                    internalMcs.getAttributes(),
                    internalMcs.getCapabilitySelectors()
                );
                return new Selection(newTarget, ComponentSelectionReasons.FORCED, null);
            }
        }
        return null;
    }

}
