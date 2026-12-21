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

class ReplacedExtensionIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        // Warnings are verified in ReplacedExtensionDeprecationIntegrationTest
        executer.beforeExecute { noDeprecationChecks() }
    }

    private void newType(String root) {
        javaFile "$root/src/main/java/acme/PublicationSpec.java", """
            package acme;
            import org.gradle.api.provider.Property;
            public abstract class PublicationSpec {
                public abstract Property<String> getChannel();
                public abstract Property<Boolean> getSigned();
                public abstract Property<String> getRepositoryUrl();
            }
        """
    }

    private void replacedType(String root, String annotation = '@ReplacedByType(value = PublicationSpec.class, removedIn = "3.0")') {
        newType(root)
        javaFile "$root/src/main/java/acme/PublishingExtension.java", """
            package acme;
            import org.gradle.api.model.ReplacedByType;
            @Deprecated
            $annotation
            public abstract class PublishingExtension {
                public abstract String getChannel();
                public abstract void setChannel(String value);
                public abstract boolean isSigned();
                public abstract void setSigned(boolean value);
                protected abstract String getRepositoryUrl();
                protected abstract void setRepositoryUrl(String value);
                public String getUrl() { return getRepositoryUrl(); }
                public void setUrl(String value) { setRepositoryUrl(value); }
            }
        """
        javaFile "$root/src/main/java/acme/PublishPlugin.java", """
            package acme;
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            public class PublishPlugin implements Plugin<Project> {
                public void apply(Project project) {
                    PublicationSpec spec = project.getExtensions().create("publication", PublicationSpec.class);
                    spec.getChannel().convention("default");
                    project.getExtensions().create("publishing", PublishingExtension.class, spec);
                }
            }
        """
        file("$root/src/main/resources/META-INF/gradle-plugins/acme.publish.properties") << "implementation-class=acme.PublishPlugin\n"
    }

    def "Groovy DSL can use both types"() {
        replacedType("buildSrc")
        buildFile """
            plugins { id("acme.publish") }
            println("convention: " + publishing.channel)
            publishing {
                channel = "old"
                signed = true
                url = "http://old"
            }
            println("new: " + publication.channel.get() + " " + publication.signed.get() + " " + publication.repositoryUrl.get())
            publication.channel = providers.provider { "lazy" }
            println("old: " + publishing.channel.toUpperCase() + " " + publishing.signed + " " + publishing.url)
        """

        when:
        succeeds("help")

        then:
        outputContains("convention: default")
        outputContains("new: old true http://old")
        outputContains("old: LAZY true http://old")
    }

    def "Kotlin DSL can use both types"() {
        replacedType("buildSrc")
        buildKotlinFile """
            plugins { id("acme.publish") }
            publishing {
                channel = "old"
                isSigned = true
                url = "http://old"
            }
            println("new: " + publication.channel.get() + " " + publication.signed.get() + " " + publication.repositoryUrl.get())
            publication.channel = "new"
            println("old: " + publishing.channel.uppercase() + " " + publishing.isSigned + " " + publishing.url)
        """

        when:
        succeeds("help")

        then:
        outputContains("new: old true http://old")
        outputContains("old: NEW true http://old")
    }

    def "caller compiled against the concrete type works with the replaced type"() {
        javaFile "plugins/v1/src/main/java/acme/PublishingExtension.java", """
            package acme;
            public class PublishingExtension {
                private String channel;
                private boolean signed;
                private String url;
                public String getChannel() { return channel; }
                public void setChannel(String value) { channel = value; }
                public boolean isSigned() { return signed; }
                public void setSigned(boolean value) { signed = value; }
                public String getUrl() { return url; }
                public void setUrl(String value) { url = value; }
            }
        """
        replacedType("plugins/v2")
        javaFile "plugins/caller/src/main/java/acme/CallerPlugin.java", """
            package acme;
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            public class CallerPlugin implements Plugin<Project> {
                public void apply(Project project) {
                    PublishingExtension publishing = project.getExtensions().getByType(PublishingExtension.class);
                    publishing.setChannel("caller");
                    publishing.setSigned(true);
                    publishing.setUrl("http://caller");
                    System.out.println("caller: " + publishing.getChannel() + " " + publishing.isSigned() + " " + publishing.getUrl());
                }
            }
        """
        settingsFile "plugins/settings.gradle", "include('v1', 'v2', 'caller')"
        buildFile "plugins/build.gradle", """
            subprojects {
                apply plugin: 'java-library'
                dependencies { compileOnly(gradleApi()) }
            }
            project(':caller') {
                dependencies { compileOnly(project(':v1')) }
            }
        """
        executer.inDirectory(file("plugins"))
        succeeds(":v2:jar", ":caller:jar")

        buildFile """
            buildscript {
                dependencies { classpath(files("plugins/v2/build/libs/v2.jar", "plugins/caller/build/libs/caller.jar")) }
            }
            apply plugin: acme.PublishPlugin
            apply plugin: acme.CallerPlugin
            println("new: " + publication.channel.get() + " " + publication.signed.get() + " " + publication.repositoryUrl.get())
        """

        when:
        succeeds("help")

        then:
        outputContains("caller: caller true http://caller")
        outputContains("new: caller true http://caller")
    }

    def "creation fails instead of disconnecting the types when the annotation is not recognized"() {
        replacedType("buildSrc", "")
        buildFile """
            plugins { id("acme.publish") }
        """

        when:
        fails("help")

        then:
        failure.assertHasCause("Too many parameters provided for constructor for type PublishingExtension. Expected 0, received 1.")
    }

    private void concreteType(String root) {
        javaFile "$root/src/main/java/acme/PublishingExtension.java", """
            package acme;
            public class PublishingExtension {
                private String channel = "default";
                private boolean signed;
                private String url;
                public String getChannel() { return channel; }
                public void setChannel(String value) { channel = value; }
                public boolean isSigned() { return signed; }
                public void setSigned(boolean value) { signed = value; }
                public String getUrl() { return url; }
                public void setUrl(String value) { url = value; }
            }
        """
        javaFile "$root/src/main/java/acme/PublishPlugin.java", """
            package acme;
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            public class PublishPlugin implements Plugin<Project> {
                public void apply(Project project) {
                    project.getExtensions().create("publishing", PublishingExtension.class);
                }
            }
        """
        file("$root/src/main/resources/META-INF/gradle-plugins/acme.publish.properties") << "implementation-class=acme.PublishPlugin\n"
    }

    private void plugin(String version) {
        version == "concrete" ? concreteType("buildSrc") : replacedType("buildSrc")
    }

    private List<String> scriptOutput() {
        output.readLines().findAll { it.startsWith("> ") && it.contains(" => ") }
    }

    def "unchanged Groovy script behaves the same with the #version type"() {
        plugin(version)
        buildFile '''
            import acme.PublishingExtension

            plugins { id("acme.publish") }

            def show = { what, value -> println("> $what => $value") }

            show("default", publishing.channel)
            show("unset", publishing.url)
            show("unset boolean", publishing.signed)
            publishing {
                channel = "beta"
                signed = true
                url = "http://host"
            }
            show("block", "$publishing.channel $publishing.signed $publishing.url")
            publishing.channel += "-1"
            show("plus assign", publishing.channel)
            show("equals", publishing.channel == "beta-1")
            show("string method", publishing.channel.toUpperCase())
            show("truth", publishing.channel ? "yes" : "no")
            publishing { channel "space" }
            show("space assignment", publishing.channel)
            publishing.setChannel("setter")
            show("setter", publishing.getChannel())
            extensions.configure(PublishingExtension) { it.channel = "by type" }
            show("configure by type", extensions.getByType(PublishingExtension).channel)
            extensions.configure("publishing") { it.channel = "by name" }
            show("configure by name", extensions.getByName("publishing").channel)
            publishing.channel = null
            show("null", publishing.channel)
            publishing.channel = "${"g"}string"
            show("gstring", publishing.channel)
            project.publishing["channel"] = "subscript"
            show("subscript", project.publishing["channel"])
            show("has property", publishing.hasProperty("channel") != null)
            afterEvaluate { show("after evaluate", publishing.channel) }
            publishing.channel = "last"
        '''

        when:
        succeeds("help")

        then:
        scriptOutput() == [
            "> default => default",
            "> unset => null",
            "> unset boolean => false",
            "> block => beta true http://host",
            "> plus assign => beta-1",
            "> equals => true",
            "> string method => BETA-1",
            "> truth => yes",
            "> space assignment => space",
            "> setter => setter",
            "> configure by type => by type",
            "> configure by name => by name",
            "> null => null",
            "> gstring => gstring",
            "> subscript => subscript",
            "> has property => true",
            "> after evaluate => last",
        ]

        where:
        version << ["concrete", "replaced"]
    }

    def "unchanged Kotlin script behaves the same with the #version type"() {
        plugin(version)
        buildKotlinFile '''
            import acme.PublishingExtension

            plugins { id("acme.publish") }

            fun show(what: String, value: Any?) = println("> $what => $value")

            show("default", publishing.channel)
            show("unset", publishing.url)
            show("unset boolean", publishing.isSigned)
            publishing {
                channel = "beta"
                isSigned = true
                url = "http://host"
            }
            show("block", "${publishing.channel} ${publishing.isSigned} ${publishing.url}")
            publishing.channel += "-1"
            show("plus assign", publishing.channel)
            show("equals", publishing.channel == "beta-1")
            show("string method", publishing.channel.uppercase())
            configure<PublishingExtension> { channel = "by type" }
            show("configure by type", the<PublishingExtension>().channel)
            extensions.configure<PublishingExtension>("publishing") { channel = "by name" }
            show("configure by name", (extensions["publishing"] as PublishingExtension).channel)
            publishing.channel = null
            show("null", publishing.channel)
            val channel: String? = publishing.url
            show("typed", channel)
            afterEvaluate { show("after evaluate", publishing.channel) }
            publishing.channel = "last"
        '''
        // Compiler warnings are only reported when the script is compiled, so avoid reusing a compiled script from another test
        buildKotlinFile.append("\n// ${UUID.randomUUID()}\n")

        when:
        succeeds("help")

        then:
        scriptOutput() == [
            "> default => default",
            "> unset => null",
            "> unset boolean => false",
            "> block => beta true http://host",
            "> plus assign => beta-1",
            "> equals => true",
            "> string method => BETA-1",
            "> configure by type => by type",
            "> configure by name => by name",
            "> null => null",
            "> typed => http://host",
            "> after evaluate => last",
        ]
        (output + errorOutput).contains("is deprecated. Deprecated in Java") == deprecationWarning

        where:
        version    | deprecationWarning
        "concrete" | false
        "replaced" | true
    }

    def "unchanged script can use the #version type in a task action"() {
        plugin(version)
        buildFile """
            plugins { id("acme.publish") }

            publishing.channel = "beta"
            tasks.register("show") {
                def extension = publishing
                doLast { println("> action => " + extension.channel) }
            }
        """

        when:
        succeeds("show")

        then:
        scriptOutput() == ["> action => beta"]

        when:
        succeeds("show")

        then:
        scriptOutput() == ["> action => beta"]

        where:
        version << ["concrete", "replaced"]
    }

    def "Kotlin script with warnings as errors fails with the replaced type"() {
        plugin("replaced")
        file("gradle.properties") << "org.gradle.kotlin.dsl.allWarningsAsErrors=true"
        buildKotlinFile """
            plugins { id("acme.publish") }
            publishing { channel = "beta" }
        """

        when:
        fails("help")

        then:
        errorOutput.contains("'fun Project.publishing(configure: Action<PublishingExtension>): Unit' is deprecated")
    }
}
