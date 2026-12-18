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

package org.gradle.api.internal.tasks.compile.incremental.processing

import org.gradle.api.internal.tasks.compile.incremental.compilerapi.deps.GeneratedResource
import spock.lang.Specification

class AnnotationProcessingResultTest extends Specification {

    def "merges all fields from another result"() {
        given:
        def target = new AnnotationProcessingResult()
        def targetResource = new GeneratedResource(GeneratedResource.Location.CLASS_OUTPUT, "target.txt")
        def targetAggResource = new GeneratedResource(GeneratedResource.Location.SOURCE_OUTPUT, "target-agg.txt")
        def targetProcessor = new AnnotationProcessorResult(target, "TargetProcessor")
        target.addGeneratedType("GenA", ["OriginA"] as Set)
        target.addGeneratedResource(targetResource, ["OriginA"] as Set)
        target.aggregatedTypes.add("AggA")
        target.generatedAggregatingTypes.add("AggGenA")
        target.generatedAggregatingResources.add(targetAggResource)
        target.annotationProcessorResults.add(targetProcessor)

        def source = new AnnotationProcessingResult()
        def sourceResourceA = new GeneratedResource(GeneratedResource.Location.CLASS_OUTPUT, "source-a.txt")
        def sourceResourceB = new GeneratedResource(GeneratedResource.Location.NATIVE_HEADER_OUTPUT, "source-b.h")
        def sourceAggResource = new GeneratedResource(GeneratedResource.Location.CLASS_OUTPUT, "source-agg.txt")
        def sourceProcessor = new AnnotationProcessorResult(source, "SourceProcessor")
        source.addGeneratedType("GenA2", ["OriginA"] as Set)
        source.addGeneratedType("GenB", ["OriginB"] as Set)
        source.addGeneratedResource(sourceResourceA, ["OriginA"] as Set)
        source.addGeneratedResource(sourceResourceB, ["OriginB"] as Set)
        source.aggregatedTypes.add("AggB")
        source.generatedAggregatingTypes.add("AggGenB")
        source.generatedAggregatingResources.add(sourceAggResource)
        source.annotationProcessorResults.add(sourceProcessor)
        source.fullRebuildCause = "source cause"

        when:
        target.mergeFrom(source)

        then:
        target.generatedTypesWithIsolatedOrigin == [
            OriginA: ["GenA", "GenA2"] as Set,
            OriginB: ["GenB"] as Set
        ]
        target.generatedResourcesWithIsolatedOrigin == [
            OriginA: [targetResource, sourceResourceA] as Set,
            OriginB: [sourceResourceB] as Set
        ]
        target.aggregatedTypes == ["AggA", "AggB"] as Set
        target.generatedAggregatingTypes == ["AggGenA", "AggGenB"] as Set
        target.generatedAggregatingResources == [targetAggResource, sourceAggResource] as Set
        target.annotationProcessorResults == [targetProcessor, sourceProcessor]
        target.fullRebuildCause == "source cause"
    }

    def "preserves existing fullRebuildCause when merging another result"() {
        given:
        def target = new AnnotationProcessingResult()
        target.fullRebuildCause = "existing cause"

        def source = new AnnotationProcessingResult()
        source.fullRebuildCause = "other cause"

        when:
        target.mergeFrom(source)

        then:
        target.fullRebuildCause == "existing cause"
    }

    def "does not share mutable sets between source and target after merge"() {
        given:
        def target = new AnnotationProcessingResult()
        def source = new AnnotationProcessingResult()
        def resource = new GeneratedResource(GeneratedResource.Location.CLASS_OUTPUT, "res.txt")
        source.addGeneratedType("GenA", ["OriginA"] as Set)
        source.addGeneratedResource(resource, ["OriginA"] as Set)

        when:
        target.mergeFrom(source)
        source.addGeneratedType("GenLate", ["OriginA"] as Set)
        source.addGeneratedResource(new GeneratedResource(GeneratedResource.Location.CLASS_OUTPUT, "late.txt"), ["OriginA"] as Set)

        then:
        target.generatedTypesWithIsolatedOrigin == [OriginA: ["GenA"] as Set]
        target.generatedResourcesWithIsolatedOrigin == [OriginA: [resource] as Set]
    }
}
