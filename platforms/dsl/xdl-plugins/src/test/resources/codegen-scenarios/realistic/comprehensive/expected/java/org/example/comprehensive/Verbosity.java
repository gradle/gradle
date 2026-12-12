package org.example.comprehensive;

import org.gradle.api.xdl.ConfigurationNode;

public sealed interface Verbosity permits Level, Verbosity.IntValue {
    record IntValue(int value) implements Verbosity {
        public static IntValue from(ConfigurationNode node$) {
            return new IntValue(node$.asInt());
        }
    }

    static Verbosity from(ConfigurationNode node$) {
        return switch (node$.resolvedBranch()) {
            case "Level" -> Level.from(node$);
            case "Int" -> Verbosity.IntValue.from(node$);
            default -> throw new IllegalStateException("unexpected Verbosity branch: " + node$.resolvedBranch());
        };
    }
}
