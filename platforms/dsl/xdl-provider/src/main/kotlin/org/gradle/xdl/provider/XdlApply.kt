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

package org.gradle.xdl.provider

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.initialization.ProjectDescriptor
import org.gradle.api.initialization.Settings
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.dsl.RepositoryHandler
import org.gradle.api.initialization.dsl.ScriptHandler
import org.gradle.api.internal.GeneratedSubclasses
import org.gradle.api.internal.SettingsInternal
import org.gradle.api.internal.initialization.ClassLoaderScope
import org.gradle.api.internal.initialization.ScriptHandlerInternal
import org.gradle.api.internal.plugins.PluginManagerInternal
import org.gradle.api.logging.Logging
import org.gradle.api.xdl.BindReaction
import org.gradle.api.xdl.ConfigurationNode
import org.gradle.api.xdl.internal.UniverseCompositionHolder
import org.gradle.internal.installation.CurrentGradleInstallation
import org.gradle.plugin.management.internal.DefaultPluginRequest
import org.gradle.plugin.management.internal.PluginHandler
import org.gradle.plugin.management.internal.PluginRequestInternal
import org.gradle.plugin.management.internal.PluginRequests
import org.gradle.plugin.use.internal.DefaultPluginId
import org.gradle.plugin.use.internal.PluginRequestApplicator
import org.gradle.util.GradleVersion
import xdl.classpath.SchemaArtifacts
import xdl.classpath.SchemaRoot
import xdl.data.ParseResult
import xdl.data.Parser
import xdl.data.ast.MapValue
import xdl.defaults.DefaultsComposer
import xdl.defaults.presetResolver
import xdl.eval.DefaultsEnvironment
import xdl.eval.DefaultsRuleResolver
import xdl.eval.EffectiveDefinition
import xdl.eval.EvalError
import xdl.eval.Evaluator
import xdl.eval.PresetResolver
import xdl.eval.RegistryWarning
import xdl.eval.SchemaRegistry
import xdl.gradle.AppliedBuildRef
import xdl.gradle.AssemblyResult
import xdl.gradle.BootstrapSchemas
import xdl.gradle.SettingsRegistryAssembler
import xdl.gradle.UniverseComposer
import xdl.gradle.defaults.PluginContribution
import xdl.gradle.defaults.PluginContributions
import xdl.gradle.reaction.EffectiveValueNode
import xdl.gradle.reaction.ReactionDispatcher
import xdl.gradle.reaction.ReactionRegistry
import xdl.gradle.reaction.ReflectiveFacadeBinder
import xdl.text.SourceLocation
import xdl.text.SourceMap
import java.io.File
import java.util.Properties
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.jar.JarFile
import java.util.stream.Collectors

/**
 * The evaluation of the `.gradle.xdl` scripts of a build. A settings script evaluates in the two passes of
 * `platforms/dsl/docs/xdl/gradle-scripting-language.md` §4.5, and a project script in the single pass of §7. It
 * reads the reactions and the plugin defaults of the applied settings plugins from their classes, the carriers
 * (§9.3c). It reports each located error and warning through [problems].
 *
 * Two environments run it. One is a Gradle distribution, which routes the scripts to [XdlScriptPluginFactory], with
 * [RoutedHost]. The other is an init-script harness over a stock Gradle, which the tests of this module run. Within
 * this class, the two differ only in the [SettingsHost] seam and in three fallbacks for what the harness lacks:
 *
 * - no [UniverseCompositionHolder] is registered, and the settings evaluation freezes no composition;
 * - its Gradle home has no embedded repository ([addDistributionRepository]);
 * - its project descriptors name no `.gradle.xdl` build file ([xdlBuildFile]).
 */
internal class XdlApply(private val problems: XdlProblems) {

    /**
     * The mechanics of the settings evaluation that differ between the two environments of [XdlApply]. [RoutedHost]
     * holds those of a distribution, and another implementation states at each member why it deviates from them.
     */
    interface SettingsHost {
        /**
         * The script handler and the target scope in which [applyPluginChain] resolves and applies [requests]
         * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §4.5), or null to skip the chain. A skipped chain
         * applies no plugin and gives an empty classpath.
         */
        fun chainEnvironment(settings: SettingsInternal, requests: List<PluginRequestInternal>): ChainEnvironment?

        /**
         * The carriers of the settings plugins that [settings] has applied, and not of every plugin of [pluginJars],
         * the classpath of the plugin chain; see [org.gradle.api.xdl.PluginDefaults]. It is null when no applied
         * plugin class is found.
         */
        fun loadCarriers(settings: SettingsInternal, pluginJars: List<File>): CarrierSet?

        /** Stores [state] for the evaluations of the project scripts of the build. */
        fun storeState(settings: SettingsInternal, state: XdlBuildState)
    }

    /**
     * The script handler onto whose classpath the plugin chain resolves the requests, and the scope to which the chain
     * exports that classpath.
     */
    class ChainEnvironment(val scriptHandler: ScriptHandlerInternal, val targetScope: ClassLoaderScope)

    /**
     * The carriers of the applied settings plugins, and a classloader of the plugin classpath, which loads their
     * facades.
     */
    class CarrierSet(val carriers: List<Class<*>>, val loader: ClassLoader)

    // region Plugin application
    /**
     * The settings plugin classpath that [applyPluginChain] resolves. The carriers load from its jars, and
     * [UniverseComposer.compose] takes its schema roots and its applied builds.
     */
    private class PluginClasspath(
        val jars: List<File>,
        val schemaRoots: List<SchemaRoot>,
        val appliedBuilds: List<AppliedBuildRef>,
    )

