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

package org.gradle.api.internal.provider;

import org.gradle.api.Action;
import org.gradle.api.Describable;
import org.gradle.api.GradleException;
import org.gradle.api.NonExtensible;
import org.gradle.api.internal.provider.ValueSupplier.ExecutionTimeValue;
import org.gradle.api.internal.provider.ValueSupplier.Value;
import org.gradle.api.internal.provider.ValueSupplier.ValueProducer;
import org.gradle.api.internal.tasks.TaskDependencyContainer;
import org.gradle.api.internal.tasks.TaskDependencyResolveContext;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;
import org.gradle.api.provider.ValueSourceSpec;
import org.gradle.internal.Cast;
import org.gradle.internal.Describables;
import org.gradle.internal.DisplayName;
import org.gradle.internal.Try;
import org.gradle.internal.deprecation.DeprecationLogger;
import org.gradle.internal.evaluation.EvaluationScopeContext;
import org.gradle.internal.instantiation.InstanceFactory;
import org.gradle.internal.instantiation.InstanceGenerator;
import org.gradle.internal.instantiation.InstantiationScheme;
import org.gradle.internal.instantiation.InstantiatorFactory;
import org.gradle.internal.isolated.IsolationScheme;
import org.gradle.internal.isolation.IsolatableFactory;
import org.gradle.internal.logging.text.TreeFormatter;
import org.gradle.internal.model.CalculatedValue;
import org.gradle.internal.model.CalculatedValueFactory;
import org.gradle.internal.service.ServiceLookup;
import org.gradle.internal.service.ServiceRegistry;
import org.gradle.internal.service.ServiceRegistryBuilder;
import org.gradle.internal.state.Managed;
import org.gradle.process.ExecOperations;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

public class DefaultValueSourceProviderFactory implements ValueSourceProviderFactory {

    private final InstantiatorFactory instantiatorFactory;
    private final IsolatableFactory isolatableFactory;
    private final CalculatedValueFactory calculatedValueFactory;
    private final ExecOperations execOperations;
    private final ValueListener valueListener;
    private final ComputationListener computationListener;
    private final IsolationScheme<ValueSource, ValueSourceParameters> isolationScheme = new IsolationScheme<>(ValueSource.class, ValueSourceParameters.class, ValueSourceParameters.None.class);
    private final InstantiationScheme paramsInstantiationScheme;
    private final InstanceGenerator specInstantiator;

    public DefaultValueSourceProviderFactory(
        ValueListener valueListener,
        ComputationListener computationListener,
        InstantiatorFactory instantiatorFactory,
        IsolatableFactory isolatableFactory,
        CalculatedValueFactory calculatedValueFactory,
        ExecOperations execOperations,
        ServiceLookup services
    ) {
        this.valueListener = valueListener;
        this.computationListener = computationListener;
        this.instantiatorFactory = instantiatorFactory;
        this.isolatableFactory = isolatableFactory;
        this.calculatedValueFactory = calculatedValueFactory;
        this.execOperations = execOperations;
        // TODO(https://github.com/gradle/gradle/issues/39090): refuse injected services once the deprecation cycle ends.
        this.paramsInstantiationScheme = instantiatorFactory.decorateScheme().withServices(services);
        this.specInstantiator = instantiatorFactory.decorateLenient(services);
    }

    @Override
    public <T, P extends ValueSourceParameters> Provider<T> createProviderOf(Class<? extends ValueSource<T, P>> valueSourceType, Action<? super ValueSourceSpec<P>> configureAction) {
        try {
            Class<P> parametersType = extractParametersTypeOf(valueSourceType);
            P parameters = isolationScheme.instantiateParameters(parametersType, this::newParameters);

            // TODO - consider deferring configuration
            configureParameters(parameters, configureAction);

            return instantiateValueSourceProvider(valueSourceType, parametersType, parameters);
        } catch (GradleException e) {
            throw e;
        } catch (Exception e) {
            throw new GradleException(couldNotCreateProviderOf(valueSourceType), e);
        }
    }

    @Override
    @NonNull
    public <T, P extends ValueSourceParameters> Provider<T> instantiateValueSourceProvider(
        Class<? extends ValueSource<T, P>> valueSourceType,
        Class<P> parametersType,
        P parameters
    ) {
        return new ValueSourceProvider<>(
            new LazilyObtainedValue<>(valueSourceType, parametersType, parameters)
        );
    }

