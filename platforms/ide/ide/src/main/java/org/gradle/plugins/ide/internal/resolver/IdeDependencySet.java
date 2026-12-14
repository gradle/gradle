/*
 * Copyright 2017 the original author or authors.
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
package org.gradle.plugins.ide.internal.resolver;

import com.google.common.collect.HashBasedTable;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Iterables;
import com.google.common.collect.MultimapBuilder;
import com.google.common.collect.SetMultimap;
import com.google.common.collect.Table;
import org.gradle.api.Action;
import org.gradle.api.artifacts.ArtifactCollection;
import org.gradle.api.artifacts.ArtifactView;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.component.ComponentArtifactIdentifier;
import org.gradle.api.artifacts.component.ComponentIdentifier;
import org.gradle.api.artifacts.component.ComponentSelector;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.artifacts.component.ProjectComponentIdentifier;
import org.gradle.api.artifacts.result.ArtifactResolutionResult;
import org.gradle.api.artifacts.result.ArtifactResult;
import org.gradle.api.artifacts.result.ComponentArtifactsResult;
import org.gradle.api.artifacts.result.ResolvedArtifactResult;
import org.gradle.api.artifacts.result.UnresolvedDependencyResult;
import org.gradle.api.attributes.Attribute;
import org.gradle.api.attributes.AttributeContainer;
import org.gradle.api.attributes.Category;
import org.gradle.api.attributes.DocsType;
import org.gradle.api.attributes.LibraryElements;
import org.gradle.api.capabilities.Capability;
import org.gradle.api.component.Artifact;
import org.gradle.api.internal.artifacts.DependencyManagementParameters;
import org.gradle.api.internal.artifacts.DependencyManagementServices;
import org.gradle.api.internal.artifacts.query.ArtifactResolutionQueryFactory;
import org.gradle.api.internal.attributes.AttributeContainerInternal;
import org.gradle.api.internal.attributes.ImmutableAttributes;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.specs.Spec;
import org.gradle.api.specs.Specs;
import org.gradle.internal.Describables;
import org.gradle.internal.jvm.JavaModuleDetector;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;
import org.gradle.jvm.JvmLibrary;
import org.gradle.language.base.artifact.SourcesArtifact;
import org.gradle.language.java.artifact.JavadocArtifact;
import org.jspecify.annotations.NullMarked;

import javax.inject.Inject;
import java.io.File;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.gradle.api.internal.artifacts.dsl.dependencies.DependencyFactoryInternal.ClassPathNotation.GRADLE_API;
import static org.gradle.api.internal.artifacts.dsl.dependencies.DependencyFactoryInternal.ClassPathNotation.GRADLE_TEST_KIT;
import static org.gradle.api.internal.artifacts.dsl.dependencies.DependencyFactoryInternal.ClassPathNotation.LOCAL_GROOVY;

/**
 * Adapts Gradle's dependency resolution engine to the special needs of the IDE plugins.
 * Allows adding and subtracting {@link Configuration}s, working in offline mode and downloading sources/javadoc.
 */
@NullMarked
@ServiceScope(Scope.Project.class)
public class IdeDependencySet {

    private final JavaModuleDetector javaModuleDetector;
    private final ArtifactResolutionQueryFactory resolutionQueryFactory;
    private final GradleApiSourcesResolver gradleApiSourcesResolver;
    private final LibraryElements jarElements;
    private final Category documentation;
    private final DocsType sourcesDocsType;
    private final DocsType javadocDocsType;

    // Shared by all visits of the project, such as one per IDEA scope, whose classpaths mostly hold the same components
    private final Map<ClasspathDocumentationKey, Set<ResolvedArtifactResult>> documentationMatchingClasspaths = new ConcurrentHashMap<>();
    private final Map<ComponentDocumentationKey, Set<ResolvedArtifactResult>> documentationOfComponentsWithoutVariants = new ConcurrentHashMap<>();