    /**
     * The settings plugin classpath of [requests], empty when [environment] is null. Resolves the requests and applies
     * their plugins in [environment].
     *
     * It catches no failure to resolve or to apply a plugin. Gradle's exception, such as an `UnknownPluginException`,
     * fails the build as it is. Its location is only the file name that [toPluginRequest] gives each request, with no
     * line. Whether to report it at its line is open (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §4.6).
     */
    private fun applyPluginChain(
        settings: SettingsInternal,
        requests: List<PluginRequestInternal>,
        environment: ChainEnvironment?,
    ): PluginClasspath {
        if (environment == null) return PluginClasspath(emptyList(), emptyList(), emptyList())
        val services = settings.services
        // Both precede the resolution of the classpath configuration by the chain; see
        // `SchemaArtifacts.registerTransform` and `configureBuiltinEcosystemResolution`.
        SchemaArtifacts.registerTransform(environment.scriptHandler.dependencies)
        configureBuiltinEcosystemResolution(settings, environment)
        val allRequests = services.get(PluginHandler::class.java)
            .getAllPluginRequests(PluginRequests.of(requests), settings)
        services.get(PluginRequestApplicator::class.java).applyPlugins(
            allRequests,
            environment.scriptHandler,
            services.get(PluginManagerInternal::class.java),
            environment.targetScope,
        )
        val classpathConfiguration = environment.classpathConfiguration
        return PluginClasspath(
            jars = environment.scriptHandler.instrumentedScriptClassPath.asFiles,
            schemaRoots = SchemaArtifacts.schemaRoots(classpathConfiguration),
            appliedBuilds = UniverseComposer.appliedBuildRefs(classpathConfiguration),
        )
    }

    private val ChainEnvironment.classpathConfiguration: Configuration
        get() = scriptHandler.configurations.getByName(ScriptHandler.CLASSPATH_CONFIGURATION)

    /**
     * Applies to [settings] every plugin that an applied plugin declares in the `dependsOn` of its
     * `@PluginDefaults`, transitively (`docs/specs/presets-spec.md` §15.1). Each pass reads the declarations of the
     * carriers that [host] loads, and the passes end at one that applies nothing. It attempts an id at most once,
     * which ends a cycle of declarations.
     *
     * Deliberate: it reads the class of an implied plugin from [pluginJars], the classpath of the plugin chain, and
     * resolves no plugin request for it. That classpath holds the jar of the implied plugin already. It is the jar of a
     * dependency of the declaring plugin, or the declaring plugin's own jar for a sibling (§15.1).
     */
    private fun applyImpliedPlugins(settings: SettingsInternal, pluginJars: List<File>, host: SettingsHost) {
        if (pluginJars.isEmpty()) return
        val pluginManager = settings.services.get(PluginManagerInternal::class.java)
        val attempted = HashSet<String>()
        while (true) {
            val carrierSet = host.loadCarriers(settings, pluginJars) ?: return
            val contributions = PluginContributions.extract(carrierSet.carriers)
            var appliedAny = false
            for (contribution in contributions) {
                for (impliedId in contribution.dependsOn) {
                    if (impliedId in attempted || pluginManager.hasPlugin(impliedId)) continue
                    attempted += impliedId
                    val implementation =
                        loadImpliedPluginClass(contribution.pluginId, impliedId, pluginJars, carrierSet.loader)
                    pluginManager.apply(implementation)
                    appliedAny = true
                }
            }
            if (!appliedAny) return
        }
    }

    /**
     * The implementation class of plugin [impliedId], which plugin [implierId] declares: the class that the Gradle
     * plugin descriptor of [impliedId] on [pluginJars] names, loaded with [loader].
     */
    private fun loadImpliedPluginClass(
        implierId: String,
        impliedId: String,
        pluginJars: List<File>,
        loader: ClassLoader,
    ): Class<*> {
        val implementationClass = findPluginImplementationClass(pluginJars, impliedId)
            ?: throw GradleException(
                "plugin '$implierId' declares a dependency on plugin " +
                    "'$impliedId', but no '${pluginDescriptorEntry(impliedId)}' " +
                    "descriptor was found on the settings classpath; this points at a " +
                    "version skew between '$implierId' and its declared " +
                    "dependency '$impliedId' — codegen validates the declaration against " +
                    "the classpath at '$implierId''s own build, so this " +
                    "should not happen unless the two were built against drifted versions " +
                    "of one another"
            )
        // Deliberate: `Class.forName` is the whole lookup, with no search for the class, by the rule of `ClassRef` in
        // `settings-bootstrap.xdls`. `xdl-gradle-plugin` refuses a class name that Java cannot spell. For a plugin that
        // it built, a miss is then a class that `loader` does not load, such as a nested class.
        //
        // Gradle's `hasPlugin` in `applyImpliedPlugins` fails first, with Gradle's `InvalidPluginException`, when the
        // classloader of an applied plugin finds the descriptor and does not load the class. The two lookups can give
        // different results, since `hasPlugin` loads the class with that classloader, and not with `loader`.
        return try {
            Class.forName(implementationClass, false, loader)
        } catch (e: ClassNotFoundException) {
            throw GradleException(
                "plugin '$impliedId' (implied by '$implierId') declares " +
                    "implementation class '$implementationClass', which is not loadable from " +
                    "the settings classpath; a ClassRef maps directly to a class by its " +
                    "fully-qualified name and is never searched for, so it must name a " +
                    "loadable top-level class — a nested class is not loadable here",
                e,
            )
        }
    }

    /**
     * The implementation class that the Gradle plugin descriptor of [pluginId] names, from the first jar of [jars] that
     * holds it, or null when none does. A classpath entry that is not a readable jar holds none.
     */
    private fun findPluginImplementationClass(jars: List<File>, pluginId: String): String? {
        val entryName = pluginDescriptorEntry(pluginId)
        for (jar in jars) {
            if (!jar.isFile) continue
            val implementationClass = runCatching {
                JarFile(jar).use { jarFile ->
                    val entry = jarFile.getEntry(entryName) ?: return@use null
                    jarFile.getInputStream(entry).use { input ->
                        Properties().apply { load(input) }.getProperty(IMPLEMENTATION_CLASS_PROPERTY)
                    }
                }
            }.getOrNull()
            if (implementationClass != null) return implementationClass
        }
        return null
    }

    /** The jar entry of the Gradle plugin descriptor of [pluginId]. */
    private fun pluginDescriptorEntry(pluginId: String) = "META-INF/gradle-plugins/$pluginId.properties"

