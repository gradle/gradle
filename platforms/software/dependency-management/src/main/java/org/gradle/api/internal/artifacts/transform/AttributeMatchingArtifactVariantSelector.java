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

package org.gradle.api.internal.artifacts.transform;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import org.gradle.api.internal.FeaturePreviews;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.artifact.BrokenResolvedArtifactSet;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.artifact.ResolvedArtifactSet;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.artifact.ResolvedVariant;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.artifact.ResolvedVariantSet;
import org.gradle.api.internal.attributes.AttributeSchemaServices;
import org.gradle.api.internal.attributes.AttributesFactory;
import org.gradle.api.internal.attributes.ImmutableAttributes;
import org.gradle.api.internal.attributes.ImmutableAttributesEntry;
import org.gradle.api.internal.attributes.immutable.ImmutableAttributesSchema;
import org.gradle.api.internal.attributes.matching.AttributeMatcher;
import org.gradle.api.internal.attributes.matching.AttributeMatchingCandidate;
import org.gradle.internal.component.resolution.failure.ResolutionFailureHandler;
import org.gradle.internal.component.resolution.failure.exception.AbstractResolutionFailureException;
import org.gradle.internal.component.resolution.failure.type.AmbiguousArtifactTransformsFailure;
import org.gradle.internal.component.resolution.failure.type.AmbiguousArtifactsFailure;
import org.gradle.internal.deprecation.DeprecationLogger;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * An {@link ArtifactVariantSelector} that uses attribute matching to select a matching set of artifacts.
 * <p>
 * If no producer variant is compatible with the requested attributes, this selector will attempt to construct a chain of artifact
 * transforms that can produce a variant compatible with the requested attributes.
 * <p>
 * A primary variant without artifacts whose configuration declares secondary variants is a candidate like any other, and is selected when it is the best match.
 * Prior to Gradle 11, selecting it requires the {@link FeaturePreviews.Feature#CONSIDER_ARTIFACTLESS_PRIMARY_VARIANTS} feature preview.
 * Without it, such a variant is not eligible for selection, and a deprecation warning is emitted when considering it would change the result:
 * when it, or a transformation of it, would be selected, or when it would make the match ambiguous. A lenient request that resolves to no artifacts
 * either way, since nothing else matches and the variant has no artifacts, emits none.
 * <p>
 * An instance of {@link ResolutionFailureHandler} is injected in the constructor
 * to allow the caller to handle failures in a consistent manner as during graph variant selection.
 */
public class AttributeMatchingArtifactVariantSelector implements ArtifactVariantSelector {
    private final ImmutableAttributesSchema consumerSchema;
    private final AttributesFactory attributesFactory;
    private final AttributeSchemaServices attributeSchemaServices;
    private final ResolutionFailureHandler failureHandler;
    private final TransformationChainSelector transformationChainSelector;
    private final boolean artifactlessPrimaryVariantSelectionEnabled;

    /**
     * The context and advice of each deprecation about primary variants without artifacts already reported by this selector.
     * <p>
     * The deprecation logger only skips a message it already logged from the same build script location, and compares the whole formatted
     * message, including the context and advice, not just the constant summary. A resolution result can be queried from many locations,
     * such as each line of a build script that reads its artifacts, and each query selects artifacts again. Without this, the same deprecation
     * would be reported once per location rather than once per variant and advice. It lives as long as this selector, which serves every
     * artifact selection from one resolution result, possibly concurrently.
     */
    private final Set<String> reportedDeprecations = ConcurrentHashMap.newKeySet();

    public AttributeMatchingArtifactVariantSelector(
        ImmutableAttributesSchema consumerSchema,
        ConsumerProvidedVariantFinder transformationChainBuilder,
        AttributesFactory attributesFactory,
        AttributeSchemaServices attributeSchemaServices,
        ResolutionFailureHandler failureHandler,
        boolean artifactlessPrimaryVariantSelectionEnabled
    ) {
        this.consumerSchema = consumerSchema;
        this.attributesFactory = attributesFactory;
        this.attributeSchemaServices = attributeSchemaServices;
        this.failureHandler = failureHandler;
        this.transformationChainSelector = new TransformationChainSelector(transformationChainBuilder, failureHandler);
        this.artifactlessPrimaryVariantSelectionEnabled = artifactlessPrimaryVariantSelectionEnabled;
    }

    @Override
    public ResolvedArtifactSet select(ResolvedVariantSet producer, ImmutableAttributes requestAttributes, boolean allowNoMatchingVariants) {
        try {
            AttributeMatcher attributeMatcher = attributeSchemaServices.getMatcher(consumerSchema, producer.getProducerSchema());
            ImmutableAttributes targetAttributes = attributesFactory.concat(requestAttributes, producer.getOverriddenAttributes());
            WarningArtifactVariantSelector selector = new WarningArtifactVariantSelector(producer, targetAttributes, attributeMatcher);

            // A configuration whose primary variant has no artifacts, but which declares secondary variants, can now keep its
            // primary variant as a potential candidate.  This was previously unselectable (for no good reason) prior to Gradle 9.10.
            // The new behavior (keeping such a primary as a potential candidate) is either enabled via the flag, or if there is
            // no such artifactless primary; we can select among all candidates.  In Gradle 11, we don't need this if, since
            // we will always include the primary as a candidate - this change will allow us to greatly simplify this class.
            boolean includePrimaryAsCandidate = artifactlessPrimaryVariantSelectionEnabled || !selector.hasPreviouslyUnselectablePrimary();
            return includePrimaryAsCandidate ? selector.selectIncludingPrimary(allowNoMatchingVariants) : selector.selectExcludingPrimary(allowNoMatchingVariants);
        } catch (Exception t) {
            return new BrokenResolvedArtifactSet(failureHandler.unknownArtifactVariantSelectionFailure(producer, requestAttributes, t));
        }
    }

    /**
     * Selects among the producer's variants looking for a single direct match, or else a single chain of transformations.
     * <p>
     * Each selection either considers the producer's previously unselectable primary variant, if any, as a candidate,
     * or only the other variants.
     * Selecting among the other variants emits a deprecation when considering the primary variant would change the result:
     * when it, or a transformation of it, would be selected, or when it would make the match ambiguous. The deprecation is reported
     * once per distinct message per resolution, so once per producer, variant, and advice, since different requests can need different advice.
     * See {@link AttributeMatchingArtifactVariantSelector#reportedDeprecations}.
     * <p>
     * Deciding about the primary variant without artifacts reuses the selections among all candidates and among the other variants, each made once.
     * Nothing is memoized here, since the attribute matcher and the transformation chain finder cache their results.
     * <p>
     * This class can be radically simplified and inlined in Gradle 11, when the deprecation is removed.
     */
    private final class WarningArtifactVariantSelector {
        /**
         * The advice to make the primary variant without artifacts incompatible with the request, which follows the context that names it.
         */
        private static final String VARIANT_ADVICE = "add attributes to that variant so that it no longer matches";

        private final ImmutableAttributes targetAttributes;
        private final AttributeMatcher matcher;

        private final ResolvedVariantSet allCandidateVariants;
        @Nullable
        private final ResolvedVariant previouslyUnselectablePrimary;
        /**
         * Built on first use, since only selections that exclude the previously unselectable primary variant need it.
         * Each instance serves a single selection, so this needs no synchronization.
         */
        @Nullable
        private ResolvedVariantSet candidatesWithoutPreviouslyUnselectablePrimary;

        WarningArtifactVariantSelector(
            ResolvedVariantSet allCandidateVariants,
            ImmutableAttributes targetAttributes,
            AttributeMatcher matcher
        ) {
            this.allCandidateVariants = allCandidateVariants;
            this.targetAttributes = targetAttributes;
            this.matcher = matcher;
            this.previouslyUnselectablePrimary = findPreviouslyUnselectablePrimary(allCandidateVariants);
        }

        /**
         * Returns the primary variant without artifacts among the variants, or {@code null} if there is none.
         * <p>
         * This runs for every selection from every producer, most of which have no such variant, so it loops rather than streams to avoid allocating.
         */
        @Nullable
        private static ResolvedVariant findPreviouslyUnselectablePrimary(ResolvedVariantSet variants) {
            for (ResolvedVariant candidate : variants.getCandidates()) {
                if (candidate.isPreviouslyUnselectable()) {
                    return candidate;
                }
            }
            return null;
        }

        /**
         * Returns the given variants without the given variant.
         * <p>
         * This method, and the {@link ResolvedVariantSet#subset(ImmutableList)} method it calls, are meant to be removed entirely in Gradle 11.
         */
        private static ResolvedVariantSet excluding(ResolvedVariantSet variants, ResolvedVariant variant) {
            ImmutableList<ResolvedVariant> others = variants.getCandidates().stream()
                .filter(candidate -> candidate != variant)
                .collect(ImmutableList.toImmutableList());
            return variants.subset(others);
        }

        /**
         * Does the producer have a previously unselectable primary variant, which has no artifacts?
         */
        boolean hasPreviouslyUnselectablePrimary() {
            return previouslyUnselectablePrimary != null;
        }

        /**
         * Selects among all candidates, including the previously unselectable primary variant, if any.
         *
         * @return the selected artifacts, or {@link ResolvedArtifactSet#EMPTY} if none match and {@code allowNoMatchingVariants} is true
         * @throws AbstractResolutionFailureException if several variants match, several chains match and cannot be disambiguated,
         * or none match and {@code allowNoMatchingVariants} is false
         */
        public ResolvedArtifactSet selectIncludingPrimary(boolean allowNoMatchingVariants) {
            AttributeMatchingCandidate selected = getSingleMatchOrThrow(true);
            return artifactsOf(selected, true, allowNoMatchingVariants);
        }

        /**
         * Selects among the variants other than the previously unselectable primary variant, as prior to Gradle 9.10, and emits the deprecation
         * if considering the primary variant would change the result.
         * <p>
         * This first selects among all candidates. If that selects another variant, or a transformation of another variant, that is also the result
         * without the primary variant. That assumes that removing a candidate that is not selected does not change which candidate is selected,
         * which holds for disambiguation rules that do not depend on the whole set of candidates. Otherwise, it selects again among the other variants.
         * <p>
         * Must only be called if there is a previously unselectable primary variant.
         *
         * @return the selected artifacts, or {@link ResolvedArtifactSet#EMPTY} if none match and {@code allowNoMatchingVariants} is true
         * @throws AbstractResolutionFailureException if several variants match, several chains match and cannot be disambiguated,
         * or none match and {@code allowNoMatchingVariants} is false
         */
        public ResolvedArtifactSet selectExcludingPrimary(boolean allowNoMatchingVariants) {
            // The caller only selects excluding the primary variant if there is one
            ResolvedVariant primary = Objects.requireNonNull(previouslyUnselectablePrimary);

            // Select among all candidates first, to check if including the primary would change the result: would it be selected,
            // or make the match ambiguous?
            boolean primaryWouldBeSelected = false;
            boolean matchWithPrimaryIsAmbiguous = false;
            try {
                AttributeMatchingCandidate selected = getSingleMatchOrThrow(true);
                primaryWouldBeSelected = selected == primary || (selected instanceof TransformedVariant transformationChain && transformationChain.getRoot() == primary);
                if (selected != null && !primaryWouldBeSelected) {
                    // Considering the primary variant finds a result that is NOT the primary, so just return that result (fast success path).
                    // Transforming it from all candidates gives the same artifacts as from the other variants, without building that subset.
                    return artifactsOf(selected, true, allowNoMatchingVariants);
                }
            } catch (AbstractResolutionFailureException e) {
                // We're expecting ambiguity here. Any other failure counts as not selecting the primary variant, since selecting prior to
                // Gradle 9.10 never evaluated it, rather than as evidence that the primary variant would be selected.
                matchWithPrimaryIsAmbiguous = isAmbiguity(e);
            } catch (RuntimeException e) {
                // Selecting failed for another reason, such as a compatibility or disambiguation rule that throws for the primary variant. This counts as
                // not selecting it, since selecting prior to Gradle 9.10 never evaluated it, rather than failing a selection that would otherwise succeed.
            }

            // Select excluding the primary, as was done prior to Gradle 9.10. Keep any failure to throw after nagging.
            AttributeMatchingCandidate selectedWithoutPrimary = null;
            RuntimeException failureWithoutPrimary = null;
            try {
                selectedWithoutPrimary = getSingleMatchOrThrow(false);
            } catch (RuntimeException e) {
                failureWithoutPrimary = e;
            }

            // Determine if including the primary variant would change the result
            boolean includingPrimaryChangesResult;
            if (primaryWouldBeSelected) {
                // A lenient request that nothing else matches resolves to no artifacts either way: now since nothing else matches,
                // and starting with Gradle 11 since the primary variant, or a transformation of it, has no artifacts
                boolean selectsNothingWithoutPrimary = selectedWithoutPrimary == null && failureWithoutPrimary == null;
                includingPrimaryChangesResult = !(allowNoMatchingVariants && selectsNothingWithoutPrimary);
            } else if (matchWithPrimaryIsAmbiguous) {
                // Several variants match directly, or else several chains of transformations match. The primary variant is part of the ambiguity
                // if it matches directly. Otherwise, it still causes the ambiguity unless selecting among the other variants is ambiguous too:
                // disambiguating compares the attributes of all candidates, even incompatible ones, so a primary variant that lacks an attribute
                // of the others, such as artifactType, can stop it from preferring one of them, or chains of transformations of it can tie.
                List<ResolvedVariant> directMatches = getDirectMatches(true);
                includingPrimaryChangesResult = directMatches.contains(primary) || !isAmbiguity(failureWithoutPrimary);
            } else {
                includingPrimaryChangesResult = false;
            }

            // Nag if necessary (since the deprecation also applies when selecting among the other variants fails), then return the result or throw
            if (includingPrimaryChangesResult) {
                nagAboutIgnoredPrimary(primary, selectedWithoutPrimary);
            }
            if (failureWithoutPrimary == null) {
                return artifactsOf(selectedWithoutPrimary, false, allowNoMatchingVariants);
            } else {
                throw failureWithoutPrimary;
            }
        }

        /**
         * Is the failure a match among several variants, or several chains of transformations, that cannot be disambiguated?
         */
        private static boolean isAmbiguity(@Nullable RuntimeException failure) {
            return failure instanceof AbstractResolutionFailureException resolutionFailure
                && (resolutionFailure.getFailure() instanceof AmbiguousArtifactsFailure || resolutionFailure.getFailure() instanceof AmbiguousArtifactTransformsFailure);
        }

        /**
         * Returns the single variant that matches directly, or else the single chain of transformations that produces a suitable virtual variant,
         * or {@code null} if none match.
         *
         * @throws AbstractResolutionFailureException if several variants match, or several chains match and cannot be disambiguated
         */
        @Nullable
        private AttributeMatchingCandidate getSingleMatchOrThrow(boolean includePrimary) {
            List<ResolvedVariant> matchingVariants = getDirectMatches(includePrimary);
            if (matchingVariants.size() == 1) {
                return matchingVariants.get(0);
            } else if (matchingVariants.size() > 1) {
                throw failureHandler.ambiguousArtifactsFailure(matcher, getCandidates(includePrimary), targetAttributes, matchingVariants);
            }

            // We found no matching variant.  Attempt to select a chain of transformations that produces a suitable virtual variant.
            return getMatchingTransformationChain(includePrimary);
        }

        /**
         * Returns the artifacts of the selected variant, or of the selected chain of transformations.
         *
         * @return the artifacts, or {@link ResolvedArtifactSet#EMPTY} if nothing is selected and {@code allowNoMatchingVariants} is true
         * @throws AbstractResolutionFailureException if nothing is selected and {@code allowNoMatchingVariants} is false
         */
        private ResolvedArtifactSet artifactsOf(@Nullable AttributeMatchingCandidate selected, boolean includePrimary, boolean allowNoMatchingVariants) {
            if (selected instanceof ResolvedVariant variant) {
                return variant.getArtifacts();
            } else if (selected instanceof TransformedVariant transformationChain) {
                return getCandidates(includePrimary).transformCandidate(transformationChain.getRoot(), transformationChain.getTransformedVariantDefinition());
            } else if (allowNoMatchingVariants) {
                return ResolvedArtifactSet.EMPTY;
            } else {
                throw failureHandler.noCompatibleArtifactFailure(matcher, getCandidates(includePrimary), targetAttributes);
            }
        }

        private ResolvedVariantSet getCandidates(boolean includePrimary) {
            if (includePrimary) {
                return allCandidateVariants;
            }
            if (candidatesWithoutPreviouslyUnselectablePrimary == null) {
                // Only selections that exclude the primary variant get here, and they only happen if there is one
                candidatesWithoutPreviouslyUnselectablePrimary = excluding(allCandidateVariants, Objects.requireNonNull(previouslyUnselectablePrimary));
            }
            return candidatesWithoutPreviouslyUnselectablePrimary;
        }

        /**
         * Returns the variants that match the requested attributes directly.
         */
        private List<ResolvedVariant> getDirectMatches(boolean includePrimary) {
            return matcher.matchMultipleCandidates(getCandidates(includePrimary).getCandidates(), targetAttributes);
        }

        /**
         * Returns the chain of transformations that produces a suitable virtual variant, or {@code null} if there is none.
         *
         * @throws AbstractResolutionFailureException if several chains match and cannot be disambiguated
         */
        @Nullable
        private TransformedVariant getMatchingTransformationChain(boolean includePrimary) {
            return transformationChainSelector.selectTransformationChain(getCandidates(includePrimary), targetAttributes, matcher).orElse(null);
        }

        /**
         * Emits the deprecation for ignoring the primary variant without artifacts, unless it is already reported.
         *
         * @param selectedWithoutPrimary the variant, or chain of transformations, selected among the other variants, if any, for the advice
         */
        private void nagAboutIgnoredPrimary(ResolvedVariant primary, @Nullable AttributeMatchingCandidate selectedWithoutPrimary) {
            String context = "Selecting artifacts from " + allCandidateVariants.asDescribable().getDisplayName() + " ignored variant '" + primary.asDescribable().getDisplayName() + "', which would otherwise have changed the result.";
            String advice = buildAdvice(primary, selectedWithoutPrimary) + "; " + VARIANT_ADVICE + "; or enable the '" +
                FeaturePreviews.Feature.CONSIDER_ARTIFACTLESS_PRIMARY_VARIANTS.name() + "' feature preview.";
            if (reportedDeprecations.add(context + " " + advice)) {
                // The summary is the same for every variant, which is named in the context instead. The problem name, which the problems report
                // groups deprecations by, is also the same. The printed message includes the context and advice, and the deprecation logger only
                // skips a message it already logged from the same build script location, so deprecations are deduplicated here. See reportedDeprecations.
                DeprecationLogger.deprecateBehaviour("Artifact selection ignores primary variants without artifacts.")
                    .withProblemName("Ignoring primary variants without artifacts")
                    .withContext(context)
                    .withAdvice(advice)
                    .startingWithGradle11("primary variants without artifacts will be selected when they are the best match")
                    .withUpgradeGuideSection(9, "variants_with_no_artifacts")
                    .nagUser();
            }
        }

        /**
         * Returns the advice to make the request more precise, so that the primary variant without artifacts is no longer the best match.
         * <p>
         * It lists the attributes, as {@code name=value}, that the single variant selected without the primary variant declares, but the primary
         * variant lacks or has with another value, excluding attributes already requested and empty values. Requesting one of these makes the request
         * more precise. Nothing is suggested if no single variant is selected, since then no attribute is safe to suggest.
         */
        private String buildAdvice(ResolvedVariant primary, @Nullable AttributeMatchingCandidate selectedWithoutPrimary) {
            ImmutableSet.Builder<String> attributes = ImmutableSet.builder();
            if (selectedWithoutPrimary != null) {
                for (ImmutableAttributesEntry<?> entry : selectedWithoutPrimary.getAttributes().getEntries()) {
                    String name = entry.getKey().getName();
                    String value = String.valueOf(entry.getIsolatedValue());
                    if (value.isEmpty() || targetAttributes.findEntry(name) != null) {
                        continue;
                    }
                    ImmutableAttributesEntry<?> primaryEntry = primary.getAttributes().findEntry(name);
                    if (primaryEntry == null || !Objects.equals(primaryEntry.getIsolatedValue(), entry.getIsolatedValue())) {
                        attributes.add(name + "=" + value);
                    }
                }
            }
            Set<String> attributesNotOnPrimary = attributes.build();
            return attributesNotOnPrimary.isEmpty()
                ? "Request attributes that only the intended variant matches"
                : "Request one of these attributes: " + String.join(", ", attributesNotOnPrimary);
        }
    }
}
