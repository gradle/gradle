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
import org.gradle.api.xdl.RootFacade;

/**
 * The facade of {@code root Root}, written by hand in the shape of {@link Audit}, with no {@code children} accessor
 * (see {@link Item}).
 */
public interface Root extends RootFacade, Hooked {

    static Root from(ConfigurationNode node, ProviderFactory providers) {
        return new Impl(node, providers);
    }

    // The accessors keep the one-line form of the generated facades.
    @SuppressWarnings("checkstyle:leftcurly")
    final class Impl implements Root {
        private final Provider<String> tag;

        private Impl(ConfigurationNode node, ProviderFactory providers) {
            String tagValue = node.field("tag").asString();
            this.tag = providers.provider(() -> tagValue);
        }

        @Override public Provider<String> tag() { return tag; }
    }
}
