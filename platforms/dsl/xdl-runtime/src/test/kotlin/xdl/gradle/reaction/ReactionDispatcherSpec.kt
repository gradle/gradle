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

package xdl.gradle.reaction

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.gradle.api.xdl.BindReaction
import org.gradle.api.xdl.ConfigurationNode
import org.gradle.api.xdl.ExtensionFacade
import org.gradle.api.xdl.PluginDefaults
import org.gradle.api.xdl.Reaction
import org.gradle.api.xdl.ReactionScope
import org.gradle.api.xdl.RootFacade
import xdl.data.ParseResult as DataParseResult
import xdl.data.Parser as DataParser
import xdl.eval.EffectiveDefinition
import xdl.eval.Evaluator
import xdl.eval.NamedSchema
import xdl.eval.QName
import xdl.eval.RegistryBuildResult
import xdl.eval.SchemaRegistry

/**
 * The dispatch of [ReactionDispatcher]: the reactions at each dispatch point, their order, the ancestors of a
 * [ReactionScope], and the unhandled activations (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.5). It
 * runs with stub contexts, a [StubBinder] and facades written by hand.
 */
class ReactionDispatcherSpec : FunSpec({

    beforeTest { ReactionLog.reset() }

    val schema = """
        trait HasChecks

        trait HasReports

        trait Tagged

        root JavaLibrary with HasChecks & HasReports {
          javaLib {
            javaVersion: Int
            endpoint: Endpoint
          }
        }

        record Endpoint with Tagged {
          host: String
        }

        extension Checkstyle with HasReports for HasChecks {
          checkstyle {
            configFile: String
          }
        }
    """.trimIndent()

    val config = """
        javaLib {
          javaVersion 17
          endpoint {
            host "localhost"
          }
          checkstyle {
            configFile "cs.xml"
          }
        }
    """.trimIndent()

    fun definition(): EffectiveDefinition =
        evaluateDefinition("s.xdls", schema, "c.xdl", config)

    val binder = StubBinder(
        mapOf(
            "JavaLibrary" to facade(::JavaLibraryFacade),
            "Checkstyle" to facade(::CheckstyleFacade),
            "Endpoint" to facade(::EndpointFacade),
        )
    )

    fun unhandledCollector(): Pair<MutableList<String>, (QName, Any) -> Unit> {
        val seen = mutableListOf<String>()
        return seen to { qname: QName, _: Any -> seen += qname.last }
    }

    test("dispatches root and extension activations to their reactions with typed facades") {
        val registry = ReactionRegistry.scan(ProjectReactions::class.java)
        val (unhandled, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        ReactionLog.invocations shouldContainExactlyInAnyOrder listOf("JavaLibrary:17", "Checkstyle:cs.xml")
        unhandled shouldBe emptyList()
    }

    test("a reaction class bound by two carriers fires once, not once per carrier (idempotent registration)") {
        val registry = ReactionRegistry.scan(RootOnlyReactions::class.java, RootOnlyReactionsToo::class.java)
        val (_, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        ReactionLog.invocations shouldBe listOf("JavaLibrary:17")
    }

    test("a reaction navigates to an ancestor facade via the scope (#5)") {
        val registry = ReactionRegistry.scan(ProjectReactions::class.java)
        val (_, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        // `CheckstyleReaction` records the `javaVersion` of the enclosing root.
        ReactionLog.ancestorJavaVersion shouldBe 17
    }

    test("an activated node with no registered reaction warns (#6)") {
        val registry = ReactionRegistry.scan(RootOnlyReactions::class.java)
        val (unhandled, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        ReactionLog.invocations shouldContainExactlyInAnyOrder listOf("JavaLibrary:17")
        unhandled shouldContainExactlyInAnyOrder listOf("Checkstyle")
    }

    test("reactions are scoped by context") {
        // `SettingsReactions` binds its reaction under `StubSettings`, and the dispatch is for a `StubProject`.
        val registry = ReactionRegistry.scan(SettingsReactions::class.java)
        val (unhandled, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        ReactionLog.invocations shouldBe emptyList()
        unhandled shouldContainExactlyInAnyOrder listOf("JavaLibrary", "Checkstyle")
    }

    test("a reaction bound to a trait facade fires for every dispatch point with that trait") {
        // `ChecksReaction` is bound to `HasChecksFacade`, which `JavaLibraryFacade` implements and `CheckstyleFacade`
        // does not.
        val registry = ReactionRegistry.scan(TraitReactions::class.java)
        val (unhandled, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        ReactionLog.invocations shouldContainExactlyInAnyOrder listOf("HasChecks:17")
        unhandled shouldContainExactlyInAnyOrder listOf("Checkstyle")
    }

    test("trait-bound and directly-bound reactions both fire for the same dispatch point") {
        val registry = ReactionRegistry.scan(ProjectReactions::class.java, TraitReactions::class.java)
        val (unhandled, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        ReactionLog.invocations shouldContainExactlyInAnyOrder
            listOf("JavaLibrary:17", "Checkstyle:cs.xml", "HasChecks:17")
        unhandled shouldBe emptyList()
    }

    test("an extension `with` a trait dispatches trait-bound reactions too") {
        // The root and the extension both carry `HasReports`.
        val registry = ReactionRegistry.scan(ReportTraitReactions::class.java)
        val (unhandled, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        ReactionLog.invocations shouldContainExactlyInAnyOrder
            listOf("HasReports@JavaLibraryFacade", "HasReports@CheckstyleFacade")
        unhandled shouldBe emptyList()
    }

    test("a reaction bound to the Facade base fires exactly once per dispatch point (diamond dedup)") {
        // `Facade` is a supertype of `JavaLibraryFacade` at a depth of 2, through three paths: `RootFacade` and the two
        // trait facades.
        val registry = ReactionRegistry.scan(BaseReactions::class.java)
        val (unhandled, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        ReactionLog.invocations shouldBe
            listOf("Facade@JavaLibraryFacade", "Facade@CheckstyleFacade", "Facade@EndpointFacade")
        unhandled shouldBe emptyList()
    }

    test("within one plugin at one point, trait reactions fire before the concrete-type reaction") {
        // The test asserts an order of the two traits, which the dispatch keeps but does not promise
        // (`docs/specs/reaction-dispatch-order.md` §5).
        val registry = ReactionRegistry.scan(JavaLibAllReactions::class.java)
        val (unhandled, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        ReactionLog.invocations shouldBe listOf(
            "HasReports@JavaLibraryFacade", "HasChecks:17", "JavaLibrary:17",
            "HasReports@CheckstyleFacade",
        )
        unhandled shouldBe emptyList()
    }

    test("a reaction bound to a record type fires for a nested record value") {
        val registry = ReactionRegistry.scan(RecordReactions::class.java)
        val (unhandled, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        ReactionLog.invocations shouldContainExactlyInAnyOrder listOf("Endpoint:localhost")
        unhandled shouldContainExactlyInAnyOrder listOf("JavaLibrary", "Checkstyle")
    }

    test("a reaction bound to a trait fires for a record value carrying that trait") {
        // `EndpointFacade` implements `TaggedFacade`, since the record carries `Tagged`.
        val registry = ReactionRegistry.scan(RecordTraitReactions::class.java)
        val (unhandled, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        ReactionLog.invocations shouldContainExactlyInAnyOrder listOf("Tagged@EndpointFacade")
        unhandled shouldContainExactlyInAnyOrder listOf("JavaLibrary", "Checkstyle")
    }

    test("a nested record with no matching reaction is silent (records are not activations, #6)") {
        // The reactions are those of the root and of the extension, and none matches `Endpoint` or `Tagged`.
        val registry = ReactionRegistry.scan(ProjectReactions::class.java)
        val (unhandled, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        ReactionLog.invocations shouldContainExactlyInAnyOrder listOf("JavaLibrary:17", "Checkstyle:cs.xml")
        unhandled shouldBe emptyList()
    }

    test("record, root, and extension dispatch points fire across their plugins' passes") {
        val registry = ReactionRegistry.scan(
            ProjectReactions::class.java, RecordReactions::class.java
        )
        val (unhandled, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        // Two carriers with no `@PluginDefaults`, two plugins with no dependency (see `ReactionRegistry.pluginOf`).
        ReactionLog.invocations shouldBe listOf("JavaLibrary:17", "Checkstyle:cs.xml", "Endpoint:localhost")
        unhandled shouldBe emptyList()
    }

    test("a record reaction navigates to its enclosing root via the scope (#5)") {
        val registry = ReactionRegistry.scan(RecordScopeReactions::class.java)
        val (_, onUnhandled) = unhandledCollector()

        ReactionDispatcher(registry, binder, onUnhandled).dispatch(StubProject(), definition())

        ReactionLog.invocations shouldContainExactlyInAnyOrder
            listOf("EndpointScope:host=localhost,jv=17,self=false")
    }

    context("nested shapes") {
        // Records in a list, in a map value, in a record, and in the body of an activated extension. The fixture is
        // separate, so that the exact orders of the tests above stay as they are.
        val nestedSchema = """
            trait Tagged
            trait Featured

            root Server with Featured {
              server {
                pool: [Endpoint]
                byName: [String: Endpoint]
                outer: Outer
              }
            }

            record Endpoint with Tagged {
              host: String
            }

            record Outer {
              inner: Endpoint
            }

            extension Feature for Featured {
              feature {
                probe: Endpoint
              }
            }
        """.trimIndent()

        val nestedConfig = """
            server {
              pool [
                { host "a" },
                { host "b" },
              ]
              byName [
                "x": { host "c" },
              ]
              outer { inner { host "deep" } }
              feature { probe { host "ext" } }
            }
        """.trimIndent()

        fun nestedDefinition(): EffectiveDefinition =
            evaluateDefinition("nested.xdls", nestedSchema, "nested.xdl", nestedConfig)

        val nestedBinder = StubBinder(
            mapOf(
                "Server" to facade(::ServerFacade),
                "Outer" to facade(::OuterFacade),
                "Feature" to facade(::FeatureFacade),
                "Endpoint" to facade(::EndpointFacade),
            )
        )

        test("a record reaction fires for records nested in lists, maps, deep records, and extension bodies") {
            val registry = ReactionRegistry.scan(RecordReactions::class.java)
            val (unhandled, onUnhandled) = unhandledCollector()

            ReactionDispatcher(registry, nestedBinder, onUnhandled).dispatch(StubProject(), nestedDefinition())

            ReactionLog.invocations shouldContainExactlyInAnyOrder
                listOf("Endpoint:a", "Endpoint:b", "Endpoint:c", "Endpoint:deep", "Endpoint:ext")
            unhandled shouldContainExactlyInAnyOrder listOf("Server", "Feature")
        }

        test("scope.ancestors() from a nested record returns enclosing records nearest-first, excluding self") {
            val registry = ReactionRegistry.scan(RecordAncestryReactions::class.java)
            val (_, onUnhandled) = unhandledCollector()

            ReactionDispatcher(registry, nestedBinder, onUnhandled).dispatch(StubProject(), nestedDefinition())

            ReactionLog.invocations shouldContainExactlyInAnyOrder listOf(
                "a<-[ServerFacade]",
                "b<-[ServerFacade]",
                "c<-[ServerFacade]",
                "deep<-[OuterFacade,ServerFacade]",
                "ext<-[FeatureFacade,ServerFacade]",
            )
        }
    }

    context("composed containers") {
        // Records in a composed list and a composed map, which op records of the configuration produce with no
        // defaults.
        val composedSchema = """
            root Cluster {
              cluster {
                pool: [Endpoint]
                byName: [String: Endpoint]
              }
            }

            record Endpoint {
              host: String
            }
        """.trimIndent()

        val composedConfig = """
            cluster {
              pool { prepend [{ host "p" }] append [{ host "q" }] }
              byName { put ["k": { host "m" }] }
            }
        """.trimIndent()

        fun composedDefinition(): EffectiveDefinition =
            evaluateDefinition("composed.xdls", composedSchema, "composed.xdl", composedConfig)

        val composedBinder = StubBinder(
            mapOf(
                "Cluster" to facade(::ClusterFacade),
                "Endpoint" to facade(::EndpointFacade),
            )
        )

        test("a record reaction fires for records inside a COMPOSED list and a COMPOSED map") {
            val registry = ReactionRegistry.scan(RecordReactions::class.java)
            val (unhandled, onUnhandled) = unhandledCollector()

            ReactionDispatcher(registry, composedBinder, onUnhandled).dispatch(StubProject(), composedDefinition())

            // The elements of the composed list, from `prepend` and `append`, and the value of the composed map.
            ReactionLog.invocations shouldContainExactlyInAnyOrder
                listOf("Endpoint:p", "Endpoint:q", "Endpoint:m")
            unhandled shouldContainExactlyInAnyOrder listOf("Cluster")
        }
    }

    context("direct extension targets") {
        // Extensions whose `for` names a declaration. `Trace` carries a trait, for the match of a trait at such an
        // extension.
        val directSchema = """
            trait Traced

            root Host {
              host {
                name: String
                lib: Library
              }
            }

            record Library {
              group: String
            }

            extension Audit for Host {
              audit {
                level: Int
              }
            }

            extension Trace with Traced for Audit {
              trace {
                sink: String
              }
            }

            extension Sbom for Library {
              sbom {
                license: String
              }
            }
        """.trimIndent()

        val directConfig = """
            host {
              name "app"
              lib {
                group "com.acme"
                sbom {
                  license "MIT"
                }
              }
              audit {
                level 3
                trace {
                  sink "otlp"
                }
              }
            }
        """.trimIndent()

        fun directDefinition(): EffectiveDefinition =
            evaluateDefinition("direct.xdls", directSchema, "direct.xdl", directConfig)

        val directBinder = StubBinder(
            mapOf(
                "Host" to facade(::HostFacade),
                "Library" to facade(::LibraryFacade),
                "Audit" to facade(::AuditFacade),
                "Trace" to facade(::TraceFacade),
                "Sbom" to facade(::SbomFacade),
            )
        )

        test("one walk fires an extension-targeted and a record-targeted activation, in walk order") {
            val registry = ReactionRegistry.scan(DirectTargetReactions::class.java)
            val (unhandled, onUnhandled) = unhandledCollector()

            ReactionDispatcher(registry, directBinder, onUnhandled).dispatch(StubProject(), directDefinition())

            ReactionLog.invocations shouldBe listOf(
                "Host:app", "Audit:3", "Trace:otlp", "Library:com.acme", "Sbom:MIT",
            )
            unhandled shouldBe emptyList()
        }

        test("a directly-targeted extension sees its target as its nearest ancestor") {
            val registry = ReactionRegistry.scan(DirectTargetScopeReactions::class.java)
            val (_, onUnhandled) = unhandledCollector()

            ReactionDispatcher(registry, directBinder, onUnhandled).dispatch(StubProject(), directDefinition())

            ReactionLog.invocations shouldContainExactlyInAnyOrder listOf(
                "Sbom<-[LibraryFacade,HostFacade] group=com.acme name=app",
                "Trace<-[AuditFacade,HostFacade] level=3 name=app",
            )
        }

        test("an unmatched nested activation warns while the unmatched record it sits beside stays silent") {
            val registry = ReactionRegistry.scan(DirectTargetNoTraceReactions::class.java)
            val (unhandled, onUnhandled) = unhandledCollector()

            ReactionDispatcher(registry, directBinder, onUnhandled).dispatch(StubProject(), directDefinition())

            ReactionLog.invocations shouldBe listOf("Host:app", "Audit:3", "Sbom:MIT")
            unhandled shouldContainExactlyInAnyOrder listOf("Trace")
        }

        test("a trait-bound reaction fires for a directly-targeted extension carrying that trait") {
            // `TraceFacade` implements `TracedFacade`, since `Trace` carries `Traced`.
            val registry = ReactionRegistry.scan(DirectTargetTraitReactions::class.java)
            val (unhandled, onUnhandled) = unhandledCollector()

            ReactionDispatcher(registry, directBinder, onUnhandled).dispatch(StubProject(), directDefinition())

            ReactionLog.invocations shouldBe listOf("Traced@TraceFacade")
            unhandled shouldContainExactlyInAnyOrder listOf("Host", "Sbom", "Audit")
        }
    }

    context("the base, quality and reporting worked example") {
        // The worked example of `docs/specs/reaction-dispatch-order.md` §6, where `quality` and `reporting` depend on
        // `base`, and not on each other.
        val workedSchema = """
            root App {
              app {
                moduleA: Module
                moduleB: Module
              }
            }

            record Module {
              name: String
            }
        """.trimIndent()

        val workedConfig = """
            app {
              moduleA { name "moduleA" }
              moduleB { name "moduleB" }
            }
        """.trimIndent()

        fun workedDefinition(): EffectiveDefinition =
            evaluateDefinition("worked.xdls", workedSchema, "worked.xdl", workedConfig)

        val workedBinder = StubBinder(
            mapOf(
                "App" to facade(::WkAppFacade),
                "Module" to facade(::WkModuleFacade),
            )
        )

        test("reactions fire plugin by plugin: a base plugin finishes tree-wide before its dependents") {
            // The test scans the carriers out of the order of the passes.
            val registry = ReactionRegistry.scan(
                WkReportingPlugin::class.java, WkQualityPlugin::class.java, WkBasePlugin::class.java,
            )
            val (unhandled, onUnhandled) = unhandledCollector()

            ReactionDispatcher(registry, workedBinder, onUnhandled).dispatch(StubProject(), workedDefinition())

            ReactionLog.invocations shouldBe listOf(
                "base@app", "base@moduleA", "base@moduleB",
                "quality@app",
                "reporting@app", "reporting@moduleA", "reporting@moduleB",
            )
            unhandled shouldBe emptyList()
        }
    }
})

/** The effective definition of [config] against [schema], each under its document name. */
private fun evaluateDefinition(
    schemaName: String,
    schema: String,
    configName: String,
    config: String,
): EffectiveDefinition {
    val build = SchemaRegistry.build(listOf(NamedSchema(schemaName, schema)))
    check(build is RegistryBuildResult.Built) { "schema build failed: $build" }
    val parsed = DataParser.parse(configName, config) as DataParseResult.Valid
    val result = Evaluator.evaluate(build.registry, parsed.file, parsed.sourceMap)
    check(result.errors.isEmpty()) { "eval errors: ${result.errors.map { it.message }}" }
    return result.definition!!
}

// region Stub contexts
// The contexts of the dispatches, in place of Gradle's `Project` and `Settings`.

class StubProject
class StubSettings
// endregion

// region Hand-written facades
// The facades of the fixtures, with the supertypes of the generated ones. The facade of a declaration implements those
// of its traits, and the facade of an extension not that of its `for` target.

interface HasChecksFacade : org.gradle.api.xdl.Facade
interface HasReportsFacade : org.gradle.api.xdl.Facade
interface TaggedFacade : org.gradle.api.xdl.Facade

class JavaLibraryFacade(private val node: ConfigurationNode) : RootFacade, HasChecksFacade, HasReportsFacade {
    val javaVersion: Int get() = node.field("javaVersion").asInt()
}

class CheckstyleFacade(private val node: ConfigurationNode) : ExtensionFacade, HasReportsFacade {
    val configFile: String get() = node.field("configFile").asString()
}

class EndpointFacade(private val node: ConfigurationNode) : org.gradle.api.xdl.Facade, TaggedFacade {
    val host: String get() = node.field("host").asString()
}

interface FeaturedFacade : org.gradle.api.xdl.Facade
class ServerFacade(private val node: ConfigurationNode) : RootFacade, FeaturedFacade
class OuterFacade(private val node: ConfigurationNode) : org.gradle.api.xdl.Facade
class ClusterFacade(private val node: ConfigurationNode) : RootFacade
class FeatureFacade(private val node: ConfigurationNode) : ExtensionFacade
// endregion

// region Reactions and carrier plugins
object ReactionLog {
    val invocations = mutableListOf<String>()
    var ancestorJavaVersion: Int? = null
    fun reset() { invocations.clear(); ancestorJavaVersion = null }
}

/** The simple names of the facades [scope]'s ancestors project to, nearest first, comma-separated. */
fun ancestorChain(scope: ReactionScope): String =
    scope.ancestors().joinToString(",") { it!!::class.simpleName ?: "?" }

class JavaLibraryReaction : Reaction<JavaLibraryFacade, StubProject> {
    override fun on(data: JavaLibraryFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "JavaLibrary:${data.javaVersion}"
    }
}

class CheckstyleReaction : Reaction<CheckstyleFacade, StubProject> {
    override fun on(data: CheckstyleFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "Checkstyle:${data.configFile}"
        ReactionLog.ancestorJavaVersion =
            scope.ancestor(JavaLibraryFacade::class.java).map { it.javaVersion }.orElse(null)
    }
}

class SettingsJavaLibraryReaction : Reaction<JavaLibraryFacade, StubSettings> {
    override fun on(data: JavaLibraryFacade, context: StubSettings, scope: ReactionScope) {
        ReactionLog.invocations += "settings-JavaLibrary"
    }
}

class ChecksReaction : Reaction<HasChecksFacade, StubProject> {
    override fun on(data: HasChecksFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "HasChecks:${(data as JavaLibraryFacade).javaVersion}"
    }
}

class ReportsReaction : Reaction<HasReportsFacade, StubProject> {
    override fun on(data: HasReportsFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "HasReports@${data::class.simpleName}"
    }
}

/** The reaction bound to `Facade`, a supertype of every facade. */
class EverythingReaction : Reaction<org.gradle.api.xdl.Facade, StubProject> {
    override fun on(data: org.gradle.api.xdl.Facade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "Facade@${data::class.simpleName}"
    }
}

class EndpointReaction : Reaction<EndpointFacade, StubProject> {
    override fun on(data: EndpointFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "Endpoint:${data.host}"
    }
}

class TaggedReaction : Reaction<TaggedFacade, StubProject> {
    override fun on(data: TaggedFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "Tagged@${data::class.simpleName}"
    }
}

/**
 * The reaction that records the `javaVersion` of the enclosing root of an `Endpoint`, and whether its own facade is an
 * ancestor.
 */
class EndpointScopeReaction : Reaction<EndpointFacade, StubProject> {
    override fun on(data: EndpointFacade, context: StubProject, scope: ReactionScope) {
        val jv = scope.ancestor(JavaLibraryFacade::class.java).map { it.javaVersion }.orElse(-1)
        val self = scope.ancestors().any { it is EndpointFacade }
        ReactionLog.invocations += "EndpointScope:host=${data.host},jv=$jv,self=$self"
    }
}

/** The reaction that records the ancestor chain of each `Endpoint` ([ancestorChain]). */
class EndpointAncestryReaction : Reaction<EndpointFacade, StubProject> {
    override fun on(data: EndpointFacade, context: StubProject, scope: ReactionScope) {
        val chain = ancestorChain(scope)
        ReactionLog.invocations += "${data.host}<-[$chain]"
    }
}

@BindReaction(JavaLibraryReaction::class)
@BindReaction(CheckstyleReaction::class)
class ProjectReactions

@BindReaction(JavaLibraryReaction::class)
class RootOnlyReactions

/** A second carrier of `JavaLibraryReaction`, a second plugin. */
@BindReaction(JavaLibraryReaction::class)
class RootOnlyReactionsToo

@BindReaction(SettingsJavaLibraryReaction::class)
class SettingsReactions

@BindReaction(ChecksReaction::class)
class TraitReactions

@BindReaction(ReportsReaction::class)
class ReportTraitReactions

@BindReaction(EverythingReaction::class)
class BaseReactions

@BindReaction(EndpointReaction::class)
class RecordReactions

@BindReaction(TaggedReaction::class)
class RecordTraitReactions

@BindReaction(EndpointScopeReaction::class)
class RecordScopeReactions

@BindReaction(EndpointAncestryReaction::class)
class RecordAncestryReactions

/** One carrier of the reactions of `JavaLibraryFacade` and of its two traits. */
@BindReaction(JavaLibraryReaction::class)
@BindReaction(ChecksReaction::class)
@BindReaction(ReportsReaction::class)
class JavaLibAllReactions
// endregion

// region Stub binder
/** A [FacadeBinder] over facades written by hand, which finds a facade by the simple name of a declaration. */
class StubBinder(
    private val byName: Map<String, Pair<Class<out org.gradle.api.xdl.Facade>, (ConfigurationNode) -> org.gradle.api.xdl.Facade>>,
) : FacadeBinder {
    override fun facadeClassFor(qname: QName): Class<out org.gradle.api.xdl.Facade>? = byName[qname.last]?.first
    override fun project(facadeClass: Class<out org.gradle.api.xdl.Facade>, node: ConfigurationNode): org.gradle.api.xdl.Facade =
        byName.values.first { it.first == facadeClass }.second(node)
}

/** A [StubBinder] entry: the facade class [F], projected by [project]. */
inline fun <reified F : org.gradle.api.xdl.Facade> facade(
    noinline project: (ConfigurationNode) -> F,
): Pair<Class<out org.gradle.api.xdl.Facade>, (ConfigurationNode) -> org.gradle.api.xdl.Facade> =
    F::class.java to project
// endregion

// region Direct-target fixture
// The facades, the reactions and the carriers of the context "direct extension targets".

interface TracedFacade : org.gradle.api.xdl.Facade

class HostFacade(private val node: ConfigurationNode) : RootFacade {
    val name: String get() = node.field("name").asString()
}

class LibraryFacade(private val node: ConfigurationNode) : org.gradle.api.xdl.Facade {
    val group: String get() = node.field("group").asString()
}

class AuditFacade(private val node: ConfigurationNode) : ExtensionFacade {
    val level: Int get() = node.field("level").asInt()
}

class TraceFacade(private val node: ConfigurationNode) : ExtensionFacade, TracedFacade {
    val sink: String get() = node.field("sink").asString()
}

class SbomFacade(private val node: ConfigurationNode) : ExtensionFacade {
    val license: String get() = node.field("license").asString()
}

class HostReaction : Reaction<HostFacade, StubProject> {
    override fun on(data: HostFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "Host:${data.name}"
    }
}

class LibraryReaction : Reaction<LibraryFacade, StubProject> {
    override fun on(data: LibraryFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "Library:${data.group}"
    }
}

class AuditReaction : Reaction<AuditFacade, StubProject> {
    override fun on(data: AuditFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "Audit:${data.level}"
    }
}

class TraceReaction : Reaction<TraceFacade, StubProject> {
    override fun on(data: TraceFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "Trace:${data.sink}"
    }
}

class SbomReaction : Reaction<SbomFacade, StubProject> {
    override fun on(data: SbomFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "Sbom:${data.license}"
    }
}

class TracedReaction : Reaction<TracedFacade, StubProject> {
    override fun on(data: TracedFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "Traced@${data::class.simpleName}"
    }
}

/**
 * The reaction that records the ancestor chain of `Trace`, the `level` of its target and the `name` of the root,
 * through `ancestor`.
 */
class TraceScopeReaction : Reaction<TraceFacade, StubProject> {
    override fun on(data: TraceFacade, context: StubProject, scope: ReactionScope) {
        val chain = ancestorChain(scope)
        val level = scope.ancestor(AuditFacade::class.java).map { it.level }.orElse(-1)
        val name = scope.ancestor(HostFacade::class.java).map { it.name }.orElse("?")
        ReactionLog.invocations += "Trace<-[$chain] level=$level name=$name"
    }
}

/** The same as [TraceScopeReaction], for `Sbom`, whose target is the record `Library`. */
class SbomScopeReaction : Reaction<SbomFacade, StubProject> {
    override fun on(data: SbomFacade, context: StubProject, scope: ReactionScope) {
        val chain = ancestorChain(scope)
        val group = scope.ancestor(LibraryFacade::class.java).map { it.group }.orElse("?")
        val name = scope.ancestor(HostFacade::class.java).map { it.name }.orElse("?")
        ReactionLog.invocations += "Sbom<-[$chain] group=$group name=$name"
    }
}

@BindReaction(HostReaction::class)
@BindReaction(LibraryReaction::class)
@BindReaction(AuditReaction::class)
@BindReaction(TraceReaction::class)
@BindReaction(SbomReaction::class)
class DirectTargetReactions

@BindReaction(TraceScopeReaction::class)
@BindReaction(SbomScopeReaction::class)
class DirectTargetScopeReactions

/** The carrier of the reactions of every activation but `Trace`, and of none of the record `Library`. */
@BindReaction(HostReaction::class)
@BindReaction(AuditReaction::class)
@BindReaction(SbomReaction::class)
class DirectTargetNoTraceReactions

@BindReaction(TracedReaction::class)
class DirectTargetTraitReactions

// endregion

// region Worked-example fixtures
// The plugins `base`, `quality` and `reporting` of the worked example.

class WkAppFacade(private val node: ConfigurationNode) : RootFacade
class WkModuleFacade(private val node: ConfigurationNode) : org.gradle.api.xdl.Facade {
    val name: String get() = node.field("name").asString()
}

class WkBaseAppReaction : Reaction<WkAppFacade, StubProject> {
    override fun on(data: WkAppFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "base@app"
    }
}

class WkBaseModuleReaction : Reaction<WkModuleFacade, StubProject> {
    override fun on(data: WkModuleFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "base@${data.name}"
    }
}

class WkQualityAppReaction : Reaction<WkAppFacade, StubProject> {
    override fun on(data: WkAppFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "quality@app"
    }
}

class WkReportingAppReaction : Reaction<WkAppFacade, StubProject> {
    override fun on(data: WkAppFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "reporting@app"
    }
}

class WkReportingModuleReaction : Reaction<WkModuleFacade, StubProject> {
    override fun on(data: WkModuleFacade, context: StubProject, scope: ReactionScope) {
        ReactionLog.invocations += "reporting@${data.name}"
    }
}

@PluginDefaults(pluginId = "base")
@BindReaction(WkBaseAppReaction::class)
@BindReaction(WkBaseModuleReaction::class)
class WkBasePlugin

@PluginDefaults(pluginId = "quality", dependsOn = ["base"])
@BindReaction(WkQualityAppReaction::class)
class WkQualityPlugin

@PluginDefaults(pluginId = "reporting", dependsOn = ["base"])
@BindReaction(WkReportingAppReaction::class)
@BindReaction(WkReportingModuleReaction::class)
class WkReportingPlugin
// endregion
