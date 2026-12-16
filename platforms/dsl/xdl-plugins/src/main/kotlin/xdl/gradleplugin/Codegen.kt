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

package xdl.gradleplugin

import xdl.data.ParseResult as DataParseResult
import xdl.data.Parser as DataParser
import xdl.data.ast.ConfigFile
import xdl.data.ast.NamedBlock
import xdl.data.ast.StringValue
import xdl.classpath.PluginDescriptorDoc
import xdl.conventions.JavaNames
import xdl.defaults.AuthorityOrder
import xdl.defaults.ContributorId
import xdl.defaults.DefaultsComposer
import xdl.defaults.DefaultsResolution
import xdl.defaults.PresetInput
import xdl.defaults.Layers
import xdl.defaults.LayerId
import xdl.defaults.presetNamesOf
import xdl.defaults.presetVisibilityViolations
import xdl.eval.DefaultsEnvironment
import xdl.eval.DiagnosticCodes
import xdl.eval.DidYouMean
import xdl.eval.EvalError
import xdl.eval.Evaluator
import xdl.eval.NamedSchema
import xdl.eval.ParsedNamedSchema
import xdl.eval.QName
import xdl.eval.RegistryBuildResult
import xdl.eval.ResolvedRoot
import xdl.eval.SchemaRegistry
import xdl.eval.XdlsDocResolver
import xdl.gradle.BootstrapSchemas
import xdl.gradleplugin.internal.CarrierGenerator
import xdl.gradleplugin.internal.CarrierNaming
import xdl.gradleplugin.internal.JavaGenerator
import xdl.gradleplugin.internal.PluginDescriptor
import xdl.gradleplugin.internal.SchemaUniverse
import xdl.schema.ParseResult
import xdl.schema.Parser
import xdl.schema.ast.RootDecl
import xdl.schema.ast.packageParts
import xdl.text.SourceMap
import xdl.text.locationPrefix

/**
 * The code generation of a plugin's build. [generate] is a pure function, which reads the texts of the schemas and of
 * the plugin descriptors ([PluginDescriptor]). It returns in memory the Java files of the schemas and the carriers of
 * the descriptors ([CarrierGenerator]). [CodegenFiles] reads the input files and writes the output.
 */
