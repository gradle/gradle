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
import org.gradle.api.xdl.Facade;

/**
 * The facade of {@code record Item}, written by hand in the shape of {@link Audit}. It differs from the generated
 * facade in two ways:
 *
 * <ul>
 *   <li>it also extends {@link Facade}, which the generated facade extends only through {@link Hooked};</li>
 *   <li>it has no {@code children} accessor, and neither has {@link Root}.</li>
 * </ul>
 *
 * <p>The {@code from} of the generated facade projects the facade of each {@code Item} below its node, for the
 * {@code children} accessor. So does the {@code from} of the generated {@code Root}. This {@code from}, and that of
 * {@link Root}, project only their node. A plugin pass ({@link xdl.gradle.reaction.ReactionDispatcher}) with these
 * facades then projects one facade at each dispatch point at which it fires. With generated facades, it also
 * projects the {@code Item}s below each root and {@code Item} at which it fires.
 */
public interface Item extends Facade, Hooked {

    Provider<String> name();

    static Item from(ConfigurationNode node, ProviderFactory providers) {
        return new Impl(node, providers);
    }

    // The accessors keep the one-line form of the generated facades.
    @SuppressWarnings("checkstyle:leftcurly")
    final class Impl implements Item {
        private final Provider<String> name;
        private final Provider<String> tag;

        private Impl(ConfigurationNode node, ProviderFactory providers) {
            String nameValue = node.field("name").asString();
            String tagValue = node.field("tag").asString();
            this.name = providers.provider(() -> nameValue);
            this.tag = providers.provider(() -> tagValue);
        }

        @Override public Provider<String> name() { return name; }
        @Override public Provider<String> tag() { return tag; }
    }
}
