/*
 * Copyright 2021 the original author or authors.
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
package org.gradle.api.internal.catalog;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Interner;
import org.apache.commons.lang3.StringUtils;
import org.gradle.api.Action;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.artifacts.MutableVersionConstraint;
import org.gradle.api.artifacts.result.ResolvedArtifactResult;
import org.gradle.api.attributes.Category;
import org.gradle.api.attributes.Usage;
import org.gradle.api.internal.artifacts.DependencyResolutionServices;
import org.gradle.api.internal.artifacts.ImmutableVersionConstraint;
import org.gradle.api.internal.artifacts.configurations.RoleBasedConfigurationContainerInternal;
import org.gradle.api.internal.artifacts.dependencies.AbstractVersionConstraint;
import org.gradle.api.internal.artifacts.dependencies.DefaultImmutableVersionConstraint;
import org.gradle.api.internal.artifacts.dependencies.DefaultMutableVersionConstraint;
import org.gradle.api.internal.artifacts.repositories.resolver.CoordinatePathSyntax;
import org.gradle.api.internal.catalog.parser.DependenciesModelHelper;
import org.gradle.api.internal.catalog.parser.StrictVersionParser;
import org.gradle.api.internal.catalog.parser.TomlCatalogFileParser;
import org.gradle.api.internal.catalog.problems.DefaultCatalogProblemBuilder;
import org.gradle.api.internal.catalog.problems.VersionCatalogProblemId;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.problems.ProblemSpec;
import org.gradle.api.problems.internal.ProblemInternal;
import org.gradle.api.problems.internal.ProblemSpecInternal;
import org.gradle.api.problems.internal.ProblemsInternal;
import org.gradle.api.provider.Property;
import org.gradle.internal.FileUtils;
import org.gradle.internal.UncheckedException;
import org.gradle.internal.classpath.Instrumented;
import org.gradle.internal.lazy.Lazy;
import org.gradle.internal.management.VersionCatalogBuilderInternal;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static org.gradle.api.internal.catalog.parser.DependenciesModelHelper.ALIAS_REGEX;
import static org.gradle.api.internal.catalog.problems.DefaultCatalogProblemBuilder.VERSION_CATALOG_PROBLEMS;
import static org.gradle.api.internal.catalog.problems.VersionCatalogProblemId.ALIAS_NOT_FINISHED;
import static org.gradle.api.internal.catalog.problems.VersionCatalogProblemId.CATALOG_FILE_DOES_NOT_EXIST;
import static org.gradle.api.internal.catalog.problems.VersionCatalogProblemId.INVALID_ALIAS_NOTATION;
import static org.gradle.api.internal.catalog.problems.VersionCatalogProblemId.INVALID_DEPENDENCY_NOTATION;
import static org.gradle.api.internal.catalog.problems.VersionCatalogProblemId.INVALID_PLUGIN_NOTATION;
import static org.gradle.api.internal.catalog.problems.VersionCatalogProblemId.INVALID_VERSION_NOTATION;
import static org.gradle.api.internal.catalog.problems.VersionCatalogProblemId.NO_IMPORT_FILES;
import static org.gradle.api.internal.catalog.problems.VersionCatalogProblemId.RESERVED_ALIAS_NAME;
import static org.gradle.api.internal.catalog.problems.VersionCatalogProblemId.TOO_MANY_IMPORT_FILES;
import static org.gradle.api.internal.catalog.problems.VersionCatalogProblemId.TOO_MANY_IMPORT_INVOCATION;
import static org.gradle.api.internal.catalog.problems.VersionCatalogProblemId.UNDEFINED_ALIAS_REFERENCE;
import static org.gradle.api.internal.catalog.problems.VersionCatalogProblemId.UNDEFINED_VERSION_REFERENCE;
import static org.gradle.api.internal.catalog.problems.VersionCatalogProblemId.UNSUPPORTED_FILE_FORMAT;
import static org.gradle.api.internal.catalog.problems.VersionCatalogProblemId.UNSUPPORTED_PLUGIN_VERSION_NOTATION;
import static org.gradle.internal.RenderingUtils.quotedOxfordListOf;
import static org.gradle.internal.deprecation.Documentation.userManual;

@SuppressWarnings("this-escape")
public abstract class DefaultVersionCatalogBuilder implements VersionCatalogBuilderInternal {

    private enum AliasType {
        LIBRARY,
        PLUGIN,
        BUNDLE,
        VERSION,
        // To be removed.
        ALIAS;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private final static Logger LOGGER = Logging.getLogger(DefaultVersionCatalogBuilder.class);
    public final static List<String> FORBIDDEN_LIBRARY_ALIAS_PREFIX = ImmutableList.of("bundles", "versions", "plugins");
    private static final List<String> FORBIDDEN_SEQUENCES = ImmutableList.of("*/", "\\u");
    public final static Set<String> RESERVED_ALIAS_NAMES = ImmutableSet.of("extensions", "convention");
    /**
     * names that are forbidden in generated accessors because we can't override getClass()
     */
    public final static Set<String> RESERVED_JAVA_NAMES = ImmutableSet.of("class");

    private final Interner<String> strings;
    private final Interner<ImmutableVersionConstraint> versionConstraintInterner;
    private final ObjectFactory objects;
    private final String name;
    private final Map<String, VersionModel> versionConstraints = new LinkedHashMap<>();
    private final Map<String, Supplier<DependencyModel>> libraries = new LinkedHashMap<>();
    /**
     * Aliases that are being constructed, used to detect unfinished builders.
     */
    private final Set<String> aliasesInProgress = new LinkedHashSet<>();
    private final Map<String, Supplier<PluginModel>> plugins = new LinkedHashMap<>();
    private final Map<String, BundleModel> bundles = new LinkedHashMap<>();
    private final Lazy<DefaultVersionCatalog> model = Lazy.unsafe().of(this::doBuild);
    private final Supplier<DependencyResolutionServices> dependencyResolutionServicesSupplier;
    private @Nullable Import importedCatalog = null;
    private final StrictVersionParser strictVersionParser;

    private final Property<String> description;

    private @Nullable String currentContext;

    @Inject
    public DefaultVersionCatalogBuilder(
        String name,
        Interner<String> strings,
        Interner<ImmutableVersionConstraint> versionConstraintInterner,
        ObjectFactory objects,
        Supplier<DependencyResolutionServices> dependencyResolutionServicesSupplier
    ) {
        this.name = name;
        this.strings = strings;
        this.versionConstraintInterner = versionConstraintInterner;
        this.objects = objects;
        this.dependencyResolutionServicesSupplier = dependencyResolutionServicesSupplier;
        this.strictVersionParser = StrictVersionParser.forVersionCatalog(strings, getProblemsService());
        this.description = objects.property(String.class).convention("A catalog of dependencies accessible via the {@code " + name + "} extension.");
    }

    @Inject
    protected abstract ProblemsInternal getProblemsService();

    @Override
    public String getLibrariesExtensionName() {
        return name;
    }

    @Override
    public Property<String> getDescription() {
        return description;
    }

    @Override
    public DefaultVersionCatalog build() {
        return model.get();
    }

    @Override
    public void withContext(String context, Runnable action) {
        String oldContext = currentContext;
        currentContext = intern(context);
        try {
            action.run();
        } finally {
            currentContext = oldContext;
        }
    }

    private DefaultVersionCatalog doBuild() {
        maybeImportCatalogs();
        if (!aliasesInProgress.isEmpty()) {
            String alias = aliasesInProgress.iterator().next();
            throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder ->
                configureVersionCatalogError(builder, "dependency alias builder '" + alias + "' was not finished", ALIAS_NOT_FINISHED)
                    .details("A version was not set or explicitly declared as not wanted")
                    .solution("Call `.version()` to give the alias a version")
                    .solution("Call `.withoutVersion()` to explicitly declare that the alias should not have a version")));
        }
        for (Map.Entry<String, BundleModel> entry : bundles.entrySet()) {
            String bundleName = entry.getKey();
            List<String> aliases = entry.getValue().getComponents();
            for (String alias : aliases) {
                if (!libraries.containsKey(alias)) {
                    throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder ->
                        configureVersionCatalogError(builder, "a bundle with name '" + bundleName + "' declares a dependency on '" + alias +
                            "' which doesn't exist", UNDEFINED_ALIAS_REFERENCE)
                            .details("Bundles can only contain references to existing library aliases.")
                            .solution("Make sure that the library alias '" + alias + "' is declared")
                            .solution("Remove '" + alias + "' from bundle '" + bundleName + "'.")));
                }
            }
        }
        ImmutableMap.Builder<String, DependencyModel> realizedLibs = ImmutableMap.builderWithExpectedSize(libraries.size());
        for (Map.Entry<String, Supplier<DependencyModel>> entry : libraries.entrySet()) {
            realizedLibs.put(entry.getKey(), entry.getValue().get());
        }
        ImmutableMap.Builder<String, PluginModel> realizedPlugins = ImmutableMap.builderWithExpectedSize(plugins.size());
        for (Map.Entry<String, Supplier<PluginModel>> entry : plugins.entrySet()) {
            PluginModel plugin = entry.getValue().get();
            checkPluginVersionIsRequiredOnly(entry.getKey(), plugin);
            realizedPlugins.put(entry.getKey(), plugin);
        }
        return new DefaultVersionCatalog(name, description.getOrElse(""), realizedLibs.build(), ImmutableMap.copyOf(bundles), ImmutableMap.copyOf(versionConstraints), realizedPlugins.build());
    }

    private void checkPluginVersionIsRequiredOnly(String alias, PluginModel plugin) {
        ImmutableVersionConstraint version = plugin.getVersion();
        if (AbstractVersionConstraint.isRequiredOnly(version)) {
            return;
        }
        String context = plugin.getContext();
        String details = "Plugins are resolved using only a required version, so 'prefer', 'strictly' and 'reject' constraints are not supported"
            + (context == null ? "." : ". The plugin is declared in " + context + ".");
        throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder ->
            configureVersionCatalogError(builder, "plugin '" + alias + "' declares version '" + version + "', but plugins only support a required version", UNSUPPORTED_PLUGIN_VERSION_NOTATION)
                .details(details)
                .solution("Declare the plugin version using only a required version")
                .solution("If the plugin references a version that libraries also use, reference a separate version that has only a required version")));
    }

    private ProblemSpecInternal configureVersionCatalogError(ProblemSpecInternal builder, String message, VersionCatalogProblemId catalogProblemId) {
        return builder.
            id(catalogProblemId.problemId(getProblemsService().getGroups()))
            .contextualLabel(DefaultCatalogProblemBuilder.getProblemInVersionCatalog(name) + ", " + message)
            .documentedAt(userManual(VERSION_CATALOG_PROBLEMS, catalogProblemId.name().toLowerCase(Locale.ROOT)));
    }

    private static RuntimeException throwVersionCatalogProblemException(ProblemsInternal problemsService, ProblemInternal problem) {
        throw problemsService.getReporter().throwing(new InvalidUserDataException(), problem);
    }

    private void maybeImportCatalogs() {
        if (importedCatalog == null) {
            return;
        }
        DependencyResolutionServices drs = dependencyResolutionServicesSupplier.get();
        Configuration cnf = createResolvableConfiguration(drs);
        addImportsToResolvableConfiguration(drs, cnf, importedCatalog);

        Set<ResolvedArtifactResult> artifacts = cnf.getIncoming().getArtifacts().getArtifacts();
        if (artifacts.size() > 1) {
            throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder ->
                configureVersionCatalogError(builder, "importing multiple files is not supported", TOO_MANY_IMPORT_FILES)
                    .details("The import consists of multiple files")
                    .solution("Only import a single file")));
        }

        // We need to fall back to if-else with the Optional, as the Problems API cannot return an instance of an exception, only throw
        Optional<ResolvedArtifactResult> maybeResolvedArtifactResult = artifacts.stream().findFirst();
        if (maybeResolvedArtifactResult.isPresent()) {
            ResolvedArtifactResult resolvedArtifactResult = maybeResolvedArtifactResult.get();
            File file = resolvedArtifactResult.getFile();
            withContext("catalog " + resolvedArtifactResult.getVariant().getOwner(), () -> importCatalogFromFile(file));
        } else {
            throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder ->
                configureVersionCatalogError(builder, "no files were resolved to be imported", NO_IMPORT_FILES)
                    .details("The imported dependency doesn't resolve into any file")
                    .solution("Check the import statement, it should resolve into a single file")));
        }
    }

    private void addImportsToResolvableConfiguration(DependencyResolutionServices drs, Configuration cnf, Import imported) {
        Object notation = imported.notation;
        Dependency dependency = drs.getDependencyHandler().create(notation);
        cnf.getDependencies().add(dependency);
    }

    @SuppressWarnings("deprecation")
    private Configuration createResolvableConfiguration(DependencyResolutionServices drs) {
        // The zero at the end of the configuration comes from the previous implementation;
        // Multiple files could be imported, and all members of the list were given their own configuration, postfixed by the index in the array.
        // After moving this into a single-file import, we didn't want to break the lock files generated for the configuration, so we simply kept the zero.
        String confName = "incomingCatalogFor" + StringUtils.capitalize(name) + "0";
        return ((RoleBasedConfigurationContainerInternal) drs.getConfigurationContainer()).resolvableDependencyScopeLocked(confName, conf -> {
            conf.getResolutionStrategy().activateDependencyLocking();
            conf.attributes(attrs -> {
                attrs.attribute(Category.CATEGORY_ATTRIBUTE, attrs.named(Category.class, Category.REGULAR_PLATFORM));
                attrs.attribute(Usage.USAGE_ATTRIBUTE, attrs.named(Usage.class, Usage.VERSION_CATALOG));
            });
        });
    }

    @Override
    public void from(Object dependencyNotation) {
        if (importedCatalog == null) {
            importedCatalog = new Import(dependencyNotation);
        } else {
            throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder ->
                configureVersionCatalogError(builder, "you can only call the 'from' method a single time", TOO_MANY_IMPORT_INVOCATION)
                    .details("The method was called more than once")
                    .solution("Remove further usages of the method call")));
        }
    }

    private void importCatalogFromFile(File modelFile) {
        if (!FileUtils.hasExtensionIgnoresCase(modelFile.getName(), "toml")) {
            throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder ->
                configureVersionCatalogError(builder, "File " + modelFile.getName() + " isn't a supported", UNSUPPORTED_FILE_FORMAT)
                    .details("Only .toml files are allowed when importing catalogs")
                    .solution("Use a TOML file instead, with the .toml extension")));
        }
        if (!modelFile.exists()) {
            throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder ->
                configureVersionCatalogError(builder, "import of external catalog file failed", CATALOG_FILE_DOES_NOT_EXIST)
                    .details("File '" + modelFile + "' doesn't exist")
                    .solution("Make sure that the catalog file '" + modelFile.getName() + "' exists before importing it")));
        }

        Instrumented.fileOpened(modelFile, getClass().getName());
        try {
            TomlCatalogFileParser.parse(modelFile.toPath(), this, this::getProblemsService);
        } catch (IOException e) {
            throw UncheckedException.throwAsUncheckedException(e);
        }
    }

    @Override
    public String version(String alias, Action<? super MutableVersionConstraint> versionSpec) {
        validateAlias(AliasType.VERSION, alias);
        alias = intern(AliasNormalizer.normalize(alias));
        if (versionConstraints.containsKey(alias)) {
            // For versions, in order to allow overriding whatever is declared by
            // a platform, we want to silence overrides
            return alias;
        }
        MutableVersionConstraint versionBuilder = new DefaultMutableVersionConstraint("");
        versionSpec.execute(versionBuilder);
        ImmutableVersionConstraint version = versionConstraintInterner.intern(DefaultImmutableVersionConstraint.of(versionBuilder));
        validateStandaloneVersion(alias, version);
        versionConstraints.put(alias, new VersionModel(version, currentContext));
        return alias;
    }

    @Override
    public String version(String alias, String version) {
        StrictVersionParser.RichVersion richVersion = strictVersionParser.parse(version);
        version(alias, vc -> {
            configureRequiredRichVersion(vc, richVersion);
        });
        return alias;
    }

    @Override
    public LibraryAliasBuilder library(String alias, String group, String artifact) {
        String normalizedAlias = normalizeAndValidateAlias(AliasType.LIBRARY, alias);
        validateModule(normalizedAlias, group, artifact);
        return objects.newInstance(DefaultLibraryAliasBuilder.class, DefaultVersionCatalogBuilder.this, normalizedAlias, group, artifact);
    }

    @Override
    public void library(String alias, String groupArtifactVersion) {
        String normalizedAlias = normalizeAndValidateAlias(AliasType.LIBRARY, alias);

        String[] coordinates = groupArtifactVersion.split(":");
        if (coordinates.length == 3) {
            validateModule(normalizedAlias, coordinates[0], coordinates[1]);
            objects.newInstance(DefaultLibraryAliasBuilder.class, DefaultVersionCatalogBuilder.this, normalizedAlias, coordinates[0], coordinates[1]).version(coordinates[2]);
        } else {
            throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder ->
                configureVersionCatalogError(builder, "on alias '" + alias + "' notation '" + groupArtifactVersion + "' is not a valid dependency notation", INVALID_DEPENDENCY_NOTATION)
                    .details("The 'to(String)' method only supports 'group:artifact:version' coordinates")
                    .solution("Make sure that the coordinates consist of 3 parts separated by colons, eg: my.group:artifact:1.2")
                    .solution("Use the to(group, name) method instead")));
        }
    }

    @Override
    public PluginAliasBuilder plugin(String alias, String id) {
        String normalizedAlias = normalizeAndValidateAlias(AliasType.PLUGIN, alias);
        validateEntry(normalizedAlias, "plugin id", id, INVALID_PLUGIN_NOTATION);
        return objects.newInstance(DefaultPluginAliasBuilder.class, DefaultVersionCatalogBuilder.this, normalizedAlias, id);
    }

    private String normalizeAndValidateAlias(AliasType type, String alias) {
        validateAlias(type, alias);
        String normalizedAlias = AliasNormalizer.normalize(alias);
        validateNormalizedAlias(type, alias, normalizedAlias);
        return normalizedAlias;
    }

    private void validateNormalizedAlias(AliasType type, String alias, String normalizedAlias) {
        if (!aliasesInProgress.add(normalizedAlias)) {
            LOGGER.warn("Duplicate alias builder registered for {}", normalizedAlias);
        }

        if (type == AliasType.LIBRARY) {
            for (String prefix : FORBIDDEN_LIBRARY_ALIAS_PREFIX) {
                if (normalizedAlias.equals(prefix) || normalizedAlias.startsWith(prefix + ".")) {
                    throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder ->
                        configureVersionCatalogError(builder, "alias '" + alias + "' is a reserved alias", RESERVED_ALIAS_NAME)
                            .details("Prefix for dependency shouldn't be equal to '" + prefix + "'")
                            .solution("Use a different alias which prefix is not equal to " + quotedOxfordListOf(FORBIDDEN_LIBRARY_ALIAS_PREFIX, "or"))));
                }
            }
        }
        if (RESERVED_ALIAS_NAMES.contains(normalizedAlias)) {
            throw throwAliasCatalogException(alias, RESERVED_ALIAS_NAMES);
        }

        for (String name : normalizedAlias.split("\\.")) {
            if (RESERVED_JAVA_NAMES.contains(name)) {
                throw throwAliasCatalogException(alias, RESERVED_JAVA_NAMES);
            }
        }
    }

    private RuntimeException throwAliasCatalogException(String alias, Collection<String> reservedNames) {
        throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder ->
            configureVersionCatalogError(builder, "alias '" + alias + "' is a reserved alias", RESERVED_ALIAS_NAME)
                .details("Alias '" + alias + "' is a reserved name in Gradle which prevents generation of accessors.")
                .solution("Use a different alias which doesn't contain " + getExcludedNames(reservedNames) + ".")));
    }

    public static String getExcludedNames(Collection<String> reservedNames) {
        String namesOrName = quotedOxfordListOf(reservedNames, "or");
        if (reservedNames.size() == 1) {
            return namesOrName;
        }
        return "any of " + namesOrName;
    }

    /**
     * Validates a version that a library or a plugin uses, and that is then part of the location of a module in a repository.
     */
    private void validateVersion(String alias, ImmutableVersionConstraint version) {
        validateEntry(alias, "strict version", version.getStrictVersion(), INVALID_VERSION_NOTATION);
        validateEntry(alias, "version", version.getRequiredVersion(), INVALID_VERSION_NOTATION);
        validateEntry(alias, "preferred version", version.getPreferredVersion(), INVALID_VERSION_NOTATION);
        for (String rejected : version.getRejectedVersions()) {
            validateEntry(alias, "rejected version", rejected, INVALID_VERSION_NOTATION);
        }
        // A branch is not part of the location of a module in a repository, and can be a path
        validateNoForbiddenSequence(alias, "branch", version.getBranch(), INVALID_VERSION_NOTATION);
    }

    /**
     * Validates a version that is declared on its own. A build can use it for something else than a module, so it can be a path until a library or a plugin references it.
     */
    private void validateStandaloneVersion(String alias, ImmutableVersionConstraint version) {
        validateNoForbiddenSequence(alias, "strict version", version.getStrictVersion(), INVALID_VERSION_NOTATION);
        validateNoForbiddenSequence(alias, "version", version.getRequiredVersion(), INVALID_VERSION_NOTATION);
        validateNoForbiddenSequence(alias, "preferred version", version.getPreferredVersion(), INVALID_VERSION_NOTATION);
        for (String rejected : version.getRejectedVersions()) {
            validateNoForbiddenSequence(alias, "rejected version", rejected, INVALID_VERSION_NOTATION);
        }
        validateNoForbiddenSequence(alias, "branch", version.getBranch(), INVALID_VERSION_NOTATION);
    }

    private void validateModule(String alias, @Nullable String group, @Nullable String name) {
        validateEntry(alias, "group", group, INVALID_DEPENDENCY_NOTATION);
        validateEntry(alias, "name", name, INVALID_DEPENDENCY_NOTATION);
    }

    private void validateEntry(String alias, String kind, @Nullable String value, VersionCatalogProblemId problemId) {
        validateNoForbiddenSequence(alias, kind, value, problemId);
        if (value == null || value.isEmpty()) {
            return;
        }
        // Fail here, with the alias, instead of when a repository refuses to look for the module
        String problem = CoordinatePathSyntax.findProblem(value);
        if (problem != null) {
            throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder ->
                configureVersionCatalogError(builder, "on alias '" + alias + "' " + kind + " '" + CoordinatePathSyntax.escapeControlCharacters(value) + "' " + problem, problemId)
                    .details("A " + kind + " is used to locate a module in a repository, and cannot designate another directory")
                    .solution("Use a " + kind + " that is not a path")));
        }
    }

    private void validateNoForbiddenSequence(String alias, String kind, @Nullable String value, VersionCatalogProblemId problemId) {
        if (value == null) {
            return;
        }
        for (String forbidden : FORBIDDEN_SEQUENCES) {
            if (value.contains(forbidden)) {
                throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder ->
                    configureVersionCatalogError(builder, "on alias '" + alias + "' " + kind + " '" + value + "' contains '" + forbidden + "', which is not allowed", problemId)
                        .details("A " + kind + " must not contain any of " + quotedOxfordListOf(FORBIDDEN_SEQUENCES, "or"))
                        .solution("Remove '" + forbidden + "' from the " + kind)));
            }
        }
    }

    private void validateAlias(AliasType type, String value) {
        if (!DependenciesModelHelper.ALIAS_PATTERN.matcher(value).matches()) {
            throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder ->
                configureVersionCatalogError(builder, "invalid " + type + " alias '" + value + "'", INVALID_ALIAS_NOTATION)
                    .details(type + " aliases must match the following regular expression: " + ALIAS_REGEX)
                    .solution("Make sure the alias matches the " + ALIAS_REGEX + " regular expression")));
        }
    }

    @Override
    public void bundle(String alias, List<String> aliases) {
        validateAlias(AliasType.BUNDLE, alias);
        ImmutableList<String> components = aliases.stream()
            .map(AliasNormalizer::normalize)
            .map(this::intern)
            .collect(toImmutableList());
        BundleModel previous = bundles.put(AliasNormalizer.normalize(intern(alias)), new BundleModel(components, currentContext));
        if (previous != null) {
            LOGGER.warn("Duplicate entry for bundle '{}': {} is replaced with {}", alias, previous.getComponents(), components);
        }
    }

    @Nullable
    private String intern(@Nullable String value) {
        if (value == null) {
            return null;
        }
        return strings.intern(value);
    }

    public boolean containsLibraryAlias(String name) {
        return libraries.containsKey(name);
    }

    @Override
    public String getName() {
        return name;
    }

    private class VersionReferencingDependencyModel implements Supplier<DependencyModel> {
        private final String group;
        private final String name;
        private final String versionRef;
        private final @Nullable String context;

        private VersionReferencingDependencyModel(String group, String name, String versionRef) {
            this.group = group;
            this.name = name;
            this.versionRef = versionRef;
            this.context = currentContext;
        }

        @Override
        public DependencyModel get() {
            VersionModel model = versionConstraints.get(versionRef);
            if (model == null) {
                throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder -> {
                    ProblemSpec configurator = configureVersionCatalogError(builder, "version reference '" + versionRef + "' doesn't exist", UNDEFINED_VERSION_REFERENCE)
                        .details("Dependency '" + group + ":" + name + "' references version '" + versionRef + "' which doesn't exist")
                        .solution("Declare '" + versionRef + "' in the catalog");
                    if (!versionConstraints.isEmpty()) {
                        configurator.solution("Use one of the following existing versions: " + quotedOxfordListOf(versionConstraints.keySet(), "or"));
                    }
                }));
            } else {
                validateVersion(versionRef, model.getVersion());
                return new DependencyModel(group, name, versionRef, model.getVersion(), context);
            }
        }
    }

    private class VersionReferencingPluginModel implements Supplier<PluginModel> {
        private final String id;
        private final String versionRef;
        private final @Nullable String context;

        private VersionReferencingPluginModel(String id, String versionRef) {
            this.id = id;
            this.versionRef = versionRef;
            this.context = currentContext;
        }

        @Override
        public PluginModel get() {
            VersionModel model = versionConstraints.get(versionRef);
            if (model == null) {
                throw throwVersionCatalogProblemException(getProblemsService(), getProblemsService().getInternalReporter().internalCreate(builder -> {
                    ProblemSpec configurator = configureVersionCatalogError(builder, "version reference '" + versionRef + "' doesn't exist", UNDEFINED_VERSION_REFERENCE)
                        .details("Plugin '" + id + "' references version '" + versionRef + "' which doesn't exist")
                        .solution("Declare '" + versionRef + "' in the catalog");
                    if (!versionConstraints.isEmpty()) {
                        configurator.solution("Use one of the following existing versions: " + quotedOxfordListOf(versionConstraints.keySet(), "or"));
                    }
                }));
            } else {
                validateVersion(versionRef, model.getVersion());
                return new PluginModel(id, versionRef, model.getVersion(), context);
            }
        }
    }

    // static public for injection!
    public static class DefaultLibraryAliasBuilder implements LibraryAliasBuilder {
        private final DefaultVersionCatalogBuilder owner;
        private final String alias;
        private final String group;
        private final String name;

        @Inject
        public DefaultLibraryAliasBuilder(DefaultVersionCatalogBuilder owner, String alias, String group, String name) {
            this.owner = owner;
            this.alias = alias;
            this.group = group;
            this.name = name;
        }

        @Override
        public void version(Action<? super MutableVersionConstraint> versionSpec) {
            MutableVersionConstraint versionBuilder = new DefaultMutableVersionConstraint("");
            versionSpec.execute(versionBuilder);
            ImmutableVersionConstraint version = owner.versionConstraintInterner.intern(DefaultImmutableVersionConstraint.of(versionBuilder));
            owner.validateVersion(alias, version);
            owner.aliasesInProgress.remove(alias);
            DependencyModel model = new DependencyModel(owner.intern(group), owner.intern(name), null, version, owner.currentContext);
            Supplier<DependencyModel> previous = owner.libraries.put(owner.intern(alias), () -> model);
            if (previous != null) {
                LOGGER.warn("Duplicate entry for alias '{}': {} is replaced with {}", alias, previous.get(), model);
            }
        }

        @Override
        public void version(String version) {
            StrictVersionParser.RichVersion richVersion = owner.strictVersionParser.parse(version);
            version(vc -> {
                configureRequiredRichVersion(vc, richVersion);
            });
        }

        @Override
        public void versionRef(String versionRef) {
            owner.aliasesInProgress.remove(alias);
            owner.createAliasWithVersionRef(alias, group, name, versionRef);
        }

        @Override
        public void withoutVersion() {
            version("");
        }
    }

    private static void configureRequiredRichVersion(MutableVersionConstraint vc, StrictVersionParser.RichVersion richVersion) {
        if (richVersion.require != null) {
            vc.require(richVersion.require);
        }
        if (richVersion.prefer != null) {
            vc.prefer(richVersion.prefer);
        }
        if (richVersion.strictly != null) {
            vc.strictly(richVersion.strictly);
        }
    }

    // static public for injection!
    public static class DefaultPluginAliasBuilder implements PluginAliasBuilder {
        private final DefaultVersionCatalogBuilder owner;
        private final String alias;
        private final String id;

        @Inject
        public DefaultPluginAliasBuilder(DefaultVersionCatalogBuilder owner, String alias, String id) {
            this.owner = owner;
            this.alias = alias;
            this.id = id;
        }

        @Override
        public void version(Action<? super MutableVersionConstraint> versionSpec) {
            MutableVersionConstraint versionBuilder = new DefaultMutableVersionConstraint("");
            versionSpec.execute(versionBuilder);
            ImmutableVersionConstraint version = owner.versionConstraintInterner.intern(DefaultImmutableVersionConstraint.of(versionBuilder));
            owner.validateVersion(alias, version);
            owner.aliasesInProgress.remove(alias);
            PluginModel model = new PluginModel(owner.intern(id), null, version, owner.currentContext);
            Supplier<PluginModel> previous = owner.plugins.put(owner.intern(alias), () -> model);
            if (previous != null) {
                LOGGER.warn("Duplicate entry for plugin '{}': {} is replaced with {}", alias, previous.get(), model);
            }
        }

        @Override
        public void version(String version) {
            StrictVersionParser.RichVersion richVersion = owner.strictVersionParser.parse(version);
            version(vc -> {
                configureRequiredRichVersion(vc, richVersion);
            });
        }

        @Override
        public void versionRef(String versionRef) {
            owner.aliasesInProgress.remove(alias);
            owner.createPluginAliasWithVersionRef(alias, id, versionRef);
        }
    }

    private void createAliasWithVersionRef(String alias, String group, String name, String versionRef) {
        Supplier<DependencyModel> previous = libraries.put(intern(AliasNormalizer.normalize(alias)), new VersionReferencingDependencyModel(group, name, AliasNormalizer.normalize(versionRef)));
        if (previous != null) {
            LOGGER.warn("Duplicate entry for alias '{}': {} is replaced with {}", alias, previous.get(), model);
        }
    }

    private void createPluginAliasWithVersionRef(String alias, String id, String versionRef) {
        Supplier<PluginModel> previous = plugins.put(intern(AliasNormalizer.normalize(alias)), new VersionReferencingPluginModel(id, AliasNormalizer.normalize(versionRef)));
        if (previous != null) {
            LOGGER.warn("Duplicate entry for plugin '{}': {} is replaced with {}", alias, previous.get(), model);
        }
    }

    private static class Import {
        private final Object notation;

        private Import(Object notation) {
            this.notation = notation;
        }
    }
}