object Codegen {
    /**
     * The Java files of the source set [schemas] and the carriers of the descriptors of [configs], with the warnings of
     * the source set.
     *
     * - [schemas] are the schemas of the plugin's project, from which this function generates the Java files.
     * - [importedSchemas] is the library set. Its schemas join the registry, and a reference of the source set can
     *   name their declarations, but this function generates no file from them. The generated Java refers to their
     *   facades, which the caller puts on its compile classpath.
     * - [configs] maps the document name of each descriptor of the plugin's project, `<plugin-id>.xdl`, to its text.
     * - [classpathPluginIds] are the plugin ids of the dependency classpath, which the `plugins` list of a descriptor
     *   can name.
     * - [dependencyDescriptorDocs] are the packed descriptors of the dependency classpath, declared or not. This
     *   function checks a descriptor against those of the plugins that the descriptor declares
     *   (`docs/specs/presets-spec.md` §15.1); see [generateCarriers].
     *
     * TODO: Report a carrier class that two descriptors of [configs] share as a located [CodegenException], with
     * advice for every merge of [CarrierNaming.carrierSimpleName]. Today it throws an unlocated
     * `IllegalStateException`. Its advice, to make the ids differ by more than a separator, does not fit ids that
     * differ in case.
     *
     * @throws CodegenException when it refuses the input, at the text that causes the refusal:
     * - a schema of [schemas] or [importedSchemas] does not parse;
     * - the registry build fails, for example on two declarations of one name or on an unresolved reference;
     * - a descriptor of [configs] does not parse, or fails its checks ([generateCarriers]);
     * - a schema that the language accepts has a form that Java cannot express ([JavaGenerator]):
     *   - a package segment that Java refuses;
     *   - a qualified name whose first segment a type in scope captures;
     *   - a name that a generated nested type shadows, with no other spelling left;
     *   - a branch whose wrapper record would have the Java name of its union;
     *   - two members of a `Symbol` set refinement that map to one enum constant;
     * - a root of [schemas] has the block name of a bootstrap root ([checkBootstrapBlockNamesAreFree]);
     * - a facade would have the path of a carrier ([checkCarrierPathsAreFree]).
     * @throws IllegalStateException when two descriptors of [configs] have ids that map to one carrier class.
     */
    fun generate(
        schemas: List<NamedSchema>,
        importedSchemas: List<NamedSchema> = emptyList(),
        configs: Map<String, String> = emptyMap(),
        classpathPluginIds: Set<String> = emptySet(),
        dependencyDescriptorDocs: List<PluginDescriptorDoc> = emptyList(),
    ): CodegenOutput {
        val parsedSourceFiles = schemas.map { parseSchema(it) }
        val parsedImportedFiles = importedSchemas.map { parseSchema(it) }
        val universe = SchemaUniverse.build(parsedSourceFiles)
        val lookupUniverse = if (parsedImportedFiles.isEmpty()) universe
            else SchemaUniverse.build(parsedSourceFiles + parsedImportedFiles)

        // Deliberate: this function builds the registry from the files parsed above, and not from the texts with
        // `SchemaRegistry.build`, which would parse every schema a second time.
        val buildResult = SchemaRegistry.buildFromParsed(
            (parsedSourceFiles + parsedImportedFiles).map { ParsedNamedSchema(it.documentName, it.file, it.sourceMap) }
        )
        val registry = when (buildResult) {
            is RegistryBuildResult.Built -> buildResult.registry
            is RegistryBuildResult.Errors -> {
                val first = buildResult.errors.first()
                throw CodegenException(
                    documentName = first.documentName,
                    loc = first.loc,
                    sourceMap = buildResult.schemaSourceMaps[first.documentName],
                    message = first.message,
                )
            }
        }
        // Before `generateCarriers`; see `checkBootstrapBlockNamesAreFree`.
        checkBootstrapBlockNamesAreFree(registry, parsedSourceFiles)

        val carrierFiles = generateCarriers(registry, configs, classpathPluginIds, dependencyDescriptorDocs)

        val javaOutput = JavaGenerator.generate(universe, lookupUniverse, registry)
        checkCarrierPathsAreFree(javaOutput, carrierFiles)
        // Deliberate: the output holds no manifest that maps a qname to the class of its facade. See
        // `docs/specs/conventions-charter.md` §3.1.
        return CodegenOutput(
            javaFiles = javaOutput.files + carrierFiles,
            facadeCount = javaOutput.facadeCount,
            warnings = docReferenceWarnings(registry, parsedSourceFiles) + sharedBlockNameWarnings(registry, parsedSourceFiles),
        )
    }

    private fun parseSchema(schema: NamedSchema): ParsedSchema =
        when (val result = Parser.parse(schema.documentName, schema.source)) {
            is ParseResult.Valid -> ParsedSchema(schema.documentName, result.file, result.sourceMap)
            is ParseResult.Invalid -> throw CodegenException(
                documentName = schema.documentName,
                loc = result.errors.first().loc,
                sourceMap = result.sourceMap,
                message = result.errors.first().message,
            )
        }

