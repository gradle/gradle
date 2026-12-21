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

package org.gradle.plugin.devel.tasks

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

class ValidatePluginsReplacedTypeIntegrationTest extends AbstractIntegrationSpec implements ValidatePluginsTrait {

    def "accepts valid replaced types"() {
        oldCredentials("String getUser(); void setUser(String value);")
        oldRepo()
        publishingExtension """
            public abstract String getChannel();
            public abstract void setChannel(String value);
            public abstract boolean isSigned();
            public abstract void setSigned(boolean value);
            public abstract OldCredentials getCredentials();
            public abstract NamedDomainObjectContainer<OldRepo> getRepos();

            public void credentials(Action<? super OldCredentials> action) {
                action.execute(getCredentials());
            }
        """

        expect:
        assertValidationSucceeds()
    }

    def "reports all problems of a replaced type"() {
        publishingExtension """
            private String state;

            public abstract int getChannel();
            public abstract String getOther();
            public abstract void credentials(Action<? super Credentials> action);
        """

        when:
        assertValidationFailsWith(4)

        then:
        verifyAll(receivedProblem(0)) {
            fqid == "Gradle:Plugin Validation:Invalid replaced type"
            contextualLabel == "Type 'acme.PublishingExtension' must not have abstract method 'credentials', which is not a getter or setter"
            details == "Gradle implements types annotated with @ReplacedByType by delegating to the type that replaces them"
            solutions == ["Implement method 'credentials'"]
            additionalData.asMap == [typeName: "acme.PublishingExtension"]
        }
        verifyAll(receivedProblem(1)) {
            fqid == "Gradle:Plugin Validation:Invalid replaced type"
            contextualLabel == "Type 'acme.PublishingExtension' must not have instance fields"
            solutions == ["Move the state to the type that replaces it"]
        }
        verifyAll(receivedProblem(2)) {
            fqid == "Gradle:Plugin Validation:Invalid replaced type"
            contextualLabel == "Type 'acme.PublishingExtension' property 'channel' of type int cannot be mapped to a property of type org.gradle.api.provider.Property<java.lang.String>"
            solutions == ["Change the type of the property in 'acme.PublicationSpec'", "Implement the getter and setter"]
            additionalData.asMap == [typeName: "acme.PublishingExtension", propertyName: "channel"]
        }
        verifyAll(receivedProblem(3)) {
            fqid == "Gradle:Plugin Validation:Invalid replaced type"
            contextualLabel == "Type 'acme.PublishingExtension' property 'other' has no property with the same name in the type that replaces it"
            solutions == ["Add the property to 'acme.PublicationSpec'", "Implement the getter and setter"]
        }
    }

    def "reports problems of nested replaced types"() {
        oldCredentials("String getName();")
        publishingExtension "public abstract OldCredentials getCredentials();"

        when:
        assertValidationFailsWith(1)

        then:
        verifyAll(receivedProblem) {
            fqid == "Gradle:Plugin Validation:Invalid replaced type"
            contextualLabel == "Type 'acme.OldCredentials' property 'name' has no property with the same name in the type that replaces it"
        }
    }

    private void replacementTypes() {
        javaFile "src/main/java/acme/PublicationSpec.java", """
            package acme;
            import org.gradle.api.NamedDomainObjectContainer;
            import org.gradle.api.provider.Property;
            import org.gradle.api.tasks.Nested;

            public interface PublicationSpec {
                Property<String> getChannel();
                Property<Boolean> getSigned();
                @Nested
                Credentials getCredentials();
                NamedDomainObjectContainer<Repo> getRepos();
            }
        """
        javaFile "src/main/java/acme/Credentials.java", """
            package acme;
            import org.gradle.api.provider.Property;

            public interface Credentials {
                Property<String> getUser();
            }
        """
        javaFile "src/main/java/acme/Repo.java", """
            package acme;
            import org.gradle.api.Named;
            import org.gradle.api.provider.Property;

            public interface Repo extends Named {
                Property<String> getUrl();
            }
        """
    }

    private void oldCredentials(String body) {
        javaFile "src/main/java/acme/OldCredentials.java", """
            package acme;
            import org.gradle.api.model.ReplacedByType;

            @ReplacedByType(value = Credentials.class, removedIn = "3.0")
            public interface OldCredentials {
                $body
            }
        """
    }

    private void oldRepo() {
        javaFile "src/main/java/acme/OldRepo.java", """
            package acme;
            import org.gradle.api.Named;
            import org.gradle.api.model.ReplacedByType;

            @ReplacedByType(value = Repo.class, removedIn = "3.0")
            public interface OldRepo extends Named {
                String getUrl();
                void setUrl(String value);
            }
        """
    }

    private void publishingExtension(String body) {
        replacementTypes()
        javaFile "src/main/java/acme/PublishingExtension.java", """
            package acme;
            import org.gradle.api.Action;
            import org.gradle.api.NamedDomainObjectContainer;
            import org.gradle.api.model.ReplacedByType;

            @ReplacedByType(value = PublicationSpec.class, removedIn = "3.0")
            public abstract class PublishingExtension {
                $body
            }
        """
    }
}
