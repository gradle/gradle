/*
 * Copyright 2016 the original author or authors.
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

package org.gradle.api.internal.attributes;

import com.google.common.collect.Ordering;
import com.google.common.collect.Sets;
import org.gradle.api.Action;
import org.gradle.api.ActionConfiguration;
import org.gradle.api.attributes.AttributeDisambiguationRule;
import org.gradle.api.attributes.DisambiguationRuleChain;
import org.gradle.api.attributes.MultipleCandidatesDetails;
import org.gradle.internal.action.ConfigurableRule;
import org.gradle.internal.action.DefaultConfigurableRule;
import org.gradle.internal.action.DefaultConfigurableRules;
import org.gradle.internal.action.InstantiatingAction;
import org.gradle.internal.isolation.IsolatableFactory;
import org.gradle.internal.reflect.Instantiator;
import org.gradle.model.internal.type.ModelType;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

public class DefaultDisambiguationRuleChain<T> implements DisambiguationRuleChain<T> {

    private final List<Action<? super MultipleCandidatesDetails<T>>> rules = new ArrayList<>();
    private final Instantiator instantiator;
    private final IsolatableFactory isolatableFactory;

    public DefaultDisambiguationRuleChain(Instantiator instantiator, IsolatableFactory isolatableFactory) {
        this.instantiator = instantiator;
        this.isolatableFactory = isolatableFactory;
    }

    @Override
    public void add(final Class<? extends AttributeDisambiguationRule<T>> ruleClass, Action<? super ActionConfiguration> configureAction) {
        ConfigurableRule<MultipleCandidatesDetails<T>> rule = DefaultConfigurableRule.of(ruleClass, configureAction, isolatableFactory);
        rules.add(createAction(rule, instantiator));
    }

    @Override
    public void add(final Class<? extends AttributeDisambiguationRule<T>> ruleClass) {
        ConfigurableRule<MultipleCandidatesDetails<T>> rule = DefaultConfigurableRule.of(ruleClass);
        rules.add(createAction(rule, instantiator));
    }

    @Override
    public void pickFirst(Comparator<? super T> comparator) {
        Action<? super MultipleCandidatesDetails<T>> rule = AttributeMatchingRules.orderedDisambiguation(comparator, true);
        rules.add(rule);
    }

    @Override
    public void pickLast(Comparator<? super T> comparator) {
        Action<? super MultipleCandidatesDetails<T>> rule = AttributeMatchingRules.orderedDisambiguation(comparator, false);
        rules.add(rule);
    }

    public List<Action<? super MultipleCandidatesDetails<T>>> getRules() {
        return rules;
    }

    public static <T> Action<MultipleCandidatesDetails<T>> createAction(
        ConfigurableRule<MultipleCandidatesDetails<T>> rule,
        Instantiator instantiator
    ) {
        Class<?> ruleClass = rule.getRuleClass();
        Action<MultipleCandidatesDetails<T>> delegate =
            new InstantiatingAction<>(DefaultConfigurableRules.of(rule), instantiator, new ExceptionHandler<>(ruleClass));
        return new ValidatingAction<>(ruleClass, delegate);
    }

    /**
     * Returns the {@link InstantiatingAction} that creates the rule instance for a rule
     * created by {@link #createAction}, or the rule itself if it already is one.
     * Returns {@code null} for any other rule.
     * <p>
     * Serialization codecs use this to recognize wrapped rules: a rule in a chain is
     * a {@link ValidatingAction} around an {@link InstantiatingAction}, so checking
     * {@code rule instanceof InstantiatingAction} alone does not match it.
     */
    @SuppressWarnings("unchecked")
    public static @Nullable InstantiatingAction<MultipleCandidatesDetails<?>> instantiatingActionOf(Action<?> rule) {
        if (rule instanceof ValidatingAction) {
            return (InstantiatingAction<MultipleCandidatesDetails<?>>) ((ValidatingAction<?>) rule).delegate;
        }
        if (rule instanceof InstantiatingAction) {
            return (InstantiatingAction<MultipleCandidatesDetails<?>>) rule;
        }
        return null;
    }

    /**
     * Wraps an {@link InstantiatingAction} with a per-class fail-fast check that the rule's
     * declared type parameter is a supported attribute value type. Implemented as a named
     * inner class rather than a lambda so it can be serialized by the configuration cache
     * (lambda-synthesized classes aren't visible to the CC classloader hierarchy).
     */
    private static class ValidatingAction<T> implements Action<MultipleCandidatesDetails<T>> {
        private final Class<?> ruleClass;
        private final Action<MultipleCandidatesDetails<T>> delegate;

        /**
         * Throttles the reflective type-parameter validation, which would otherwise run on every
         * attribute match. Kept as per-instance state (rather than a static across all rules) so it
         * neither leaks the rule's plugin classloader for the life of the daemon nor suppresses the
         * deprecation on builds after the first. Transient so a config-cache restore re-validates
         * rather than inheriting a stale "already validated" flag.
         */
        private transient volatile boolean validated;

        ValidatingAction(Class<?> ruleClass, Action<MultipleCandidatesDetails<T>> delegate) {
            this.ruleClass = ruleClass;
            this.delegate = delegate;
        }

        @Override
        public void execute(MultipleCandidatesDetails<T> details) {
            if (!validated) {
                validated = true;
                AttributeTypeValidator.validateRuleTypeParameter(ruleClass, AttributeDisambiguationRule.class);
            }
            delegate.execute(details);
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (this == o) {
                return true;
            }
            if (o == null || getClass() != o.getClass()) {
                return false;
            }
            return delegate.equals(((ValidatingAction<?>) o).delegate);
        }

        @Override
        public int hashCode() {
            return delegate.hashCode();
        }
    }

    private static class ExceptionHandler<T> implements InstantiatingAction.ExceptionHandler<MultipleCandidatesDetails<T>> {

        private final Class<?> rule;

        private ExceptionHandler(Class<?> rule) {
            this.rule = rule;
        }

        @Override
        public void handleException(MultipleCandidatesDetails<T> details, Throwable throwable) {
            Set<T> orderedValues = Sets.newTreeSet(Ordering.usingToString());
            orderedValues.addAll(details.getCandidateValues());
            throw new AttributeMatchException(String.format("Could not select value from candidates %s using %s.", orderedValues, ModelType.of(rule).getDisplayName()), throwable);
        }

    }

}
