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

package org.gradle.api

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

/**
 * Runs the same scripts against an extension type with eager collection properties and its replaced equivalent.
 */
class ReplacedExtensionCollectionsIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        // Warnings are verified in ReplacedExtensionDeprecationIntegrationTest
        executer.beforeExecute { noDeprecationChecks() }
    }

    private void plugin(String version) {
        version == "concrete" ? concreteType() : replacedType()
        file("buildSrc/src/main/resources/META-INF/gradle-plugins/acme.publish.properties") << "implementation-class=acme.PublishPlugin\n"
    }

    private void concreteType() {
        javaFile "buildSrc/src/main/java/acme/PublishingExtension.java", """
            package acme;
            import java.util.*;
            public class PublishingExtension {
                private List<String> tags = new ArrayList<>();
                public List<String> getTags() { return tags; }
                public void setTags(List<String> value) { tags = value; }
                private Set<String> owners = new LinkedHashSet<>();
                public Set<String> getOwners() { return owners; }
                public void setOwners(Set<String> value) { owners = value; }
                private Map<String, Object> options = new LinkedHashMap<>();
                public Map<String, Object> getOptions() { return options; }
                public void setOptions(Map<String, Object> value) { options = value; }
            }
        """
        javaFile "buildSrc/src/main/java/acme/PublishPlugin.java", """
            package acme;
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            public class PublishPlugin implements Plugin<Project> {
                public void apply(Project project) {
                    PublishingExtension publishing = project.getExtensions().create("publishing", PublishingExtension.class);
                    publishing.getTags().add("default");
                    publishing.getOwners().add("default");
                    publishing.getOptions().put("default", "0");
                }
            }
        """
    }

    private void replacedType() {
        javaFile "buildSrc/src/main/java/acme/PublicationSpec.java", """
            package acme;
            import org.gradle.api.provider.*;
            public abstract class PublicationSpec {
                public abstract ListProperty<String> getTags();
                public abstract SetProperty<String> getOwners();
                public abstract MapProperty<String, Object> getOptions();
            }
        """
        javaFile "buildSrc/src/main/java/acme/PublishingExtension.java", """
            package acme;
            import java.util.*;
            import org.gradle.api.model.ReplacedByType;
            @Deprecated
            @ReplacedByType(value = PublicationSpec.class, removedIn = "3.0")
            public abstract class PublishingExtension {
                public abstract List<String> getTags();
                public abstract void setTags(List<String> value);
                public abstract Set<String> getOwners();
                public abstract void setOwners(Set<String> value);
                public abstract Map<String, Object> getOptions();
                public abstract void setOptions(Map<String, Object> value);
            }
        """
        javaFile "buildSrc/src/main/java/acme/PublishPlugin.java", """
            package acme;
            import java.util.Collections;
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            public class PublishPlugin implements Plugin<Project> {
                public void apply(Project project) {
                    PublicationSpec spec = project.getExtensions().create("publication", PublicationSpec.class);
                    spec.getTags().convention(Collections.singletonList("default"));
                    spec.getOwners().convention(Collections.singleton("default"));
                    spec.getOptions().convention(Collections.singletonMap("default", "0"));
                    project.getExtensions().create("publishing", PublishingExtension.class, spec);
                }
            }
        """
    }

    private List<String> scriptOutput() {
        output.readLines().findAll { it.startsWith("> ") && it.contains(" => ") }
    }

    def "unchanged Groovy script behaves the same with the #version type"() {
        plugin(version)
        buildFile '''
            plugins { id("acme.publish") }

            def show = { what, value -> println("> $what => $value") }

            show("default list", publishing.tags)
            publishing.tags.add("b")
            publishing.tags << "a" << "${"g"}string"
            show("add", publishing.tags)
            publishing.tags += "c"
            publishing.tags += ["d", "e"]
            show("plus assign", publishing.tags)
            publishing.tags -= "d"
            show("minus assign", publishing.tags)
            publishing.tags.remove("e")
            publishing.tags.remove(0)
            publishing.tags.removeAll { it == "gstring" }
            show("remove", publishing.tags)
            publishing.tags.sort()
            show("sort", publishing.tags)
            publishing.tags[0] = "z"
            publishing.tags.addAll(0, ["x", "y"])
            show("index", "${publishing.tags[0]} ${publishing.tags[-1]} ${publishing.tags[0..1]} ${publishing.tags}")
            show("query", "${publishing.tags.contains("x")} ${publishing.tags.size()} ${publishing.tags.join("-")} ${publishing.tags == ["x", "y", "z", "b", "c"]}")
            publishing { tags = ["new"] }
            show("assign", publishing.tags)
            def mine = ["mine"]
            publishing.tags = mine
            mine << "later"
            show("aliased", publishing.tags)
            publishing.tags.clear()
            show("clear", publishing.tags)
            show("truth", publishing.tags ? "yes" : "no")
            publishing.tags = null
            show("null list", publishing.tags)

            publishing.owners << "b" << "a" << "b"
            publishing.owners += "c"
            show("set add", publishing.owners)
            publishing.owners.remove("b")
            publishing.owners.retainAll(["default", "c"])
            show("set remove", publishing.owners)
            publishing.owners = ["d"] as Set
            show("set assign", publishing.owners)

            publishing.options["a"] = "1"
            publishing.options.b = 2
            publishing.options.put("c", true)
            show("map put", publishing.options)
            show("map get", "${publishing.options["a"]} ${publishing.options.b} ${publishing.options.missing}")
            publishing.options += [d: "4"]
            publishing.options << [e: "5"]
            publishing.options.putAll(f: "6")
            show("map merge", publishing.options)
            publishing.options.remove("default")
            publishing.options.keySet().removeAll(["a", "b"])
            show("map remove", publishing.options)
            publishing.options.each { it.value = "x" }
            show("map entries", publishing.options)
            publishing { options = [z: "26"] }
            show("map assign", publishing.options)
        '''

        when:
        succeeds("help")

        then:
        scriptOutput() == [
            "> default list => [default]",
            "> add => [default, b, a, gstring]",
            "> plus assign => [default, b, a, gstring, c, d, e]",
            "> minus assign => [default, b, a, gstring, c, e]",
            "> remove => [b, a, c]",
            "> sort => [a, b, c]",
            "> index => x c [x, y] [x, y, z, b, c]",
            "> query => true 5 x-y-z-b-c true",
            "> assign => [new]",
            "> aliased => [mine, later]",
            "> clear => []",
            "> truth => no",
            "> null list => null",
            "> set add => [default, b, a, c]",
            "> set remove => [default, c]",
            "> set assign => [d]",
            "> map put => [default:0, a:1, b:2, c:true]",
            "> map get => 1 2 null",
            "> map merge => [default:0, a:1, b:2, c:true, d:4, e:5, f:6]",
            "> map remove => [c:true, d:4, e:5, f:6]",
            "> map entries => [c:x, d:x, e:x, f:x]",
            "> map assign => [z:26]",
        ]

        where:
        version << ["concrete", "replaced"]
    }

    def "unchanged Kotlin script behaves the same with the #version type"() {
        plugin(version)
        buildKotlinFile '''
            plugins { id("acme.publish") }

            fun show(what: String, value: Any?) = println("> $what => $value")

            publishing.tags.add("b")
            publishing.tags.addAll(listOf("a", "c"))
            publishing.tags.removeIf { it == "default" }
            publishing.tags.sort()
            publishing.tags[0] = "z"
            show("list", publishing.tags)
            publishing.tags = publishing.tags + "d"
            show("plus", publishing.tags)
            publishing { tags = listOf("e", "f") }
            show("assign", publishing.tags.map { it.uppercase() })

            publishing.owners.add("a")
            publishing.owners.remove("default")
            show("set", publishing.owners)

            publishing.options["a"] = "1"
            publishing.options.remove("default")
            publishing.options.putAll(mapOf("b" to 2))
            show("map", publishing.options)
            for ((key, value) in publishing.options) { show("entry", "$key $value") }
            publishing.options = mapOf("c" to "3")
            show("assign map", publishing.options)
        '''

        when:
        succeeds("help")

        then:
        scriptOutput() == [
            "> list => [z, b, c]",
            "> plus => [z, b, c, d]",
            "> assign => [E, F]",
            "> set => [a]",
            "> map => {a=1, b=2}",
            "> entry => a 1",
            "> entry => b 2",
            "> assign map => {c=3}",
        ]

        where:
        version << ["concrete", "replaced"]
    }

    def "unchanged script can use collections of the #version type in tasks"() {
        plugin(version)
        buildFile """
            plugins { id("acme.publish") }

            publishing.tags.add(providers.gradleProperty("tag").get())
            publishing.options.a = "1"
            tasks.register("show") {
                def tags = publishing.tags
                def owners = publishing.owners
                def options = publishing.options
                def out = file("out.txt")
                inputs.property("tags", tags)
                inputs.property("owners", owners)
                inputs.property("options", options)
                outputs.file(out)
                doLast {
                    out.text = "\$tags \$owners \$options"
                    println("> collections => \$tags \$owners \$options")
                }
            }
        """

        when:
        succeeds("show", "-Ptag=x")

        then:
        scriptOutput() == ["> collections => [default, x] [default] [default:0, a:1]"]

        when:
        succeeds("show", "-Ptag=x")

        then:
        result.assertTaskSkipped(":show")

        when:
        file("out.txt").delete()
        succeeds("show", "-Ptag=x")

        then:
        scriptOutput() == ["> collections => [default, x] [default] [default:0, a:1]"]

        when:
        succeeds("show", "-Ptag=y")

        then:
        scriptOutput() == ["> collections => [default, y] [default] [default:0, a:1]"]

        where:
        version << ["concrete", "replaced"]
    }

    def "null elements are #description with the #version type"() {
        plugin(version)
        buildFile """
            plugins { id("acme.publish") }
            publishing.tags = ["a", null]
            println("> tags => " + publishing.tags)
        """

        when:
        def result = version == "concrete" ? succeeds("help") : fails("help")

        then:
        (result.output + result.error).contains(message)

        where:
        version    | description | message
        "concrete" | "accepted"  | "> tags => [a, null]"
        "replaced" | "rejected"  | "as the source value contains a null element"
    }
}
