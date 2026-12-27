package org.example.comprehensive;

import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.xdl.ConfigurationNode;
import org.gradle.api.xdl.Facade;

public non-sealed interface FileSink extends Facade, Sink {
    Provider<String> path();

    Provider<Boolean> append();

    static FileSink from(ConfigurationNode node$, ProviderFactory providers$) {
        return new FileSink.Impl$(node$, providers$);
    }

    final class Impl$ implements FileSink {
        private final Provider<String> path$;
        private final Provider<Boolean> append$;

        private Impl$(ConfigurationNode node$, ProviderFactory providers$) {
            String path$Value = node$.field("path").asString();
            this.path$ = providers$.provider(() -> path$Value);
            Boolean append$Value = node$.field("append").asBool();
            this.append$ = providers$.provider(() -> append$Value);
        }

        @Override public Provider<String> path() { return path$; }
        @Override public Provider<Boolean> append() { return append$; }
    }
}
