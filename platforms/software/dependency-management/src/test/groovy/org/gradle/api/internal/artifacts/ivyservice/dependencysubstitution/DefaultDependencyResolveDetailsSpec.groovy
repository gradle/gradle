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

package org.gradle.api.internal.artifacts.ivyservice.dependencysubstitution

import com.google.common.collect.ImmutableList
import com.google.common.collect.ImmutableSet
import org.gradle.api.artifacts.ModuleVersionSelector
import org.gradle.api.artifacts.capability.CapabilitySelector
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.internal.artifacts.DefaultModuleIdentifier
import org.gradle.api.internal.artifacts.DefaultModuleVersionIdentifier
import org.gradle.api.internal.artifacts.DefaultModuleVersionSelector
import org.gradle.api.internal.artifacts.capability.DefaultSpecificCapabilitySelector
import org.gradle.api.internal.artifacts.dependencies.DefaultImmutableVersionConstraint
import org.gradle.api.internal.attributes.ImmutableAttributes
import org.gradle.internal.component.external.model.DefaultImmutableCapability
import org.gradle.internal.component.external.model.DefaultModuleComponentSelector
import org.gradle.internal.component.local.model.DefaultProjectComponentSelector
import org.gradle.internal.component.local.model.TestComponentIdentifiers
import org.gradle.util.AttributeTestUtil
import spock.lang.Specification

class DefaultDependencyResolveDetailsSpec extends Specification {

    private static final ImmutableAttributes ATTRIBUTES = AttributeTestUtil.attributes(["org.gradle.category": "platform"])
    private static final ImmutableSet<CapabilitySelector> CAPABILITIES = ImmutableSet.of(new DefaultSpecificCapabilitySelector(new DefaultImmutableCapability("org", "foo-test-fixtures", null)))

    def "can specify version to use"() {
        when:
        def details = newDependencyResolveDetails("org", "foo", "1.0")

        then:
        details.requested == newVersionSelector("org", "foo", "1.0")
        details.target == newVersionSelector("org", "foo", "1.0")
        details.selectedTarget == null

        when:
        details.useVersion("1.0") //the same version

        then:
        details.requested == newVersionSelector("org", "foo", "1.0")
        details.target == newVersionSelector("org", "foo", "1.0")
        details.selectedTarget == newComponentSelector("org", "foo", "1.0")

        when:
        details.useVersion("2.0") //different version

        then:
        details.requested == newVersionSelector("org", "foo", "1.0")
        details.target == newVersionSelector("org", "foo", "2.0")
        details.selectedTarget == newComponentSelector("org", "foo", "2.0")
    }

    def "useVersion keeps the attributes and capabilities of a #targetType target"() {
        def requested = newComponentSelector("org", "foo", "1.0")
        def details = new DefaultDependencyResolveDetails(
            requested,
            DefaultModuleVersionIdentifier.newId("org", "foo", "1.0"),
            ImmutableList.of(),
            previousTarget
        )

        when:
        details.useVersion("2.0")

        then:
        details.selectedTarget == DefaultModuleComponentSelector.newSelector(DefaultModuleIdentifier.newId(group, "foo"), DefaultImmutableVersionConstraint.of("2.0"), ATTRIBUTES, CAPABILITIES)

        where:
        targetType | group      | previousTarget
        "module"   | "org.fork" | DefaultModuleComponentSelector.newSelector(DefaultModuleIdentifier.newId("org.fork", "foo"), DefaultImmutableVersionConstraint.of("1.0"), ATTRIBUTES, CAPABILITIES)
        "project"  | "org"      | DefaultProjectComponentSelector.withAttributesAndCapabilities(TestComponentIdentifiers.newSelector(":foo"), ATTRIBUTES, CAPABILITIES)
    }

    def "does not allow null version"() {
        def details = newDependencyResolveDetails("org", "foo", "1.0")

        when:
        details.useVersion(null)

        then:
        thrown(IllegalArgumentException)
    }

    def "can specify target module"() {
        def details = newDependencyResolveDetails("org", "foo", "1.0")

        when:
        details.useTarget("org:bar:2.0")

        then:
        details.target.toString() == 'org:bar:2.0'
        details.selectedTarget == newComponentSelector("org", "bar", "2.0")
    }

    def "can mix configuring version and target module"() {
        def details = newDependencyResolveDetails("org", "foo", "1.0")

        when:
        details.useVersion("1.5")

        then:
        details.target.toString() == 'org:foo:1.5'

        when:
        details.useTarget("com:bar:3.0")

        then:
        details.target.toString() == 'com:bar:3.0'

        when:
        details.useVersion('5.0')

        then:
        details.target.toString() == 'com:bar:5.0'
    }

    def "can provide a custom selection reason with useTarget"() {
        def details = newDependencyResolveDetails("org", "foo", "1.0")

        when:
        details.because("forcefully upgrade dependency")
        details.useTarget("org:bar:2.0")

        then:
        details.target.toString() == 'org:bar:2.0'
        details.reason == "forcefully upgrade dependency"
    }

    def "can provide a custom selection reason with useVersion"() {
        def details = newDependencyResolveDetails("org", "foo", "1.0")

        when:
        details.because("forcefully upgrade dependency")
        details.useVersion("2.0")

        then:
        details.target.toString() == 'org:foo:2.0'
        details.reason == "forcefully upgrade dependency"
    }

    def "can provide a custom selection reason with useTarget before calling withDescription"() {
        def details = newDependencyResolveDetails("org", "foo", "1.0")

        when:
        details.useTarget("org:bar:2.0")
        details.because("forcefully upgrade dependency")

        then:
        details.target.toString() == 'org:bar:2.0'
        details.reason == "forcefully upgrade dependency"
    }

    def "can provide a custom selection reason with useVersion before calling withDescription"() {
        def details = newDependencyResolveDetails("org", "foo", "1.0")

        when:
        details.useVersion("2.0")
        details.because("forcefully upgrade dependency")

        then:
        details.target.toString() == 'org:foo:2.0'
        details.reason == "forcefully upgrade dependency"
    }

    private static DefaultDependencyResolveDetails newDependencyResolveDetails(String group, String name, String version) {
        def requested = newComponentSelector(group, name, version)
        return new DefaultDependencyResolveDetails(
            requested,
            DefaultModuleVersionIdentifier.newId(group, name, version),
            ImmutableList.of(),
            requested
        )
    }

    private static ModuleComponentSelector newComponentSelector(String group, String module, String version) {
        def mid = DefaultModuleIdentifier.newId(group, module)
        return DefaultModuleComponentSelector.newSelector(mid, new DefaultImmutableVersionConstraint(version))
    }

    private static ModuleVersionSelector newVersionSelector(String group, String name, String version) {
        def mid = DefaultModuleIdentifier.newId(group, name)
        return DefaultModuleVersionSelector.newSelector(mid, version)
    }
}