    @Inject
    public IdeDependencySet(
        JavaModuleDetector javaModuleDetector,
        ArtifactResolutionQueryFactory resolutionQueryFactory,
        DependencyManagementServices dependencyManagementServices,
        ObjectFactory objectFactory
    ) {
        this.javaModuleDetector = javaModuleDetector;
        this.resolutionQueryFactory = resolutionQueryFactory;
        this.jarElements = objectFactory.named(LibraryElements.class, LibraryElements.JAR);
        this.documentation = objectFactory.named(Category.class, Category.DOCUMENTATION);
        this.sourcesDocsType = objectFactory.named(DocsType.class, DocsType.SOURCES);
        this.javadocDocsType = objectFactory.named(DocsType.class, DocsType.JAVADOC);
        this.gradleApiSourcesResolver = new GradleApiSourcesResolver(
            dependencyManagementServices.newDetachedResolver(DependencyManagementParameters.forDetachedJvmEnvironment(Describables.of("Gradle API Sources")))
        );
    }

    /**
     * Visits the resolved artifacts of the configurations whose dependencies the IDE project
     * includes, without the artifacts of those whose dependencies it excludes.
     * <p>
     * Artifacts resolved only from test configurations are marked as test-only. Class directories
     * of a project variant stand for the jar of that variant: they are subtracted with the jar
     * and are visited only when the jar is not.
     */
    public void visit(
        Collection<Configuration> plusConfigurations,
        Collection<Configuration> minusConfigurations,
        Collection<Configuration> testConfigurations,
        boolean inferModulePath,
        IdeDependencyVisitor visitor
    ) {
        if (plusConfigurations.isEmpty()) {
            return;
        }
        new IdeDependencyResult(plusConfigurations, minusConfigurations, testConfigurations, inferModulePath).visit(visitor);
    }

    /**
     * Computes the dependencies of an IDE project, with their sources and javadoc, and passes them to a visitor.
     * <p>
     * It resolves the artifacts of the configurations whose dependencies the IDE project includes,
     * removes those of the configurations whose dependencies it excludes, resolves the sources
     * and javadoc of the remaining external modules, and then passes everything to the visitor.
     * <p>
     * Unless offline, sources and javadoc are selected separately for each included configuration,
     * by reselecting the documentation variants of its components with the configuration's
     * attributes. Artifact transforms requested by the configuration therefore apply to them
     * as they do to the jars. Each artifact gets the sources and javadoc selected for the
     * configurations it was resolved from. Sources and javadoc found in one visit are reused
     * by the following visits of the project, such as those of the other IDEA scopes.
     * <p>
     * Components for which no included configuration selects a documentation variant, like Ivy
     * modules without Gradle Module Metadata, fall back to a single batched
     * ArtifactResolutionQuery, which finds sources and javadoc by component only.
     * <p>
     * The ArtifactCollection interface does not tell which component a failure belongs to.
     * When a configuration has failures, its unresolved dependencies are read from the more
     * expensive ResolutionResult API. Sources or javadoc that fail to download are requested
     * again by the ArtifactResolutionQuery. We should fix this, as other IDE vendors face the same problem.
     */
    private class IdeDependencyResult {

        private final Collection<Configuration> plusConfigurations;
        private final Collection<Configuration> minusConfigurations;
        private final Collection<Configuration> testConfigurations;
        private final boolean inferModulePath;

        private final Map<ComponentArtifactIdentifier, ResolvedArtifactResult> resolvedArtifacts = new LinkedHashMap<>();
        private final SetMultimap<ComponentArtifactIdentifier, Configuration> configurations = MultimapBuilder.hashKeys().linkedHashSetValues().build();
        private final SetMultimap<ComponentArtifactIdentifier, ComponentArtifactIdentifier> classesOfJars = MultimapBuilder.hashKeys().linkedHashSetValues().build();
        private final Map<Configuration, SetMultimap<ModuleComponentIdentifier, ComponentArtifactIdentifier>> moduleArtifactsOfConfigurations = new HashMap<>();
        private final Map<ComponentSelector, UnresolvedDependencyResult> unresolvedDependencies = new LinkedHashMap<>();
        private final SetMultimap<AuxiliaryArtifactKey, ResolvedArtifactResult> auxiliaryArtifactsOfConfigurations = MultimapBuilder.hashKeys().linkedHashSetValues().build();
        private final Table<ModuleComponentIdentifier, Class<? extends Artifact>, Set<ResolvedArtifactResult>> auxiliaryArtifacts = HashBasedTable.create();