    // region Source-set refusals
    /**
     * Refuses a root of the source set whose block name a bootstrap root declares too, at its block name. The language
     * accepts such a schema, and a bare top-level head or rule head written as the block name is then ambiguous
     * (`docs/specs/root-block-names.md` §6.1). A consuming build writes the block names of the bootstrap bare, as
     * `settings { … }` in its settings file and `plugin { … }` in each plugin descriptor. The plugin's author cannot
     * qualify those heads for it.
     *
     * It runs before [generateCarriers], since the descriptors of the plugin are headed `plugin { … }` too. The
     * evaluation of a descriptor would report the ambiguity of its head, and not this reason.
     *
     * Deliberate: it reads the roots of the bootstrap from [registry], and not from a fixed list, so that it follows
     * the bootstrap. A universe without the bootstrap reserves no block name.
     */
    @Suppress("LoopWithTooManyJumpStatements") // Each `continue` skips a declaration that takes no bootstrap block name.
    private fun checkBootstrapBlockNamesAreFree(registry: SchemaRegistry, parsed: List<ParsedSchema>) {
        for (file in parsed) {
            val pkg = file.file.packageParts
            for (decl in file.file.decls) {
                if (decl !is RootDecl) continue
                val blockName = decl.root.blockName
                val own = QName(pkg + decl.name.name)
                val bootstrap = registry.rootsWithBlockName(blockName.name).firstOrNull {
                    it.qname != own && it.qname.parts.dropLast(1) == BOOTSTRAP_PACKAGE
                } ?: continue
                throw CodegenException(
                    file.documentName, blockName.loc, file.sourceMap,
                    "block name '${blockName.name}' is the Gradle bootstrap's ('${bootstrap.qname}'); every " +
                        "consuming build writes it, so a plugin root must choose another block name",
                )
            }
        }
    }

    private val BOOTSTRAP_PACKAGE = BootstrapSchemas.PACKAGE.split('.')

    /**
     * Refuses a facade whose path a carrier has. A schema can declare a type in [CarrierNaming.PACKAGE], since nothing
     * in the language reserves the package. Without the check, the carrier would replace the facade in the output,
     * which merges `javaOutput.files + carrierFiles`, and [CodegenOutput.facadeCount] would still count the facade.
     *
     * Deliberate: it refuses the facade, and does not rename the carrier. The name of a carrier is a function of its
     * plugin id, which the file name of the descriptor gives.
     *
     * Deliberate: it locates the error at the declaration of the facade's type, and not at the generated path, which
     * the author did not write.
     */
    private fun checkCarrierPathsAreFree(javaOutput: JavaGenerator.Output, carrierFiles: Map<String, String>) {
        if (carrierFiles.isEmpty()) return
        for ((path, entry) in javaOutput.declarations) {
            if (path !in carrierFiles) continue
            val name = entry.decl.name.name
            throw CodegenException(
                entry.origin.documentName, entry.decl.name.loc, entry.origin.sourceMap,
                "the facade for '$name' would be written to '$path', where a generated plugin carrier " +
                    "already is; package '${CarrierNaming.PACKAGE}' is reserved for the carriers codegen " +
                    "generates from each '<plugin-id>.xdl' descriptor — declare '$name' in another package",
            )
        }
    }
    // endregion

    // region Source-set warnings
    /**
     * The warnings of the doc references of the source set that resolve to nothing or to several declarations
     * (`docs/specs/xdls-doc-references.md` §3), in the form of [CodegenOutput.warnings]. The message of each is
     * [XdlsDocResolver]'s, which the other tools of §5 report too.
     *
     * Deliberate: such a reference is a warning, and not a [CodegenException], so that a mistake in a doc does not fail
     * the plugin's build (§5).
     *
     * It reads only the source set, from which codegen generates the facades.
     */
    private fun docReferenceWarnings(registry: SchemaRegistry, parsed: List<ParsedSchema>): List<String> {
        val resolver = XdlsDocResolver(registry)
        return parsed.flatMap { file ->
            resolver.warningsFor(file.documentName, file.file, file.sourceMap)
                .map { locatedMessage(it.documentName, it.loc, file.sourceMap, it.message) }
        }
    }

    /**
     * The warnings of the registry at the roots of the source set whose block name another root declares too
     * ([DiagnosticCodes.W_ROOT_BLOCK_NAME_SHARED]), in the form of [CodegenOutput.warnings]. As
     * [docReferenceWarnings], it leaves out the library set.
     */
    private fun sharedBlockNameWarnings(registry: SchemaRegistry, parsed: List<ParsedSchema>): List<String> {
        val sourceMaps = parsed.associate { it.documentName to it.sourceMap }
        return registry.warnings()
            .filter { it.code == DiagnosticCodes.W_ROOT_BLOCK_NAME_SHARED }
            .mapNotNull { w ->
                sourceMaps[w.documentName]?.let { sm -> locatedMessage(w.documentName, w.loc, sm, w.message) }
            }
    }
    // endregion

