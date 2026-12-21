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
 * Uses a replaced extension type with a container of eager items, which Gradle synchronizes with the container of lazy items.
 */
class ReplacedExtensionContainerIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        // Warnings are verified in ReplacedExtensionDeprecationIntegrationTest
        executer.beforeExecute { noDeprecationChecks() }
        javaFile "buildSrc/src/main/java/acme/NewRepo.java", """
            package acme;

            import org.gradle.api.Named;
            import org.gradle.api.provider.Property;
            import javax.inject.Inject;

            public abstract class NewRepo implements Named {
                private final String name;

                @Inject
                public NewRepo(String name) {
                    this.name = name;
                    System.out.println("realized new " + name);
                }

                @Override
                public String getName() { return name; }

                public abstract Property<String> getUrl();
            }
        """
        javaFile "buildSrc/src/main/java/acme/PublicationSpec.java", """
            package acme;

            import org.gradle.api.NamedDomainObjectContainer;

            public abstract class PublicationSpec {
                public abstract NamedDomainObjectContainer<NewRepo> getRepositories();
            }
        """
        javaFile "buildSrc/src/main/java/acme/OldRepo.java", """
            package acme;

            import org.gradle.api.Named;
            import org.gradle.api.model.ReplacedByType;

            @Deprecated
            @ReplacedByType(value = NewRepo.class, removedIn = "3.0")
            public abstract class OldRepo implements Named {
                public abstract String getUrl();
                public abstract void setUrl(String url);
            }
        """
        javaFile "buildSrc/src/main/java/acme/PublishingExtension.java", """
            package acme;

            import org.gradle.api.Action;
            import org.gradle.api.NamedDomainObjectContainer;
            import org.gradle.api.model.ReplacedByType;

            @Deprecated
            @ReplacedByType(value = PublicationSpec.class, removedIn = "3.0")
            public abstract class PublishingExtension {
                public abstract NamedDomainObjectContainer<OldRepo> getRepositories();

                public void repositories(Action<? super NamedDomainObjectContainer<OldRepo>> action) {
                    action.execute(getRepositories());
                }
            }
        """
        javaFile "buildSrc/src/main/java/acme/PublishPlugin.java", """
            package acme;

            import org.gradle.api.Plugin;
            import org.gradle.api.Project;

            public class PublishPlugin implements Plugin<Project> {
                @Override
                public void apply(Project project) {
                    PublicationSpec spec = project.getExtensions().create("publication", PublicationSpec.class);
                    project.getExtensions().create("publishing", PublishingExtension.class, spec);
                }
            }
        """
        file("buildSrc/src/main/resources/META-INF/gradle-plugins/acme.publish.properties") << "implementation-class=acme.PublishPlugin\n"
    }

    def "does no work when only the new type is used"() {
        buildFile """
            plugins { id("acme.publish") }

            publication.repositories.register("a") { url = "http://a" }
            println("names: " + publication.repositories.names)
        """

        when:
        succeeds("help")

        then:
        outputContains("names: [a]")
        outputDoesNotContain("realized new")
    }

    def "items added with #method to the #side container appear in both"() {
        buildFile """
            plugins { id("acme.publish") }

            publication.repositories.register("before") { url = "http://before" }

            publishing.repositories.all { println("old callback: " + name) }
            publication.repositories.all { println("new callback: " + name) }

            ${side}.repositories.${method}("x") { url = "http://x" }

            println("old: " + publishing.repositories.collect { it.name + "=" + it.url })
            println("new: " + publication.repositories.collect { it.name + "=" + it.url.get() })
        """

        when:
        succeeds("help")

        then:
        outputContains("old: [before=http://before, x=http://x]")
        outputContains("new: [before=http://before, x=http://x]")
        ["before", "x"].each {
            assert output.count("realized new $it") == 1
            assert output.count("old callback: $it") == 1
            assert output.count("new callback: $it") == 1
        }

        where:
        [side, method] << [["publishing", "publication"], ["create", "register"]].combinations()
    }

    def "values are shared and old items keep their identity"() {
        buildFile """
            plugins { id("acme.publish") }

            def seen = []
            publishing.repositories.all { seen << it }
            def created = publishing.repositories.create("a")
            publication.repositories.create("b")

            created.url = "from old"
            println("new sees: " + publication.repositories.getByName("a").url.get())
            publication.repositories.getByName("a").url = providers.provider { "from new" }
            println("old sees: " + created.url)
            println("unset is null: " + (publishing.repositories.getByName("b").url == null))

            println("same a: " + (seen[0].is(created) && created.is(publishing.repositories.getByName("a"))))
            println("same b: " + seen[1].is(publishing.repositories.getByName("b")))
            println("count: " + seen.size())
        """

        when:
        succeeds("help")

        then:
        outputContains("new sees: from old")
        outputContains("old sees: from new")
        outputContains("unset is null: true")
        outputContains("same a: true")
        outputContains("same b: true")
        outputContains("count: 2")
    }

    def "removing items from the #side container with #removal removes them from both"() {
        buildFile """
            plugins { id("acme.publish") }

            publishing.repositories.create("a")
            publication.repositories.create("b")
            publishing.repositories.whenObjectRemoved { println("old removed: " + name) }
            publication.repositories.whenObjectRemoved { println("new removed: " + name) }

            def items = ${side}.repositories
            $removal
            println("old: " + publishing.repositories.names)
            println("new: " + publication.repositories.names)
        """

        when:
        succeeds("help")

        then:
        outputContains("old: $remaining")
        outputContains("new: $remaining")
        output.count("old removed: b") == 1
        output.count("new removed: b") == 1

        where:
        [side, removalAndRemaining] << [
            ["publishing", "publication"],
            [
                ['items.remove(items.getByName("b"))', ["a"]],
                ['items.removeIf { it.name == "b" }', ["a"]],
                ['items.clear()', []]
            ]
        ].combinations()
        removal = removalAndRemaining[0]
        remaining = removalAndRemaining[1]
    }

    /**
     * Documents existing behavior that is not caused by synchronization, but that synchronization exposes,
     * because it adds an eager callback to both containers: removing an item leaves its registration behind.
     */
    def "plain container with an eager callback has size #size after removing an item added with #method"() {
        buildFile """
            interface Thing extends Named { }

            def things = objects.domainObjectContainer(Thing)
            things.all { }
            things.${method}("b")
            things.remove(things.getByName("b"))

            println("size: " + things.size())
            println("names: " + things.names)
        """

        when:
        succeeds("help")

        then:
        outputContains("size: $size")
        outputContains("names: $names")

        where:
        method     | size | names
        "create"   | 0    | "[]"
        "register" | 1    | "[b]"
    }

    def "existing Groovy DSL keeps working"() {
        buildFile """
            plugins { id("acme.publish") }

            publishing {
                repositories {
                    internal { url = "http://internal" }
                    create("external") { url = "http://external" }
                }
            }
            publishing.repositories.internal.url += "/releases"

            println("new: " + publication.repositories.collect { it.name + "=" + it.url.get() })
        """

        when:
        succeeds("help")

        then:
        outputContains("new: [external=http://external, internal=http://internal/releases]")
    }

    def "existing Kotlin DSL keeps working"() {
        buildKotlinFile """
            plugins { id("acme.publish") }

            publishing {
                repositories {
                    create("internal") { url = "http://internal" }
                    register("external") { url = "http://external" }
                }
            }
            publishing.repositories.getByName("internal").url += "/releases"

            println("new: " + publication.repositories.map { it.name + "=" + it.url.get() })
        """

        when:
        succeeds("help")

        then:
        outputContains("new: [external=http://external, internal=http://internal/releases]")
    }
}