    /**
     * Configures the resolution of the classpath of [environment] for the libraries of the built-in ecosystems: the
     * version pin ([pinBuiltinEcosystemLibraries]) and the embedded repository ([addDistributionRepository]). It must
     * precede the resolution of the classpath. During the plugin chain, core plugin resolution adds the library of each
     * applied ecosystem to the classpath. Its schemas are then classpath schema roots like any other
     * ([org.gradle.api.xdl.internal.UniverseComposition.getClasspathRoots]). The design is
     * `platforms/dsl/docs/xdl/builtin-ecosystem-schemas.md`,
     * "Built-in schemas through ordinary dependency resolution".
     *
     * The pin applies in every environment, and the repository only where the Gradle home holds one. A library that
     * no repository serves fails the resolution, with an error that names its coordinates.
     */
    private fun configureBuiltinEcosystemResolution(
        settings: SettingsInternal,
        environment: ChainEnvironment,
    ) {
        pinBuiltinEcosystemLibraries(environment)
        addDistributionRepository(settings, environment)
    }

    /**
     * Pins each requested version of a built-in ecosystem library to the version of the running distribution, with the
     * reason [BUILTIN_ECOSYSTEM_PIN_REASON]. A request comes from core plugin resolution, or from a published plugin
     * that depends on a published library. The design is `platforms/dsl/docs/xdl/builtin-ecosystem-schemas.md`,
     * "The running distribution wins over a published copy".
     *
     * Deliberate: it pins nothing in the `org.gradle.xdl` group. That section of the design states why.
     */
    private fun pinBuiltinEcosystemLibraries(environment: ChainEnvironment) {
        val distributionVersion = GradleVersion.current().version

        environment.classpathConfiguration.resolutionStrategy.eachDependency { details ->
            val requested = details.requested
            if (requested.group == BUILTIN_ECOSYSTEM_GROUP && requested.name.startsWith(BUILTIN_ECOSYSTEM_MODULE_PREFIX)) {
                details.useVersion(distributionVersion)
                details.because(BUILTIN_ECOSYSTEM_PIN_REASON)
            }
        }
    }

    /**
     * Adds the Maven repository of the distribution, `<gradleHome>/repo`, to the repositories of the script handler of
     * [environment], when the Gradle home of [settings] holds one. The repository serves the built-in ecosystem
     * libraries and their metadata, offline. See the `TODO` at [applySettings].
     *
     * Its content filter admits the built-in ecosystem libraries ([BUILTIN_ECOSYSTEM_MODULE_PREFIX]), and no module of
     * the `org.gradle.xdl` group, for which the repository serves nothing.
     *
     * Deliberate: it adds the repository to the script handler, and not to `pluginManagement`, so that the resolution
     * of plugin markers does not change. A `pluginManagement` with no repository then still searches the Gradle Plugin
     * Portal.
     */
    private fun addDistributionRepository(settings: SettingsInternal, environment: ChainEnvironment) {
        val installation = (settings.services.find(CurrentGradleInstallation::class.java) as? CurrentGradleInstallation)
            ?.installation
        val repositoryDir = installation?.let { File(it.gradleHome, DISTRIBUTION_REPOSITORY_DIR) }
        if (repositoryDir?.isDirectory == true) {
            environment.scriptHandler.repositories.maven { repository ->
                repository.name = "gradleDistribution"
                repository.setUrl(repositoryDir.toURI())
                repository.content { content ->
                    content.includeModuleByRegex(Regex.escape(BUILTIN_ECOSYSTEM_GROUP), "${BUILTIN_ECOSYSTEM_MODULE_PREFIX}.*")
                }
            }
        }
    }

    /**
     * Installs a guard that fails the build when a declarative settings plugin ([DeclarativePlugins]) is applied to
     * [settings] after this call. The reactions and the defaults of such a plugin no longer bind then. The guard
     * reports the problem at [settingsPluginsLocation].
     *
     * `whenObjectAdded` runs the guard only for a plugin added after this call. The build then fails at the call that
     * applies the plugin, since the guard runs on its stack. The guard stays installed for the rest of the build,
     * since a declarative plugin applied at any later point is the same error.
     */
    private fun installDeclarativePluginGuard(settings: SettingsInternal, documentName: String, parsed: ParseResult.Valid) {
        settings.services.get(PluginManagerInternal::class.java).pluginContainer.whenObjectAdded { plugin ->
            val type = GeneratedSubclasses.unpackType(plugin)
            if (DeclarativePlugins.isDeclarative(type)) {
                problems.declarativePluginAppliedOutsidePluginsBlock(
                    documentName,
                    settingsPluginsLocation(parsed),
                    "the declarative settings plugin '${type.name}' was applied outside the settings plugins block; " +
                        "a declarative settings plugin's reactions and defaults are bound while the plugins block is " +
                        "evaluated, so applying one imperatively (e.g. from a reaction or another plugin) has no effect " +
                        "on this build's configuration model",
                )
            }
        }
    }
    // endregion