        private IdeDependencyResult(Collection<Configuration> plusConfigurations, Collection<Configuration> minusConfigurations, Collection<Configuration> testConfigurations, boolean inferModulePath) {
            this.plusConfigurations = plusConfigurations;
            this.minusConfigurations = minusConfigurations;
            this.testConfigurations = testConfigurations;
            this.inferModulePath = inferModulePath;
        }

        public void visit(IdeDependencyVisitor visitor) {
            resolvePlusConfigurations(visitor);
            resolveMinusConfigurations(visitor);
            resolveAuxiliaryArtifacts(visitor);
            visitArtifacts(visitor);
            visitUnresolvedDependencies(visitor);
        }

        private void resolvePlusConfigurations(IdeDependencyVisitor visitor) {
            for (Configuration configuration : plusConfigurations) {
                ArtifactCollection artifacts = getResolvedArtifacts(configuration, visitor);
                SetMultimap<ModuleComponentIdentifier, ComponentArtifactIdentifier> moduleArtifacts = MultimapBuilder.linkedHashKeys().linkedHashSetValues().build();
                for (ResolvedArtifactResult resolvedArtifact : artifacts) {
                    resolvedArtifacts.put(resolvedArtifact.getId(), resolvedArtifact);
                    configurations.put(resolvedArtifact.getId(), configuration);
                    if (resolvedArtifact.getId().getComponentIdentifier() instanceof ModuleComponentIdentifier) {
                        moduleArtifacts.put((ModuleComponentIdentifier) resolvedArtifact.getId().getComponentIdentifier(), resolvedArtifact.getId());
                    }
                }
                moduleArtifactsOfConfigurations.put(configuration, moduleArtifacts);
                collectClassesOfJars(configuration, artifacts);
                if (artifacts.getFailures().isEmpty()) {
                    continue;
                }
                for (UnresolvedDependencyResult unresolvedDependency : getUnresolvedDependencies(configuration, visitor)) {
                    unresolvedDependencies.put(unresolvedDependency.getAttempted(), unresolvedDependency);
                }
            }
        }

        private void resolveMinusConfigurations(IdeDependencyVisitor visitor) {
            for (Configuration configuration : minusConfigurations) {
                ArtifactCollection artifacts = getResolvedArtifacts(configuration, visitor);
                for (ResolvedArtifactResult resolvedArtifact : artifacts) {
                    remove(resolvedArtifact.getId());
                    for (ComponentArtifactIdentifier classes : classesOfJars.get(resolvedArtifact.getId())) {
                        remove(classes);
                    }
                }
                if (artifacts.getFailures().isEmpty()) {
                    continue;
                }
                for (UnresolvedDependencyResult unresolvedDependency : getUnresolvedDependencies(configuration, visitor)) {
                    unresolvedDependencies.remove(unresolvedDependency.getAttempted());
                }
            }
        }

        private void remove(ComponentArtifactIdentifier id) {
            resolvedArtifacts.remove(id);
            configurations.removeAll(id);
        }

        private void collectClassesOfJars(Configuration configuration, ArtifactCollection artifacts) {
            SetMultimap<List<Object>, ComponentArtifactIdentifier> classDirectoriesByVariant = getClassDirectoriesByVariant(artifacts);
            if (classDirectoriesByVariant.isEmpty()) {
                return;
            }
            ArtifactCollection jars = configuration.getIncoming().artifactView(viewConfiguration -> {
                viewConfiguration.lenient(true);
                viewConfiguration.componentFilter(id -> id instanceof ProjectComponentIdentifier);
                viewConfiguration.attributes(attributes -> attributes.attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, jarElements));
            }).getArtifacts();
            Set<ComponentArtifactIdentifier> resolved = new HashSet<>();
            for (ResolvedArtifactResult artifact : artifacts) {
                resolved.add(artifact.getId());
            }
            for (ResolvedArtifactResult jar : jars) {
                // A jar that the configuration resolves on its own, such as a test jar published
                // without a class directories variant, does not stand for any class directories.
                if (isJar(jar) && !resolved.contains(jar.getId())) {
                    classesOfJars.putAll(jar.getId(), classDirectoriesByVariant.get(variantOf(jar)));
                }
            }
        }

