/*
 * Copyright 2018 the original author or authors.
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

import com.google.gson.Gson
import com.google.gson.Strictness
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import gradlebuild.basics.bundleGroovyMajor
import gradlebuild.basics.repoRoot

applyAutomaticUpgradeOfCapabilities()
dependencies {
    configurations.all {
        exclude("org.slf4j", "slf4j-simple")
    }
    components {
        // Gradle distribution - minify: remove unused transitive dependencies
        applyRule<DependencyRemovalByNameRule>("com.amazonaws:aws-java-sdk-core", setOf("jackson-dataformat-cbor"))
        applyRule<DependencyRemovalByGroupRule>("org.eclipse.jgit:org.eclipse.jgit", setOf("com.googlecode.javaewah"))
        // The SDK's service modules inherit apache5-client and netty-nio-client as default HTTP clients.
        // S3 repositories use apache-client only, which reuses the httpclient 4 that Gradle already ships.
        applyRule<DependencyRemovalByNameRule>("software.amazon.awssdk:s3", setOf("apache5-client", "crt-core", "netty-nio-client"))
        applyRule<DependencyRemovalByNameRule>("software.amazon.awssdk:sso", setOf("apache5-client", "netty-nio-client"))
        applyRule<DependencyRemovalByNameRule>("software.amazon.awssdk:ssooidc", setOf("apache5-client", "netty-nio-client"))
        applyRule<DependencyRemovalByNameRule>("software.amazon.awssdk:sts", setOf("apache5-client", "netty-nio-client"))
        // Marker annotations only, and the module name collides with org.jetbrains:annotations in the distribution
        all(RemoveAwsSdkAnnotationsRule::class.java)

        // We don't need the extra annotations provided by j2objc
        applyRule<DependencyRemovalByNameRule>("com.google.http-client:google-http-client", setOf("j2objc-annotations"))

        // Read capabilities declared in capabilities.json
        readCapabilitiesFromJson()

        // Prevent Spock from pulling in Groovy and third-party dependencies - see https://github.com/spockframework/spock/issues/899
        applyRule<DependencyRemovalByNameRule>(
            "org.spockframework:spock-core",
            setOf("groovy-groovysh", "groovy-json", "groovy-macro", "groovy-nio", "groovy-sql", "groovy-templates", "groovy-test", "groovy-xml")
        )

        // We do not support running junit from Ant. Don't bundle ant-junit.
        applyRule<DependencyRemovalByNameRule>("org.apache.groovy:groovy-ant", setOf("ant-junit"))

        // GCS transitively depends on commons-logging.
        // Ensure jcl-over-slf4j is pulled in when we use GCS so it can conflict.
        applyRule<DependencyAdditionRule>("com.google.apis:google-api-services-storage", "org.slf4j:jcl-over-slf4j")

        // asciidoctorj depends on a lot of stuff, which causes `Can't create process, argument list too long` on Windows
        applyRule<DependencyRemovalByNameRule>("org.gradle.exemplar:samples-discovery", setOf("asciidoctorj", "asciidoctorj-api"))

        withModule<RemoveXmlApisRule>("jaxen:jaxen")
        // The synthetic project used to generate precompiled script plugin accessors has no version catalogs
        if (project.name != "gradle-kotlin-dsl-accessors") {
            val lz4Fork = versionCatalogs.named("testLibs").findLibrary("lz4").get().get()
            applyRule<ReplaceLz4WithMaintainedForkRule>("org.openjdk.jmc:common", "${lz4Fork.group}:${lz4Fork.name}:${lz4Fork.versionConstraint.requiredVersion}")
        }
        withModule<RemoveXmlApisRule>("jdom:jdom")
        withModule<RemoveXmlApisRule>("xalan:xalan")
        withModule<RemoveXmlApisRule>("jaxen:jaxen")

        // We only need "failureaccess" of Guava's dependencies
        applyRule<KeepDependenciesByNameRule>("com.google.guava:guava", setOf("failureaccess"))

        // We only need a few utility classes of this module
        applyRule<DependencyRemovalByNameRule>("jcifs:jcifs", setOf("servlet-api"))

        // Bsh moved coordinates. Depend on the new coordinates.
        applyRule<DependencyRemovalByGroupRule>("org.testng:testng", setOf("org.beanshell"))
        applyRule<DependencyAdditionRule>("org.testng:testng", "org.apache-extras.beanshell:bsh")

        // Test dependencies - minify: remove unused transitive dependencies
        applyRule<DependencyRemovalByNameRule>(
            "io.github.littleproxy:littleproxy",
            setOf("barchart-udt-bundle", "guava", "commons-cli", "netty-all")
        )

        // TODO: Gradle profiler should use the bundled tooling API.
        //   This should actually be handled by conflict resolution, though it doesn't seem to work.
        //   See https://github.com/gradle/gradle/issues/12002.
        applyRule<DependencyRemovalByNameRule>(
            "org.gradle.profiler:gradle-profiler",
            setOf("gradle-tooling-api")
        )

        if (bundleGroovyMajor >= 5) {
            all<GroovyTargetJvmVersionRule>()
        }

        if (bundleGroovyMajor >= 6) {
            withModule<GroovyCallsiteDependencyRule>("org.apache.groovy:groovy")
        }

        // The libraries of the XDL toolkit in lib/, each as its multiplatform root module and as the -jvm module that
        // the root's metadata points its JVM variants to
        listOf("xdl-conventions", "xdl-data", "xdl-defaults", "xdl-eval", "xdl-schema", "xdl-text").forEach { library ->
            withModule<XdlTargetJvmVersionRule>("org.gradle.xdl:$library")
            withModule<XdlTargetJvmVersionRule>("org.gradle.xdl:$library-jvm")
        }
    }
}


fun applyAutomaticUpgradeOfCapabilities() {
    configurations.all {
        resolutionStrategy.capabilitiesResolution.all {
            selectHighestVersion()
        }
    }
}

fun readCapabilitiesFromJson() {
    val capabilitiesFile = repoRoot().file("gradle/dependency-management/capabilities.json").asFile
    val capabilities: List<CapabilitySpec> = readCapabilities(capabilitiesFile)
    capabilities.forEach {
        it.configure(dependencies.components, configurations)
    }
}

fun readCapabilities(source: File): List<CapabilitySpec> {
    JsonReader(source.reader(Charsets.UTF_8)).use { reader ->
        reader.strictness = Strictness.LENIENT
        return Gson().fromJson(reader)
    }
}

inline
fun <reified T> Gson.fromJson(json: JsonReader): T = this.fromJson(json, object : TypeToken<T>() {}.type)


abstract class CapabilityRule @Inject constructor(
    val name: String,
    val version: String
) : ComponentMetadataRule {
    override fun execute(context: ComponentMetadataContext) {
        context.details.allVariants {
            withCapabilities {
                addCapability("org.gradle.internal.capability", name, "${version}.original.${context.details.id.version}")
            }
        }
    }
}


class CapabilitySpec {
    lateinit var name: String

    private
    lateinit var providedBy: Set<String>

    private
    lateinit var selected: String

    private
    var upgrade: String? = null

    internal
    fun configure(components: ComponentMetadataHandler, configurations: ConfigurationContainer) {
        if (upgrade != null) {
            configurations.forceUpgrade(selected, upgrade!!)
        } else {
            providedBy.forEachIndexed { idx, provider ->
                if (provider != selected) {
                    components.declareSyntheticCapability(provider, idx.toString())
                }
            }
            components.declareCapabilityPreference(selected)
        }
    }

    private
    fun ComponentMetadataHandler.declareSyntheticCapability(provider: String, version: String) {
        withModule<CapabilityRule>(provider) {
            params(name)
            params(version)
        }
    }

    private
    fun ComponentMetadataHandler.declareCapabilityPreference(module: String) {
        withModule<CapabilityRule>(module) {
            params(name)
            params("${providedBy.size}")
        }
    }

    /**
     * For all modules providing a capability, always use the preferred module, even if there's no conflict.
     * In other words, will forcefully upgrade all modules providing a capability to a selected module.
     *
     * @param to the preferred module
     */
    private
    fun ConfigurationContainer.forceUpgrade(to: String, version: String) = all {
        resolutionStrategy.dependencySubstitution {
            all {
                forceUpgradeIfProvided(this, to, version)
            }
        }
    }

    private fun forceUpgradeIfProvided(substitution: DependencySubstitution, to: String, version: String) {
        val r = substitution.requested as? ModuleComponentSelector ?: return
        val group = r.group
        val module = r.module
        val expectedLength = group.length + 1 + module.length

        val isProvided = providedBy.any {
            // This method is called very often during dependency resolution.
            // This implementation avoids allocating new strings.
            it.length == expectedLength &&
                it[group.length] == ':' &&
                it.startsWith(group) &&
                it.startsWith(module, group.length + 1)
        }

        if (isProvided) {
            substitution.useTarget("$to:$version", "Forceful upgrade of capability $module")
        }
    }
}