    @Override
    @NonNull
    public <T, P extends ValueSourceParameters> Provider<T> instantiateValueSourceProviderForDeserialization(
        Class<? extends ValueSource<T, P>> valueSourceType,
        Class<P> parametersType,
        Function<Provider<T>, P> parametersDecoder
    ) {
        LazilyObtainedValue<T, P> lazyValue = new LazilyObtainedValue<>(valueSourceType, parametersType, null);
        ValueSourceProvider<T, P> provider = new ValueSourceProvider<>(lazyValue);
        lazyValue.parameters = parametersDecoder.apply(provider);
        return provider;
    }

    @NonNull
    public <T, P extends ValueSourceParameters> ValueSource<T, P> instantiateValueSource(
        Class<? extends ValueSource<T, P>> valueSourceType,
        Class<P> parametersType,
        P isolatedParameters
    ) {
        ServiceRegistry services = ServiceRegistryBuilder.builder()
            .displayName("value source services")
            .provider(registration -> {
                registration.add(ExecOperations.class, execOperations);
                registration.add(parametersType, isolatedParameters);
            })
            .build();

        return instantiatorFactory
            .injectScheme()
            .withServices(services)
            .instantiator()
            .newInstance(valueSourceType);
    }

    private <T, P extends ValueSourceParameters> Class<P> extractParametersTypeOf(Class<? extends ValueSource<T, P>> valueSourceType) {
        return isolationScheme.parameterTypeFor(valueSourceType, 1);
    }

    private <P extends ValueSourceParameters> P newParameters(Class<P> parametersType) {
        InstanceFactory<P> factory = paramsInstantiationScheme.forType(parametersType);
        nagIfParametersInjectServices(parametersType, factory.injectedServicesByDeclaringType());
        return factory.newInstance();
    }

    private static void nagIfParametersInjectServices(Class<?> parametersType, Map<Class<?>, Set<Class<?>>> injectedServicesByDeclaringType) {
        if (injectedServicesByDeclaringType.isEmpty()) {
            return;
        }
        TreeSet<String> injectedServices = new TreeSet<>();
        injectedServicesByDeclaringType.forEach((declaringType, serviceTypes) -> {
            String through = declaringType == parametersType ? "" : String.format(" through '%s'", declaringType.getName());
            for (Class<?> serviceType : serviceTypes) {
                injectedServices.add(String.format("'%s'%s", serviceType.getName(), through));
            }
        });
        DeprecationLogger.deprecateAction("Injecting services into the parameters of a value source")
            .withContext(String.format("Parameters type '%s' injects %s.", parametersType.getName(), String.join(", ", injectedServices)))
            .withAdvice("Parameters must only hold data. Pass the values that need the service in as parameters, or inject a supported service into the value source implementation instead.")
            .willBecomeAnErrorInGradle10()
            .withUpgradeGuideSection(9, "value_source_parameters_service_injection")
            .nagUser();
    }

    private <P extends ValueSourceParameters> void configureParameters(P parameters, Action<? super ValueSourceSpec<P>> configureAction) {
        DefaultValueSourceSpec<P> valueSourceSpec = Cast.uncheckedNonnullCast(specInstantiator.newInstance(
            DefaultValueSourceSpec.class,
            parameters
        ));
        configureAction.execute(valueSourceSpec);
    }

    private <P extends ValueSourceParameters> P isolateParameters(P parameters) {
        // TODO - consider if should hold the project lock to do the isolation
        return isolatableFactory.isolate(parameters).isolate();
    }

    private String couldNotCreateProviderOf(Class<?> valueSourceType) {
        TreeFormatter formatter = new TreeFormatter();
        formatter.node("Could not create provider for value source ");
        formatter.appendType(valueSourceType);
        formatter.append(".");
        return formatter.toString();
    }

    @NonExtensible
    public abstract static class DefaultValueSourceSpec<P extends ValueSourceParameters>
        implements ValueSourceSpec<P> {

        private final P parameters;

        public DefaultValueSourceSpec(P parameters) {
            this.parameters = parameters;
        }

        @Override
        public P getParameters() {
            return parameters;
        }

        @Override
        public void parameters(Action<? super P> configureAction) {
            configureAction.execute(parameters);
        }
    }

    public static class ValueSourceProvider<T, P extends ValueSourceParameters> extends AbstractMinimalProvider<T> {
        private final LazilyObtainedValue<T, P> value;