        private static SetMultimap<List<Object>, ComponentArtifactIdentifier> getClassDirectoriesByVariant(ArtifactCollection artifacts) {
            SetMultimap<List<Object>, ComponentArtifactIdentifier> classDirectoriesByVariant = MultimapBuilder.hashKeys().linkedHashSetValues().build();
            for (ResolvedArtifactResult artifact : artifacts) {
                if (artifact.getId().getComponentIdentifier() instanceof ProjectComponentIdentifier && isClassesDirectory(artifact)) {
                    classDirectoriesByVariant.put(variantOf(artifact), artifact.getId());
                }
            }
            return classDirectoriesByVariant;
        }

        private ArtifactCollection getResolvedArtifacts(Configuration configuration, final IdeDependencyVisitor visitor) {
            return configuration.getIncoming().artifactView(new Action<ArtifactView.ViewConfiguration>() {
                @Override
                public void execute(ArtifactView.ViewConfiguration viewConfiguration) {
                    viewConfiguration.lenient(true);
                    viewConfiguration.componentFilter(getComponentFilter(visitor));
                }
            }).getArtifacts();
        }

        private Spec<ComponentIdentifier> getComponentFilter(IdeDependencyVisitor visitor) {
            return visitor.isOffline() ? NOT_A_MODULE : Specs.<ComponentIdentifier>satisfyAll();
        }

        private Iterable<UnresolvedDependencyResult> getUnresolvedDependencies(Configuration configuration, IdeDependencyVisitor visitor) {
            if (visitor.isOffline()) {
                return Collections.emptySet();
            }
            return Iterables.filter(configuration.getIncoming().getResolutionResult().getRoot().getDependencies(), UnresolvedDependencyResult.class);
        }

        private void resolveAuxiliaryArtifacts(IdeDependencyVisitor visitor) {
            if (visitor.isOffline()) {
                return;
            }

            Set<ModuleComponentIdentifier> componentIdentifiers = getModuleComponentIdentifiers();
            if (componentIdentifiers.isEmpty()) {
                return;
            }

            Map<Class<? extends Artifact>, DocsType> types = getAuxiliaryArtifactTypes(visitor);
            if (types.isEmpty()) {
                return;
            }

            SetMultimap<ModuleComponentIdentifier, Class<? extends Artifact>> unmatched = findDocumentationMatchingClasspaths(componentIdentifiers, types);
            findDocumentationOfComponentsWithoutVariants(unmatched);
        }

