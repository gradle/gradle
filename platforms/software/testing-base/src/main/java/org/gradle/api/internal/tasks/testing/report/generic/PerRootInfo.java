/*
 * Copyright 2025 the original author or authors.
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

package org.gradle.api.internal.tasks.testing.report.generic;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import org.gradle.api.tasks.testing.TestMetadataEvent;
import org.gradle.api.internal.tasks.testing.results.serializable.OutputEntry;
import org.gradle.api.internal.tasks.testing.results.serializable.OutputRanges;
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResult;
import org.gradle.api.tasks.testing.TestResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public abstract class PerRootInfo {
    public static final class Builder {
        /**
         * Orders builders by the start time of their first result, then by id.
         * <p>
         * This is meant for builders that haven't been merged yet, which have exactly one result.
         */
        static final Comparator<Builder> BY_START_TIME =
            Comparator.comparingLong((Builder builder) -> builder.results.get(0).getStartTime())
                .thenComparingLong(builder -> builder.id);

        private final long id;
        private final List<SerializableTestResult> results;
        private final List<OutputEntry> outputEntries;
        private boolean isLeaf;

        public Builder(long id, SerializableTestResult result, OutputRanges ranges, boolean isLeaf) {
            this.id = id;
            this.results = new ArrayList<>(Collections.singletonList(result));
            this.outputEntries = new ArrayList<>(Collections.singletonList(new OutputEntry(id, ranges)));
            this.isLeaf = isLeaf;
        }

        public long getId() {
            return id;
        }

        public String getName() {
            return results.get(0).getName();
        }

        /**
         * Returns the result of this leaf. A leaf always has exactly one result, as only containers are merged.
         */
        public SerializableTestResult getLeafResult() {
            if (!isLeaf) {
                throw new IllegalStateException("Cannot get the leaf result of a container");
            }
            return results.get(0);
        }

        public boolean isLeaf() {
            return isLeaf;
        }

        public void merge(Builder otherBuilder) {
            if (!otherBuilder.getName().equals(getName())) {
                throw new IllegalArgumentException("Cannot merge PerRootInfo.Builder with different names: " + getName() + " and " + otherBuilder.getName());
            }
            results.addAll(otherBuilder.results);
            outputEntries.addAll(otherBuilder.outputEntries);

            // Clear leaf status if either is not a leaf (this.isLeaf will already be false if applicable)
            if (!otherBuilder.isLeaf) {
                isLeaf = false;
            }
        }

        /**
         * Builds the info, deriving the counts of a container from the infos of its children in the same root.
         */
        public PerRootInfo build(Iterable<PerRootInfo> children) {
            if (isLeaf) {
                if (results.size() > 1) {
                    // We don't support this case because we don't need it currently, so it saves us some complexity.
                    throw new IllegalStateException("Cannot build a leaf PerRootInfo with multiple results");
                }
                // Sanity check: any run with children would have made this a container.
                if (!Iterables.isEmpty(children)) {
                    throw new IllegalStateException("Cannot build a leaf PerRootInfo with children");
                }
                return new SingleResultLeaf(
                    id,
                    results.get(0),
                    outputEntries.get(0).getOutputRanges()
                );
            }
            int totalLeafCount = 0;
            int failedLeafCount = 0;
            int skippedLeafCount = 0;
            for (PerRootInfo child : children) {
                totalLeafCount += child.getTotalLeafCount();
                failedLeafCount += child.getFailedLeafCount();
                skippedLeafCount += child.getSkippedLeafCount();
            }
            if (results.size() == 1) {
                return new SingleResultContainer(
                    id,
                    results.get(0),
                    outputEntries.get(0).getOutputRanges(),
                    totalLeafCount,
                    failedLeafCount,
                    skippedLeafCount
                );
            } else {
                return new MultiResultContainer(
                    id,
                    ImmutableList.copyOf(results),
                    ImmutableList.copyOf(outputEntries),
                    totalLeafCount,
                    failedLeafCount,
                    skippedLeafCount
                );
            }
        }
    }

    /**
     * Optimized representation for a single test result leaf, to avoid the overhead of lists.
     */
    private static final class SingleResultLeaf extends PerRootInfo {
        private final SerializableTestResult result;
        private final OutputRanges outputRanges;

        private SingleResultLeaf(long id, SerializableTestResult result, OutputRanges outputRanges) {
            super(id);
            this.result = result;
            this.outputRanges = outputRanges;
        }

        @Override
        public boolean isLeaf() {
            return true;
        }

        @Override
        public List<SerializableTestResult> getResults() {
            return Collections.singletonList(result);
        }

        @Override
        public List<OutputEntry> getOutputEntries() {
            return Collections.singletonList(new OutputEntry(getId(), outputRanges));
        }

        @Override
        public int getTotalLeafCount() {
            return 1;
        }

        @Override
        public int getFailedLeafCount() {
            return result.getResultType() == TestResult.ResultType.FAILURE ? 1 : 0;
        }

        @Override
        public int getSkippedLeafCount() {
            return result.getResultType() == TestResult.ResultType.SKIPPED ? 1 : 0;
        }

        @Override
        public Iterable<TestMetadataEvent> getMetadatas() {
            return result.getMetadatas();
        }
    }

    private static final class SingleResultContainer extends PerRootInfo {
        private final SerializableTestResult result;
        private final OutputRanges outputRanges;
        private final int totalLeafCount;
        private final int failedLeafCount;
        private final int skippedLeafCount;

        private SingleResultContainer(
            long id,
            SerializableTestResult result,
            OutputRanges outputRanges,
            int totalLeafCount,
            int failedLeafCount,
            int skippedLeafCount
        ) {
            super(id);
            this.result = result;
            this.outputRanges = outputRanges;
            this.totalLeafCount = totalLeafCount;
            this.failedLeafCount = failedLeafCount;
            this.skippedLeafCount = skippedLeafCount;
        }

        @Override
        public boolean isLeaf() {
            return false;
        }

        @Override
        public List<SerializableTestResult> getResults() {
            return Collections.singletonList(result);
        }

        @Override
        public List<OutputEntry> getOutputEntries() {
            return Collections.singletonList(new OutputEntry(getId(), outputRanges));
        }

        @Override
        public int getTotalLeafCount() {
            return totalLeafCount;
        }

        @Override
        public int getFailedLeafCount() {
            return failedLeafCount;
        }

        @Override
        public int getSkippedLeafCount() {
            return skippedLeafCount;
        }

        @Override
        public Iterable<TestMetadataEvent> getMetadatas() {
            return result.getMetadatas();
        }
    }

    private static final class MultiResultContainer extends PerRootInfo {
        private final List<SerializableTestResult> results;
        private final List<OutputEntry> outputEntries;
        private final int totalLeafCount;
        private final int failedLeafCount;
        private final int skippedLeafCount;

        private MultiResultContainer(
            long id,
            List<SerializableTestResult> results,
            List<OutputEntry> outputEntries,
            int totalLeafCount,
            int failedLeafCount,
            int skippedLeafCount
        ) {
            super(id);
            this.results = results;
            this.outputEntries = outputEntries;
            this.totalLeafCount = totalLeafCount;
            this.failedLeafCount = failedLeafCount;
            this.skippedLeafCount = skippedLeafCount;
        }

        @Override
        public boolean isLeaf() {
            return false;
        }

        @Override
        public List<SerializableTestResult> getResults() {
            return results;
        }

        @Override
        public List<OutputEntry> getOutputEntries() {
            return outputEntries;
        }

        @Override
        public int getTotalLeafCount() {
            return totalLeafCount;
        }

        @Override
        public int getFailedLeafCount() {
            return failedLeafCount;
        }

        @Override
        public int getSkippedLeafCount() {
            return skippedLeafCount;
        }

        @Override
        public Iterable<TestMetadataEvent> getMetadatas() {
            return Iterables.concat(
                Iterables.transform(getResults(), SerializableTestResult::getMetadatas)
            );
        }
    }

    private final long id;

    private PerRootInfo(long id) {
        this.id = id;
    }

    /**
     * Returns true if this node is a leaf (has no children).
     *
     * @return true if this is a leaf node
     */
    public abstract boolean isLeaf();

    /**
     * Returns the test results associated with this node. Note that these are not typically separate individual test runs,
     * as leaves are not merged, but rather multiple results for a parent that was run multiple times, e.g.
     * if a class gets run on two test workers. It's up to the reporting layer to decide how to aggregate these.
     *
     * <p>
     * It's guaranteed that there is always at least one result returned by this method.
     * </p>
     *
     * @return the test results
     */
    public abstract List<SerializableTestResult> getResults();

    public long getId() {
        return id;
    }

    public abstract List<OutputEntry> getOutputEntries();

    public abstract int getTotalLeafCount();

    public abstract int getFailedLeafCount();

    public abstract int getSkippedLeafCount();

    /**
     * Returns the result type to show for this node, which for a container combines its own results with those of its
     * leaves.
     */
    public TestResult.ResultType getOverallResultType() {
        if (isLeaf()) {
            // For leaf nodes, we use the result type of the single result
            if (getResults().size() > 1) {
                throw new IllegalStateException("Leaf nodes should only have one result");
            }
            return getResults().get(0).getResultType();
        }
        // For container nodes, we use failure if any of its own results failed, so its failure isn't hidden if all
        // its children passed, and otherwise the worst result type of its children.
        //
        // This ignores the container's other results because containers made out of all skipped tests
        // may be marked as successful in the result, but we want to show them as skipped if all their children are skipped.
        if (getFailedLeafCount() > 0 || getResults().stream().anyMatch(r -> r.getResultType() == TestResult.ResultType.FAILURE)) {
            return TestResult.ResultType.FAILURE;
        }
        if (getSkippedLeafCount() > 0) {
            return TestResult.ResultType.SKIPPED;
        }
        return TestResult.ResultType.SUCCESS;
    }

    public abstract Iterable<TestMetadataEvent> getMetadatas();

    /**
     * Returns whether this node is a leaf that was executed by a retry of the built-in test retry.
     * Containers are never retried, as only leaves are kept as separate runs.
     */
    public boolean isRetried() {
        return isLeaf() && getResults().get(0).isRetried();
    }
}
