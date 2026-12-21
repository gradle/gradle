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
 * Runs the same scripts against an extension type with nested types and containers, and its replaced equivalent.
 */
class ReplacedExtensionNestedIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        // Warnings are verified in ReplacedExtensionDeprecationIntegrationTest
        executer.beforeExecute { noDeprecationChecks() }
    }

    private void plugin(String version) {
        version == "concrete" ? concreteTypes() : replacedTypes()
        file("buildSrc/src/main/resources/META-INF/gradle-plugins/acme.publish.properties") << "implementation-class=acme.PublishPlugin\n"
    }

    private void concreteTypes() {
        javaFile "buildSrc/src/main/java/acme/Credentials.java", """
            package acme;
            public class Credentials {
                private String user;
                public String getUser() { return user; }
                public void setUser(String value) { user = value; }
            }
        """
        javaFile "buildSrc/src/main/java/acme/Repo.java", """
            package acme;
            import javax.inject.Inject;
            import org.gradle.api.Action;
            import org.gradle.api.Named;
            public class Repo implements Named {
                private final String name;
                private String url;
                private final Credentials credentials = new Credentials();
                @Inject
                public Repo(String name) { this.name = name; }
                public String getName() { return name; }
                public String getUrl() { return url; }
                public void setUrl(String value) { url = value; }
                public Credentials getCredentials() { return credentials; }
                public void credentials(Action<? super Credentials> action) { action.execute(credentials); }
            }
        """
        javaFile "buildSrc/src/main/java/acme/PublishingExtension.java", """
            package acme;
            import javax.inject.Inject;
            import org.gradle.api.Action;
            import org.gradle.api.NamedDomainObjectContainer;
            import org.gradle.api.model.ObjectFactory;
            public class PublishingExtension {
                private final Credentials credentials = new Credentials();
                private final NamedDomainObjectContainer<Repo> repositories;
                @Inject
                public PublishingExtension(ObjectFactory objects) { repositories = objects.domainObjectContainer(Repo.class); }
                public Credentials getCredentials() { return credentials; }
                public void credentials(Action<? super Credentials> action) { action.execute(credentials); }
                public NamedDomainObjectContainer<Repo> getRepositories() { return repositories; }
                public void repositories(Action<? super NamedDomainObjectContainer<Repo>> action) { action.execute(repositories); }
            }
        """
        javaFile "buildSrc/src/main/java/acme/PublishPlugin.java", """
            package acme;
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            public class PublishPlugin implements Plugin<Project> {
                public void apply(Project project) {
                    PublishingExtension publishing = project.getExtensions().create("publishing", PublishingExtension.class);
                    publishing.getCredentials().setUser("default");
                    publishing.getRepositories().create("central").setUrl("http://central");
                }
            }
        """
    }

    private void replacedTypes() {
        javaFile "buildSrc/src/main/java/acme/CredentialsSpec.java", """
            package acme;
            import org.gradle.api.provider.Property;
            public interface CredentialsSpec {
                Property<String> getUser();
            }
        """
        javaFile "buildSrc/src/main/java/acme/RepoSpec.java", """
            package acme;
            import org.gradle.api.Named;
            import org.gradle.api.provider.Property;
            import org.gradle.api.tasks.Nested;
            public interface RepoSpec extends Named {
                Property<String> getUrl();
                @Nested CredentialsSpec getCredentials();
            }
        """
        javaFile "buildSrc/src/main/java/acme/PublicationSpec.java", """
            package acme;
            import org.gradle.api.NamedDomainObjectContainer;
            import org.gradle.api.tasks.Nested;
            public interface PublicationSpec {
                @Nested CredentialsSpec getCredentials();
                NamedDomainObjectContainer<RepoSpec> getRepositories();
            }
        """
        javaFile "buildSrc/src/main/java/acme/Credentials.java", """
            package acme;
            import org.gradle.api.model.ReplacedByType;
            @Deprecated
            @ReplacedByType(value = CredentialsSpec.class, removedIn = "3.0")
            public abstract class Credentials {
                public abstract String getUser();
                public abstract void setUser(String value);
            }
        """
        javaFile "buildSrc/src/main/java/acme/Repo.java", """
            package acme;
            import org.gradle.api.Action;
            import org.gradle.api.Named;
            import org.gradle.api.model.ReplacedByType;
            @Deprecated
            @ReplacedByType(value = RepoSpec.class, removedIn = "3.0")
            public abstract class Repo implements Named {
                public abstract String getUrl();
                public abstract void setUrl(String value);
                public abstract Credentials getCredentials();
                public void credentials(Action<? super Credentials> action) { action.execute(getCredentials()); }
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
                public abstract Credentials getCredentials();
                public void credentials(Action<? super Credentials> action) { action.execute(getCredentials()); }
                public abstract NamedDomainObjectContainer<Repo> getRepositories();
                public void repositories(Action<? super NamedDomainObjectContainer<Repo>> action) { action.execute(getRepositories()); }
            }
        """
        javaFile "buildSrc/src/main/java/acme/PublishPlugin.java", """
            package acme;
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            public class PublishPlugin implements Plugin<Project> {
                public void apply(Project project) {
                    PublicationSpec spec = project.getExtensions().create("publication", PublicationSpec.class);
                    spec.getCredentials().getUser().convention("default");
                    spec.getRepositories().register("central", repo -> repo.getUrl().set("http://central"));
                    project.getExtensions().create("publishing", PublishingExtension.class, spec);
                }
            }
        """
    }

    private List<String> scriptOutput() {
        output.readLines().findAll { it.startsWith("> ") && it.contains(" => ") }
    }

    def "unchanged Groovy script behaves the same with the #version types"() {
        plugin(version)
        buildFile '''
            plugins { id("acme.publish") }

            def show = { what, value -> println("> $what => $value") }
            def repos = { publishing.repositories.collect { "${it.name}=${it.url}:${it.credentials.user}" } }

            show("default user", publishing.credentials.user)
            publishing {
                credentials { user = "block" }
                repositories {
                    internal {
                        url = "http://internal"
                        credentials { user = "nested" }
                    }
                    create("created") { url = "http://created" }
                    register("registered") { url = "http://registered" }
                    central { url += "/v2" }
                }
            }
            show("user", publishing.credentials.user)
            publishing.credentials.user = null
            show("null user", publishing.credentials.user)
            show("repositories", repos())

            publishing.repositories.all { show("all", name) }
            publishing.repositories.configureEach { credentials.user = credentials.user ?: "each" }
            publishing.repositories.matching { it.name.startsWith("c") }.all { url += "/c" }
            publishing.repositories.named("registered") { url = "http://named" }
            publishing.repositories { late { url = "http://late" } }
            publishing.repositories.remove(publishing.repositories.created)
            show("removed", repos())
            show("query", "${publishing.repositories.size()} ${publishing.repositories.names} ${publishing.repositories.findByName("missing")} ${publishing.repositories.internal.url}")
            show("identity", publishing.repositories.late.is(publishing.repositories.getByName("late")) && publishing.credentials.is(publishing.credentials))
        '''

        when:
        succeeds("help")

        then:
        scriptOutput() == [
            "> default user => default",
            "> user => block",
            "> null user => null",
            "> repositories => [central=http://central/v2:null, created=http://created:null, internal=http://internal:nested, registered=http://registered:null]",
            "> all => central",
            "> all => created",
            "> all => internal",
            "> all => registered",
            "> all => late",
            "> removed => [central=http://central/v2/c:each, internal=http://internal:nested, late=http://late:each, registered=http://named:each]",
            "> query => 4 [central, internal, late, registered] null http://internal",
            "> identity => true",
        ]

        where:
        version << ["concrete", "replaced"]
    }

    def "unchanged Kotlin script behaves the same with the #version types"() {
        plugin(version)
        buildKotlinFile '''
            plugins { id("acme.publish") }

            fun show(what: String, value: Any?) = println("> $what => $value")

            publishing {
                credentials { user = "block" }
                repositories {
                    create("internal") {
                        url = "http://internal"
                        credentials { user = "nested" }
                    }
                    register("registered") { url = "http://registered" }
                    named("central") { url += "/v2" }
                    val delegated by creating { url = "http://delegated" }
                    show("delegated", delegated.url)
                }
            }
            show("user", publishing.credentials.user)
            publishing.repositories.configureEach { if (name == "registered") credentials.user = "each" }
            show("repositories", publishing.repositories.map { "${it.name}=${it.url}:${it.credentials.user}" })
            show("element", publishing.repositories["internal"].url)
        '''

        when:
        succeeds("help")

        then:
        scriptOutput() == [
            "> delegated => http://delegated",
            "> user => block",
            "> repositories => [central=http://central/v2:null, delegated=http://delegated:null, internal=http://internal:nested, registered=http://registered:each]",
            "> element => http://internal",
        ]

        where:
        version << ["concrete", "replaced"]
    }

    def "unchanged script can use nested objects of the #version types in task actions"() {
        plugin(version)
        buildFile """
            plugins { id("acme.publish") }

            publishing.credentials.user = "me"
            publishing.repositories.create("a") { url = "http://a"; credentials.user = "you" }

            def credentials = publishing.credentials
            def repo = publishing.repositories.getByName("a")
            tasks.register("show") {
                doLast {
                    println("user: " + credentials.user)
                    println("repo: " + repo.name + " " + repo.url + " " + repo.credentials.user)
                }
            }
        """

        when:
        2.times { succeeds("show") }

        then:
        outputContains("user: me")
        outputContains("repo: a http://a you")

        where:
        version << ["concrete", "replaced"]
    }

    def "unchanged script can use the #captured of the #version types in task actions"() {
        plugin(version)
        buildFile """
            plugins { id("acme.publish") }

            publishing.repositories.create("a") { url = "http://a"; credentials.user = "you" }

            def captured = $expression
            tasks.register("show") {
                doLast {
                    println("repos: " + captured${path}.collect { it.name + "=" + it.url + ":" + it.credentials.user })
                }
            }
        """

        when:
        2.times { succeeds("show") }

        then:
        outputContains("repos: [a=http://a:you, central=http://central:null]")

        where:
        [version, capture] << [
            ["concrete", "replaced"],
            [["extension", "publishing", ".repositories"], ["container", "publishing.repositories", ""]]
        ].combinations()
        captured = capture[0]
        expression = capture[1]
        path = capture[2]
    }
}
