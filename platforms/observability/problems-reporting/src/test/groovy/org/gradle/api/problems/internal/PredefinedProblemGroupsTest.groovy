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

package org.gradle.api.problems.internal

import org.gradle.api.problems.GradleProblemGroup
import org.gradle.api.problems.GradleSecondLevelProblemGroup
import org.gradle.api.problems.ProblemGroup
import org.gradle.api.problems.ProblemGroups
import org.gradle.api.problems.RootProblemGroup
import org.gradle.api.problems.SecondLevelProblemGroup
import org.gradle.api.problems.ThirdLevelProblemGroup
import org.gradle.api.problems.UndefinedProblemGroup
import spock.lang.Specification

import static org.gradle.api.problems.internal.PredefinedRoots.allPredefinedChildrenOf

import java.lang.reflect.Modifier

class PredefinedProblemGroupsTest extends Specification {

    ProblemGroups groups = DefaultProblemGroups.INSTANCE

    // These are banned to avoid repetitive, unhelpful, or vague descriptions. "You" and "your" are banned to avoid blaming the user for problems that may be caused by Gradle or plugins.
    static final List<String> BANNED_WORDS = ["problem", "error", "warning", "issue", "thing", "stuff", "you", "your"]

    def "root groups match the spec order and are found by exact name"() {
        expect:
        DefaultProblemGroups.INSTANCE.roots*.name == [
            "Gradle", "Dependencies", "Transformation", "Compilation", "External Processes",
            "Packaging", "Verification", "Documentation", "Provisioning", "Delivery", "Others"
        ]
        DefaultProblemGroups.INSTANCE.roots.every { it.parentInternal == null && it.description && it.displayNameInternal == it.name }
        DefaultProblemGroups.INSTANCE.roots.every { it instanceof ProblemGroupInternal }
        DefaultProblemGroups.INSTANCE.roots.every { it instanceof RootProblemGroup || it.is(groups.gradle) }
        DefaultProblemGroups.INSTANCE.findRoot("Compilation").is(groups.compilation)
        DefaultProblemGroups.INSTANCE.findRoot("compilation") == null
    }

    def "predefined sub-groups match the spec names and carry a description and their parent"() {
        expect:
        for (root in DefaultProblemGroups.INSTANCE.roots) {
            for (child in allPredefinedChildrenOf(root)) {
                assert child.parentInternal.is(root)
                assert child.description
                assert child.displayNameInternal == child.name
                assert child instanceof ProblemGroupInternal
                assert child.name == ProblemNames.validateGroupName(child.name)
            }
        }

        and:
        allPredefinedChildrenOf(groups.gradle)*.name == ["Build Cache", "Build Definition", "Build Logic", "Configuration Cache", "Deprecation", "DSL Evaluation", "Invocation", "Isolated Projects", "Plugin Validation", "Undefined"]
        allPredefinedChildrenOf(groups.dependencies)*.name == ["Declaration", "Locking", "Graph Resolution", "Artifact Resolution", "Verification", "Undefined"]
        allPredefinedChildrenOf(groups.transformation)*.name == ["Binary Transformation", "Code Transformation", "Resource Transformation", "Undefined"]
        allPredefinedChildrenOf(groups.compilation)*.name == ["C++", "Groovy", "Java", "Kotlin", "Scala", "Swift", "Undefined"]
        allPredefinedChildrenOf(groups.externalProcesses)*.name == ["Application", "Service", "Tool", "Undefined"]
        allPredefinedChildrenOf(groups.packaging)*.name == ["Distributions", "JAR", "Native Linking", "Signing", "Undefined"]
        allPredefinedChildrenOf(groups.verification)*.name == ["Code Coverage", "Code Quality", "Security", "Testing", "Undefined"]
        allPredefinedChildrenOf(groups.documentation)*.name == ["Javadoc", "Groovydoc", "Scaladoc", "Undefined"]
        allPredefinedChildrenOf(groups.provisioning)*.name == ["Infrastructure", "Tools and Toolchains", "Undefined"]
        allPredefinedChildrenOf(groups.delivery)*.name == ["Publishing", "Deployment", "Undefined"]
        allPredefinedChildrenOf(groups.others)*.name == ["Undefined"]
    }

