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

package org.gradle.api.internal.artifacts.ivyservice.resolveengine.artifact;

import org.gradle.api.GradleException;
import org.gradle.api.artifacts.component.ProjectComponentIdentifier;
import org.gradle.api.internal.artifacts.DownloadArtifactBuildOperationType;
import org.gradle.api.internal.attributes.ImmutableAttributes;
import org.gradle.api.internal.file.FileCollectionInternal;
import org.gradle.api.internal.project.UnknownProjectStateException;
import org.gradle.api.internal.tasks.TaskDependencyResolveContext;
import org.gradle.internal.DisplayName;
import org.gradle.internal.model.CalculatedValue;
import org.gradle.internal.Try;
import org.gradle.internal.component.external.model.ImmutableCapabilities;
import org.gradle.internal.component.model.ComponentArtifactMetadata;
import org.gradle.internal.component.model.VariantIdentifier;
import org.gradle.internal.component.model.VariantResolveMetadata;
import org.gradle.internal.lazy.Lazy;
import org.gradle.internal.operations.BuildOperationContext;
import org.gradle.internal.operations.BuildOperationDescriptor;
import org.gradle.internal.operations.BuildOperationQueue;
import org.gradle.internal.operations.RunnableBuildOperation;
import org.gradle.internal.resolve.resolver.ComponentArtifactResolver;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;

import static org.gradle.api.internal.artifacts.ivyservice.resolveengine.artifact.ResolvedArtifactSet.EMPTY;

public class ArtifactBackedResolvedVariant implements ResolvedVariant {

    private final VariantResolveMetadata.Identifier identifier;
    private final VariantIdentifier sourceVariantId;
    private final DisplayName displayName;
    private final ImmutableAttributes attributesWithoutArtifactExtension;
    private final Lazy<ImmutableAttributes> attributes;
    private final ImmutableCapabilities capabilities;
    private final List<? extends ComponentArtifactMetadata> artifacts;
    private final ComponentArtifactResolver componentArtifactResolver;

    public ArtifactBackedResolvedVariant(
        VariantResolveMetadata.@Nullable Identifier identifier,
        VariantIdentifier sourceVariantId,
        DisplayName displayName,
        ImmutableAttributes attributesWithoutArtifactExtension,
        Supplier<ImmutableAttributes> attributes,
        ImmutableCapabilities capabilities,
        List<? extends ComponentArtifactMetadata> artifacts,
        ComponentArtifactResolver componentArtifactResolver
    ) {
        this.identifier = identifier;
        this.sourceVariantId = sourceVariantId;
        this.displayName = displayName;
        this.attributesWithoutArtifactExtension = attributesWithoutArtifactExtension;
        this.attributes = Lazy.locking().of(attributes);
        this.capabilities = capabilities;
        this.artifacts = artifacts;
        this.componentArtifactResolver = componentArtifactResolver;
    }

    @Override
    public VariantIdentifier getSourceVariantId() {
        return sourceVariantId;
    }

    @Override
    public ResolvedArtifactSet getArtifacts() {
        Collection<? extends ResolvableArtifact> resolvedArtifacts;
        try {
            resolvedArtifacts = componentArtifactResolver.resolveArtifacts(artifacts);
        } catch (UnknownProjectStateException e) {
            return new UnavailableResolvedArtifactSet(new GradleException("Could not resolve " + displayName.getDisplayName() + ".", e));
        } catch (Exception e) {
            return new UnavailableResolvedArtifactSet(e);
        }
        if (resolvedArtifacts.isEmpty()) {
            return EMPTY;
        }
        if (resolvedArtifacts.size() == 1) {
            return new SingleArtifactSet(displayName, sourceVariantId, getAttributes(), capabilities, resolvedArtifacts.iterator().next());
        }

        List<SingleArtifactSet> artifactSets = new ArrayList<>(resolvedArtifacts.size());
        for (ResolvableArtifact artifact : resolvedArtifacts) {
            artifactSets.add(new SingleArtifactSet(displayName, sourceVariantId, getAttributes(), capabilities, artifact));
        }
        return CompositeResolvedArtifactSet.of(artifactSets);
    }