    // region Plugin descriptors
    /**
     * The only layer of a composition at the plugin's build, whose only contributors are plugin descriptors. A message
     * of the composition can name it by its label, the label of the plugin layer of the ladder of layers
     * (`docs/specs/composable-defaults-spec.md` §2).
     */
    private val PLUGIN_LAYER = LayerId("plugin")

    /**
     * The carriers of the descriptors of [configs], by path, after the checks of each descriptor. It checks a
     * descriptor against [registry], and against the descriptors of the plugins that the descriptor can declare. These
     * are the plugins of the dependency classpath, [classpathPluginIds] and [dependencyDescriptorDocs], and the other
     * descriptors of [configs], its siblings (`docs/specs/presets-spec.md` §15.1). A sibling replaces a dependency of
     * the same id.
     *
     * The checks of a descriptor put their errors in one pool:
     *
     * - its evaluation against [registry], which reports, for example, an unknown host root or a slot of a wrong type;
     * - the visibility of the presets that its named rules reference ([checkPresetVisibility]);
     * - its `plugins` list ([checkDeclaredIds]);
     * - its class references ([classRefErrors]);
     * - the composition of its defaults with those of the plugins that its `plugins` list reaches
     *   ([composeDefaults], [declaredClosure]). The composition reports the errors of their descriptors too, each in
     *   its document.
     *
     * It checks the descriptors in the order of [configs], and throws for the first whose pool holds an error. It
     * throws a [CodegenException] for the error of the pool with the smallest offset, located in its document. It
     * compares the offsets of errors of different documents as plain numbers. At an equal offset, it throws the error
     * of the check that comes first in the list above. Of two errors of one check, it throws the first that the check
     * returns.
     *
     * Deliberate: each check returns its errors, and none throws, so that the pool orders their errors by offset
     * whichever check finds them.
     */
    private fun generateCarriers(
        registry: SchemaRegistry,
        configs: Map<String, String>,
        classpathPluginIds: Set<String>,
        dependencyDescriptorDocs: List<PluginDescriptorDoc>,
    ): Map<String, String> {
        val carriers = LinkedHashMap<String, String>()
        // Every document of this call is a descriptor; see `PluginDescriptor.host`.
        val descriptorHost = PluginDescriptor.host(registry)
        val dependencyDocs = parseDependencyDocs(dependencyDescriptorDocs, registry, descriptorHost)
        val ownDocs = parseOwnConfigs(configs, registry, descriptorHost)

        for ((documentName, source) in configs) {
            val own = ownDocs.getValue(documentName)
            val pluginId = own.pluginId

            // `Evaluator.evaluate` takes no document name, and names the document of each error `config`. The errors
            // get the name of the descriptor here, as each error of the composition has the name of its document.
            val structuralErrors = Evaluator.evaluate(
                registry, own.file, own.sourceMap,
                DefaultsEnvironment.EMPTY, DefaultsComposer.ruleResolver,
            ).errors.map { it.copy(documentName = documentName) }

            val declaredPlugins = own.declaredIds

            // The siblings come last, so that a sibling replaces a dependency of the same id.
            val siblingDocs = ownDocs.values.filter { it.pluginId != pluginId }.associateBy { it.pluginId }
            val allDocs = dependencyDocs + siblingDocs

            val ownPresetInputs = own.presetInputs
            val visibilityErrors = checkPresetVisibility(documentName, pluginId, ownPresetInputs, declaredPlugins, allDocs, registry)

            val closureDocs = declaredClosure(declaredPlugins.map { it.value }, allDocs)
                .mapNotNull { allDocs[it] } // a declared plugin with no descriptor, such as one with only reactions
            val composedDocs = listOf(own) + closureDocs
            val resolution = composeDefaults(composedDocs, registry, descriptorHost)
            // When the referenced preset is outside the composed plugins, the composition reports an error of its own
            // at the site of a visibility error. The reference does not resolve in the composition either. The pool
            // drops that error, so that the visibility error, which names the plugin to declare, is the only error at
            // its site.
            val visibilitySites = visibilityErrors.mapTo(HashSet()) { it.documentName to it.loc }
            val survivingResolveErrors = resolution.environment.errors.filterNot { (it.documentName to it.loc) in visibilitySites }

            val validIds = classpathPluginIds + siblingDocs.keys
            val declaredIdErrors = checkDeclaredIds(documentName, pluginId, declaredPlugins, validIds)

            val pool = structuralErrors + visibilityErrors + declaredIdErrors +
                classRefErrors(documentName, PluginDescriptor.body(own.file)) + survivingResolveErrors
            // Deliberate: codegen does not report the warnings of the composition, such as the warning of a conflict
            // or of a reference cycle (`docs/specs/presets-spec.md` §5.1 and §14). This composition runs in the world
            // of the plugin, and a consuming build composes these descriptors again in its world (§15).
            if (pool.isNotEmpty()) {
                val first = pool.minBy { it.loc }
                // The exception locates an error of the descriptor of a dependency or of a sibling in that descriptor.
                val sourceMapsByDoc = composedDocs.associate { it.documentName to it.sourceMap }
                throw CodegenException(first.documentName, first.loc, sourceMapsByDoc[first.documentName] ?: own.sourceMap, first.message)
            }

            val dependsOn = declaredPlugins.map { it.value }.sorted()
            val carrier = CarrierGenerator.generate(pluginId, own.file, source, dependsOn, registry)
            // Without the check, a second descriptor whose id maps to the same carrier class would replace the
            // first carrier. See the `TODO` of `generate`.
            check(!carriers.containsKey(carrier.path)) {
                "two plugins generate the same carrier class '${carrier.path}'; their ids collide " +
                    "under carrier naming — rename one so the ids differ by more than a separator"
            }
            carriers[carrier.path] = carrier.source
        }
        return carriers
    }