    def "the Gradle root cannot create sub-groups"() {
        expect:
        !(groups.gradle instanceof RootProblemGroup)
        !groups.gradle.metaClass.respondsTo(groups.gradle, "group", String)
    }

    def "every root and every open sub-group has an Undefined group with a templated description"() {
        expect:
        for (root in DefaultProblemGroups.INSTANCE.roots) {
            def undefined = root.undefined
            assert undefined.name == "Undefined"
            assert undefined.parentInternal.is(root)
            assert undefined.description == "Problems without an explicitly defined ${root.name} sub-group"
            assert undefined instanceof UndefinedProblemGroup
        }
        groups.compilation.java.undefined.description == "Problems without an explicitly defined Java sub-group"
        groups.compilation.java.undefined.is(groups.compilation.java.undefined)
        groups.compilation.java.undefined.parentInternal.is(groups.compilation.java)
        groups.transformation.group("KMP").undefined.description == "Problems without an explicitly defined KMP sub-group"
        // user groups are not memoized, so neither is their Undefined group; equality is structural
        groups.transformation.group("KMP").undefined == groups.transformation.group("KMP").undefined
    }

    def "descriptions do not use banned words (except Others and Undefined, which may say 'problems')"() {
        def constants = PredefinedProblemGroupDescriptions.declaredFields.findAll {
            Modifier.isStatic(it.modifiers) && it.type == String && it.name != "UNDEFINED_TEMPLATE" && it.name != "OTHERS"
        }

        expect:
        constants.size() > 40
        for (field in constants) {
            String description = field.get(null)
            for (word in BANNED_WORDS) {
                assert !(description.toLowerCase() =~ /\b${word}s?\b/): "Description ${field.name} contains banned word '${word}': ${description}"
            }
            assert description.endsWith(".")
        }
        PredefinedProblemGroupDescriptions.OTHERS == "Problems that do not fit in any other group."
    }

    def "group(name) returns the predefined sibling on exact match"() {
        expect:
        groups.compilation.group("Java").is(groups.compilation.java)
        groups.compilation.group("Java").description == PredefinedProblemGroupDescriptions.COMPILATION_JAVA
        groups.gradle.buildCache.description == PredefinedProblemGroupDescriptions.GRADLE_BUILD_CACHE
    }

    def "group('#name') creates a user group distinct from the predefined sibling '#sibling', since names are case-sensitive"() {
        // Not rejecting such names keeps plugins working when Gradle later adds a predefined group that only differs by case
        when:
        def group = root.group(name)

        then:
        group.name == name
        group.description == null
        group != root."${sibling.uncapitalize()}"
        !group.is(root."${sibling.uncapitalize()}")

        where:
        root                                      | name             | sibling
        DefaultProblemGroups.INSTANCE.compilation | "java"           | "Java"
        DefaultProblemGroups.INSTANCE.compilation | "JAVA"           | "Java"
        DefaultProblemGroups.INSTANCE.packaging   | "S\u0131gning"   | "Signing"   // dotless i
    }

    def "group(name) rejects the reserved name '#name' at every level"() {
        when:
        groups.compilation.group(name)

        then:
        def e = thrown(IllegalArgumentException)
        e.message.contains("reserved problem group name")

        when:
        groups.compilation.java.group(name)

        then:
        thrown(IllegalArgumentException)

        when:
        groups.transformation.group("KMP").group(name)

        then:
        thrown(IllegalArgumentException)

        where:
        name << ["Undefined", "undefined", "UNDEFINED"]
    }