        /**
         * Finds the sources and javadoc of the given components that match each included configuration,
         * recording them under their configuration, component and artifact type.
         * <p>
         * This is the expected way to find sources and javadoc. Documentation variants are selected
         * with the configuration's attributes, the same way as the jars, so sources and javadoc match
         * the jar they are attached to. That includes artifact transforms requested by the configuration
         * and libraries that publish a separate sources or javadoc variant per jar variant.
         * A component may have sources or javadoc in some configurations and not in others,
         * for example when only some of them request an artifact transform.
         *
         * @return the artifact types for which a component has no documentation variant in any
         * included configuration, to be found by {@link #findDocumentationOfComponentsWithoutVariants}
         */
        private SetMultimap<ModuleComponentIdentifier, Class<? extends Artifact>> findDocumentationMatchingClasspaths(
            Set<ModuleComponentIdentifier> componentIdentifiers,
            Map<Class<? extends Artifact>, DocsType> types
        ) {
            SetMultimap<ModuleComponentIdentifier, Class<? extends Artifact>> unmatched = MultimapBuilder.linkedHashKeys().linkedHashSetValues().build();
            for (Map.Entry<Class<? extends Artifact>, DocsType> type : types.entrySet()) {
                Set<ModuleComponentIdentifier> withoutDocumentationVariant = new LinkedHashSet<>(componentIdentifiers);
                for (Configuration configuration : plusConfigurations) {
                    Map<ModuleComponentIdentifier, Set<ResolvedArtifactResult>> documentation = findDocumentationMatchingClasspath(configuration, componentIdentifiers, type.getKey(), type.getValue());
                    for (Map.Entry<ModuleComponentIdentifier, Set<ResolvedArtifactResult>> documentationOfComponent : documentation.entrySet()) {
                        if (!documentationOfComponent.getValue().isEmpty()) {
                            auxiliaryArtifactsOfConfigurations.putAll(new AuxiliaryArtifactKey(configuration, documentationOfComponent.getKey(), type.getKey()), documentationOfComponent.getValue());
                            withoutDocumentationVariant.remove(documentationOfComponent.getKey());
                        }
                    }
                }
                for (ModuleComponentIdentifier componentIdentifier : withoutDocumentationVariant) {
                    unmatched.put(componentIdentifier, type.getKey());
                }
            }
            return unmatched;
        }

        /**
         * Finds the sources or javadoc that match one configuration, for each of the given components it resolves.
         * <p>
         * Another configuration with the same attributes, for which a component resolves to the same
         * artifacts, gets the same sources and javadoc. The IDEA scopes, for example, separate the
         * compile and test classpaths, which hold mostly the same components with the same attributes.
         * Such sources and javadoc are reused from previous visits of the project, and selected only
         * for the remaining components.
         *
         * @return the sources or javadoc of each component, empty for a component without a documentation variant
         */
        private Map<ModuleComponentIdentifier, Set<ResolvedArtifactResult>> findDocumentationMatchingClasspath(
            Configuration configuration,
            Set<ModuleComponentIdentifier> componentIdentifiers,
            Class<? extends Artifact> type,
            DocsType docsType
        ) {
            ImmutableAttributes attributes = ((AttributeContainerInternal) configuration.getAttributes()).asImmutable();
            SetMultimap<ModuleComponentIdentifier, ComponentArtifactIdentifier> moduleArtifacts = moduleArtifactsOfConfigurations.get(configuration);
            Map<ModuleComponentIdentifier, Set<ResolvedArtifactResult>> documentation = new LinkedHashMap<>();
            Map<ModuleComponentIdentifier, ClasspathDocumentationKey> toSelect = new LinkedHashMap<>();
            for (ModuleComponentIdentifier componentIdentifier : moduleArtifacts.keySet()) {
                if (componentIdentifiers.contains(componentIdentifier)) {
                    ClasspathDocumentationKey key = new ClasspathDocumentationKey(attributes, ImmutableSet.copyOf(moduleArtifacts.get(componentIdentifier)), type);
                    Set<ResolvedArtifactResult> selected = documentationMatchingClasspaths.get(key);
                    if (selected != null) {
                        documentation.put(componentIdentifier, selected);
                    } else {
                        toSelect.put(componentIdentifier, key);
                    }
                }
            }
            if (toSelect.isEmpty()) {
                return documentation;
            }

            SetMultimap<ModuleComponentIdentifier, ResolvedArtifactResult> selected = MultimapBuilder.linkedHashKeys().linkedHashSetValues().build();
            for (ResolvedArtifactResult artifact : getDocumentationMatchingClasspath(configuration, toSelect.keySet(), docsType)) {
                selected.put((ModuleComponentIdentifier) artifact.getId().getComponentIdentifier(), artifact);
            }
            for (Map.Entry<ModuleComponentIdentifier, ClasspathDocumentationKey> component : toSelect.entrySet()) {
                Set<ResolvedArtifactResult> documentationOfComponent = ImmutableSet.copyOf(selected.get(component.getKey()));
                documentationMatchingClasspaths.put(component.getValue(), documentationOfComponent);
                documentation.put(component.getKey(), documentationOfComponent);
            }
            return documentation;
        }

