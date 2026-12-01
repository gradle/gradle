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

package org.gradle.api.internal.tasks.testing.report.generic;

import com.google.common.collect.ImmutableList;
import org.gradle.api.Action;
import org.gradle.api.internal.tasks.testing.CustomEntryRegistrationException;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.problems.Problems;
import org.gradle.api.tasks.testing.CustomHtmlReportEntries;
import org.gradle.api.tasks.testing.TestReportEntryContributor;
import org.gradle.api.tasks.testing.TestReportEntryContributorParameters;
import org.gradle.internal.Cast;
import org.gradle.internal.RenderingUtils;
import org.gradle.internal.instantiation.InstanceFactory;
import org.gradle.internal.instantiation.InstantiatorFactory;
import org.gradle.internal.isolated.IsolationScheme;
import org.gradle.internal.isolation.IsolatableFactory;
import org.gradle.internal.service.ServiceLookup;
import org.gradle.internal.service.ServiceRegistry;
import org.jspecify.annotations.NullMarked;

import javax.inject.Inject;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Holds the custom entries registered on it, in registration order.
 * <p>
 * Implements {@link Iterable} so a {@code @Nested} {@link CustomHtmlReportEntries} property tracks each entry as a
 * nested input.
 */
@NullMarked
public abstract class DefaultCustomHtmlReportEntries implements CustomHtmlReportEntries, Iterable<CustomEntry> {
    private static final IsolationScheme<TestReportEntryContributor<?>, TestReportEntryContributorParameters> CONTRIBUTOR_ISOLATION_SCHEME = new IsolationScheme<>(
        Cast.uncheckedNonnullCast(TestReportEntryContributor.class),
        TestReportEntryContributorParameters.class,
        TestReportEntryContributorParameters.None.class
    );

    private final Map<String, CustomEntry> registrations = new LinkedHashMap<>();

    @Inject
    protected abstract ObjectFactory getObjectFactory();

    @Inject
    protected abstract IsolatableFactory getIsolatableFactory();

    @Inject
    protected abstract InstantiatorFactory getInstantiatorFactory();

    @Inject
    protected abstract ServiceRegistry getServiceRegistry();

    @Inject
    protected abstract Problems getProblems();

    @Override
    public void register(
        String entryName,
        Class<? extends TestReportEntryContributor<TestReportEntryContributorParameters.None>> contributorType
    ) {
        register(entryName, contributorType, parameters -> {});
    }

    @Override
    public <P extends TestReportEntryContributorParameters> void register(
        String entryName,
        Class<? extends TestReportEntryContributor<P>> contributorType,
        Action<? super P> parameterAction
    ) {
        validateEntryName(entryName, contributorType);
        CustomEntry existing = registrations.get(entryName);
        if (existing != null) {
            throw createUserErrorFailure(
                new IllegalArgumentException(
                    "Custom test report entry '" + entryName + "' cannot be registered with contributor " + contributorType.getName()
                        + ", as it is already registered with contributor " + existing.getContributorType().getName() + "."
                ),
                CustomEntryProblems.DUPLICATE_ENTRY_NAME,
                "Use a different entry name for one of the entries."
            );
        }
        Class<P> parametersType;
        try {
            parametersType = CONTRIBUTOR_ISOLATION_SCHEME.parameterTypeFor(Cast.uncheckedNonnullCast(contributorType));
        } catch (Exception e) {
            throw createRegistrationFailure(
                entryName,
                contributorType,
                e,
                "Declare the parameters type as the type argument of TestReportEntryContributor, or use TestReportEntryContributorParameters.None."
            );
        }
        try {
            P parameters = CONTRIBUTOR_ISOLATION_SCHEME.instantiateParameters(parametersType, getObjectFactory()::newInstance);
            parameterAction.execute(parameters);
            // TODO Should we walk the parameters and disallowChanges() to them? Currently there is an exploitable gap
            //  between registration and input snapshotting where it is possible to mutate the parameters after
            //  registration. Transforms have the same issue.
            registrations.put(entryName, new CustomEntry(entryName, contributorType, parameters));
        } catch (Exception e) {
            throw createRegistrationFailure(entryName, contributorType, e);
        }
    }

