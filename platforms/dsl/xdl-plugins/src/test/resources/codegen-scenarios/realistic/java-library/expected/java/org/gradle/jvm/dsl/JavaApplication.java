package org.gradle.jvm.dsl;

import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.xdl.ConfigurationNode;
import org.gradle.api.xdl.RootFacade;

/// Top-level Java application project type.
public interface JavaApplication extends RootFacade, JavaComponent {
    /// FQN of the main class to launch.
    Provider<String> mainClassName();

    static JavaApplication from(ConfigurationNode node$, ProviderFactory providers$) {
        return new JavaApplication.Impl$(node$, providers$);
    }

    final class Impl$ implements JavaApplication {
        private final Provider<String> mainClassName$;
        private final Provider<Integer> javaVersion$;

        private Impl$(ConfigurationNode node$, ProviderFactory providers$) {
            String mainClassName$Value = node$.field("mainClassName").asString();
            this.mainClassName$ = providers$.provider(() -> mainClassName$Value);
            Integer javaVersion$Value = node$.field("javaVersion").asInt();
            this.javaVersion$ = providers$.provider(() -> javaVersion$Value);
        }

        @Override public Provider<String> mainClassName() { return mainClassName$; }
        @Override public Provider<Integer> javaVersion() { return javaVersion$; }
    }
}