abstract class DependencyRemovalByNameRule @Inject constructor(
    private val moduleToRemove: Set<String>
) : ComponentMetadataRule {
    override fun execute(context: ComponentMetadataContext) {
        context.details.allVariants {
            withDependencies {
                removeAll { moduleToRemove.contains(it.name) }
            }
        }
    }
}


abstract class DependencyAdditionRule @Inject constructor(
    private val coordinates: String
) : ComponentMetadataRule {
    override fun execute(context: ComponentMetadataContext) {
        context.details.allVariants {
            withDependencies {
                add(coordinates)
            }
        }
    }
}


abstract class DependencyRemovalByGroupRule @Inject constructor(
    private val groupsToRemove: Set<String>
) : ComponentMetadataRule {
    override fun execute(context: ComponentMetadataContext) {
        context.details.allVariants {
            withDependencies {
                removeAll { groupsToRemove.contains(it.group) }
            }
        }
    }
}


abstract class KeepDependenciesByNameRule @Inject constructor(
    private val moduleToKeep: Set<String>
) : ComponentMetadataRule {
    override fun execute(context: ComponentMetadataContext) {
        context.details.allVariants {
            withDependencies {
                removeAll { !moduleToKeep.contains(it.name) }
            }
        }
    }
}


inline
fun <reified T : ComponentMetadataRule> ComponentMetadataHandler.applyRule(module: String, vararg modulesToRemove: Any) {
    withModule<T>(module) {
        params(*modulesToRemove)
    }
}