    // region Settings evaluation
    /**
     * Evaluates the settings script [source], named [documentName], and applies it to [settings], by the steps of
     * `platforms/dsl/docs/xdl/gradle-scripting-language.md` §4.5. [host] gives the mechanics of the environment.
     *
     * TODO: Resolve the plugins of a `pluginManagement` whose repositories use exclusive content. Today Gradle refuses
     * such repositories beside one of the script handler, which [addDistributionRepository] adds first.
     *
     * @throws GradleException when the settings evaluation fails:
     *   - [source] does not parse, or pass 1, the fold of the defaults or pass 2 reports an error;
     *   - a schema of the settings plugin classpath fails the build of the registry;
     *   - a plugin request fails to resolve or to apply, or the class of an implied plugin does not load;
     *   - the defaults or the presets of a carrier do not parse, or its presets are not a map;
     *   - a settings reaction applies a declarative settings plugin ([installDeclarativePluginGuard]).
     */
    fun applySettings(settings: SettingsInternal, documentName: String, source: String, host: SettingsHost) {
        // 1. Parse once
        // Both passes read this parse, and locate their errors with its source map
        // (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §4.6).
        val parsed = parseOrFail(documentName, source)

        // 2. Bootstrap registry
        val bootstrap = registryOrFail(SettingsRegistryAssembler.assemble(UniverseComposer.compose()))

        // 3. Pass 1
        // An error of pass 1 fails the evaluation here, before any plugin work; see
        // `platforms/dsl/docs/xdl/gradle-scripting-language.md` §4.6.
        val pass1 = Evaluator.evaluateSelectingNested(bootstrap, parsed.file, parsed.sourceMap, PASS1_PROPERTIES)
        if (pass1.errors.isNotEmpty()) {
            problems.evaluationFailure(documentName, pass1.errors, parsed.sourceMap)
        }

        // 4. Bind `pluginManagement`
        // The plugin requests of step 5 resolve against the repositories and the included builds that this step binds.
        val root = pass1.definition?.let { EffectiveValueNode(it.record) }
        root?.let { bindPluginManagement(settings, it) }
        // 5. Resolve and apply plugins
        val requests = root?.findField(PLUGINS_PROPERTY)
            ?.map { plugins -> plugins.asList { request -> toPluginRequest(request) } }
            ?.orElse(emptyList())
            ?: emptyList()
        val classpath = applyPluginChain(settings, requests, host.chainEnvironment(settings, requests))

        // The implied plugins apply in the window in which the settings plugins apply (`docs/specs/presets-spec.md`
        // §15.1), before the guard, which would fail on a declarative one.
        applyImpliedPlugins(settings, classpath.jars, host)

        // The window in which the settings plugins apply ends here, before step 6a reads their carriers.
        installDeclarativePluginGuard(settings, documentName, parsed)

        // 6. Compose the universe and assemble the complete registry, the assembly on a worker
        // A worker of the common pool assembles the registry while this thread loads the carriers of step 6a.
        val composition = UniverseComposer.compose(
            schemaRoots = classpath.schemaRoots,
            appliedBuilds = classpath.appliedBuilds,
        )
        val registryTask = CompletableFuture.supplyAsync {
            if (composition.classpathRoots.isEmpty()) AssemblyResult.Assembled(bootstrap)
            else SettingsRegistryAssembler.assemble(composition)
        }

        // 6a. Read the contributions, the carriers, on this thread
        //
        // Deliberate: the carriers load on this thread, and not on a worker, since the load reads Gradle services and
        // loads classes.
        val carrierProducts = runCatching {
            val set = host.loadCarriers(settings, classpath.jars)
            set to (set?.let { PluginContributions.extract(it.carriers) } ?: emptyList())
        }

        // 6. Compose the universe and assemble the complete registry, the join and the freeze
        // A registry failure fails the build before any failure of step 6a, as it would if the two steps ran one after
        // the other.
        val registry = registryOrFail(registryTask.joinUnwrapped())
        val (carrierSet, rawContributions) = carrierProducts.getOrThrow()

        // The inputs of the universe are complete here; see `UniverseCompositionHolder.freeze`.
        (settings.services.find(UniverseCompositionHolder::class.java) as? UniverseCompositionHolder)
            ?.freeze(composition.withPluginDefaults(rawContributions))

        // 6a. Read the contributions, against the complete registry
        // The extraction finds the rule slots of a document by their declared types, in the complete registry
        // (`docs/specs/defaults-as-typed-data.md` §4.2).
        val settingsContributions = DefaultsComposer.contributionsFor(
            documentName, parsed.file, registry, GradleLayers.SETTINGS, GradleLayers.soleAuthor(GradleLayers.SETTINGS),
        )

        // The authority order is that of the `dependsOn` of the carriers (`docs/specs/presets-spec.md` §15.1). A cycle
        // in it is a warning; see `GradleLayers.pluginCycle`.
        val authorityGraph = rawContributions.associate { it.pluginId to it.dependsOn.toSet() }
        GradleLayers.pluginCycle(authorityGraph)?.let { cycle -> surfacePluginCycleWarning(documentName, parsed, cycle) }
        val authority = GradleLayers.pluginAuthority(authorityGraph)

        val pluginSourceMaps = HashMap<String, SourceMap>()
        val pluginContributions = rawContributions.flatMap { contribution ->
            if (contribution.defaults.isBlank() && contribution.presets.isBlank()) return@flatMap emptyList()
            val pluginDoc = pluginDefaultsDocumentName(contribution.pluginId)
            val parsedConfig = parseOrFail(pluginDoc, rehostedCarrierSource(contribution))
            pluginSourceMaps[pluginDoc] = parsedConfig.sourceMap
            checkCarrierPresetsAreMap(contribution.pluginId, pluginDoc, parsedConfig, registry)
            // The rules resolve here as at the build of the plugin, except a bare head that a declaration of this build
            // makes ambiguous; see `PluginDefaults`.
            DefaultsComposer.contributionsFor(
                pluginDoc, parsedConfig.file, registry, GradleLayers.PLUGIN, GradleLayers.pluginAuthor(contribution.pluginId),
            )
        }

        // 6b. Fold the defaults
        val buildContributions = settingsContributions + pluginContributions
        val resolution = DefaultsComposer.resolve(buildContributions, GradleLayers.LADDER, authority, registry)
        val defaults = resolution.environment
        if (defaults.errors.isNotEmpty()) {
            problems.evaluationFailure(defaults.errors, pluginSourceMaps + (documentName to parsed.sourceMap))
        }
        surfaceDefaultsWarnings(documentName, parsed, defaults.warnings)

        // 7. Pass 2
        // It evaluates the parse that the fold read, with the rule resolver of the fold; see
        // `DefaultsComposer.resolve`. Its preset resolver lets a nested position of the settings file invoke a preset.
        // The top-level head still resolves against the roots only (`docs/specs/presets-spec.md` §6.2). Pass 1 reads
        // no preset table, and in pass 2 a schema name takes precedence over a preset (§6.1).
        val result = Evaluator.evaluate(
            registry, parsed.file, parsed.sourceMap, defaults,
            defaultsRuleResolver = resolution.ruleResolver,
            presetResolver = resolution.presetResolver(GradleLayers.SETTINGS.label),
        )
        if (result.errors.isNotEmpty()) {
            problems.evaluationFailure(documentName, result.errors, parsed.sourceMap)
        }

        // 8. Store, bind and dispatch
        //
        // TODO: Give `ReactionRegistry.scan` the carriers of every applied plugin, for the pass order of
        // `docs/specs/reaction-dispatch-order.md` §5. Today this filter passes only the carriers that bind a
        // reaction, and a dependency reached only through a plugin that binds none orders no pass.
        val reactionCarriers = carrierSet?.carriers.orEmpty().filter { bindsReactions(it) }
        val reactions =
            if (reactionCarriers.isEmpty()) null else ReactionRegistry.scan(*reactionCarriers.toTypedArray())
        val state = XdlBuildState(
            registry,
            reactions = reactions,
            reactionLoader = if (reactions == null) null else carrierSet?.loader,
            defaults = defaults,
            buildContributions = buildContributions,
            authority = authority,
            presetResolver = resolution.presetResolver(GradleLayers.PROJECT.label),
        )
        host.storeState(settings, state)
        result.definition?.let { definition ->
            bind(settings, definition)
            dispatch(state, settings, definition)
        }

        // 9. Pre-evaluate the projects
        // At `projectsLoaded`, every project descriptor exists, and no project is configured yet.
        settings.gradle.projectsLoaded {
            state.storeProjectConfigurations(preEvaluateProjects(settings, state))
        }
    }

