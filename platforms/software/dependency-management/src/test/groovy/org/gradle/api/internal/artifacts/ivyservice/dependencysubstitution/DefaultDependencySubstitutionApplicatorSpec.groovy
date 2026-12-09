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

package org.gradle.api.internal.artifacts.ivyservice.dependencysubstitution

import com.google.common.collect.ImmutableList
import org.gradle.api.artifacts.component.ComponentSelector
import org.gradle.api.internal.artifacts.DefaultModuleIdentifier
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.ComponentSelectionDescriptorInternal
import org.gradle.internal.component.external.model.DefaultModuleComponentSelector
import org.gradle.internal.component.model.DefaultIvyArtifactName
import org.gradle.util.TestUtil
import spock.lang.Specification

import static org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.ComponentSelectionReasons.COMPOSITE_BUILD
import static org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.ComponentSelectionReasons.FORCED
import static org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.ComponentSelectionReasons.SELECTED_BY_RULE

class DefaultDependencySubstitutionApplicatorSpec extends Specification {

    def requested = module("org", "foo", "1.0")

    def "returns no-op when no rule selects anything"() {
        def rules = DependencySubstitutionRules.EMPTY
            .add({ requested, artifacts, previousTarget -> null } as DependencySubstitutionRule, false)

        expect:
        apply(rules) == DependencySubstitutionResult.NO_OP
    }

    def "uses the target of the last rule and keeps the reasons of all rules"() {
        def rules = DependencySubstitutionRules.EMPTY
            .add(selecting(module("org", "foo", "2.0"), FORCED), false)
            .add({ requested, artifacts, previousTarget -> null } as DependencySubstitutionRule, false)
            .add(selecting(module("org", "bar", "3.0"), SELECTED_BY_RULE), false)

        expect:
        apply(rules) == new DependencySubstitutionResult(module("org", "bar", "3.0"), null, ImmutableList.of(FORCED, SELECTED_BY_RULE))
    }

    def "passes each rule the target selected by the rules before it"() {
        def seen = []
        DependencySubstitutionRule recording = { requested, artifacts, previousTarget ->
            seen << previousTarget
            return null
        }
        def rules = DependencySubstitutionRules.EMPTY
            .add(recording, false)
            .add(selecting(module("org", "foo", "2.0"), FORCED), false)
            .add(recording, false)

        when:
        apply(rules)

        then:
        seen == [requested, module("org", "foo", "2.0")]
    }

    def "adds the artifacts selected by each rule"() {
        def rules = DependencySubstitutionRules.EMPTY
            .add(selectingArtifacts(false, "a"), false)
            .add(selectingArtifacts(false, "b"), false)

        expect:
        apply(rules) == new DependencySubstitutionResult(null, ImmutableList.of(artifact("a"), artifact("b")), ImmutableList.of(SELECTED_BY_RULE))
    }

    def "replaces the artifacts selected by the rules before"() {
        def rules = DependencySubstitutionRules.EMPTY
            .add(selectingArtifacts(false, "a"), false)
            .add(selectingArtifacts(true, "b"), false)

        expect:
        apply(rules) == new DependencySubstitutionResult(null, ImmutableList.of(artifact("b")), ImmutableList.of(SELECTED_BY_RULE))
    }

    def "names the selected artifacts after the final target"() {
        def rules = DependencySubstitutionRules.EMPTY
            .add(selectingArtifacts(false, "a"), false)
            .add(selecting(module("org", "bar", "1.0"), COMPOSITE_BUILD), false)

        when:
        def result = apply(rules)

        then:
        result.artifacts()*.name == ["bar"]
        result.ruleDescriptors() == [COMPOSITE_BUILD, SELECTED_BY_RULE]
    }

    private DependencySubstitutionResult apply(DependencySubstitutionRules rules) {
        new DefaultDependencySubstitutionApplicator(rules, TestUtil.inMemoryCacheFactory())
            .applySubstitutions(requested, ImmutableList.of())
            .get()
    }

    private static DependencySubstitutionRule selecting(ComponentSelector target, ComponentSelectionDescriptorInternal reason) {
        return { requested, artifacts, previousTarget -> new DependencySubstitutionRule.Selection(target, reason, null) } as DependencySubstitutionRule
    }

    private static DependencySubstitutionRule selectingArtifacts(boolean replacesPrevious, String classifier) {
        def selection = new DependencySubstitutionRule.ArtifactSelection(replacesPrevious, ImmutableList.of(new DefaultDependencyArtifactSelector("jar", null, classifier)))
        return { requested, artifacts, previousTarget -> new DependencySubstitutionRule.Selection(null, null, selection) } as DependencySubstitutionRule
    }

    private static DefaultIvyArtifactName artifact(String classifier) {
        return new DefaultIvyArtifactName("foo", "jar", "jar", classifier)
    }

    private static ComponentSelector module(String group, String name, String version) {
        return DefaultModuleComponentSelector.newSelector(DefaultModuleIdentifier.newId(group, name), version)
    }

}