    @Override
    public Iterator<CustomEntry> iterator() {
        return Collections.unmodifiableCollection(registrations.values()).iterator();
    }

    public boolean isEmpty() {
        return registrations.isEmpty();
    }

    /**
     * Isolates the parameters of the contributors of the registered entries, for use in an HTML test report.
     *
     * @return the custom entries, in registration order
     */
    public List<IsolatedCustomEntry> isolate() {
        ImmutableList.Builder<IsolatedCustomEntry> customEntries = ImmutableList.builderWithExpectedSize(registrations.size());
        for (CustomEntry registration : registrations.values()) {
            customEntries.add(isolate(registration));
        }
        return customEntries.build();
    }

    private IsolatedCustomEntry isolate(CustomEntry registration) {
        Class<? extends TestReportEntryContributor<?>> contributorType = registration.getContributorType();
        try {
            TestReportEntryContributorParameters parameters = registration.getParameters();
            // Parameters without values don't need isolation
            TestReportEntryContributorParameters isolatedParameters = parameters instanceof TestReportEntryContributorParameters.None
                ? parameters
                : getIsolatableFactory().isolate(parameters).isolate();
            ServiceLookup contributorServices = CONTRIBUTOR_ISOLATION_SCHEME.servicesForImplementation(
                isolatedParameters,
                getServiceRegistry(),
                Collections.emptySet()
            );
            InstanceFactory<? extends TestReportEntryContributor<?>> contributorFactory = getInstantiatorFactory().injectScheme()
                .withServices(contributorServices)
                .forType(contributorType);
            return new IsolatedCustomEntry(registration.getEntryName(), contributorType.getName(), contributorFactory);
        } catch (Exception e) {
            throw createRegistrationFailure(registration.getEntryName(), contributorType, e);
        }
    }

    private void validateEntryName(String entryName, Class<?> contributorType) {
        if (entryName.isBlank()) {
            throw createUserErrorFailure(
                new IllegalArgumentException(
                    "The name of the custom test report entry registered with contributor " + contributorType.getName()
                        + " must not be blank."
                ),
                CustomEntryProblems.INVALID_ENTRY_NAME,
                "Use an entry name that isn't blank."
            );
        }
        if (Character.isWhitespace(entryName.charAt(0)) || Character.isWhitespace(entryName.charAt(entryName.length() - 1))) {
            throw createUserErrorFailure(
                new IllegalArgumentException(
                    "Custom test report entry name '" + entryName + "' must not have leading or trailing whitespace."
                ),
                CustomEntryProblems.INVALID_ENTRY_NAME,
                "Remove the leading and trailing whitespace from the entry name."
            );
        }
        if (GenericPageRenderer.BUILT_IN_TAB_NAMES.contains(entryName)) {
            throw createUserErrorFailure(
                new IllegalArgumentException(
                    "Custom test report entry name '" + entryName + "' is reserved for a built-in entry."
                ),
                CustomEntryProblems.INVALID_ENTRY_NAME,
                "Use an entry name that isn't used by a built-in entry. The built-in entries are "
                    + RenderingUtils.quotedOxfordListOf(GenericPageRenderer.BUILT_IN_TAB_NAMES, "and") + "."
            );
        }
    }

    private RuntimeException createRegistrationFailure(
        String entryName,
        Class<?> contributorType,
        Exception cause,
        String... solutions
    ) {
        return createUserErrorFailure(
            new CustomEntryRegistrationException(
                String.format("Could not register custom test report entry '%s' with contributor %s.", entryName, contributorType.getName()),
                cause
            ),
            CustomEntryProblems.REGISTRATION_FAILED,
            solutions
        );
    }

    private RuntimeException createUserErrorFailure(Exception exception, CustomEntryProblems problem, String... solutions) {
        return CustomEntryProblems.createFailure(
            getProblems(),
            exception,
            problem,
            exception.getMessage(),
            ImmutableList.copyOf(solutions)
        );
    }
}