        /**
         * Finds sources and javadoc by component, for the components and artifact types that no
         * included configuration has a documentation variant for.
         * <p>
         * This fallback is needed for components that have no documentation variants to select:
         * Ivy modules without Gradle Module Metadata, dependencies that request an artifact
         * explicitly, and modules that publish sources or javadoc jars without declaring a variant
         * for them. The artifacts are found by their classifier or Ivy configuration, without the
         * attributes or artifact transforms of the classpath. Sources or javadoc that failed to
         * download are also requested again here, since a failed variant cannot be told apart
         * from a missing one.
         * <p>
         * Only the artifact types that some component is missing are requested. For example, when
         * every component has a sources variant, sources are not downloaded again by classifier.
         * The artifacts found do not depend on the configuration, so they are reused from previous
         * visits of the project, and requested only for the remaining components.
         */
        private void findDocumentationOfComponentsWithoutVariants(SetMultimap<ModuleComponentIdentifier, Class<? extends Artifact>> unmatched) {
            SetMultimap<ModuleComponentIdentifier, Class<? extends Artifact>> toQuery = MultimapBuilder.linkedHashKeys().linkedHashSetValues().build();
            for (Map.Entry<ModuleComponentIdentifier, Class<? extends Artifact>> entry : unmatched.entries()) {
                Set<ResolvedArtifactResult> found = documentationOfComponentsWithoutVariants.get(new ComponentDocumentationKey(entry.getKey(), entry.getValue()));
                if (found != null) {
                    auxiliaryArtifacts.put(entry.getKey(), entry.getValue(), found);
                } else {
                    toQuery.put(entry.getKey(), entry.getValue());
                }
            }
            if (toQuery.isEmpty()) {
                return;
            }

            ArtifactResolutionResult result = resolutionQueryFactory.createArtifactResolutionQuery()
                .forComponents(toQuery.keySet())
                .withArtifacts(JvmLibrary.class, new LinkedHashSet<>(toQuery.values()))
                .execute();

            for (ComponentArtifactsResult artifactsResult : result.getResolvedComponents()) {
                ModuleComponentIdentifier componentIdentifier = (ModuleComponentIdentifier) artifactsResult.getId();
                for (Class<? extends Artifact> type : toQuery.get(componentIdentifier)) {
                    ImmutableSet.Builder<ResolvedArtifactResult> resolvedArtifactResults = ImmutableSet.builder();
                    for (ArtifactResult artifactResult : artifactsResult.getArtifacts(type)) {
                        if (artifactResult instanceof ResolvedArtifactResult) {
                            resolvedArtifactResults.add((ResolvedArtifactResult) artifactResult);
                        }
                    }
                    Set<ResolvedArtifactResult> found = resolvedArtifactResults.build();
                    documentationOfComponentsWithoutVariants.put(new ComponentDocumentationKey(componentIdentifier, type), found);
                    auxiliaryArtifacts.put(componentIdentifier, type, found);
                }
            }
        }

        /**
         * Selects the documentation variants of the given components, keeping the configuration's
         * attributes so that its artifact transforms apply to them as well.
         */
        private ArtifactCollection getDocumentationMatchingClasspath(Configuration configuration, Set<ModuleComponentIdentifier> componentIdentifiers, DocsType docsType) {
            return configuration.getIncoming().artifactView(viewConfiguration -> {
                viewConfiguration.lenient(true);
                viewConfiguration.withVariantReselection();
                viewConfiguration.componentFilter(componentIdentifiers::contains);
                viewConfiguration.attributes(attributes -> {
                    // Reselection ignores the configuration's attributes, so copy them
                    copyAttributes(configuration.getAttributes(), attributes);
                    attributes.attribute(Category.CATEGORY_ATTRIBUTE, documentation);
                    attributes.attribute(DocsType.DOCS_TYPE_ATTRIBUTE, docsType);
                });
            }).getArtifacts();
        }

