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

package com.example.s3test;

import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.xdl.ConfigurationNode;
import org.gradle.api.xdl.RootFacade;

/**
 * The facade of {@code root Library with HasName}, written by hand in the shape of {@link Checkstyle}.
 *
 * <p>Deliberate: it does not extend a facade of the trait {@code HasName}, which a generated facade of the root
 * would. No test dispatches on the trait, and the facade declares the {@code name()} accessor of the trait itself.
 */
@SuppressWarnings("checkstyle:leftcurly") // The layout of a generated facade, which this fixture stands for.
public interface Library extends RootFacade {
    Provider<String> name();      // from the trait `HasName`
    Provider<Integer> javaVersion();
    record_ nested();

    static Library from(ConfigurationNode node, ProviderFactory providers) {
        return new Impl(node, providers);
    }

    final class Impl implements Library {
        private final Provider<String> name;
        private final Provider<Integer> javaVersion;
        private final record_ nested;

        private Impl(ConfigurationNode node, ProviderFactory providers) {
            String nameValue = node.field("name").asString();
            this.name = providers.provider(() -> nameValue);
            Integer javaVersionValue = node.field("javaVersion").asInt();
            this.javaVersion = providers.provider(() -> javaVersionValue);
            this.nested = record_.from(node.field("nested"), providers);
        }

        @Override public Provider<String> name() { return name; }
        @Override public Provider<Integer> javaVersion() { return javaVersion; }
        @Override public record_ nested() { return nested; }
    }
}
