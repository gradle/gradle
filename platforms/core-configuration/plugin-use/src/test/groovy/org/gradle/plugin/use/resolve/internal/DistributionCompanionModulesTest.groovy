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

package org.gradle.plugin.use.resolve.internal

import org.gradle.plugin.use.internal.DefaultPluginId
import spock.lang.Specification

class DistributionCompanionModulesTest extends Specification {

    def "maps each plugin id to its modules"() {
        given:
        def manifest = new Properties()
        manifest.setProperty("some-plugin", " org.gradle:schema-a ,org.gradle:schema-b,")
        manifest.setProperty("other-plugin", "org.gradle:schema-c")

        when:
        def modules = DistributionCompanionModules.from(manifest)

        then:
        modules.of(DefaultPluginId.of("some-plugin")) == [
            new DistributionCompanionModules.Module("org.gradle", "schema-a"),
            new DistributionCompanionModules.Module("org.gradle", "schema-b")
        ]
        modules.of(DefaultPluginId.of("other-plugin")) == [new DistributionCompanionModules.Module("org.gradle", "schema-c")]
        modules.of(DefaultPluginId.of("org.gradle.java-library")).empty
    }

    def "fails on a module that is not group:name"() {
        given:
        def manifest = new Properties()
        manifest.setProperty("some-plugin", "org.gradle:schema-a,${module}")

        when:
        DistributionCompanionModules.from(manifest)

        then:
        def e = thrown(IllegalArgumentException)
        e.message == "Invalid distribution companion module '${module}' of plugin 'some-plugin'; expected 'group:name'."

        where:
        module << ["schema-b", ":schema-b", "org.gradle:", "org.gradle:schema-b:1.0"]
    }
}
