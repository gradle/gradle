package org.example.comprehensive;

import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.xdl.ConfigurationNode;
import org.gradle.api.xdl.Facade;

public non-sealed interface StdoutSink extends Facade, Sink {
    Provider<Boolean> color();

    static StdoutSink from(ConfigurationNode node$, ProviderFactory providers$) {
        return new StdoutSink.Impl$(node$, providers$);
    }

    final class Impl$ implements StdoutSink {
        private final Provider<Boolean> color$;

        private Impl$(ConfigurationNode node$, ProviderFactory providers$) {
            Boolean color$Value = node$.field("color").asBool();
            this.color$ = providers$.provider(() -> color$Value);
        }

        @Override public Provider<Boolean> color() { return color$; }
    }
}