/**
 * Removes the AWS SDK's `annotations` jar from the runtime classpath.
 * It holds marker annotations only, and its module name collides with org.jetbrains:annotations in the distribution.
 */
abstract class RemoveAwsSdkAnnotationsRule : ComponentMetadataRule {
    override fun execute(context: ComponentMetadataContext) {
        if (context.details.id.group == "software.amazon.awssdk") {
            context.details.withVariant("runtime") {
                withDependencies {
                    removeAll { it.group == "software.amazon.awssdk" && it.name == "annotations" }
                }
            }
        }
    }
}

/**
 * Lowers the JVM version Groovy publishes so that Java 8 consumers can resolve it.
 *
 * Groovy 5 is built for Java 11 and Groovy 6 is built for Java 17, but Gradle's client and
 * worker code targets Java 8, so nothing in Groovy 5+ matches their compile classpath. This is
 * only safe because it applies to the `-DbundleGroovyMajor=5` / `6` coverage builds, which run
 * on Java 17+, and because no distribution module has `src/main/groovy` - so no Java 8 module
 * ever forks `groovyc` onto a JDK 8 launcher. The Java 8 jars it produces link against classes
 * that cannot load on Java 8.
 */
abstract class GroovyTargetJvmVersionRule : ComponentMetadataRule {
    override fun execute(context: ComponentMetadataContext) {
        if (context.details.id.group != "org.apache.groovy") {
            return
        }
        context.details.allVariants {
            attributes {
                attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 8)
            }
        }
    }
}


/**
 * Groovy 6 moved classic call-site bytecode classes (`org.codehaus.groovy.runtime.callsite.*`)
 * into the optional `org.apache.groovy:groovy-callsite` module (GROOVY-11158). Gradle's
 * classpath instrumentation still references those classes to instrument classic call-site
 * Groovy bytecode from plugins compiled against earlier Groovy versions.
 */
abstract class GroovyCallsiteDependencyRule : ComponentMetadataRule {
    override fun execute(context: ComponentMetadataContext) {
        val groovyVersion = context.details.id.version
        val major = groovyVersion.substringBefore('.').toIntOrNull() ?: return
        if (major < 6) {
            return
        }
        context.details.allVariants {
            withDependencies {
                add("org.apache.groovy:groovy-callsite:$groovyVersion")
            }
        }
    }
}

/**
 * Lowers the JVM version that the XDL toolkit libraries of `lib/` publish so that Java 8 consumers can resolve them.
 *
 * The toolkit is built for Java 17, and its published metadata says so. `:xdl-runtime` and `:xdl-provider` target
 * Java 8, since `:launcher`, which also runs in the client, takes the provider, so nothing in these libraries matches
 * their classpaths, nor those of `:launcher` and the client modules that take it. This is only safe because only the
 * build-scoped services of the provider load a class of the toolkit, in the daemon, which runs on Java 17 or newer.
 * The other toolkit modules are on Java 17 classpaths only, those of the programs of `tools/`, of the plugins and of
 * the tests, so the rule leaves them alone: a Java 8 module that takes one fails to resolve.
 *
 * The rule lowers the version of the variants that declare one, the Java API and runtime variants.
 */
abstract class XdlTargetJvmVersionRule : ComponentMetadataRule {
    override fun execute(context: ComponentMetadataContext) {
        context.details.allVariants {
            attributes {
                if (getAttribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE) != null) {
                    attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 8)
                }
            }
        }
    }
}


// org.lz4:lz4-java is abandoned and has unfixed CVEs; at.yawk.lz4 is its maintained drop-in fork
abstract class ReplaceLz4WithMaintainedForkRule @Inject constructor(
    private val forkCoordinates: String
) : ComponentMetadataRule {
    override fun execute(context: ComponentMetadataContext) {
        context.details.allVariants {
            withDependencies {
                if (removeAll { it.group == "org.lz4" && it.name == "lz4-java" }) {
                    add(forkCoordinates)
                }
            }
        }
    }
}

/**
 * The JDK now provides these.
 */
abstract class RemoveXmlApisRule : ComponentMetadataRule {
    override fun execute(context: ComponentMetadataContext) {
        context.details.allVariants {
            withDependencies {
                removeAll { it.group == "xml-apis" }
            }
        }
    }
}
