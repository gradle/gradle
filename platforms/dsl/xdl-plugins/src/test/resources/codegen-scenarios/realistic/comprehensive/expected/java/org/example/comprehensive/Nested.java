package org.example.comprehensive;

import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.xdl.ConfigurationNode;

public interface Nested extends HasName {
    Provider<Nested> child();

    Provider<Port> port();

    Provider<Port> altPort();

    Provider<Sink> output();

    Provider<Sink> altOutput();

    Provider<Scalar> scalar();

    static Nested from(ConfigurationNode node$, ProviderFactory providers$) {
        return new Nested.Impl$(node$, providers$);
    }

    final class Impl$ implements Nested {
        private final Provider<Nested> child$;
        private final Provider<Port> port$;
        private final Provider<Port> altPort$;
        private final Provider<Sink> output$;
        private final Provider<Sink> altOutput$;
        private final Provider<Scalar> scalar$;
        private final Provider<String> name$;

        private Impl$(ConfigurationNode node$, ProviderFactory providers$) {
            Nested child$Value = node$.findField("child").map(n$ -> Nested.from(n$, providers$)).orElse(null);
            this.child$ = providers$.provider(() -> child$Value);
            Port port$Value = Port.from(node$.field("port"));
            this.port$ = providers$.provider(() -> port$Value);
            Port altPort$Value = node$.findField("altPort").map(Port::from).orElse(null);
            this.altPort$ = providers$.provider(() -> altPort$Value);
            Sink output$Value = Sink.from(node$.field("output"), providers$);
            this.output$ = providers$.provider(() -> output$Value);
            Sink altOutput$Value = node$.findField("altOutput").map(n$ -> Sink.from(n$, providers$)).orElse(null);
            this.altOutput$ = providers$.provider(() -> altOutput$Value);
            Scalar scalar$Value = Scalar.from(node$.field("scalar"));
            this.scalar$ = providers$.provider(() -> scalar$Value);
            String name$Value = node$.field("name").asString();
            this.name$ = providers$.provider(() -> name$Value);
        }

        @Override public Provider<Nested> child() { return child$; }
        @Override public Provider<Port> port() { return port$; }
        @Override public Provider<Port> altPort() { return altPort$; }
        @Override public Provider<Sink> output() { return output$; }
        @Override public Provider<Sink> altOutput() { return altOutput$; }
        @Override public Provider<Scalar> scalar() { return scalar$; }
        @Override public Provider<String> name() { return name$; }
    }
}