    def "group(name) creates user groups without description, not memoized but equal"() {
        when:
        def kmp = groups.transformation.group("KMP")
        def kmpAgain = groups.transformation.group("KMP")
        def js = kmp.group("JavaScript")

        then:
        kmp instanceof SecondLevelProblemGroup
        kmp.name == "KMP"
        kmp.displayNameInternal == "KMP"
        kmp.description == null
        kmp.parentInternal.is(groups.transformation)
        kmp == kmpAgain
        kmp.hashCode() == kmpAgain.hashCode()
        !kmp.is(kmpAgain)
        js instanceof ThirdLevelProblemGroup
        js.parentInternal == kmp
        js.description == null
        js.toString() == "Transformation > KMP > JavaScript"
        // user siblings are not guarded against case differences
        groups.transformation.group("kmp") != kmp
    }

    def "group(name) on a predefined sub-group creates a terminal user group below it"() {
        when:
        def lombok = groups.compilation.java.group("Lombok")
        def id = lombok.problemId("Annotation processing failed")

        then:
        lombok instanceof ThirdLevelProblemGroup
        lombok.name == "Lombok"
        lombok.description == null
        lombok.parentInternal.is(groups.compilation.java)
        lombok == groups.compilation.java.group("Lombok")
        id.group.is(lombok)
        id.toString() == "Annotation processing failed (in Compilation > Java > Lombok)"
        roundTrip(lombok) == lombok
        roundTrip(lombok).parentInternal.is(groups.compilation.java)
    }

    def "each kind of closed group has its own type, so a level can be opened later without opening the others"() {
        def gradleSub = groups.gradle.buildCache
        def thirdLevel = groups.transformation.group("KMP").group("JavaScript")
        def undefineds = [groups.compilation.undefined, groups.gradle.undefined, groups.compilation.java.undefined, groups.transformation.group("KMP").undefined]

        expect:
        gradleSub instanceof GradleSecondLevelProblemGroup
        !(gradleSub instanceof SecondLevelProblemGroup)
        !(gradleSub instanceof ThirdLevelProblemGroup)
        !(gradleSub instanceof UndefinedProblemGroup)
        gradleSub.parentInternal.is(groups.gradle)

        thirdLevel instanceof ThirdLevelProblemGroup
        !(thirdLevel instanceof GradleSecondLevelProblemGroup)
        !(thirdLevel instanceof UndefinedProblemGroup)

        undefineds.every { it instanceof UndefinedProblemGroup }
        undefineds.every { !(it instanceof GradleSecondLevelProblemGroup) && !(it instanceof ThirdLevelProblemGroup) }

        // the guard: adding group(String) to one of these types must be a deliberate change to that type alone
        [GradleSecondLevelProblemGroup, ThirdLevelProblemGroup, UndefinedProblemGroup].every { type ->
            type.declaredMethods.every { it.name != "group" }
        }

        // the types survive serialization
        roundTrip(gradleSub) instanceof GradleSecondLevelProblemGroup
        roundTrip(thirdLevel) instanceof ThirdLevelProblemGroup
        undefineds.every { roundTrip(it) instanceof UndefinedProblemGroup }
    }

    def "group(name) validates names"() {
        // the rules themselves are covered by ProblemNamesTest; this only checks that both entry points validate
        when:
        groups.compilation.group("a\tb")

        then:
        thrown(IllegalArgumentException)

        when:
        groups.compilation.java.group("a\tb")

        then:
        thrown(IllegalArgumentException)
    }

    def "problemId(name) creates an id in the group with displayName equal to name"() {
        when:
        def id = groups.compilation.java.problemId("Unused import")
        def leafId = groups.transformation.group("KMP").group("JavaScript").problemId("Something failed")
        def undefinedId = groups.others.undefined.problemId("Whatever")
        def gradleId = groups.gradle.buildLogic.problemId("Configuration used after resolution")

        then:
        id instanceof ProblemIdInternal
        id.name == "Unused import"
        id.displayNameInternal == "Unused import"
        id.group.is(groups.compilation.java)
        id.toString() == "Unused import (in Compilation > Java)"
        leafId.toString() == "Something failed (in Transformation > KMP > JavaScript)"
        undefinedId.toString() == "Whatever (in Others > Undefined)"
        gradleId.group.is(groups.gradle.buildLogic)
        leafId.group == groups.transformation.group("KMP").group("JavaScript")
        undefinedId.group.is(groups.others.undefined)
    }