    private fun parseOrFail(documentName: String, source: String): ParseResult.Valid =
        when (val pr = Parser.parse(documentName, source)) {
            is ParseResult.Valid -> pr
            is ParseResult.Invalid -> problems.parseFailure(documentName, pr)
        }

    private fun registryOrFail(assembled: AssemblyResult) =
        when (assembled) {
            is AssemblyResult.Assembled -> assembled.registry
            is AssemblyResult.Failed -> problems.registryFailure(assembled)
        }

    private fun <T> CompletableFuture<T>.joinUnwrapped(): T =
        try { join() } catch (e: CompletionException) { throw e.cause ?: e }

    /**
     * The location of the `plugins` property of the settings body, else of the body, else of the file. It is the place
     * that the author of the build edits for a problem of the applied plugins.
     *
     * Deliberate: it reads the only body of the file, which pass 1 has resolved, and not a body found by the spelling
     * of its head. A head qualified as `xdl.gradle.bootstrap.settings` names the same root.
     */
    private fun settingsPluginsLocation(parsed: ParseResult.Valid): SourceLocation {
        val settingsBody = parsed.file.bodies.singleOrNull()
        val anchorLoc = settingsBody?.properties?.firstOrNull { it.name.name == PLUGINS_PROPERTY }?.loc
            ?: settingsBody?.loc
            ?: parsed.file.loc
        return parsed.sourceMap.resolve(anchorLoc)
    }
    // endregion

    // region Project evaluation
    /**
     * The outcome of the build script of each project of [settings] that has one, by project path, evaluated in
     * parallel ([evaluateProject]). This function reports nothing and configures no project, and [applyProject]
     * replays each outcome.
     */
    private fun preEvaluateProjects(settings: Settings, state: XdlBuildState): Map<String, XdlProjectConfiguration> {
        val targets = ArrayList<ProjectTarget>()
        fun visit(descriptor: ProjectDescriptor) {
            val file = xdlBuildFile(descriptor)
            if (file.isFile) targets += ProjectTarget(descriptor.path, file)
            descriptor.children.forEach(::visit)
        }
        visit(settings.rootProject)
        if (targets.isEmpty()) return emptyMap()
        // The document name is the build file's path (`XdlProjectConfiguration`). A build file that cannot be read gets
        // no outcome, and `applyProject` then evaluates the source that its caller passes, when the project configures.
        return targets.parallelStream()
            .map { target ->
                runCatching { target.file.readText() }.getOrNull()
                    ?.let { source -> target.path to evaluateProject(state, target.file.path, source) }
            }
            .collect(Collectors.toList())
            .filterNotNull()
            .toMap()
    }

    /** The `.gradle.xdl` build script of the project of [descriptor], which does not always exist. */
    private fun xdlBuildFile(descriptor: ProjectDescriptor): File {
        // Gradle sets the build file of each project from its descriptor when it creates the project, before
        // `projectsLoaded`. Unless the descriptor changed since, it names the file of the project here. A distribution
        // resolves it to the `.gradle.xdl` script of the project, also one that a settings plugin renamed through
        // `buildFileName`. Under the harness, the descriptor names the default `build.gradle`, and the script is
        // `BUILD_FILE` in the project directory.
        val resolved = descriptor.buildFile
        return if (resolved.name.endsWith(XDL_BUILD_FILE_SUFFIX)) resolved else File(descriptor.projectDir, BUILD_FILE)
    }

    /** A project whose build script [preEvaluateProjects] evaluates. */
    private class ProjectTarget(val path: String, val file: File)

    /**
     * The outcome of the project script [source], named [documentName], by the pipeline of
     * `platforms/dsl/docs/xdl/gradle-scripting-language.md` §7 ([evaluateProjectOutcome]), as data that [applyProject]
     * replays. It reports nothing and throws nothing. It reads only [state], which is frozen, and the settings
     * evaluation runs it for several projects in parallel ([preEvaluateProjects]).
     */
    private fun evaluateProject(state: XdlBuildState, documentName: String, source: String): XdlProjectConfiguration = try {
        evaluateProjectOutcome(state, documentName, source)
    } catch (failure: Throwable) {
        // Deliberate: an exception does not fail the whole build at `projectsLoaded`. It is the outcome of its source,
        // as a located error is, and `applyProject` rethrows it at the configuration of the project.
        //
        // Deliberate: the replay rethrows the exception, and does not evaluate the source again to throw it again.
        XdlProjectConfiguration(documentName, XdlProjectOutcome.Failed(failure))
    }

