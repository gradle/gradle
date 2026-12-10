package com.example.greeting;

import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.xdl.ConfigurationNode;
import org.gradle.api.xdl.Facade;

/// Letter case for the rendered greeting — the value of [GreetingApp.letterCase][GreetingApp#letterCase()].
///
/// xdl record `case`.
public interface case_ extends Facade {
    /// Shout the [greeting][GreetingApp#greeting()] word in upper case.
    Provider<Boolean> upper();

    static case_ from(ConfigurationNode node$, ProviderFactory providers$) {
        return new case_.Impl$(node$, providers$);
    }

    final class Impl$ implements case_ {
        private final Provider<Boolean> upper$;

        private Impl$(ConfigurationNode node$, ProviderFactory providers$) {
            Boolean upper$Value = node$.field("upper").asBool();
            this.upper$ = providers$.provider(() -> upper$Value);
        }

        @Override public Provider<Boolean> upper() { return upper$; }
    }
}