        private Set<ModuleComponentIdentifier> getModuleComponentIdentifiers() {
            Set<ModuleComponentIdentifier> componentIdentifiers = new LinkedHashSet<>();
            for (ComponentArtifactIdentifier identifier : resolvedArtifacts.keySet()) {
                ComponentIdentifier componentIdentifier = identifier.getComponentIdentifier();
                if (componentIdentifier instanceof ModuleComponentIdentifier) {
                    componentIdentifiers.add((ModuleComponentIdentifier) componentIdentifier);
                }
            }
            return componentIdentifiers;
        }

        private Map<Class<? extends Artifact>, DocsType> getAuxiliaryArtifactTypes(IdeDependencyVisitor visitor) {
            Map<Class<? extends Artifact>, DocsType> types = new LinkedHashMap<>(2);
            if (visitor.downloadSources()) {
                types.put(SourcesArtifact.class, sourcesDocsType);
            }
            if (visitor.downloadJavaDoc()) {
                types.put(JavadocArtifact.class, javadocDocsType);
            }
            return types;
        }

        /**
         * Returns the auxiliary artifacts selected for the configurations the given artifact was
         * resolved from.
         * <p>
         * Components without documentation variants get those found by the ArtifactResolutionQuery instead.
         */
        private Set<ResolvedArtifactResult> getAuxiliaryArtifacts(ResolvedArtifactResult artifact, ModuleComponentIdentifier componentIdentifier, Class<? extends Artifact> type) {
            Set<ResolvedArtifactResult> result = new LinkedHashSet<>();
            for (Configuration configuration : configurations.get(artifact.getId())) {
                result.addAll(auxiliaryArtifactsOfConfigurations.get(new AuxiliaryArtifactKey(configuration, componentIdentifier, type)));
            }
            if (result.isEmpty()) {
                Set<ResolvedArtifactResult> queried = auxiliaryArtifacts.get(componentIdentifier, type);
                return queried != null ? queried : Collections.emptySet();
            }
            return result;
        }

        private void visitArtifacts(IdeDependencyVisitor visitor) {
            Set<ComponentArtifactIdentifier> classesOfVisitedJars = new HashSet<>();
            for (ComponentArtifactIdentifier jar : classesOfJars.keySet()) {
                if (resolvedArtifacts.containsKey(jar)) {
                    classesOfVisitedJars.addAll(classesOfJars.get(jar));
                }
            }
            for (ResolvedArtifactResult artifact : resolvedArtifacts.values()) {
                if (classesOfVisitedJars.contains(artifact.getId())) {
                    continue;
                }
                ComponentIdentifier componentIdentifier = artifact.getId().getComponentIdentifier();
                Set<Configuration> artifactConfigurations = new HashSet<>(configurations.get(artifact.getId()));
                for (ComponentArtifactIdentifier classes : classesOfJars.get(artifact.getId())) {
                    artifactConfigurations.addAll(configurations.get(classes));
                }
                boolean testOnly = isTestConfiguration(artifactConfigurations);
                boolean asModule = isModule(testOnly, artifact.getFile(), inferModulePath);
                if (componentIdentifier instanceof ProjectComponentIdentifier) {
                    visitor.visitProjectDependency(artifact, testOnly, asModule);
                } else {
                    if (componentIdentifier instanceof ModuleComponentIdentifier) {
                        ModuleComponentIdentifier moduleIdentifier = (ModuleComponentIdentifier) componentIdentifier;
                        Set<ResolvedArtifactResult> sources = getAuxiliaryArtifacts(artifact, moduleIdentifier, SourcesArtifact.class);
                        Set<ResolvedArtifactResult> javaDoc = getAuxiliaryArtifacts(artifact, moduleIdentifier, JavadocArtifact.class);
                        visitor.visitModuleDependency(artifact, sources, javaDoc, testOnly, asModule);
                    } else if (isLocalGroovyDependency(artifact)) {
                        File localGroovySources = shouldDownloadSources(visitor) ? gradleApiSourcesResolver.resolveLocalGroovySources(artifact.getFile().getName()) : null;
                        visitor.visitGradleApiDependency(artifact, localGroovySources, testOnly);
                    } else {
                        visitor.visitFileDependency(artifact, testOnly);
                    }
                }
            }
        }