    private fun evaluateProjectOutcome(state: XdlBuildState, documentName: String, source: String): XdlProjectConfiguration {
        val parsed = when (val pr = Parser.parse(documentName, source)) {
            is ParseResult.Valid -> pr
            is ParseResult.Invalid -> return XdlProjectConfiguration(documentName, XdlProjectOutcome.ParseFailed(pr))
        }

        parsed.file.bodies.firstOrNull { it.simpleName?.name == "plugins" }?.let { block ->
            return XdlProjectConfiguration(
                documentName,
                XdlProjectOutcome.ProjectLocalPlugins(
                    parsed.sourceMap.resolve(block.loc),
                    "project-local plugins are not supported in v1; declare plugins in settings.plugins",
                ),
            )
        }

        val projectContributions = DefaultsComposer.contributionsFor(
            documentName, parsed.file, state.registry, GradleLayers.PROJECT, GradleLayers.soleAuthor(GradleLayers.PROJECT),
        )
        val defaults: DefaultsEnvironment
        val ruleResolver: DefaultsRuleResolver
        val presetResolver: PresetResolver
        if (projectContributions.isEmpty()) {
            defaults = state.defaults
            ruleResolver = DefaultsComposer.ruleResolver
            presetResolver = state.presetResolver
        } else {
            val resolution = DefaultsComposer.resolve(
                state.buildContributions + projectContributions, GradleLayers.LADDER, state.authority, state.registry,
            )
            // The warnings of this re-fold are not reported, the warning of a poison included
            // (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §7).
            defaults = resolution.environment
            ruleResolver = resolution.ruleResolver
            // Deliberate: the preset resolver is this re-fold's, and not `state.presetResolver`, whose environment does
            // not hold the rules of the project. An invocation merges a preset over the environment of its resolver.
            presetResolver = resolution.presetResolver(GradleLayers.PROJECT.label)
            if (defaults.errors.isNotEmpty()) {
                // The outcome locates these errors with the source map of the project; see the `TODO` at
                // `applyProject`.
                return XdlProjectConfiguration(documentName, XdlProjectOutcome.EvaluationFailed(parsed.sourceMap, defaults.errors))
            }
        }

        val result = Evaluator.evaluate(
            state.registry, parsed.file, parsed.sourceMap, defaults,
            defaultsRuleResolver = ruleResolver, presetResolver = presetResolver,
        )
        if (result.errors.isNotEmpty()) {
            return XdlProjectConfiguration(documentName, XdlProjectOutcome.EvaluationFailed(parsed.sourceMap, result.errors))
        }
        return XdlProjectConfiguration(documentName, XdlProjectOutcome.Evaluated(result.definition))
    }

    /**
     * Applies the evaluation of the project script of [project], in the single pass of
     * `platforms/dsl/docs/xdl/gradle-scripting-language.md` §7. It reports the problems of a failed evaluation, or
     * dispatches the reactions of the project context over the definition. [configuration] is the outcome that the
     * settings evaluation captured at `projectsLoaded`. When it is null, this function evaluates [source], named
     * [documentName]. It rethrows an exception that the evaluation threw, also in a lenient build.
     *
     * TODO: Locate each error of the re-fold of a project's defaults in its own document, as the settings evaluation
     * does for the fold of the build. Today the outcome holds only the source map of the project
     * ([evaluateProjectOutcome]), and this function reports every error under the document name of the project. When
     * the re-fold locates an error in the settings file or in a plugin's defaults, the error shows at a position of
     * the project file.
     *
     * @throws GradleException when the evaluation reports a problem, unless the build is lenient
     *   ([LENIENT_SYNC_PROPERTY]).
     */
    fun applyProject(
        project: Project,
        state: XdlBuildState,
        configuration: XdlProjectConfiguration?,
        documentName: String,
        source: String,
    ) {
        // Deliberate: a captured outcome replays, and this function does not compare it with `source`. Both are reads
        // of the build script of the project, the file that `xdlBuildFile` names. Gradle's build-scoped cache of
        // compiled scripts likewise does not check whether a script changed during the build (gradle/gradle's
        // `BuildScopeInMemoryCachingScriptClassCompiler`).
        val evaluated = configuration ?: evaluateProject(state, documentName, source)
        val lenient = isLenientSync(project)
        when (val outcome = evaluated.outcome) {
            is XdlProjectOutcome.ParseFailed ->
                reportOrThrow(lenient) { problems.parseFailure(evaluated.documentName, outcome.invalid) }
            is XdlProjectOutcome.ProjectLocalPlugins ->
                reportOrThrow(lenient) { problems.projectLocalPluginsFailure(evaluated.documentName, outcome.location, outcome.message) }
            is XdlProjectOutcome.EvaluationFailed ->
                reportOrThrow(lenient) { problems.evaluationFailure(evaluated.documentName, outcome.errors, outcome.sourceMap) }
            is XdlProjectOutcome.Failed -> throw outcome.failure
            is XdlProjectOutcome.Evaluated -> outcome.definition?.let { dispatch(state, project, it) }
        }
    }

    /**
     * Runs [block], a call of [XdlProblems] that reports problems and then throws a [GradleException]. When [lenient]
     * is true, this function catches that exception, and the configuration of the project goes on
     * ([LENIENT_SYNC_PROPERTY]).
     */
    private fun reportOrThrow(lenient: Boolean, block: () -> Nothing) {
        try {
            block()
        } catch (e: GradleException) {
            if (!lenient) throw e
        }
    }

    /**
     * Whether the build of [project] sets [LENIENT_SYNC_PROPERTY] to `true` in its start parameter.
     *
     * Deliberate: it reads the system properties of the start parameter, and not those of the JVM. A daemon runs many
     * builds, and a JVM system property that another channel sets can outlive the build. Gradle sets the system
     * properties of a start parameter in the JVM only while its build runs.
     */
    private fun isLenientSync(project: Project): Boolean =
        project.gradle.startParameter.systemPropertiesArgs[LENIENT_SYNC_PROPERTY] == "true"
    // endregion

    // region Build-level defaults
    /** The document name of the re-hosted defaults and presets of plugin [pluginId], which their diagnostics carry. */
    private fun pluginDefaultsDocumentName(pluginId: String) = "$pluginId (plugin defaults)"

    /**
     * The source of the configuration document that re-hosts the `defaults` and the `presets` slots of
     * [contribution], as properties of one body. Its head is the qualified block name of the bootstrap
     * `PluginDescriptor` (`docs/specs/defaults-as-typed-data.md` §4.2). The slots start on the second line, so that no
     * spelling of the head moves the line or the column of a position in them.
     */
    private fun rehostedCarrierSource(contribution: PluginContribution): String {
        val body = buildString {
            if (contribution.defaults.isNotBlank()) appendLine(contribution.defaults)
            if (contribution.presets.isNotBlank()) appendLine(contribution.presets)
        }
        return "$QUALIFIED_PLUGIN_BLOCK_NAME {\n$body}\n"
    }

