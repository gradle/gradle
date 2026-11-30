package org.example.comprehensive;

import org.gradle.api.xdl.ConfigurationNode;

public sealed interface Scalar permits Scalar.StringValue, Scalar.IntValue {
    record StringValue(String value) implements Scalar {
        public static StringValue from(ConfigurationNode node$) {
            return new StringValue(node$.asString());
        }
    }

    record IntValue(int value) implements Scalar {
        public static IntValue from(ConfigurationNode node$) {
            return new IntValue(node$.asInt());
        }
    }

    static Scalar from(ConfigurationNode node$) {
        return switch (node$.resolvedBranch()) {
            case "String" -> Scalar.StringValue.from(node$);
            case "Int" -> Scalar.IntValue.from(node$);
            default -> throw new IllegalStateException("unexpected Scalar branch: " + node$.resolvedBranch());
        };
    }
}
