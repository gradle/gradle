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

package org.gradle.api.internal.artifacts.ivyservice.dependencysubstitution

import com.google.common.collect.ImmutableList
import org.gradle.api.Action
import org.gradle.api.InvalidUserDataException
import org.gradle.api.artifacts.component.ComponentSelector
import org.gradle.api.artifacts.result.ComponentSelectionCause
import org.gradle.api.internal.artifacts.ComponentSelectorConverter
import org.gradle.api.internal.artifacts.DefaultImmutableModuleIdentifierFactory
import org.gradle.api.internal.artifacts.DefaultModuleIdentifier
import org.gradle.api.internal.artifacts.DefaultModuleVersionIdentifier
import org.gradle.api.internal.artifacts.DefaultModuleVersionSelector
import org.gradle.api.internal.artifacts.DependencyManagementTestUtil
import org.gradle.api.internal.artifacts.configurations.MutationValidator
import org.gradle.api.internal.artifacts.dependencies.DefaultMutableVersionConstraint
import org.gradle.api.internal.catalog.parser.StrictVersionParser
import org.gradle.api.internal.project.ProjectIdentity
import org.gradle.api.internal.project.ProjectState
import org.gradle.internal.build.BuildProjectRegistry
import org.gradle.internal.build.BuildState
import org.gradle.internal.component.external.model.DefaultModuleComponentSelector
import org.gradle.internal.component.local.model.TestComponentIdentifiers
import org.gradle.internal.typeconversion.NotationParser
import org.gradle.internal.typeconversion.NotationParserBuilder
import org.gradle.util.AttributeTestUtil
import org.gradle.util.Path
import org.gradle.util.TestUtil
import org.gradle.util.internal.SimpleMapInterner
import spock.lang.Specification

import java.util.function.BinaryOperator

import static org.gradle.api.internal.artifacts.configurations.MutationValidator.MutationType.STRATEGY
import static org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.ComponentSelectionReasons.SELECTED_BY_RULE

class DefaultDependencySubstitutionsSpec extends Specification {
    BuildState currentBuild = Mock(BuildState) {
        getProjects() >> Mock(BuildProjectRegistry) {
            getProject(_ as Path) >> { args ->
                Path path = args[0]
                ProjectIdentity id = path.name != null ? ProjectIdentity.forSubproject(Path.ROOT, path) : ProjectIdentity.forRootProject(Path.ROOT, "root")
                return Mock(ProjectState) {
                    getIdentity() >> id
                }
            }
        }
    }

    NotationParser moduleNotationParser = NotationParserBuilder.builder(Object, ComponentSelector)
        .converter(new ModuleSelectorStringNotationConverter(new DefaultImmutableModuleIdentifierFactory()))
        .toComposite()

    DependencySubstitutionsInternal substitutions = DefaultDependencySubstitutions.create(
        currentBuild,
        SELECTED_BY_RULE,
        { substitute, requested -> substitute } as BinaryOperator,
        TestUtil.instantiatorFactory().decorateScheme().withServices(TestUtil.services()).instantiator(),
        TestUtil.instantiatorFactory().decorateScheme().forType(DefaultDependencySubstitution),
        StrictVersionParser.forDependencyNotation(SimpleMapInterner.notThreadSafe(), TestUtil.problemsService()),
        AttributeTestUtil.attributesFactory(),
        DependencyManagementTestUtil.componentSelectionDescriptorFactory(),
        Stub(NotationParser),
        moduleNotationParser
    )

    def moduleSelector = DefaultModuleComponentSelector.newSelector(DefaultModuleIdentifier.newId("org.utils", "api"), new DefaultMutableVersionConstraint("1.5"))
    def projectSelector = TestComponentIdentifiers.newSelector(":api")

    def "provides no op resolve rule when no rules or forced modules configured"() {
        expect:
        apply(moduleSelector) == DependencySubstitutionResult.NO_OP
    }

    def "all() matches modules and projects"() {
        given:
        def seen = []
        substitutions.all { seen << it.requested }

        when:
        apply(moduleSelector)
        apply(projectSelector)

        then:
        seen.size() == 2
        seen[0].is(moduleSelector)
        seen[1].is(projectSelector)
    }

    def "allWithDependencyResolveDetails() wraps substitution in legacy format"() {
        given:
        def oldRequested = DefaultModuleVersionIdentifier.newId(DefaultModuleIdentifier.newId("org.utils", "api"), "1.5")
        def componentSelectorConverter = Stub(ComponentSelectorConverter) {
            getModuleVersionId(_) >> oldRequested
        }
        def seen = []
        substitutions.allWithDependencyResolveDetails({ seen << it.requested } as Action, componentSelectorConverter)

        when:
        apply(moduleSelector)
        apply(projectSelector)

        then:
        seen == [DefaultModuleVersionSelector.newSelector(oldRequested), DefaultModuleVersionSelector.newSelector(oldRequested)]
    }

    def "substitute module() matches only given module: #matchingModule"() {
        given:
        def matchingSubstitute = substitutions.module("org:matching:1.0")
        def nonMatchingSubstitute = substitutions.module("org:non-matching:1.0")

        with(substitutions) {
            substitute module(matchingModule) using matchingSubstitute
            substitute module(nonMatchingModule) using nonMatchingSubstitute
        }

        expect:
        apply(moduleSelector) == new DependencySubstitutionResult(matchingSubstitute, null, ImmutableList.of(SELECTED_BY_RULE))
        apply(projectSelector) == DependencySubstitutionResult.NO_OP

        where:
        matchingModule      | nonMatchingModule
        "org.utils:api:1.5" | "org.utils:api:1.6"
        "org.utils:api"     | "org.utils:impl"
    }