    /**
     * Fails the build when the `[String: default]`-typed slot of [parsed], the re-hosted defaults of plugin
     * [pluginId], holds a value that is not a map. [DefaultsComposer.extractPresets] gives no preset for such a value,
     * and leaves its report to the evaluation of the document (`docs/specs/presets-spec.md` §9). That evaluation never
     * runs for a re-hosted document, and this check reports the value instead.
     */
    private fun checkCarrierPresetsAreMap(pluginId: String, documentName: String, parsed: ParseResult.Valid, registry: SchemaRegistry) {
        val body = parsed.file.bodies.firstOrNull() ?: return
        val prop = registry.presetRuleProperty(body) ?: return
        if (prop.value !is MapValue) {
            problems.evaluationFailure(
                documentName,
                listOf(
                    EvalError(
                        loc = prop.value.loc,
                        documentName = documentName,
                        message = "plugin '$pluginId' ships its presets in an unexpected shape for " +
                            "'${prop.name.name}'; rebuild the plugin against the current xdl-gradle-plugin " +
                            "to regenerate its carrier as '${prop.name.name} [ name: Head { … }, … ]'",
                        endLoc = prop.value.endLoc,
                    )
                ),
                parsed.sourceMap,
            )
        }
    }

    /**
     * Logs each warning of [warnings], the warnings of the defaults of the build, at settings time, and reports it
     * through [XdlProblems.poisonWarning], whatever its kind. A poisoned cell gives one of them
     * (`docs/specs/composable-defaults-spec.md` §2). A warning located in the settings file keeps its location. It
     * reports any other at [settingsPluginsLocation], since the author of the build cannot edit the defaults of a
     * plugin.
     */
    private fun surfaceDefaultsWarnings(documentName: String, parsed: ParseResult.Valid, warnings: List<RegistryWarning>) {
        if (warnings.isEmpty()) return
        val pluginsAnchor = settingsPluginsLocation(parsed)
        for (warning in warnings) {
            val location = if (warning.documentName == documentName) parsed.sourceMap.resolve(warning.loc) else pluginsAnchor
            logger.warn("xdl: {}", warning.message)
            problems.poisonWarning(documentName, location, warning.message)
        }
    }

    /**
     * Logs [cycle], a dependency cycle of the applied plugins ([GradleLayers.pluginCycle]), and reports it at
     * [settingsPluginsLocation].
     */
    private fun surfacePluginCycleWarning(documentName: String, parsed: ParseResult.Valid, cycle: List<String>) {
        val message = "plugin dependency cycle: ${cycle.joinToString(" → ")}; these applied plugins " +
            "cyclically depend, so their defaults override order is undefined (they are treated as peers)"
        logger.warn("xdl: {}", message)
        problems.pluginCycleWarning(documentName, settingsPluginsLocation(parsed), message)
    }
    // endregion

    // region Settings binding
    /** Binds the `pluginManagement` of [root], the definition of pass 1, to [settings]. */
    private fun bindPluginManagement(settings: Settings, root: ConfigurationNode) {
        root.findField(PLUGIN_MANAGEMENT_PROPERTY).ifPresent { management ->
            management.findField("repositories").ifPresent { repositories ->
                configureRepositories(settings, repositories)
            }
            management.findField("includedBuilds").ifPresent { builds ->
                includePluginBuilds(settings, builds)
            }
        }
    }

    /** Includes the builds of [builds], the `pluginManagement.includedBuilds` of [settings], as its plugin builds. */
    private fun includePluginBuilds(settings: Settings, builds: ConfigurationNode) {
        val paths = builds.asList { it.asString() }
        if (paths.isEmpty()) return
        settings.pluginManagement { spec ->
            for (path in paths) spec.includeBuild(path)
        }
    }

    /** Adds [repositories], the `pluginManagement.repositories` of [settings], to its plugin repositories. */
    private fun configureRepositories(settings: Settings, repositories: ConfigurationNode) {
        val notations = repositories.asList { it }
        if (notations.isEmpty()) return
        settings.pluginManagement { spec ->
            spec.repositories { handler -> addRepositories(handler, notations) }
        }
    }

    /**
     * Adds [repositories], the `dependencyResolutionManagement.repositories` of [settings], to the repositories of
     * its projects. It keeps Gradle's default mode, as `DependencyResolutionManagement` in `settings-bootstrap.xdls`
     * states.
     */
    private fun configureDependencyResolutionRepositories(settings: Settings, repositories: ConfigurationNode) {
        val notations = repositories.asList { it }
        if (notations.isEmpty()) return
        settings.dependencyResolutionManagement { management ->
            management.repositories { handler -> addRepositories(handler, notations) }
        }
    }

    /**
     * Adds to [handler] the repository of each of [notations], values of `RepositoryNotation` in
     * `settings-bootstrap.xdls`.
     */
    private fun addRepositories(handler: RepositoryHandler, notations: List<ConfigurationNode>) {
        for (notation in notations) {
            when (val branch = notation.resolvedBranch()) {
                "BuiltinRepository" -> when (val symbol = notation.asString()) {
                    "gradlePluginPortal" -> handler.gradlePluginPortal()
                    "mavenCentral" -> handler.mavenCentral()
                    else -> error("unhandled builtin repository :$symbol")
                }
                "String" -> handler.maven { it.setUrl(notation.asString()) }
                else -> error("unhandled repository notation branch '$branch'")
            }
        }
    }

    /**
     * The version of the Kotlin DSL plugins for the running Gradle, which the `embedded-kotlin` accessor of the Kotlin
     * DSL requests.
     *
     * Deliberate: it reads `expectedKotlinDslPluginsVersion` of Gradle's Kotlin DSL by reflection, and not directly.
     * The package of that property, `org.gradle.kotlin.dsl.support`, is not in `gradleApi()`, while its jar is on the
     * runtime classpath of the distribution, which loads this provider.
     */
    private fun expectedKotlinDslPluginsVersion(): String =
        Class.forName("org.gradle.kotlin.dsl.support.KotlinDslPluginsKt")
            .getMethod("getExpectedKotlinDslPluginsVersion")
            .invoke(null) as String