    /**
     * The defaults resolution of [docs] at [PLUGIN_LAYER]. Each descriptor contributes as its plugin, and the
     * `plugins` lists of [docs] order the authority of the plugins ([AuthorityOrder.reachability]).
     */
    private fun composeDefaults(
        docs: List<ParsedConfigDoc>,
        registry: SchemaRegistry,
        host: ResolvedRoot?,
    ): DefaultsResolution {
        val contributions = docs.flatMap {
            DefaultsComposer.contributionsFor(
                it.documentName, it.file, registry, PLUGIN_LAYER, ContributorId(it.pluginId), host,
            )
        }
        val dependsOnGraph = docs.associate { doc ->
            ContributorId(doc.pluginId) to doc.declaredIds.mapTo(LinkedHashSet()) { ContributorId(it.value) }
        }
        return DefaultsComposer.resolve(
            contributions, Layers.single(PLUGIN_LAYER), AuthorityOrder.reachability(dependsOnGraph), registry,
        )
    }

    /**
     * The errors of [declaredPlugins], the `plugins` list of the descriptor of [pluginId], at an element that names
     * [pluginId] or one outside [validIds].
     */
    private fun checkDeclaredIds(
        documentName: String,
        pluginId: String,
        declaredPlugins: List<StringValue>,
        validIds: Set<String>,
    ): List<EvalError> = declaredPlugins.mapNotNull { declared ->
        when (declared.value) {
            pluginId -> EvalError(
                loc = declared.loc, documentName = documentName,
                message = "plugin '${declared.value}' cannot declare itself",
            )
            !in validIds -> EvalError(
                loc = declared.loc, documentName = documentName,
                message = "plugin id '${declared.value}' does not resolve on this plugin's dependency " +
                    "classpath or its sibling configs" + (DidYouMean.suggest(declared.value, validIds) ?: ""),
            )
            else -> null
        }
    }

