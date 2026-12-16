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

package gradlebuild.buildutils.tasks

import spock.lang.Specification

class UpdateEmbeddedKotlinTest extends Specification {

    def catalog = '''\
        [versions]
        kotlinDslPlugins = "6.7.13!!"
        kotlinxSerialization = "1.11.0!!"
        '''.stripIndent()

    def sharedVersions = "jackson=2.22.4!!\nkotlin=2.4.21!!\nkotlinCoroutines=1.10.2!!\n"

    def "replaces only the named version in the catalog"() {
        expect:
        UpdateEmbeddedKotlin.catalogVersion(catalog, "kotlinDslPlugins") == "6.7.13"
        UpdateEmbeddedKotlin.replaceCatalogVersion(catalog, "kotlinDslPlugins", "6.7.14") == '''\
            [versions]
            kotlinDslPlugins = "6.7.14!!"
            kotlinxSerialization = "1.11.0!!"
            '''.stripIndent()
    }

    def "replaces only the named version in the shared versions"() {
        expect:
        UpdateEmbeddedKotlin.sharedVersion(sharedVersions, "kotlin") == "2.4.21"
        UpdateEmbeddedKotlin.replaceSharedVersion(sharedVersions, "kotlin", "2.5.0-RC") == "jackson=2.22.4!!\nkotlin=2.5.0-RC!!\nkotlinCoroutines=1.10.2!!\n"
    }

    def "fails if the shared versions do not have the version"() {
        when:
        UpdateEmbeddedKotlin.replaceSharedVersion("jackson=2.22.4!!\n", "kotlin", "2.5.0")

        then:
        thrown(IllegalArgumentException)
    }

    def "fails if the catalog does not have the version"() {
        when:
        UpdateEmbeddedKotlin.replaceCatalogVersion(catalog, "kotlinDsl", "1.0")

        then:
        thrown(IllegalArgumentException)
    }

    def "reads and replaces the portal version"() {
        given:
        def script = 'plugins {\n}\nval portalVersion = "6.7.14"\nversion = portalVersion\n'

        expect:
        UpdateEmbeddedKotlin.portalVersion(script) == "6.7.14"
        UpdateEmbeddedKotlin.replacePortalVersion(script, "6.8.0") == 'plugins {\n}\nval portalVersion = "6.8.0"\nversion = portalVersion\n'
    }

    def "replaces the Kotlin version of the build-init templates"() {
        given:
        def properties = "#Generated file\njunit=4.13.2\nkotlin=2.4.21\nscala=2.13\n"

        expect:
        UpdateEmbeddedKotlin.replaceInitTemplateKotlinVersion(properties, "2.5.0") == "#Generated file\njunit=4.13.2\nkotlin=2.5.0\nscala=2.13\n"
    }

    def "fails if the build-init templates have no Kotlin version"() {
        when:
        UpdateEmbeddedKotlin.replaceInitTemplateKotlinVersion("junit=4.13.2\n", "2.5.0")

        then:
        thrown(IllegalArgumentException)
    }

    def "next minor version of #version is #expected"() {
        expect:
        UpdateEmbeddedKotlin.nextMinorVersion(version) == expected

        where:
        version  | expected
        "6.7.14" | "6.8.0"
        "6.8.0"  | "6.9.0"
        "6.9.3"  | "6.10.0"
    }

    def "replaces the row of the current Gradle version"() {
        given:
        def csv = "Kotlin,Gradle,Language\n2.4.21,9.9.0,2.2\n2.5.0-Beta2,9.10.0,2.5\n"

        expect:
        UpdateEmbeddedKotlin.updateEmbeddedKotlinVersions(csv, "2.5.0-RC", "9.10.0", null) == "Kotlin,Gradle,Language\n2.4.21,9.9.0,2.2\n2.5.0-RC,9.10.0,2.5\n"
    }

    def "adds a row for a new Gradle version"() {
        given:
        def csv = "Kotlin,Gradle,Language\n2.4.21,9.9.0,2.2\n"

        expect:
        UpdateEmbeddedKotlin.updateEmbeddedKotlinVersions(csv, "2.5.0", "9.10.0", null) == "Kotlin,Gradle,Language\n2.4.21,9.9.0,2.2\n2.5.0,9.10.0,2.2\n"
        UpdateEmbeddedKotlin.updateEmbeddedKotlinVersions(csv, "2.5.0", "9.10.0", "2.5") == "Kotlin,Gradle,Language\n2.4.21,9.9.0,2.2\n2.5.0,9.10.0,2.5\n"
    }

    def "from #oldKotlin to #newKotlin is a new minor version: #expected"() {
        expect:
        UpdateEmbeddedKotlin.isNewMinor(oldKotlin, newKotlin) == expected

        where:
        oldKotlin     | newKotlin         | expected
        "2.4.21"      | "2.5.0-Beta2"     | true
        "2.5.0-Beta2" | "2.5.0-RC"        | false
        "2.5.0"       | "2.5.20-dev-2076" | false
        "2.5.20"      | "3.0.0"           | true
    }

    def "the report has the steps for a new minor version only when the minor version changes"() {
        when:
        def patch = UpdateEmbeddedKotlin.report("2.5.0-Beta2", "2.5.0-RC", "6.8.0", [], [])
        def minor = UpdateEmbeddedKotlin.report("2.4.21", "2.5.0-Beta2", "6.8.0", [], ["a/b.txt:3:kotlin 2.4.21"])

        then:
        !patch.contains("JDK limits")
        !patch.contains("still have")
        minor.contains("JDK limits")
        minor.contains("These lines still have 2.4.21.")
        minor.contains("  a/b.txt:3:kotlin 2.4.21")
    }
}
