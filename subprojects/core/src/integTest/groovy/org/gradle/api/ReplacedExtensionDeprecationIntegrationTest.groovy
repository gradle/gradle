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

import org.gradle.api.logging.configuration.WarningMode
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.executer.ExpectedDeprecationWarning
import org.gradle.util.internal.DefaultGradleVersion

/**
 * Verifies the warnings emitted when an extension with a replaced type is used.
 */
class ReplacedExtensionDeprecationIntegrationTest extends AbstractIntegrationSpec {
    private static final String REMOVAL = "The 'publishing' extension has been deprecated. This is scheduled to be removed in version 3.0 of plugin 'acme.publish'."
    private static final String WARNING = "$REMOVAL Use the 'publication' extension instead."
    private static final String PLUGIN_SUMMARY = "Deprecated plugin features were used in this build, making it incompatible with future versions of those plugins."
    private static final String GRADLE_SUMMARY = "Deprecated Gradle features were used in this build, making it incompatible with Gradle ${DefaultGradleVersion.current().nextMajorVersion.majorVersion}."

    def setup() {
        javaFile "buildSrc/src/main/java/acme/PublicationSpec.java", """
            package acme;
            import org.gradle.api.provider.Property;
            public interface PublicationSpec {
                Property<String> getChannel();
            }
        """
        javaFile "buildSrc/src/main/java/acme/PublishingExtension.java", """
            package acme;
            import org.gradle.api.model.ReplacedByType;
            // Not deprecated, to avoid compiler warnings in Kotlin scripts
            @ReplacedByType(value = PublicationSpec.class, removedIn = "3.0")
            public interface PublishingExtension {
                String getChannel();
                void setChannel(String value);
            }
        """
        pluginSource("PublishPlugin", "acme.publish", """
            PublicationSpec spec = project.getExtensions().create("publication", PublicationSpec.class);
            project.getExtensions().create("publishing", PublishingExtension.class, spec);
            // The plugin can use its own extension
            project.getExtensions().getByType(PublishingExtension.class).setChannel("default");
            project.afterEvaluate(p -> p.getExtensions().getByName("publishing"));
            project.getRootProject().getExtensions().getByName("publishing");
        """)
    }

    private void pluginSource(String className, String id, String body) {
        javaFile "buildSrc/src/main/java/acme/${className}.java", """
            package acme;
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            public class $className implements Plugin<Project> {
                public void apply(Project project) {
                    $body
                }
            }
        """
        file("buildSrc/src/main/resources/META-INF/gradle-plugins/${id}.properties") << "implementation-class=acme.$className\n"
    }

    def "warns when a Groovy script uses #usage"() {
        buildFile """plugins { id("acme.publish") }

$usage
"""
        executer.expectDeprecationWarning(ExpectedDeprecationWarning.withMessage(WARNING))

        when:
        succeeds("help")

        then:
        outputContains("Build file '$buildFile': line 3")
        output.count(WARNING) == 1

        where:
        usage << [
            'publishing.channel = "a"',
            'publishing { channel = "a" }',
            'project.publishing.channel',
            'extensions.publishing.channel',
            'extensions.getByName("publishing")',
            'extensions.findByName("publishing")',
            'extensions.getByType(acme.PublishingExtension)',
            'extensions.findByType(acme.PublishingExtension)',
            'extensions.configure("publishing") { it.channel = "a" }',
            'extensions.configure(acme.PublishingExtension) { it.channel = "a" }',
        ]
    }

    def "warns when a Kotlin script uses #usage"() {
        buildKotlinFile """plugins { id("acme.publish") }

$usage
"""
        executer.expectDeprecationWarning(ExpectedDeprecationWarning.withMessage(WARNING))

        when:
        succeeds("help")

        then:
        outputContains("(build.gradle.kts:$line)")
        output.count(WARNING) == 1

        where:
        usage                                                   | line
        'publishing.channel = "a"'                              | 3
        'publishing { channel = "a" }'                          | 3
        // The compiler gives code from inline functions line numbers after the end of the script
        'configure<acme.PublishingExtension> { channel = "a" }' | 4
        'the<acme.PublishingExtension>().channel = "a"'         | 4
    }

    def "does not warn when a #dsl script uses only the new extension"() {
        settingsFile "include('sub')"
        if (dsl == "Groovy") {
            buildFile script + "\nextensions.asMap.size()\nextensions.extensionsSchema.elements.size()\n"
            file("sub/build.gradle") << script
        } else {
            buildKotlinFile script
            file("sub/build.gradle.kts") << script
        }

        expect:
        succeeds("help")

        where:
        dsl << ["Groovy", "Kotlin"]
        script = """
            plugins { id("acme.publish") }
            publication { channel = "a" }
        """
    }

    def "names the plugin that uses the extension"() {
        pluginSource("CallerPlugin", "acme.caller", """
            project.getPluginManager().withPlugin("acme.publish", plugin ->
                project.getExtensions().getByType(PublishingExtension.class).setChannel("caller")
            );
        """)
        buildFile """
            plugins {
                id("acme.caller")
                id("acme.publish")
            }
        """
        executer.expectDeprecationWarning(ExpectedDeprecationWarning.withMessage(
            "$REMOVAL The extension was accessed by plugin 'acme.caller'. Use the 'publication' extension instead."
        ))

        expect:
        succeeds("help")
    }

    def "names the replacement type when there are several extensions of that type"() {
        buildFile """
            plugins { id("acme.publish") }
            extensions.create("other", acme.PublicationSpec)
            publishing.channel = "a"
        """
        executer.expectDeprecationWarning(ExpectedDeprecationWarning.withMessage(
            "$REMOVAL Use an extension of type 'acme.PublicationSpec' instead."
        ))

        expect:
        succeeds("help")
    }

    def "summary mentions plugins instead of Gradle"() {
        buildFile """
            plugins { id("acme.publish") }
            publishing.channel = "a"
            if (providers.gradleProperty("nag").present) {
                org.gradle.internal.deprecation.DeprecationLogger.deprecate("Something").willBeRemovedInGradle11().undocumented().nagUser()
            }
        """
        executer.beforeExecute { noDeprecationChecks().withWarningMode(WarningMode.Summary) }

        when:
        succeeds("help")

        then:
        output.contains("\n$PLUGIN_SUMMARY\n")
        !output.contains("Deprecated Gradle features")
        !output.contains(WARNING)

        when:
        succeeds("help", "-Pnag=true")

        then:
        output.contains("\n$GRADLE_SUMMARY $PLUGIN_SUMMARY\n")
    }

    def "build fails when warnings are failures"() {
        buildFile """
            plugins { id("acme.publish") }
            publishing.channel = "a"
        """
        executer.noDeprecationChecks().withWarningMode(WarningMode.Fail)

        when:
        fails("help")

        then:
        outputContains(WARNING)
        failure.assertHasDescription(PLUGIN_SUMMARY - ~/\.$/)
    }
}
