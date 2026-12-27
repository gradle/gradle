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

package bench.reaction;

import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.xdl.ConfigurationNode;
import org.gradle.api.xdl.ExtensionFacade;

/**
 * The facade of {@code extension Audit}, written by hand in the shape of a generated one: the interface, its
 * {@code from} and a nested implementation class, last. Its implementation class and its variables have plain names,
 * unlike those of a generated facade. The name of the interface is the qualified name of the schema declaration, so
 * that {@code ReflectiveFacadeBinder} finds it.
 */
public interface Audit extends ExtensionFacade, Audited {

    static Audit from(ConfigurationNode node, ProviderFactory providers) {
        return new Impl(node, providers);
    }

    // The accessors keep the one-line form of the generated facades.
    @SuppressWarnings("checkstyle:leftcurly")
    final class Impl implements Audit {
        private final Provider<Integer> level;

        private Impl(ConfigurationNode node, ProviderFactory providers) {
            Integer levelValue = node.field("level").asInt();
            this.level = providers.provider(() -> levelValue);
        }

        @Override public Provider<Integer> level() { return level; }
    }
}
