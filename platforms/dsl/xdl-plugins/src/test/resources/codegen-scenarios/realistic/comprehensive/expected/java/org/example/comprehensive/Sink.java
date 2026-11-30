package org.example.comprehensive;

import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.xdl.ConfigurationNode;

public sealed interface Sink permits StdoutSink, FileSink {
    static Sink from(ConfigurationNode node$, ProviderFactory providers$) {
        return switch (node$.resolvedBranch()) {
            case "StdoutSink" -> StdoutSink.from(node$, providers$);
            case "FileSink" -> FileSink.from(node$, providers$);
            default -> throw new IllegalStateException("unexpected Sink branch: " + node$.resolvedBranch());
        };
    }
}
