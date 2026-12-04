/*
 * Copyright 2019 the original author or authors.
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

package org.gradle.api.internal.tasks.properties;

import org.gradle.api.internal.provider.PropertyInternal;
import org.gradle.api.internal.provider.ProviderInternal;
import org.gradle.api.internal.provider.ValueSupplier.ValueConsumer;
import org.gradle.api.problems.ProblemSpec;
import org.gradle.api.provider.HasConfigurableValue;
import org.gradle.api.provider.Provider;
import org.gradle.internal.DisplayName;
import org.gradle.internal.properties.PropertyValue;
import org.gradle.internal.reflect.validation.TypeValidationContext;
import org.gradle.util.internal.DeferredUtil;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import static org.gradle.internal.deprecation.Documentation.userManual;

public abstract class AbstractValidatingProperty implements ValidatingProperty {
    private final String propertyName;
    private final PropertyValue value;
    private final boolean optional;
    private final ValidationAction validationAction;

    public AbstractValidatingProperty(String propertyName, PropertyValue value, boolean optional, ValidationAction validationAction) {
        this.propertyName = propertyName;
        this.value = value;
        this.optional = optional;
        this.validationAction = validationAction;
    }

    private static final String VALUE_NOT_SET = "VALUE_NOT_SET";

    static final class NestedProvider {
        private final Provider<?> provider;

        NestedProvider(Provider<?> provider) {
            this.provider = provider;
        }
    }

    private static List<DisplayName> pathToOrigin(@Nullable Object value, @Nullable Object missingValue) {
        if (!(missingValue instanceof ProviderInternal)) {
            return Collections.emptyList();
        }
        List<DisplayName> pathToOrigin = ((ProviderInternal<?>) missingValue).calculateValue(ValueConsumer.IgnoreUnsafeRead).getPathToOrigin();
        // A property is reported by its own name, which starts its path if it has one, unlike a provider nested in its value
        boolean startsWithOwnName = value instanceof PropertyInternal && ((PropertyInternal<?>) value).hasDeclaredDisplayName();
        return startsWithOwnName ? pathToOrigin.subList(1, pathToOrigin.size()) : pathToOrigin;
    }

    public static void reportValueNotSet(String propertyName, TypeValidationContext context, @Nullable Object valueHolder) {
        boolean nested = valueHolder instanceof NestedProvider;
        @Nullable Object missingValue = nested ? ((NestedProvider) valueHolder).provider : valueHolder;
        List<DisplayName> pathToOrigin = pathToOrigin(valueHolder, missingValue);
        context.visitPropertyError(problem -> {
            ProblemSpec problemSpec = problem.forProperty(propertyName)
                .id(problem.getGradleGroup().getBuildDefinition().problemId("Value not set"))
                .contextualLabel("doesn't have a configured value")
                .documentedAt(userManual("validation_problems", VALUE_NOT_SET.toLowerCase(Locale.ROOT)));

            String missingValueName = nested ? "one of its elements" : "its value";
            String assignee = String.format(nested ? "an element of '%s'" : "'%s'", propertyName);

            if (!pathToOrigin.isEmpty()) {
                problemSpec.details(String.format("This property isn't marked as optional and %s is derived from %s, which has no value", missingValueName, describeOrigin(pathToOrigin)));
                problemSpec.solution(String.format("Make sure %s has a value", originOf(pathToOrigin)));
            } else {
                problemSpec.details(String.format("This property isn't marked as optional and %s is missing", missingValueName));
                if (hasConfigurableValue(missingValue)) {
                    problemSpec.solution(String.format("Assign a value to %s", assignee));
                } else {
                    problemSpec.solution(String.format("The value of %s is calculated, make sure a valid value can be calculated", assignee));
                }
            }
            problemSpec.solution(String.format("Mark property '%s' as optional", propertyName));
        });
    }

    private static String originOf(List<DisplayName> pathToOrigin) {
        return pathToOrigin.get(pathToOrigin.size() - 1).getDisplayName();
    }

    private static String describeOrigin(List<DisplayName> pathToOrigin) {
        String origin = originOf(pathToOrigin);
        if (pathToOrigin.size() == 1) {
            return origin;
        }
        return pathToOrigin.stream()
            .limit(pathToOrigin.size() - 1)
            .map(DisplayName::getDisplayName)
            .collect(Collectors.joining(", ", origin + " (via ", ")"));
    }

    @Override
    public void validate(PropertyValidationContext context) {
        // unnest callables without resolving deferred values (providers, factories)
        Object unnested = DeferredUtil.unpackNestableDeferred(value.call());
        if (isPresent(unnested)) {
            // the value is passed unresolved; each action decides whether to resolve the root provider, see ValidationActions.validate()
            validationAction.validate(propertyName, () -> unnested, context);
        } else {
            if (!optional) {
                reportValueNotSet(propertyName, context, unnested);
            }
        }
    }

    private static boolean isPresent(@Nullable Object value) {
        if (value instanceof Provider) {
            // carefully check for presence without necessarily resolving
            return ((Provider<?>) value).isPresent();
        }
        return value != null;
    }

    static boolean hasConfigurableValue(@Nullable Object value) {
        // TODO We should check the type of the property here, not its value
        //   With the current code we'd assume a `Provider<String>` to be configurable when
        //   the getter returns `null`. The property type is not currently available in this
        //   context, though.
        return value == null || HasConfigurableValue.class.isAssignableFrom(value.getClass());
    }

    @Override
    public void prepareValue() {
        value.maybeFinalizeValue();
    }

    @Override
    public void cleanupValue() {
    }
}