    /**
     * A parsed descriptor, of a dependency ([parseDependencyDocs]) or of the plugin's project ([parseOwnConfigs]), with
     * what the checks of [generateCarriers] read of it. A call of [generateCarriers] parses each descriptor once, for
     * all the descriptors that read it.
     */
    private class ParsedConfigDoc(
        val pluginId: String,
        val documentName: String,
        parsed: DataParseResult.Valid,
        registry: SchemaRegistry,
        host: ResolvedRoot?,
    ) {
        val file: ConfigFile = parsed.file
        val sourceMap: SourceMap = parsed.sourceMap
        /**
         * The named rules of the descriptor, read against the descriptor host ([PluginDescriptor.host]). The class
         * extracts them once, since the visibility check of each descriptor of the project reads the named rules of
         * every descriptor ([checkPresetVisibility]).
         */
        val presetInputs: List<PresetInput> = DefaultsComposer.extractPresets(documentName, file, registry, host)
        /** The `plugins` list of the descriptor. */
        val declaredIds: List<StringValue> = PluginDescriptor.declaredPluginIds(PluginDescriptor.body(file))
    }

    /**
     * The descriptors of [docs] that parse, by plugin id.
     *
     * Deliberate: of several descriptors of one plugin id, it keeps the first of [docs] that parses, in the order of
     * the classpath, and reports no error. The plugin ids of the classpath, `classpathPluginIds` of [generate], do not
     * tell the jars of one id apart either.
     *
     * Deliberate: it skips a descriptor that does not parse, and does not fail the plugin's build. The build of the
     * dependency checks its descriptor, and the plugin's build cannot repair it.
     */
    @Suppress("LoopWithTooManyJumpStatements") // Each `continue` skips a descriptor that the doc comment says to skip.
    private fun parseDependencyDocs(
        docs: List<PluginDescriptorDoc>,
        registry: SchemaRegistry,
        host: ResolvedRoot?,
    ): Map<String, ParsedConfigDoc> {
        val out = LinkedHashMap<String, ParsedConfigDoc>()
        for (doc in docs) {
            if (doc.pluginId in out) continue
            val parsed = DataParser.parse(doc.documentName, doc.source) as? DataParseResult.Valid ?: continue
            out[doc.pluginId] = ParsedConfigDoc(doc.pluginId, doc.documentName, parsed, registry, host)
        }
        return out
    }

    /**
     * The descriptors of [configs], by document name. For a descriptor that does not parse, it throws a
     * [CodegenException], since it is the plugin's own text, unlike a dependency's ([parseDependencyDocs]).
     */
    private fun parseOwnConfigs(
        configs: Map<String, String>,
        registry: SchemaRegistry,
        host: ResolvedRoot?,
    ): Map<String, ParsedConfigDoc> {
        val out = LinkedHashMap<String, ParsedConfigDoc>()
        for ((documentName, source) in configs) {
            val parsed = when (val r = DataParser.parse(documentName, source)) {
                is DataParseResult.Valid -> r
                is DataParseResult.Invalid -> {
                    val e = r.errors.first()
                    throw CodegenException(documentName, e.loc, r.sourceMap, e.message)
                }
            }
            val pluginId = PluginDescriptor.pluginIdOf(documentName)
            out[documentName] = ParsedConfigDoc(pluginId, documentName, parsed, registry, host)
        }
        return out
    }