    def "the Deprecation sub-group of the Gradle root is reserved for Gradle and hidden from the public type"() {
        def deprecation = ((GradleProblemGroupInternal) groups.gradle).deprecation

        expect: "reachable internally, with its description, below the Gradle root"
        deprecation.name == "Deprecation"
        deprecation.parentInternal.is(groups.gradle)
        deprecation.description == PredefinedProblemGroupDescriptions.GRADLE_DEPRECATION
        deprecation instanceof GradleSecondLevelProblemGroup

        and: "not reachable through the public type"
        !GradleProblemGroup.methods*.name.contains("getDeprecation")

        and: "still resolved to the canonical instance when read back, so Gradle's own problems keep their group"
        roundTrip(deprecation).is(deprecation)
    }

    def "problemId(name) validates names"() {
        // the rules themselves are covered by ProblemNamesTest; this only checks that both entry points validate
        when:
        groups.compilation.java.problemId("a\tb")

        then:
        thrown(IllegalArgumentException)

        when:
        groups.compilation.java.undefined.problemId("a\tb")

        then:
        thrown(IllegalArgumentException)
    }

    def "predefined groups are equal to structurally equal legacy groups, symmetrically"() {
        def legacyRoot = ProblemGroup.create("Compilation", "whatever")
        def legacyJava = ProblemGroup.create("Java", "whatever", legacyRoot)
        def legacyUser = ProblemGroup.create("KMP", "KMP", groups.transformation)

        expect:
        groups.compilation == legacyRoot
        legacyRoot == groups.compilation
        groups.compilation.hashCode() == legacyRoot.hashCode()
        groups.compilation.java == legacyJava
        legacyJava == groups.compilation.java
        groups.compilation.java.hashCode() == legacyJava.hashCode()
        groups.transformation.group("KMP") == legacyUser
        legacyUser == groups.transformation.group("KMP")
        // legacy kebab-case internal groups are distinct
        groups.compilation != ProblemGroup.create("compilation", "Compilation")
    }

    def "serialization round trip resolves predefined groups to the canonical instances and keeps descriptions"() {
        expect:
        roundTrip(groups.compilation).is(groups.compilation)
        roundTrip(groups.compilation.java).is(groups.compilation.java)
        roundTrip(groups.compilation.java.undefined).is(groups.compilation.java.undefined)
        roundTrip(groups.gradle.buildCache).is(groups.gradle.buildCache)
        roundTrip(groups.gradle.undefined).is(groups.gradle.undefined)
        roundTrip(groups.others.undefined).is(groups.others.undefined)
        roundTrip(groups.compilation.java).description == PredefinedProblemGroupDescriptions.COMPILATION_JAVA
    }

    def "serialization round trip re-creates user groups below the canonical predefined parent"() {
        def kmp = groups.transformation.group("KMP")
        def js = kmp.group("JavaScript")

        when:
        def kmpCopy = roundTrip(kmp)
        def jsCopy = roundTrip(js)
        def undefinedCopy = roundTrip(kmp.undefined)

        then:
        kmpCopy == kmp
        kmpCopy.parentInternal.is(groups.transformation)
        kmpCopy.description == null
        jsCopy == js
        jsCopy.parentInternal == kmp
        jsCopy instanceof ThirdLevelProblemGroup
        undefinedCopy == kmp.undefined
        undefinedCopy.description == "Problems without an explicitly defined KMP sub-group"
    }

    def "reading a serialized path with an invalid or reserved user group name fails"() {
        // legacy groups do not validate their names, so they can carry an invalid name into the serialized path
        when:
        roundTrip(SerializedProblemGroup.of(ProblemGroup.create(" Kotlin", " Kotlin", groups.compilation)))

        then:
        def invalid = thrown(InvalidObjectException)
        invalid.message == "Problem group name must not start with whitespace: ' Kotlin'"
        invalid.cause instanceof IllegalArgumentException

        when:
        roundTrip(SerializedProblemGroup.of(ProblemGroup.create("undefined", "undefined", groups.compilation.java)))

        then:
        def reserved = thrown(InvalidObjectException)
        reserved.message == "'Undefined' is a reserved problem group name, use getUndefined() instead"
    }