        private boolean isTestConfiguration(Set<Configuration> configurations) {
            return testConfigurations.containsAll(configurations);
        }

        private void visitUnresolvedDependencies(IdeDependencyVisitor visitor) {
            for (UnresolvedDependencyResult unresolvedDependency : unresolvedDependencies.values()) {
                visitor.visitUnresolvedDependency(unresolvedDependency.getAttempted(), unresolvedDependency.getFailure());
            }
        }

    }

    private boolean isModule(boolean testOnly, File artifact, boolean inferModulePath) {
        // Test code is not treated as modules, as Eclipse does not support compiling two modules in one project anyway.
        // See also: https://bugs.eclipse.org/bugs/show_bug.cgi?id=520667
        //
        // We assume that a test-only dependency is not a module, which corresponds to how Eclipse does test running for modules:
        // It patches the main module with the tests and expects test dependencies to be part of the unnamed module (classpath).
        return javaModuleDetector.isModule(inferModulePath && !testOnly, artifact);
    }

    private static List<Object> variantOf(ResolvedArtifactResult artifact) {
        Set<String> capabilities = new HashSet<>();
        for (Capability capability : artifact.getVariant().getCapabilities()) {
            capabilities.add(capability.getGroup() + ":" + capability.getName());
        }
        return Arrays.asList(artifact.getId().getComponentIdentifier(), capabilities);
    }

    public static boolean isJar(ResolvedArtifactResult artifact) {
        LibraryElements libraryElements = artifact.getVariant().getAttributes().getAttribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE);
        return libraryElements != null && libraryElements.getName().equals(LibraryElements.JAR);
    }

    public static boolean isClassesDirectory(ResolvedArtifactResult artifact) {
        LibraryElements libraryElements = artifact.getVariant().getAttributes().getAttribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE);
        return libraryElements != null
            && (libraryElements.getName().equals(LibraryElements.CLASSES) || libraryElements.getName().equals(LibraryElements.CLASSES_AND_RESOURCES));
    }

    @SuppressWarnings("unchecked")
    private static void copyAttributes(AttributeContainer from, AttributeContainer to) {
        for (Attribute<?> attribute : from.keySet()) {
            Attribute<Object> key = (Attribute<Object>) attribute;
            to.attribute(key, Objects.requireNonNull(from.getAttribute(key)));
        }
    }

    private static boolean isLocalGroovyDependency(ResolvedArtifactResult artifact) {
        String artifactFileName = artifact.getFile().getName();
        String componentIdentifier = artifact.getId().getComponentIdentifier().getDisplayName();
        return (componentIdentifier.equals(GRADLE_API.displayName)
            || componentIdentifier.equals(GRADLE_TEST_KIT.displayName)
            || componentIdentifier.equals(LOCAL_GROOVY.displayName))
            && artifactFileName.startsWith("groovy-");
    }

    private static boolean shouldDownloadSources(IdeDependencyVisitor visitor) {
        return !visitor.isOffline() && visitor.downloadSources();
    }

    private static final Spec<ComponentIdentifier> NOT_A_MODULE = new Spec<ComponentIdentifier>() {
        @Override
        public boolean isSatisfiedBy(ComponentIdentifier id) {
            return !(id instanceof ModuleComponentIdentifier);
        }
    };

    /**
     * Identifies the sources or javadoc of a component, as selected for a configuration.
     */
    private record AuxiliaryArtifactKey(Configuration configuration, ModuleComponentIdentifier componentIdentifier, Class<? extends Artifact> type) {}

    /**
     * Identifies the sources or javadoc selected for a component's artifacts on a classpath with the given attributes.
     */
    private record ClasspathDocumentationKey(ImmutableAttributes attributes, Set<ComponentArtifactIdentifier> artifacts, Class<? extends Artifact> type) {}

    /**
     * Identifies the sources or javadoc found for a component without documentation variants.
     */
    private record ComponentDocumentationKey(ModuleComponentIdentifier componentIdentifier, Class<? extends Artifact> type) {}

}