    /**
     * The plugins of [directIds], with the plugins that their `plugins` lists in [docs] declare, transitively. The
     * composition of a descriptor folds the defaults of all of them, since a consuming build applies them all with the
     * plugin (`docs/specs/presets-spec.md` §15.1). [docs] holds the dependencies and the siblings, and a chain can
     * pass through both. A declared plugin with no descriptor, such as one with only reactions, declares no plugin.
     */
    private fun declaredClosure(directIds: List<String>, docs: Map<String, ParsedConfigDoc>): Set<String> {
        val closure = LinkedHashSet<String>()
        val queue = ArrayDeque(directIds)
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (!closure.add(id)) continue
            docs[id]?.declaredIds?.forEach { queue.addLast(it.value) }
        }
        return closure
    }

    /**
     * The errors of the references of [ownPresetInputs], the named rules of the descriptor of [pluginId], to presets
     * that the plugin may not reference ([presetVisibilityViolations]). The plugin may reference its own presets and
     * those of the plugins of [declaredPlugins], a sibling or a dependency (`docs/specs/presets-spec.md` §15.1). The
     * error of a preset that a plugin of [docs] defines names that plugin.
     */
    private fun checkPresetVisibility(
        documentName: String,
        pluginId: String,
        ownPresetInputs: List<PresetInput>,
        declaredPlugins: List<StringValue>,
        docs: Map<String, ParsedConfigDoc>,
        registry: SchemaRegistry,
    ): List<EvalError> {
        val ownNames = presetNamesOf(ownPresetInputs)
        val ownerByName = LinkedHashMap<String, String>()
        ownNames.forEach { ownerByName.putIfAbsent(it, pluginId) }
        for (dep in docs.values) {
            for (name in presetNamesOf(dep.presetInputs)) ownerByName.putIfAbsent(name, dep.pluginId)
        }
        val allowed = LinkedHashSet(ownNames)
        for (declared in declaredPlugins) {
            docs[declared.value]?.let { allowed += presetNamesOf(it.presetInputs) }
        }
        return presetVisibilityViolations(documentName, ownPresetInputs, allowed, ownerByName, registry)
    }

    /**
     * The errors of the class references of [pluginBody] that Java cannot spell, in `implementationClass` and in each
     * element of `reactions`. [JavaNames.classRefProblem] gives the sentence of each.
     *
     * The plugin's build is the last place to refuse a reference such as `:my-plugin.Foo`. Past it, javac reads a
     * `reactions` element in a carrier, as `@BindReaction(<ref>.class)`, and a consuming build cannot load the
     * `implementationClass`.
     */
    private fun classRefErrors(documentName: String, pluginBody: NamedBlock?): List<EvalError> {
        val refs = listOfNotNull(PluginDescriptor.implementationClassRef(pluginBody)) +
            PluginDescriptor.reactionRefs(pluginBody)
        return refs.mapNotNull { ref ->
            JavaNames.classRefProblem(ref.value)?.let {
                EvalError(loc = ref.loc, endLoc = ref.endLoc, documentName = documentName, message = it)
            }
        }
    }
    // endregion
}

/** The output of one [Codegen.generate] call, in memory, for its caller to write and to report. */
data class CodegenOutput(
    /**
     * The Java files by path, such as `org/example/Foo.java`: one for each schema type that generates one
     * ([JavaGenerator]), and a carrier for each descriptor ([CarrierGenerator]).
     */
    val javaFiles: Map<String, String>,
    /** The number of the types generated from the schemas, one file each, which leaves out the carriers. */
    val facadeCount: Int,
    /**
     * The warnings of the source set, each a `documentName:line:column:message` line, as the message of a
     * [CodegenException] is. They name the doc references that do not resolve (`docs/specs/xdls-doc-references.md`
     * §3), then the roots whose block name another root of the universe declares too. The caller's report is the only
     * report of a warning, since codegen does not fail on it.
     */
    val warnings: List<String> = emptyList(),
)

/**
 * The refusal of [Codegen.generate], located in a document of its input. Its message is
 * `documentName:line:column:message`, or `documentName:?:?:message` when it has no source map ([locationPrefix]).
 */
class CodegenException internal constructor(
    val documentName: String,
    val loc: Int,
    private val sourceMap: SourceMap?,
    message: String,
) : RuntimeException(locatedMessage(documentName, loc, sourceMap, message))

private fun locatedMessage(documentName: String, loc: Int, sourceMap: SourceMap?, message: String): String =
    "${locationPrefix(documentName, sourceMap?.resolve(loc))}:$message"

/** A schema of the source set or of the library set, which [Codegen.generate] parses once for all its steps. */
internal data class ParsedSchema(
    val documentName: String,
    val file: xdl.schema.ast.SchemaFile,
    val sourceMap: xdl.text.SourceMap,
)
