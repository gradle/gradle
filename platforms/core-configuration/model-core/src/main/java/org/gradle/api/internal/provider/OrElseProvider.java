/*
 * Copyright 2020 the original author or authors.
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

package org.gradle.api.internal.provider;

import org.gradle.internal.Describables;
import org.gradle.internal.DisplayName;
import org.gradle.internal.evaluation.EvaluationScopeContext;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.List;

class OrElseProvider<T> extends AbstractMinimalProvider<T> {
    private final ProviderInternal<T> left;
    private final ProviderInternal<? extends T> right;

    public OrElseProvider(ProviderInternal<T> left, ProviderInternal<? extends T> right) {
        this.left = left;
        this.right = right;
    }

    @Override
    protected String toStringNoReentrance() {
        return String.format("or(%s, %s)", left, right);
    }

    @Nullable
    @Override
    public Class<T> getType() {
        return left.getType();
    }

    @Override
    public ValueProducer getProducer() {
        try (EvaluationScopeContext context = openScope()) {
            return new OrElseValueProducer(context, left, right);
        }
    }

    @Override
    public boolean calculatePresence(ValueConsumer consumer) {
        try (EvaluationScopeContext ignored = openScope()) {
            return left.calculatePresence(consumer) || right.calculatePresence(consumer);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Override
    public ExecutionTimeValue<? extends T> calculateExecutionTimeValue() {
        try (EvaluationScopeContext ignored = openScope()) {
            ExecutionTimeValue<? extends T> leftValue = left.calculateExecutionTimeValue();
            if (leftValue.hasFixedValue()) {
                return leftValue;
            }
            ExecutionTimeValue<? extends T> rightValue = right.calculateExecutionTimeValue();
            if (leftValue.isMissing()) {
                if (rightValue.isMissing()) {
                    return ExecutionTimeValue.value(missingFromEither(leftValue.toValue(), rightValue.toValue()));
                }
                if (rightValue.hasFixedValue() || leftValue.getPathToOrigin().isEmpty()) {
                    return rightValue;
                }
                // Keep the missing left side, which is reported if the right side turns out to be missing too
                return ExecutionTimeValue.changingValue(new OrElseProvider(leftValue.toProvider(), rightValue.getChangingValue()));
            }
            if (rightValue.isMissing() && rightValue.getPathToOrigin().isEmpty()) {
                // simplify
                return leftValue;
            }
            return ExecutionTimeValue.changingValue(
                new OrElseProvider(
                    leftValue.getChangingValue(),
                    rightValue.toProvider()
                )
            );
        }
    }

    @Override
    protected Value<? extends T> calculateOwnValue(ValueConsumer consumer) {
        try (EvaluationScopeContext ignored = openScope()) {
            Value<? extends T> leftValue = left.calculateValue(consumer);
            if (!leftValue.isMissing()) {
                return leftValue;
            }
            Value<? extends T> rightValue = right.calculateValue(consumer);
            if (!rightValue.isMissing()) {
                return rightValue;
            }
            return missingFromEither(leftValue, rightValue);
        }
    }

    // A path to origin is a chain of providers ending in the origin, so it cannot hold two alternative sources.
    // As a compromise, both sides are merged into a single entry naming the origin of each side,
    // and the intermediate properties on either side are not reported.
    private static <T> Value<T> missingFromEither(Value<?> leftValue, Value<?> rightValue) {
        List<DisplayName> leftPath = leftValue.getPathToOrigin();
        List<DisplayName> rightPath = rightValue.getPathToOrigin();
        if (leftPath.isEmpty()) {
            return rightValue.asType();
        }
        if (rightPath.isEmpty()) {
            return leftValue.asType();
        }
        DisplayName leftOrigin = leftPath.get(leftPath.size() - 1);
        DisplayName rightOrigin = rightPath.get(rightPath.size() - 1);
        return Value.missing(Collections.singletonList(Describables.of(leftOrigin, "or", rightOrigin)));
    }
}
