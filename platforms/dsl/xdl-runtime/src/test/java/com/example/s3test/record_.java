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
import org.gradle.api.xdl.Facade;

/// The facade of the schema `record record { for: String }`, written by hand in the shape of [Checkstyle]. Its type
/// and its accessor take the escaped names that `JavaNames` gives, `record_` and `for_`. It reads the property of the
/// node by its name in the schema, `for`.
///
/// xdl record `record`.
@SuppressWarnings({"checkstyle:typename", "checkstyle:localvariablename", "checkstyle:leftcurly"}) // The names and the layout of a generated facade, which this fixture stands for.
public interface record_ extends Facade {
    /// xdl property `for`.
    Provider<String> for_();

    static record_ from(ConfigurationNode node, ProviderFactory providers) {
        return new record_.Impl(node, providers);
    }

    final class Impl implements record_ {
        private final Provider<String> for_;

        private Impl(ConfigurationNode node, ProviderFactory providers) {
            String for_Value = node.field("for").asString();
            this.for_ = providers.provider(() -> for_Value);
        }

        @Override public Provider<String> for_() { return for_; }
    }
}
