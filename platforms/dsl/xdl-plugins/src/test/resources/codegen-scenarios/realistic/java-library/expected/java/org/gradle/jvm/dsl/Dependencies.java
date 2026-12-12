package org.gradle.jvm.dsl;

import java.util.List;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.xdl.ConfigurationNode;
import org.gradle.api.xdl.ExtensionFacade;

/// Project feature contributing dependency declarations to any JavaComponent.
public interface Dependencies extends ExtensionFacade {
    /// Dependencies on the public API surface (transitive consumers see them).
    Provider<List<String>> api();

    /// Internal-only dependencies.
    Provider<List<String>> implementation();

    static Dependencies from(ConfigurationNode node$, ProviderFactory providers$) {
        return new Dependencies.Impl$(node$, providers$);
    }

    final class Impl$ implements Dependencies {
        private final Provider<List<String>> api$;
        private final Provider<List<String>> implementation$;

        private Impl$(ConfigurationNode node$, ProviderFactory providers$) {
            List<String> api$Value = node$.findField("api").map(n$ -> n$.asList(ConfigurationNode::asString)).orElse(null);
            this.api$ = providers$.provider(() -> api$Value);
            List<String> implementation$Value = node$.findField("implementation").map(n$ -> n$.asList(ConfigurationNode::asString)).orElse(null);
            this.implementation$ = providers$.provider(() -> implementation$Value);
        }

        @Override public Provider<List<String>> api() { return api$; }
        @Override public Provider<List<String>> implementation() { return implementation$; }
    }
}