    def "reading a serialized path that names an unknown root or an unknown child of the closed Gradle root fails"() {
        // legacy groups serialize as plain beans; only the predefined hierarchy goes through the name path
        when:
        roundTrip(SerializedProblemGroup.of(ProblemGroup.create("Nope", "Nope")))

        then:
        def unknownRoot = thrown(InvalidObjectException)
        unknownRoot.message == "Unknown predefined root problem group 'Nope'"

        when:
        roundTrip(SerializedProblemGroup.of(ProblemGroup.create("Nope", "Nope", groups.gradle)))

        then:
        def unknownChild = thrown(InvalidObjectException)
        unknownChild.message == "Unknown predefined problem group 'Nope'"
    }

    def "resolves a problem id from a path of group names"() {
        expect:
        def predefined = DefaultProblemGroups.INSTANCE.problemId(["Gradle", "Plugin Validation"], "Missing annotation")
        predefined == groups.gradle.pluginValidation.problemId("Missing annotation")
        predefined.group.is(groups.gradle.pluginValidation)

        def undefined = DefaultProblemGroups.INSTANCE.problemId(["Compilation", "Undefined"], "Some problem")
        undefined.group.is(groups.compilation.undefined)

        def userDefined = DefaultProblemGroups.INSTANCE.problemId(["Transformation", "KMP", "Bundling"], "Bundle failed")
        userDefined == groups.transformation.group("KMP").group("Bundling").problemId("Bundle failed")
        userDefined.group.parentInternal.parentInternal.is(groups.transformation)
    }

    def "resolving a problem id fails for the path #path"() {
        when:
        DefaultProblemGroups.INSTANCE.problemId(path, "Some problem")

        then:
        def e = thrown(IllegalArgumentException)
        e.message.contains(message)

        where:
        path                                        | message
        []                                          | "must name at least a root group"
        ["validation"]                              | "Unknown predefined root problem group 'validation'"
        ["Compilation"]                             | "is a root group and cannot hold problems"
        ["Gradle", "Plugins"]                       | "Plugins"
        ["Gradle", "Plugin Validation", "Caching"]  | "cannot have sub-groups"
        ["Compilation", "undefined"]                | "'Undefined' is a reserved problem group name"
        ["Compilation", "Java", "UNDEFINED"]        | "'Undefined' is a reserved problem group name"
        ["Compilation", " Kotlin"]                  | "must not start with whitespace"
        ["Compilation", "Java", "Lint > Checks"]    | "Problem group name"
    }

    def "serialized form only carries the path, not the siblings"() {
        when:
        def bytes = serialize(groups.compilation.java)
        def text = new String(bytes, "ISO-8859-1")

        then:
        text.contains("Compilation")
        text.contains("Java")
        !text.contains("Kotlin")
        !text.contains("Swift")
        !text.contains("compiler invocation")
        bytes.length < 400
    }

    def "legacy groups with a predefined parent survive serialization"() {
        def legacy = ProblemGroup.create("Legacy", "Legacy", groups.compilation)

        when:
        def copy = roundTrip(legacy)

        then:
        copy == legacy
        copy.parentInternal.is(groups.compilation)
    }

    def "problem ids created from predefined groups survive serialization"() {
        def id = groups.compilation.java.problemId("Unused import")

        when:
        def copy = roundTrip(id)

        then:
        copy == id
        copy.group.is(groups.compilation.java)
    }

    /**
     * The predefined children of a root, in declaration order of the implementation's fields (which follows the spec).
     */

    private static byte[] serialize(Object o) {
        def bos = new ByteArrayOutputStream()
        new ObjectOutputStream(bos).withCloseable { it.writeObject(o) }
        bos.toByteArray()
    }

    private static <T> T roundTrip(T o) {
        new ObjectInputStream(new ByteArrayInputStream(serialize(o))).readObject() as T
    }
}