    def "cannot substitute with unversioned module selector"() {
        when:
        substitutions.with {
            substitute project(":foo") using module('group:name')
        }

        then:
        def t = thrown(InvalidUserDataException)
        t.message == "Must specify version for target of dependency substitution"
    }

    def "substitute project() matches only given project: #matchingProject"() {
        given:
        def matchingSubstitute = substitutions.module("org:matching:1.0")
        def nonMatchingSubstitute = substitutions.module("org:non-matching:1.0")

        with(substitutions) {
            substitute project(matchingProject) using matchingSubstitute
            substitute project(nonMatchingProject) using nonMatchingSubstitute
        }

        expect:
        apply(projectSelector) == new DependencySubstitutionResult(matchingSubstitute, null, ImmutableList.of(SELECTED_BY_RULE))
        apply(moduleSelector) == DependencySubstitutionResult.NO_OP

        where:
        matchingProject | nonMatchingProject
        ":api"          | ":impl"
    }

    def "provides dependency substitution rule that orderly aggregates user specified rules"() {
        given:
        substitutions.all { it.useTarget("org:foo:1.0", "first") }
        substitutions.all { it.useTarget("org:foo:2.0", "second") }
        substitutions.all { it.useTarget("org:foo:3.0", "third") }

        when:
        def result = apply(moduleSelector)

        then:
        result.target().toString() == "org:foo:3.0"
        result.ruleDescriptors()*.description == ["first", "second", "third"]
    }

    def "substitute uses a reason given after using()"() {
        given:
        substitutions.substitute(substitutions.module("org.utils:api")).using(substitutions.module("org:foo:1.0")).because("a reason")

        when:
        def result = apply(moduleSelector)

        then:
        result.ruleDescriptors()*.description == ["a reason"]
    }

    def "substitute of a module with another version of it is equivalent to a force"() {
        given:
        substitutions.substitute(substitutions.module("org.utils:api")).using(substitutions.module("org.utils:api:2.0")).because("a reason")

        when:
        def result = apply(moduleSelector)

        then:
        result.ruleDescriptors().size() == 1
        result.ruleDescriptors()[0].equivalentToForce
        result.ruleDescriptors()[0].description == "a reason"
    }

    def "substitute selects artifacts by classifier"() {
        given:
        def substitution = substitutions.substitute(substitutions.module("org.utils:api")).using(substitutions.module("org:foo:1.0"))
        calls.each { it(substitution) }

        when:
        def result = apply(moduleSelector)

        then:
        result.artifacts()*.classifier == classifiers

        where:
        calls                                                                  | classifiers
        // Tests actual behavior, not desired behavior
        [{ it.withClassifier("a") }, { it.withClassifier("b") }]               | ["a", "b"]
        [{ it.withClassifier("a") }, { it.withoutClassifier() }]               | ["a", null]
        [{ it.withoutClassifier() }, { it.withClassifier("b") }]               | [null, "b"]
        [{ it.withClassifier("a") }, { it.withoutArtifactSelectors() }]        | []
        [{ it.withoutArtifactSelectors() }, { it.withClassifier("b") }]        | ["b"]
    }

    def "eachDependency selects a target with its reason"() {
        given:
        def componentSelectorConverter = Stub(ComponentSelectorConverter) {
            getModuleVersionId(_) >> DefaultModuleVersionIdentifier.newId(DefaultModuleIdentifier.newId("org.utils", "api"), "1.5")
        }
        substitutions.allWithDependencyResolveDetails({ it.useVersion("2.0"); it.because("a reason") } as Action, componentSelectorConverter)

        when:
        def result = apply(moduleSelector)

        then:
        result.target().toString() == "org.utils:api:2.0"
        result.ruleDescriptors()*.cause == [ComponentSelectionCause.SELECTED_BY_RULE]
        result.ruleDescriptors()*.description == ["a reason"]
    }

    def "mutations trigger lenient validation"() {
        given:
        def validator = Mock(MutationValidator)
        substitutions.setMutationValidator(validator)

        when:
        substitutions.all(Mock(Action))
        then:
        1 * validator.validateMutation(STRATEGY)

        when:
        with(substitutions) {
            substitute module("org:foo") using project(":bar")
        }
        then:
        1 * validator.validateMutation(STRATEGY)

        when:
        with(substitutions) {
            substitute project(":bar") using module("org:foo:1.0")
        }
        then:
        1 * validator.validateMutation(STRATEGY)
    }

    def "mutating copy does not trigger original validator"() {
        given:
        def validator = Mock(MutationValidator)
        substitutions.setMutationValidator(validator)
        def copy = substitutions.copy()

        when:
        copy.all(Mock(Action))

        then:
        0 * validator.validateMutation(_)
    }

    def "registering an all rule toggles the hasRule flag"() {
        given:
        def action = Mock(Action)

        when:
        substitutions.all(action)

        then:
        substitutions.rules.mayAddProjectDependency()
    }

    def "registering a substitute rule with (#from, #to) causes hasRule #result"() {
        given:
        def fromComponent = createComponent(from)
        def toComponent = createComponent(to)

        when:
        substitutions.substitute(fromComponent).using(toComponent)

        then:
        substitutions.rules.mayAddProjectDependency() == result

        where:
        from       | to             | result
        "org:test" | ":foo"         | true
        ":bar"     | "org:test:1.0" | true
        "org:test" | "org:foo:1.0"  | false
    }

    private DependencySubstitutionResult apply(ComponentSelector requested) {
        return DefaultDependencySubstitutionApplicator.applyRules(substitutions.rules, requested, ImmutableList.of())
    }

    ComponentSelector createComponent(String componentNotation) {
        if (componentNotation.startsWith(":")) {
            return substitutions.project(componentNotation)
        } else {
            return substitutions.module(componentNotation)
        }
    }
}