    private fun toPluginRequest(request: ConfigurationNode): PluginRequestInternal {
        var id = request.field("id").asString()
        var version = request.findField("version").map { it.asString() }.orElse(null)
        // The `embedded-kotlin` alias requests what the accessor of that name in the Kotlin DSL requests, and a version
        // written in the request takes precedence. `apply` keeps the value written. See
        // `platforms/dsl/docs/xdl/builtin-ecosystem-schemas.md`,
        // "Module shape — a published lib plus a distribution-only carrier".
        if (id == EMBEDDED_KOTLIN_ALIAS) {
            id = EMBEDDED_KOTLIN_PLUGIN_ID
            version = version ?: expectedKotlinDslPluginsVersion()
        }
        return DefaultPluginRequest(
            DefaultPluginId.unvalidated(id),
            request.field("apply").asBool(),
            PluginRequestInternal.Origin.OTHER,
            SETTINGS_FILE,
            null,
            version,
            null,
            null,
            null,
        )
    }

    private fun bind(settings: Settings, definition: EffectiveDefinition) {
        val root = EffectiveValueNode(definition.record)
        root.findField("dependencyResolutionManagement").ifPresent { management ->
            management.findField("repositories").ifPresent { repositories ->
                configureDependencyResolutionRepositories(settings, repositories)
            }
        }
        root.findField("rootProject").ifPresent { rootProject ->
            settings.rootProject.name = rootProject.field("name").asString()
        }
        root.findField("include").ifPresent { include ->
            for (path in include.asList { it.asString() }) {
                settings.include(path)
            }
        }
    }
    // endregion

    companion object {
        // region Constants
        const val SETTINGS_FILE = "settings.gradle.xdl"
        const val BUILD_FILE = "build.gradle.xdl"

        /** The Maven repository embedded in the distribution image, relative to the Gradle home. */
        private const val DISTRIBUTION_REPOSITORY_DIR = "repo"

        private const val BUILTIN_ECOSYSTEM_GROUP = "org.gradle"

        /**
         * The prefix of the names of the built-in ecosystem libraries, which the pin and the repository filter match.
         * The modules of the integration itself, `gradle-xdl-api`, `gradle-xdl-runtime`, `gradle-xdl-provider` and
         * `gradle-xdl-plugins`, have it too. They ship in the distribution's `lib/` and `lib/plugins/`, and are neither
         * published nor named by the published metadata of a library, so neither core plugin resolution nor a published
         * plugin requests them.
         */
        private const val BUILTIN_ECOSYSTEM_MODULE_PREFIX = "gradle-xdl-"

        /** The reason that the resolution result records for a library that [pinBuiltinEcosystemLibraries] pins. */
        const val BUILTIN_ECOSYSTEM_PIN_REASON = "built-in XDL ecosystem libraries are pinned to the running Gradle distribution"

        /**
         * The system property under which the problems of a project script do not fail the configuration of its
         * project. [applyProject] reports them, and the configuration goes on ([reportOrThrow]). A Gradle invocation
         * sets it to `true` in its start parameter ([isLenientSync]). A failure of the settings evaluation still
         * fails the build.
         *
         * It is for a build that the Tooling API runs only for models that read nothing of a project evaluation. A
         * model request configures the project it targets. Without the property, the problems of a project, such as
         * a poisoned defaults cell that an instance reaches, fail the request for the whole build.
         */
        const val LENIENT_SYNC_PROPERTY = "xdl.sync.lenient"

        /** The suffix of the name of a build file that a distribution routes to [XdlScriptPluginFactory]. */
        private const val XDL_BUILD_FILE_SUFFIX = ".gradle.xdl"

        private const val PLUGIN_MANAGEMENT_PROPERTY = "pluginManagement"
        private const val PLUGINS_PROPERTY = "plugins"
        private val PASS1_PROPERTIES = setOf(PLUGIN_MANAGEMENT_PROPERTY, PLUGINS_PROPERTY)

        /** The block name of the bootstrap `PluginDescriptor` root, qualified by the bootstrap package. */
        private const val QUALIFIED_PLUGIN_BLOCK_NAME = "${BootstrapSchemas.PACKAGE}.plugin"

        private const val IMPLEMENTATION_CLASS_PROPERTY = "implementation-class"
        private const val EMBEDDED_KOTLIN_ALIAS = "embedded-kotlin"
        private const val EMBEDDED_KOTLIN_PLUGIN_ID = "org.gradle.kotlin.embedded-kotlin"
        // endregion

        private val logger = Logging.getLogger(XdlApply::class.java)

        /**
         * [state], which the settings evaluation stored for the project scripts of the build
         * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §7).
         *
         * @throws GradleException when [state] is null, as in a build whose settings script is not a
         *   `settings.gradle.xdl`.
         */
        fun requireState(state: XdlBuildState?, documentName: String): XdlBuildState =
            state ?: throw GradleException(
                "$documentName: a build.gradle.xdl requires the build's settings to be a " +
                    "settings.gradle.xdl (the schema registry is assembled at settings time)"
            )

        // region Reaction dispatch
        /** Whether [carrier] binds a reaction, through `@BindReaction` or its container `@BindReactions`. */
        private fun bindsReactions(carrier: Class<*>): Boolean =
            carrier.getAnnotationsByType(BindReaction::class.java).isNotEmpty()

        /**
         * Fires the reactions of [state] that accept [context] over [definition], and logs a warning for an activation
         * that no reaction handles, when [XdlBuildState.shouldWarnUnhandled] allows it. It does nothing when [state]
         * holds no reactions, as in a build whose carriers bind none.
         *
         * It builds a [ReflectiveFacadeBinder] for each dispatch, whose caches then last one dispatch
         * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.3).
         *
         * @throws IllegalStateException when [state] holds reactions and [context] is neither a `Settings` nor a
         *   `Project`.
         */
        fun dispatch(state: XdlBuildState, context: Any, definition: EffectiveDefinition) {
            val reactions = state.reactions ?: return
            val loader = state.reactionLoader ?: return
            val providers = when (context) {
                is Settings -> context.providers
                is Project -> context.providers
                else -> error("unsupported reaction context ${context::class.java.name}")
            }
            ReactionDispatcher(reactions, ReflectiveFacadeBinder(providers, loader)) { qname, ctx ->
                if (state.shouldWarnUnhandled(qname, ctx)) {
                    logger.warn("xdl: no reaction handles the activation of '{}' in this context", qname)
                }
            }.dispatch(context, definition)
        }
        // endregion
    }
}
