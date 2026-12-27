package org.example.comprehensive;

import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.xdl.ConfigurationNode;
import org.gradle.api.xdl.ExtensionFacade;

public interface Logging extends ExtensionFacade {
    Provider<Integer> level();

    static Logging from(ConfigurationNode node$, ProviderFactory providers$) {
        return new Logging.Impl$(node$, providers$);
    }

    final class Impl$ implements Logging {
        private final Provider<Integer> level$;

        private Impl$(ConfigurationNode node$, ProviderFactory providers$) {
            Integer level$Value = node$.field("level").asInt();
            this.level$ = providers$.provider(() -> level$Value);
        }

        @Override public Provider<Integer> level() { return level$; }
    }
}
