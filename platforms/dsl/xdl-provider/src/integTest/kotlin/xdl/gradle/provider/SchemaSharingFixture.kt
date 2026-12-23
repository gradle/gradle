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

package xdl.gradle.provider

import java.io.File

/**
 * A settings plugin, [PLUGIN_ID], whose schemas use a trait of another jar, in one Maven repository. The jar
 * `shared-base` holds the schema of the trait `MyComponent`, whose property has a default, and its facade. The
 * plugin's jar, `shared-impl`, depends on `shared-base` through its POM, and holds:
 *
 * - two roots `with MyComponent`, in two other packages that import the trait's;
 * - their facades, which extend the trait's facade;
 * - a reaction to each root and one to the trait, which the plugin's class binds.
 *
 * This fixture writes the facades itself, in place of generated ones.
 */
object SchemaSharingFixture {

    const val PLUGIN_ID = "com.example.sharedroots"

    private const val GROUP = "com.example"
    private const val BASE_ARTIFACT = "shared-base"
    private const val IMPL_ARTIFACT = "shared-impl"

    private val BASE_SCHEMA = """
        package my.base.dsl

        trait MyComponent {
          description: String = "My component."
        }
    """.trimIndent()

    private val APP_SCHEMA = """
        package my.app.dsl

        import my.base.dsl

        root MyApplication with MyComponent {
          application {}
        }
    """.trimIndent()

    private val LIB_SCHEMA = """
        package my.lib.dsl

        import my.base.dsl

        root MyLibrary with MyComponent {
          library {}
        }
    """.trimIndent()

    private val BASE_SOURCES: Map<String, String> = mapOf(
        "my/base/dsl/MyComponent.java" to """
            package my.base.dsl;

            public interface MyComponent extends org.gradle.api.xdl.Facade {
                org.gradle.api.provider.Provider<String> description();
            }
        """.trimIndent(),
    )

    private val IMPL_SOURCES: Map<String, String> = mapOf(
        "my/app/dsl/MyApplication.java" to rootFacade("my.app.dsl", "MyApplication"),
        "my/lib/dsl/MyLibrary.java" to rootFacade("my.lib.dsl", "MyLibrary"),
        "com/example/shared/ComponentReaction.java" to """
            package com.example.shared;

            public class ComponentReaction implements
                    org.gradle.api.xdl.Reaction<my.base.dsl.MyComponent, org.gradle.api.Project> {
                @Override
                public void on(my.base.dsl.MyComponent data,
                               org.gradle.api.Project context,
                               org.gradle.api.xdl.ReactionScope scope) {
                    System.out.println("xdl-component='" + data.description().get() + "' in " + context.getName());
                }
            }
        """.trimIndent(),
        "com/example/shared/ApplicationReaction.java" to rootReaction("ApplicationReaction", "my.app.dsl.MyApplication", "xdl-application"),
        "com/example/shared/LibraryReaction.java" to rootReaction("LibraryReaction", "my.lib.dsl.MyLibrary", "xdl-library"),
        "com/example/shared/SharedRootsPlugin.java" to """
            package com.example.shared;

            import org.gradle.api.Plugin;
            import org.gradle.api.initialization.Settings;

            @org.gradle.api.xdl.BindReaction(ComponentReaction.class)
            @org.gradle.api.xdl.BindReaction(ApplicationReaction.class)
            @org.gradle.api.xdl.BindReaction(LibraryReaction.class)
            public class SharedRootsPlugin implements Plugin<Settings> {
                @Override
                public void apply(Settings settings) {
                }
            }
        """.trimIndent(),
    )

    private fun rootFacade(pkg: String, name: String): String = """
        package $pkg;

        public interface $name extends org.gradle.api.xdl.RootFacade, my.base.dsl.MyComponent {
            static $name from(org.gradle.api.xdl.ConfigurationNode node,
                              org.gradle.api.provider.ProviderFactory providers) {
                return new Impl(node, providers);
            }

            final class Impl implements $name {
                private final org.gradle.api.provider.Provider<String> description;

                private Impl(org.gradle.api.xdl.ConfigurationNode node,
                             org.gradle.api.provider.ProviderFactory providers) {
                    String value = node.field("description").asString();
                    this.description = providers.provider(() -> value);
                }

                @Override
                public org.gradle.api.provider.Provider<String> description() {
                    return description;
                }
            }
        }
    """.trimIndent()

    private fun rootReaction(name: String, facadeFqn: String, marker: String): String = """
        package com.example.shared;

        public class $name implements
                org.gradle.api.xdl.Reaction<$facadeFqn, org.gradle.api.Project> {
            @Override
            public void on($facadeFqn data,
                           org.gradle.api.Project context,
                           org.gradle.api.xdl.ReactionScope scope) {
                System.out.println("$marker: " + context.getName());
            }
        }
    """.trimIndent()

    /** The URI of a Maven repository under [workDir] that holds the two jars and the plugin marker of [PLUGIN_ID]. */
    fun installRepo(workDir: File): String {
        val baseClasses = FixtureRepo.compile(
            File(workDir, "shared-base-src"), File(workDir, "shared-base-classes"), BASE_SOURCES
        )
        val implClasses = FixtureRepo.compile(
            File(workDir, "shared-impl-src"), File(workDir, "shared-impl-classes"), IMPL_SOURCES,
            extraClasspath = listOf(baseClasses),
        )

        val repo = File(workDir, "shared-repo")

        FixtureRepo.writeJar(
            FixtureRepo.artifactFile(repo, GROUP, BASE_ARTIFACT, "jar"), baseClasses,
            schemas = mapOf("base.xdls" to BASE_SCHEMA),
        )
        FixtureRepo.artifactFile(repo, GROUP, BASE_ARTIFACT, "pom").writeText(
            FixtureRepo.pom(GROUP, BASE_ARTIFACT, "jar", dependency = null)
        )

        FixtureRepo.writeJar(
            FixtureRepo.artifactFile(repo, GROUP, IMPL_ARTIFACT, "jar"), implClasses,
            schemas = mapOf("app.xdls" to APP_SCHEMA, "lib.xdls" to LIB_SCHEMA),
            gradlePluginDescriptor = PLUGIN_ID to "com.example.shared.SharedRootsPlugin",
        )
        FixtureRepo.artifactFile(repo, GROUP, IMPL_ARTIFACT, "pom").writeText(
            FixtureRepo.pom(GROUP, IMPL_ARTIFACT, "jar", dependency = GROUP to BASE_ARTIFACT)
        )

        FixtureRepo.installPluginMarker(repo, PLUGIN_ID, GROUP, IMPL_ARTIFACT)

        return repo.toURI().toString()
    }
}
