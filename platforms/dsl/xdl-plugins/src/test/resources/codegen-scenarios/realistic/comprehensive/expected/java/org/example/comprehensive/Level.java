package org.example.comprehensive;

import org.gradle.api.xdl.ConfigurationNode;

/// How chatty the build is.
public enum Level implements Verbosity {
    info,
    warn,

    /// xdl symbol `for`.
    for_,

    /// xdl symbol `log-all`.
    logAll;

    /// The xdl symbol this constant stands for, as a configuration writes it (without the leading `:`).
    @Override public String toString() {
        return switch (this) {
            case info -> "info";
            case warn -> "warn";
            case for_ -> "for";
            case logAll -> "log-all";
        };
    }

    public static Level from(ConfigurationNode node$) {
        return switch (node$.asString()) {
            case "info" -> info;
            case "warn" -> warn;
            case "for" -> for_;
            case "log-all" -> logAll;
            default -> throw new IllegalStateException("unexpected Level symbol: " + node$.asString());
        };
    }
}
