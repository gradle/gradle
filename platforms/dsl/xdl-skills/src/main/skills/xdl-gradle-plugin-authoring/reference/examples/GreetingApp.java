package com.example.greeting;

import java.util.List;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.xdl.ConfigurationNode;
import org.gradle.api.xdl.RootFacade;

/// The project-level root a build.gradle.xdl configures. It is [Documented][Documented], so
/// [linting][Linting] applies to it.
/// `with Defaults` lets a build script host its own project-layer `defaults [ … ]`.
public interface GreetingApp extends RootFacade, Documented {
    /// Who to greet.
    Provider<String> recipient();

    /// The greeting word.
    Provider<String> greeting();

    /// What the greeting marks — named in the `greet` task's output.
    ///
    /// xdl property `for`.
    Provider<String> for_();

    /// How the greeting word is cased — see [case][case_], and [upper][case_#upper()] within it.
    Provider<case_> letterCase();

    /// Hashtags appended to the rendered greeting.
    Provider<List<String>> tags();

    static GreetingApp from(ConfigurationNode node$, ProviderFactory providers$) {
        return new GreetingApp.Impl$(node$, providers$);
    }

    final class Impl$ implements GreetingApp {
        private final Provider<String> recipient$;
        private final Provider<String> greeting$;
        private final Provider<String> for_$;
        private final Provider<case_> letterCase$;
        private final Provider<List<String>> tags$;
        private final Provider<Boolean> publishDocs$;

        private Impl$(ConfigurationNode node$, ProviderFactory providers$) {
            String recipient$Value = node$.field("recipient").asString();
            this.recipient$ = providers$.provider(() -> recipient$Value);
            String greeting$Value = node$.field("greeting").asString();
            this.greeting$ = providers$.provider(() -> greeting$Value);
            String for_$Value = node$.field("for").asString();
            this.for_$ = providers$.provider(() -> for_$Value);
            case_ letterCase$Value = node$.findField("letterCase").map(n$ -> case_.from(n$, providers$)).orElse(null);
            this.letterCase$ = providers$.provider(() -> letterCase$Value);
            List<String> tags$Value = node$.findField("tags").map(n$ -> n$.asList(ConfigurationNode::asString)).orElse(null);
            this.tags$ = providers$.provider(() -> tags$Value);
            Boolean publishDocs$Value = node$.findField("publishDocs").map(ConfigurationNode::asBool).orElse(null);
            this.publishDocs$ = providers$.provider(() -> publishDocs$Value);
        }

        @Override public Provider<String> recipient() { return recipient$; }
        @Override public Provider<String> greeting() { return greeting$; }
        @Override public Provider<String> for_() { return for_$; }
        @Override public Provider<case_> letterCase() { return letterCase$; }
        @Override public Provider<List<String>> tags() { return tags$; }
        @Override public Provider<Boolean> publishDocs() { return publishDocs$; }
    }
}
