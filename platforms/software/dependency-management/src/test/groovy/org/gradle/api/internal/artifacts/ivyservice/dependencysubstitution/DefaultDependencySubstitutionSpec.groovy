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
import org.gradle.api.artifacts.DependencySubstitution
import org.gradle.api.artifacts.component.ComponentSelector
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.component.ProjectComponentSelector
import org.gradle.api.artifacts.result.ComponentSelectionCause
import org.gradle.api.internal.artifacts.DefaultModuleIdentifier
import org.gradle.api.internal.artifacts.DependencyManagementTestUtil
import org.gradle.api.internal.catalog.parser.StrictVersionParser
import org.gradle.api.internal.project.ProjectIdentity
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.internal.project.ProjectState
import org.gradle.internal.build.BuildState
import org.gradle.internal.component.external.model.DefaultModuleComponentSelector
import org.gradle.internal.component.model.IvyArtifactName
import org.gradle.internal.typeconversion.NotationParser
import org.gradle.internal.typeconversion.UnsupportedNotationException
import org.gradle.util.AttributeTestUtil
import org.gradle.util.Path
import org.gradle.util.TestUtil
import org.gradle.util.internal.SimpleMapInterner
import spock.lang.Specification

import java.util.function.BinaryOperator

import static org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.ComponentSelectionReasons.SELECTED_BY_RULE

class DefaultDependencySubstitutionSpec extends Specification {

    ComponentSelector requested = DefaultModuleComponentSelector.newSelector(DefaultModuleIdentifier.newId("org", "foo"), "1.0")
    List<IvyArtifactName> artifacts = []

    def "the last target selected by a rule wins"() {
        when:
        def result = apply {
            it.useTarget("org:foo:2.0")
            it.useTarget("org:foo:3.0")
        }

        then:
        result.target.toString() == "org:foo:3.0"
        result.ruleDescriptors == [SELECTED_BY_RULE]
    }

    def "does not allow null target"() {
        when:
        apply {
            it.useTarget(null)
        }

        then:
        thrown(UnsupportedNotationException)

        when:
        apply {
            it.useTarget(null, "reason")
        }

        then:
        thrown(UnsupportedNotationException)
    }

    def "can specify target module"() {
        when:
        def result = apply {
            it.useTarget("org:bar:2.0")
        }

        then:
        result.target instanceof ModuleComponentSelector
        result.target.toString() == 'org:bar:2.0'
        result.ruleDescriptors == [SELECTED_BY_RULE]
    }

    def "can specify custom selection reason"() {
        when:
        def result = apply {
            it.useTarget("org:bar:2.0", 'with custom reason')
        }

        then:
        result.target instanceof ModuleComponentSelector
        result.target.toString() == 'org:bar:2.0'
        result.ruleDescriptors.last().cause == ComponentSelectionCause.SELECTED_BY_RULE
        result.ruleDescriptors.last().description == 'with custom reason'
    }

    def "can specify target project"() {
        def projectState = Mock(ProjectState)
        projectState.identity >> ProjectIdentity.forSubproject(Path.path(":id"), Path.path(":bar"))
        def project = Mock(ProjectInternal)
        project.identityPath >> Path.path(":id:path")
        project.projectPath >> Path.path(":bar")
        project.name >> "bar"
        project.owner >> projectState

        when:
        def result = apply {
            it.useTarget(project)
        }

        then:
        result.target instanceof ProjectComponentSelector
        result.target.projectPath == ":bar"
        result.ruleDescriptors == [SELECTED_BY_RULE]
    }

    def "can substitute with a different artifact"() {
        when:
        def result = apply {
            it.artifactSelection {
                it.selectArtifact(type, ext, classifier)
            }
        }

        then:
        result.target == null
        result.artifacts.size() == 1
        result.artifacts[0].name == "foo"
        result.artifacts[0].type == type
        result.artifacts[0].extension == ext
        result.artifacts[0].classifier == classifier
        result.ruleDescriptors == [SELECTED_BY_RULE]

        where:
        type  | ext   | classifier
        'jar' | 'jar' | 'classy'
        'zip' | 'zip' | null
        'jar' | 'zip' | 'classy'
    }

    def "artifact selection context has information about requested artifacts"() {
        def artifact = Stub(IvyArtifactName) {
            getName() >> 'foo'
            getExtension() >> 'jar'
            getType() >> 'type'
            getClassifier() >> 'classy'
        }

        def selectors = null

        when:
        apply {
            it.artifactSelection {
                selectors = it.requestedSelectors
            }
        }

        then:
        selectors == []

        when:
        artifacts << artifact
        apply {
            it.artifactSelection {
                assert it.hasSelectors()
                selectors = it.requestedSelectors
            }
        }

        then:
        selectors.size() == artifacts.size()
        selectors[0].type == artifact.type
        selectors[0].extension == artifact.extension
        selectors[0].classifier == artifact.classifier
    }

    private DependencySubstitutionResult apply(Action<? super DependencySubstitution> rule) {
        def substitutions = DefaultDependencySubstitutions.create(
            Stub(BuildState),
            SELECTED_BY_RULE,
            { substitute, requested -> substitute } as BinaryOperator,
            TestUtil.instantiatorFactory().decorateScheme().withServices(TestUtil.services()).instantiator(),
            TestUtil.instantiatorFactory().decorateScheme().forType(DefaultDependencySubstitution),
            StrictVersionParser.forDependencyNotation(SimpleMapInterner.notThreadSafe(), TestUtil.problemsService()),
            AttributeTestUtil.attributesFactory(),
            DependencyManagementTestUtil.componentSelectionDescriptorFactory(),
            Stub(NotationParser),
            Stub(NotationParser)
        )
        substitutions.all(rule)
        def applicator = new DefaultDependencySubstitutionApplicator(substitutions.rules, TestUtil.inMemoryCacheFactory())
        applicator.applySubstitutions(requested, ImmutableList.copyOf(artifacts)).get()
    }

}