    @Override
    public VariantResolveMetadata.Identifier getIdentifier() {
        return identifier;
    }

    @Override
    public String toString() {
        return displayName.getDisplayName();
    }

    @Override
    public DisplayName asDescribable() {
        return displayName;
    }

    @Override
    public ImmutableAttributes getAttributes() {
        return attributes.get();
    }

    @Override
    public ImmutableAttributes getAttributesWithoutArtifactExtension() {
        return attributesWithoutArtifactExtension;
    }

    @Override
    public ImmutableCapabilities getCapabilities() {
        return capabilities;
    }

    private static class SingleArtifactSet implements ResolvedArtifactSet, ResolvedArtifactSet.Artifacts {

        private final DisplayName artifactSetName;
        private final VariantIdentifier sourceVariantId;
        private final ImmutableAttributes variantAttributes;
        private final ImmutableCapabilities capabilities;
        private final ResolvableArtifact artifact;

        SingleArtifactSet(
            DisplayName artifactSetName,
            VariantIdentifier sourceVariantId,
            ImmutableAttributes variantAttributes,
            ImmutableCapabilities capabilities,
            ResolvableArtifact artifact
        ) {
            this.artifactSetName = artifactSetName;
            this.sourceVariantId = sourceVariantId;
            this.variantAttributes = variantAttributes;
            this.capabilities = capabilities;
            this.artifact = artifact;
        }

        @Override
        public void visit(Visitor visitor) {
            visitor.visitArtifacts(this);
        }

        @Override
        public void startFinalization(BuildOperationQueue<RunnableBuildOperation> actions, boolean requireFiles) {
            if (requireFiles) {
                if (artifact.isResolveSynchronously()) {
                    // Resolve it now
                    artifact.getFileSource().finalizeIfNotAlready();
                } else {
                    // Resolve it later
                    actions.add(new DownloadArtifactFile(artifact));
                }
            }
        }

        @Override
        public void visit(ArtifactVisitor visitor) {
            if (visitor.requireArtifactFiles()) {
                Try<@Nullable File> file = artifact.getFileSource().getValue();
                if (!file.isSuccessful()) {
                    visitor.visitFailure(file.getFailure().get());
                    return;
                }
                if (file.get() == null) {
                    // An optional artifact that does not exist
                    return;
                }
            }
            visitor.visitArtifact(artifactSetName, sourceVariantId, variantAttributes, capabilities, artifact);
            visitor.endVisitCollection(FileCollectionInternal.OTHER);
        }

        @Override
        public void visitTransformSources(TransformSourceVisitor visitor) {
            if (artifact.getId().getComponentIdentifier() instanceof ProjectComponentIdentifier && !isKnownToNotExist(artifact)) {
                visitor.visitArtifact(artifact);
            }
        }

        /**
         * Project artifacts that do not exist are resolved eagerly to a null file and must not be transformed.
         */
        private static boolean isKnownToNotExist(ResolvableArtifact artifact) {
            CalculatedValue<@Nullable File> fileSource = artifact.getFileSource();
            return fileSource.isFinalized() && fileSource.getValue().isSuccessful() && fileSource.get() == null;
        }

        @Override
        public void visitDependencies(TaskDependencyResolveContext context) {
            context.add(artifact);
        }

        @Override
        public String toString() {
            return artifact.getId().getDisplayName();
        }

    }

    private static class DownloadArtifactFile implements RunnableBuildOperation {
        private final ResolvableArtifact artifact;

        DownloadArtifactFile(ResolvableArtifact artifact) {
            this.artifact = artifact;
        }

        @Override
        public void run(BuildOperationContext context) {
            artifact.getFileSource().finalizeIfNotAlready();
            context.setResult(DownloadArtifactBuildOperationType.RESULT);
        }

        @Override
        public BuildOperationDescriptor.Builder description() {
            String displayName = artifact.getId().getDisplayName();
            return BuildOperationDescriptor.displayName("Resolve " + displayName)
                .details(new DownloadArtifactBuildOperationType.DetailsImpl(displayName));
        }
    }

}