        private final ValueProducer producer = new ValueProducer() {
            @Override
            public boolean isKnown() {
                // Unknown producers of the parameters are ignored, so this is always known
                return true;
            }

            @Override
            public void visitDependencies(TaskDependencyResolveContext context) {
                P parameters = value.parameters;
                if (parameters == null) {
                    return;
                }
                try (EvaluationScopeContext ignored = openScope()) {
                    new ParameterDependencies(parameters, context).visitParameters();
                }
            }

            @Override
            public void visitGuardedDependencies(TaskDependencyResolveContext context) {
                // Reading the value before the producers have completed is permitted
            }
        };

        private ValueSourceProvider(LazilyObtainedValue<T, P> value) {
            this.value = value;
        }

        public Class<? extends ValueSource<T, P>> getValueSourceType() {
            return value.sourceType;
        }

        @Override
        protected String toStringNoReentrance() {
            return String.format("valueof(%s)", getValueSourceType().getSimpleName());
        }

        public Class<P> getParametersType() {
            return value.parametersType;
        }

        public P getParameters() {
            return value.parameters;
        }

        /**
         * The value is external to the build, but its parameters may carry the producers
         * of the providers they were wired to, such as task outputs.
         * <p>
         * These producers are unguarded: mapping or filtering the value before they have
         * completed is permitted, just like querying it directly. Otherwise,
         * {@code fileContents(task.output).asText.map { ... }} would fail where
         * {@code fileContents(task.output).asText.get()} does not.
         * <p>
         * The parameters are only walked when the dependencies are visited. The producer is
         * queried far more often than that, e.g. before every read of a mapped value source.
         */
        @Override
        public ValueProducer getProducer() {
            return producer;
        }

        @Override
        public boolean isImmutable() {
            return true;
        }

        public boolean hasBeenObtained() {
            return value.hasBeenObtained();
        }

        @Nullable
        @Override
        public Class<T> getType() {
            return null;
        }

        @Override
        public ExecutionTimeValue<T> calculateExecutionTimeValue() {
            if (value.hasBeenObtained()) {
                return value.obtain().asExecutionTimeValue();
            } else {
                return ExecutionTimeValue.changingValue(this);
            }
        }

        @Override
        protected Value<? extends T> calculateOwnValue(ValueConsumer consumer) {
            return value.obtain().asNullableValue();
        }
    }

    /**
     * Visits the producers of the providers and file collections reachable from the parameters of a value source.
     */
    private static class ParameterDependencies {

        private final Object parameters;
        private final TaskDependencyResolveContext context;
        // Only tracks the objects that are walked into, besides the parameters
        private @Nullable Set<Object> visited;

        ParameterDependencies(Object parameters, TaskDependencyResolveContext context) {
            this.parameters = parameters;
            this.context = context;
        }

        void visitParameters() {
            if (parameters instanceof Managed) {
                visitState(((Managed) parameters).unpackState());
            }
        }

        // The state is unpacked afresh on each call, so it cannot be reached again and is not tracked
        private void visitState(@Nullable Object state) {
            if (state instanceof Object[]) {
                for (Object element : (Object[]) state) {
                    visit(element);
                }
            } else {
                visit(state);
            }
        }

        private void visit(@Nullable Object value) {
            if (value == null) {
                return;
            }
            if (value instanceof ProviderInternal) {
                // Properties and other providers track the producers of their own values
                visitProducer(((ProviderInternal<?>) value).getProducer());
            } else if (value instanceof TaskDependencyContainer) {
                // File collections, whose state cannot be unpacked without resolving their files
                ((TaskDependencyContainer) value).visitDependencies(context);
            } else if (value instanceof Managed) {
                // Nested managed objects
                if (enter(value)) {
                    visitState(((Managed) value).unpackState());
                }
            } else if (value instanceof List || value instanceof Set) {
                // Walk the same collections as parameter isolation, see AbstractValueProcessor.
                // Other iterables are not walked: they may be lazy, or yield new copies of
                // themselves like Path, which the visited set cannot detect.
                if (enter(value)) {
                    for (Object element : (Collection<?>) value) {
                        visit(element);
                    }
                }
            } else if (value instanceof Map) {
                if (enter(value)) {
                    for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                        visit(entry.getKey());
                        visit(entry.getValue());
                    }
                }
            } else if (value instanceof Object[]) {
                if (enter(value)) {
                    for (Object element : (Object[]) value) {
                        visit(element);
                    }
                }
            }
        }

        private void visitProducer(ValueProducer producer) {
            // Unknown producers are skipped, see ValueSourceProvider.producer.isKnown()
            if (producer.isKnown()) {
                producer.visitDependencies(context);
            }
        }

