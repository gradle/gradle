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

package org.gradle.api.internal.provider;

import org.gradle.api.provider.Property;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.concurrent.TimeUnit;

/**
 * Benchmarks for finalizing a {@link Property}, compared to a property that is never finalized.
 *
 * <p>Each operation uses a new property, since a property is finalized at most once.
 *
 * <p>Run with: {@code ./gradlew :model-core:jmhJar}, then
 * {@code java -jar platforms/core-configuration/model-core/build/libs/gradle-model-core-<version>-jmh.jar PropertyFinalizeBenchmark}
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(3)
public class PropertyFinalizeBenchmark {

    private final PropertyHost host = producer -> null;
    private final DefaultProvider<String> provider = new DefaultProvider<>(() -> "provider-value");

    @Benchmark
    public String createSetGet() {
        Property<String> p = new DefaultProperty<>(host, String.class);
        p.set("value");
        return p.get();
    }

    @Benchmark
    public String createSetFinalizeGet() {
        Property<String> p = new DefaultProperty<>(host, String.class);
        p.set("value");
        p.finalizeValue();
        return p.get();
    }

    @Benchmark
    public String createSetFinalizeOnReadGet() {
        Property<String> p = new DefaultProperty<>(host, String.class);
        p.set("value");
        p.finalizeValueOnRead();
        return p.get();
    }

    @Benchmark
    public String createSetProviderFinalizeGet() {
        Property<String> p = new DefaultProperty<>(host, String.class);
        p.set(provider);
        p.finalizeValue();
        return p.get();
    }
}
