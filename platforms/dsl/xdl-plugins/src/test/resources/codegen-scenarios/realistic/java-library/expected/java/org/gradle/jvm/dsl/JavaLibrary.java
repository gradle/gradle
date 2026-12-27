package org.gradle.jvm.dsl;

import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.xdl.ConfigurationNode;
import org.gradle.api.xdl.RootFacade;

/// Top-level Java library project type.
public interface JavaLibrary extends RootFacade, JavaComponent {
    /// Human-readable library name.
    Provider<String> name();

    /// Whether this library publishes Javadoc artifacts.
    Provider<Boolean> publishJavadoc();

    static JavaLibrary from(ConfigurationNode node$, ProviderFactory providers$) {
        return new JavaLibrary.Impl$(node$, providers$);
    }

    final class Impl$ implements JavaLibrary {
        private final Provider<String> name$;
        private final Provider<Boolean> publishJavadoc$;
        private final Provider<Integer> javaVersion$;

        private Impl$(ConfigurationNode node$, ProviderFactory providers$) {
            String name$Value = node$.field("name").asString();
            this.name$ = providers$.provider(() -> name$Value);
            Boolean publishJavadoc$Value = node$.field("publishJavadoc").asBool();
            this.publishJavadoc$ = providers$.provider(() -> publishJavadoc$Value);
            Integer javaVersion$Value = node$.field("javaVersion").asInt();
            this.javaVersion$ = providers$.provider(() -> javaVersion$Value);
        }

        @Override public Provider<String> name() { return name$; }
        @Override public Provider<Boolean> publishJavadoc() { return publishJavadoc$; }
        @Override public Provider<Integer> javaVersion() { return javaVersion$; }
    }
}