        private boolean enter(Object container) {
            if (container == parameters) {
                return false;
            }
            if (visited == null) {
                visited = Collections.newSetFromMap(new IdentityHashMap<>());
            }
            return visited.add(container);
        }
    }

    private class LazilyObtainedValue<T, P extends ValueSourceParameters> {

        public final Class<? extends ValueSource<T, P>> sourceType;

        public final Class<P> parametersType;

        @Nullable
        private P parameters;

        private final CalculatedValue<@Nullable T> value;
        // A temporary holder for the source used to obtain the value.
        // This is sent to observers alongside the actual value by a single thread.
        // The thread then clears the reference to save memory.
        private final AtomicReference<ValueSource<T, P>> sourceRef = new AtomicReference<>();

        private LazilyObtainedValue(
            Class<? extends ValueSource<T, P>> sourceType,
            Class<P> parametersType,
            @Nullable P parameters
        ) {
            this.sourceType = sourceType;
            this.parametersType = parametersType;
            this.parameters = parameters;
            this.value = calculatedValueFactory.create(Describables.of("ValueSource of type", sourceType), () -> {
                    computationListener.beforeValueObtained();
                    try {
                        ValueSource<T, P> source = source();
                        sourceRef.set(source);
                        return source.obtain();
                    } finally {
                        computationListener.afterValueObtained();
                    }
                }
            );
        }

        public boolean hasBeenObtained() {
            return value.isFinalized();
        }

        public ObtainedValueHolder<T> obtain() {
            final @Nullable ValueSource<T, P> obtainedFrom;
            try {
                value.finalizeIfNotAlready();
            } finally {
                // Don't leak the source implementation even if obtaining its value throws.
                // This is mostly a theoretical possibility, but the call above is blocking, so it can be interrupted.
                obtainedFrom = sourceRef.getAndSet(null);
            }
            Try<@Nullable T> obtained = value.getValue();
            if (obtainedFrom != null) {
                // We are the first thread to see the obtained value. Let's tell the interested parties about it.
                valueListener.valueObtained(obtainedValue(obtained), obtainedFrom);
                DisplayName displayName = null;
                if (obtainedFrom instanceof Describable) {
                    displayName = Describables.of(((Describable) obtainedFrom).getDisplayName());
                }
                return new ObtainedValueHolder<>(obtained, displayName);
            }
            return new ObtainedValueHolder<>(obtained);
        }

        @NonNull
        private ValueSource<T, P> source() {
            return instantiateValueSource(
                sourceType,
                parametersType,
                isolateParameters(parameters)
            );
        }

        @NonNull
        private DefaultObtainedValue<T, P> obtainedValue(Try<@Nullable T> obtained) {
            return new DefaultObtainedValue<>(
                obtained,
                sourceType,
                parametersType,
                parameters
            );
        }
    }

    private static class ObtainedValueHolder<T> {
        private final Try<T> obtained;
        @Nullable
        private final DisplayName displayName;

        private ObtainedValueHolder(Try<T> obtained, @Nullable DisplayName displayName) {
            this.obtained = obtained;
            this.displayName = displayName;
        }

        public ObtainedValueHolder(Try<T> obtained) {
            this(obtained, null);
        }

        public Value<T> asNullableValue() {
            return Value.ofNullable(obtained.get()).pushWhenMissing(displayName);
        }

        public ExecutionTimeValue<T> asExecutionTimeValue() {
            return ExecutionTimeValue.ofNullable(obtained.get());
        }
    }

    private static class DefaultObtainedValue<T, P extends ValueSourceParameters> implements ValueListener.ObtainedValue<T, P> {

        private final Try<@Nullable T> value;
        private final Class<? extends ValueSource<T, P>> valueSourceType;
        private final Class<P> parametersType;
        private final P parameters;

        public DefaultObtainedValue(
            Try<@Nullable T> value,
            Class<? extends ValueSource<T, P>> valueSourceType,
            Class<P> parametersType,
            P parameters
        ) {
            this.value = value;
            this.valueSourceType = valueSourceType;
            this.parametersType = parametersType;
            this.parameters = parameters;
        }

        @Override
        public Try<@Nullable T> getValue() {
            return value;
        }

        @Override
        public Class<? extends ValueSource<T, P>> getValueSourceType() {
            return valueSourceType;
        }

        @Override
        public Class<P> getValueSourceParametersType() {
            return parametersType;
        }

        @Override
        public P getValueSourceParameters() {
            return parameters;
        }
    }
}
