package org.example.comprehensive;

import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.xdl.ConfigurationNode;
import org.gradle.api.xdl.Facade;

public interface Dep extends Facade {
    Provider<String> group();

    Provider<String> version();

    static Dep from(ConfigurationNode node$, ProviderFactory providers$) {
        return new Dep.Impl$(node$, providers$);
    }

    final class Impl$ implements Dep {
        private final Provider<String> group$;
        private final Provider<String> version$;

        private Impl$(ConfigurationNode node$, ProviderFactory providers$) {
            String group$Value = node$.field("group").asString();
            this.group$ = providers$.provider(() -> group$Value);
            String version$Value = node$.findField("version").map(ConfigurationNode::asString).orElse(null);
            this.version$ = providers$.provider(() -> version$Value);
        }

        @Override public Provider<String> group() { return group$; }
        @Override public Provider<String> version() { return version$; }
    }
}
